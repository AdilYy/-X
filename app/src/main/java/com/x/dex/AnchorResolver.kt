package com.x.dex

import com.x.core.XLog
import com.x.core.MethodDescriptor
import com.x.rule.AnchorRule
import java.io.Closeable
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "X/Dex"

/** 锚点解析器；持有索引资源的实现要在本轮解析结束后关闭。 */
interface AnchorResolver : Closeable {
    fun resolve(rule: AnchorRule, loader: ClassLoader): Method?
    fun resolveAll(rule: AnchorRule, loader: ClassLoader): List<Method> =
            resolve(rule, loader)?.let { listOf(it) } ?: emptyList()

    fun resolveClass(rule: AnchorRule, loader: ClassLoader): Class<*>? =
            resolveAll(rule.copy(all = true), loader).map { it.declaringClass }.distinct().singleOrNull()

    /** 把会话里已解析但还没落盘的记录提交到缓存；会话复用期间由调用方在每轮解析后调用。 */
    fun commit() {}

    override fun close() {}
}

/** 本进程的解析来源与失败统计。 */
object AnchorParseStats {

    private val problems = LinkedHashSet<String>()

    @Synchronized
    internal fun noteIssue(reason: String) { problems.add(reason) }

    @Synchronized
    fun issues(): List<String> = problems.toList()

    @Volatile
    private var asked = 0

    @Volatile
    private var hit = 0

    @Volatile
    private var skipped = 0

    /** 解析过的规则数累加。 */
    internal fun noteAsked() {
        asked++
    }

    /** 缓存命中数累加。 */
    internal fun noteHit() {
        hit++
    }

    /** 因降级跳过的锚点数累加。 */
    internal fun noteSkipped() {
        skipped++
    }

    /** 新一轮解析开始，统计按轮清零，避免上一次的结果混进来。 */
    internal fun begin() {
        asked = 0
        hit = 0
        skipped = 0
        problems.clear()
    }

    /** 本轮问过的锚点数。 */
    fun asked(): Int = asked

    /** 本轮命中描述符缓存的锚点数。 */
    fun hits(): Int = hit

    /** 本轮因降级跳过扫描的锚点数。 */
    fun skipped(): Int = skipped

}

/** 缓存描述符。 */
private data class Cached(
        val owner: String,
        val name: String,
        val paramCount: Int,
        val returnType: String
)

/** 类描述符转类名。 */
private fun toClassName(raw: String): String =
        if (raw.startsWith("L") && raw.endsWith(";")) {
            raw.removePrefix("L").removeSuffix(";").replace('/', '.')
        } else raw.replace('/', '.')

/** 缓存描述符解析。 */
private fun parseCached(value: String): Cached? = try {
    val owner = value.substringBefore('#')
    val rest = value.substringAfter('#')
    val name = rest.substringBefore('(')
    val paramCount = rest.substringAfter('(').substringBefore(')').toInt()
    val returnType = rest.substringAfter(')')
    if (owner.isEmpty() || name.isEmpty() || returnType.isEmpty()) null
    else Cached(owner, name, paramCount, returnType)
} catch (_: Throwable) {
    null
}

/**
 * 解析流程的公共骨架：缓存读写、失败标记、候选收敛与签名重定位对各引擎一致，
 * 具体引擎只实现「按规则扫描候选」和「把候选反解成运行时方法」。
 */
abstract class CachedAnchorResolver<H>(
        private val cache: DexCacheStore?,
        private val recheck: Boolean,
        private val scanVeto: String? = null
) : AnchorResolver {

    private val state = DexCacheState(cache)

    /** 本轮判定为多候选的锚点，只在本进程内生效，换进程重新一轮判定。 */
    private val ambiguousKeys = ConcurrentHashMap.newKeySet<String>()

    private var queryError = false
    internal val canMarkReady: Boolean
        get() = !engineDown && !queryError && scanVetoReason() == null

    /** 类与方法表按名字缓存，同一类被多个目标涉及时不重复反射遍历。 */
    private val classTable = HashMap<String, Class<*>?>()
    private val methodTable = HashMap<String, List<Method>>()
    private val descriptorTable = HashMap<String, Map<String, Method>>()

    @Volatile
    private var vetoLogged = false

    @Volatile
    private var closed = false

    /** 引擎整体不可用后本轮不再重试，避免每条规则都打一遍失败日志。 */
    @Volatile
    private var engineDown = false

    internal val engineUnavailable: Boolean get() = engineDown

    /** 引擎名，进日志。 */
    abstract val engineName: String

    /** 按规则扫描全部原始命中。 */
    protected abstract fun scan(rule: AnchorRule): List<H>

    /** 按类锚点查询声明类。 */
    protected open fun scanClassNames(rule: AnchorRule): List<String> =
            scan(rule).mapNotNull(::ownerOf).distinct()

    /** 命中的声明类名（点分）。 */
    protected abstract fun ownerOf(hit: H): String?

    /** 命中的方法名。 */
    protected abstract fun nameOf(hit: H): String?

    /** 命中的参数个数。 */
    protected abstract fun paramCountOf(hit: H): Int

    /** 命中的返回类型（Java 类型名）。 */
    protected abstract fun returnTypeOf(hit: H): String?

    /** 命中反解成运行时方法，反解不到返回 null。 */
    protected abstract fun methodOf(hit: H, loader: ClassLoader): Method?

    /** 释放引擎持有的原生资源。 */
    protected abstract fun closeEngine()

    /** 锚点解析。 */
    override fun resolve(rule: AnchorRule, loader: ClassLoader): Method? =
            resolveAll(rule, loader).firstOrNull()

    /** 全部锚点解析。 */
    override fun resolveAll(rule: AnchorRule, loader: ClassLoader): List<Method> {
        if (closed || !rule.usable()) return emptyList()
        AnchorParseStats.noteAsked()
        if (!hasMatchCondition(rule)) {
            XLog.w(TAG, "锚点缺少匹配条件 ${rule.id}: 只有形状约束无法定位")
            return emptyList()
        }
        val key = cacheKey(rule)
        if (!recheck) {
            if (ambiguousKeys.contains(key)) return emptyList()
            readCached(rule, key, loader)?.let { return it }
            if (state.hasFailed(key)) {
                XLog.w(TAG, "失败标记生效，跳过 ${rule.id}")
                return emptyList()
            }
        }
        var scoped = query(rule, key) { scan(rule) }?.filter { inPackage(rule, ownerOf(it)) }
                ?: return emptyList()
        if (scoped.isEmpty()) {
            val relaxed = relax(rule)
            if (relaxed != null) {
                scoped = query(rule, key) { scan(relaxed) }?.filter { hit ->
                    inPackage(relaxed, ownerOf(hit)) && nameOf(hit)?.startsWith("<") != true
                } ?: return emptyList()
                if (scoped.isNotEmpty()) {
                    XLog.i(TAG, "锚点放宽命中 ${rule.id}: 去掉方法名后 ${scoped.size} 个候选")
                }
            }
        }
        return if (rule.all) {
            resolveMany(rule, key, scoped, loader)
        } else {
            resolveOne(rule, key, scoped, loader)?.let { listOf(it) } ?: emptyList()
        }
    }

    /** 类锚点直接还原类，不依赖类内方法能否反解。 */
    override fun resolveClass(rule: AnchorRule, loader: ClassLoader): Class<*>? {
        if (closed || !rule.usable() || !hasMatchCondition(rule)) return null
        AnchorParseStats.noteAsked()
        val key = "class:${rule.id.length}:${rule.id}"
        if (!recheck) {
            cache?.read(key)?.let { name ->
                loadClass(name, loader)?.let { clazz ->
                    AnchorParseStats.noteHit()
                    state.apply(key, ResolveOutcome.HIT, recheck)
                    return clazz
                }
            }
            if (state.hasFailed(key)) return null
            if (ambiguousKeys.contains(key)) return null
        }
        val names = query(rule, key) { scanClassNames(rule) } ?: return null
        val scoped = names.filter { inPackage(rule, it) }.distinct()
        if (scoped.size != 1) {
            XLog.w(TAG, "类锚点 ${rule.id}: ${scoped.size} 个候选，未采纳")
            if (scoped.isEmpty()) state.apply(key, ResolveOutcome.MISS, recheck)
            else ambiguousKeys.add(key)
            return null
        }
        val name = scoped.single()
        val clazz = loadClass(name, loader)
        if (clazz == null) {
            queryError = true
            state.apply(key, ResolveOutcome.MISMATCH, recheck)
            throw DexResolveMismatchException(rule.id, name)
        }
        cache?.write(key, clazz.name)
        state.apply(key, ResolveOutcome.HIT, recheck)
        return clazz
    }

    /** 执行本轮允许的查询并记录引擎与查询故障。 */
    private inline fun <T> query(rule: AnchorRule, key: String, block: () -> List<T>): List<T>? {
        val veto = if (engineDown) "解析引擎不可用" else scanVetoReason()
        if (veto != null) {
            AnchorParseStats.noteIssue(veto)
            // 降级只影响扫描：缓存已经试过，失败标记也认过了，剩下的锚点直接留空。
            AnchorParseStats.noteSkipped()
            if (!vetoLogged) {
                vetoLogged = true
                XLog.w(TAG, "本轮降级为只读缓存：$veto，未命中的锚点跳过扫描（如 ${rule.id}）")
            }
            return null
        }
        return try {
            block()
        } catch (t: AnchorEngineUnavailableException) {
            // 引擎整体不可用：本轮所有规则都解析不了，只记一条，并且不写失败标记——
            // 引擎是暂时性故障时，写了失败标记会让下次启动再也扫不到。
            engineDown = true
            AnchorParseStats.noteIssue(t.message ?: "解析引擎不可用")
            XLog.e(TAG, "${t.message}，本轮目标解析全部降级")
            null
        } catch (t: Throwable) {
            queryError = true
            AnchorParseStats.noteIssue("${rule.id} 查询失败：${t.message}")
            XLog.w(TAG, "$engineName 查询失败 ${rule.id}: ${t.message}")
            state.apply(key, ResolveOutcome.QUERY_ERROR, recheck)
            null
        }
    }

    /** 本轮不允许扫描的原因，null 表示可以扫描；子类可以补充运行时判定。 */
    protected open fun scanVetoReason(): String? = scanVeto

    /** 锚点至少要有一个能落到具体成员的条件，保留方法名与完整形状也算。 */
    private fun hasMatchCondition(rule: AnchorRule): Boolean =
            rule.strings.isNotEmpty() || rule.classStrings.isNotEmpty() ||
                    rule.invokes.isNotEmpty() || rule.usingFields.isNotEmpty() ||
                    rule.anyOf.isNotEmpty() || rule.methodName != null ||
                    rule.methodShape?.isEmpty() == false || rule.classShape?.isEmpty() == false

    /**
     * 严格条件没有命中时去掉方法名再查一轮：方法名是混淆后最容易变化的部分，
     * 类锚点、字符串与形状条件仍在时不必等规则更新。
     */
    private fun relax(rule: AnchorRule): AnchorRule? {
        if (rule.all || rule.methodName == null) return null
        return rule.copy(methodName = null).takeIf { hasMatchCondition(it) }
    }

    /** 区分单结果和多结果的桶内缓存键。 */
    private fun cacheKey(rule: AnchorRule): String = "rule:${rule.all}:${rule.id.length}:${rule.id}"

    /** 当前规则是否已有可供还原的缓存值。 */
    protected fun hasCachedValue(rule: AnchorRule): Boolean = !cache?.read(
            if (rule.kind == "class") "class:${rule.id.length}:${rule.id}" else cacheKey(rule)
    ).isNullOrEmpty()

    /** 包前缀只作附加过滤，描述符形式与规则里写的保持一致。 */
    private fun inPackage(rule: AnchorRule, owner: String?): Boolean {
        val prefix = rule.packagePrefix?.takeIf { it.isNotEmpty() } ?: return true
        val name = owner ?: return false
        return ("L" + name.replace('.', '/') + ";").startsWith(prefix)
    }

    /** 缓存命中直接还原，多结果一次还原全部。 */
    private fun readCached(rule: AnchorRule, key: String, loader: ClassLoader): List<Method>? {
        val cached = cache?.read(key)
        if (cached.isNullOrEmpty()) return null
        if (rule.all) {
            val descriptors = cached.split("|")
            val restored = descriptors.mapNotNull { resolveCached(it, loader)?.takeIf { method ->
                parametersMatch(rule, method)
            } }.distinct()
            if (restored.size != descriptors.size) {
                XLog.w(TAG, "多结果缓存失配，重扫 ${rule.id}")
                return null
            }
            storeAll(key, restored)
            XLog.d(TAG, "多结果缓存命中 ${rule.id}: ${restored.size} 个")
            AnchorParseStats.noteHit()
            state.apply(key, ResolveOutcome.HIT, recheck)
            return restored
        }
        resolveCached(cached, loader)?.takeIf { parametersMatch(rule, it) }?.let {
            store(key, it)
            XLog.d(TAG, "描述符缓存命中 ${rule.id}")
            AnchorParseStats.noteHit()
            state.apply(key, ResolveOutcome.HIT, recheck)
            return listOf(it)
        }
        relocateCached(cached, loader, key, rule)?.let {
            AnchorParseStats.noteHit()
            state.apply(key, ResolveOutcome.HIT, recheck)
            return listOf(it)
        }
        XLog.w(TAG, "缓存描述符失配，重扫 ${rule.id}")
        return null
    }

    /** 单结果锚点：候选必须收敛到一个可 hook 的方法。 */
    private fun resolveOne(
            rule: AnchorRule,
            key: String,
            hits: List<H>,
            loader: ClassLoader
    ): Method? {
        val usable = hits.filterNot { isGeneratedBridge(it, loader) }
        if (usable.isEmpty()) {
            if (hits.isEmpty()) XLog.w(TAG, "$engineName 未命中 ${rule.id}")
            else XLog.w(TAG, "$engineName 未命中 ${rule.id}: ${hits.size} 个候选均为编译器生成方法")
            state.apply(key, ResolveOutcome.MISS, recheck)
            return null
        }
        val picked = if (usable.size == 1) usable[0] else converge(rule, usable, loader)
        if (picked == null) {
            logNotUnique(rule, usable, loader)
            ambiguousKeys.add(key)
            state.apply(key, ResolveOutcome.AMBIGUOUS, recheck)
            return null
        }
        val method = (methodOf(picked, loader) ?: relocate(picked, loader, key, rule))
                ?.takeIf { parametersMatch(rule, it) }
        if (method == null) {
            queryError = true
            state.apply(key, ResolveOutcome.MISMATCH, recheck)
            throw DexResolveMismatchException(rule.id, describe(picked))
        }
        store(key, method)
        state.apply(key, ResolveOutcome.HIT, recheck)
        return method
    }

    /** 多结果锚点完整反解后交付。 */
    private fun resolveMany(
            rule: AnchorRule,
            key: String,
            hits: List<H>,
            loader: ClassLoader
    ): List<Method> {
        val usable = hits.filterNot { isGeneratedBridge(it, loader) }
        if (usable.isEmpty()) {
            XLog.w(TAG, "多结果锚点未命中 ${rule.id}: 原始命中：${hits.size}")
            state.apply(key, ResolveOutcome.MISS, recheck)
            return emptyList()
        }
        val found = ArrayList<Method>(usable.size)
        var broken = 0
        for (hit in usable) {
            val method = methodOf(hit, loader)?.takeIf { parametersMatch(rule, it) }
            if (method != null) found.add(method) else broken++
        }
        if (broken > 0) {
            queryError = true
            XLog.w(TAG, "多结果锚点反解失配 ${rule.id}: 原始命中：${usable.size} 反解失败：$broken")
            state.apply(key, ResolveOutcome.MISMATCH, recheck)
            throw DexResolveMismatchException(rule.id, "${found.size}/${usable.size} 个方法可还原")
        }
        storeAll(key, found.distinct())
        state.apply(key, ResolveOutcome.HIT, recheck)
        XLog.i(TAG, "多结果锚点 ${rule.id}: ${found.size} 个候选")
        return found
    }

    /** 编译器生成的桥接与转发方法，钩子打在它上面进不到真实实现。 */
    private fun isGeneratedBridge(hit: H, loader: ClassLoader): Boolean {
        val method = methodOf(hit, loader) ?: return false
        return method.isSynthetic || method.isBridge
    }

    /** 候选仅按唯一具体实现收敛。 */
    private fun converge(rule: AnchorRule, hits: List<H>, loader: ClassLoader): H? {
        val concrete = hits.filter { hit ->
            val method = methodOf(hit, loader) ?: return@filter false
            !Modifier.isAbstract(method.modifiers)
        }
        val concreteOwners = concrete.filter { hit ->
            val owner = methodOf(hit, loader)?.declaringClass ?: return@filter false
            !owner.isInterface && !Modifier.isAbstract(owner.modifiers)
        }
        val candidates = concreteOwners.ifEmpty { concrete }
        return candidates.singleOrNull()?.also {
            XLog.i(TAG, "锚点候选按实现收敛 ${rule.id}: ${describe(it)}")
        }
    }

    /** 候选过多时把描述符与修饰符一起打出来，方便按类名、包前缀或抽象性反向收窄规则。 */
    private fun logNotUnique(rule: AnchorRule, hits: List<H>, loader: ClassLoader) {
        val preview = hits.take(3).joinToString(" | ") { hit ->
            val mods = methodOf(hit, loader)?.modifiers
            describe(hit) + "@" + (mods?.toString(16) ?: "?")
        }
        XLog.w(TAG, "锚点不唯一 ${rule.id}: ${hits.size} 个候选，拒绝猜测：$preview")
    }

    /** 命中描述符，日志用。 */
    private fun describe(hit: H): String =
            ownerOf(hit) + "#" + nameOf(hit) + "(" + paramCountOf(hit) + ")" + returnTypeOf(hit)

    /** 反解不到时按名字、返回类型与参数个数在同类里重选一次。 */
    private fun relocate(hit: H, loader: ClassLoader, key: String, rule: AnchorRule): Method? {
        val owner = ownerOf(hit) ?: return null
        val name = nameOf(hit) ?: return null
        val returnType = returnTypeOf(hit) ?: return null
        val clazz = loadClass(owner, loader) ?: return null
        val result = Relocator.pick(clazz, name, returnType, paramCountOf(hit))
        if (result.method == null || !parametersMatch(rule, result.method)) {
            XLog.w(TAG, "重定位未采纳 ${rule.id}: 候选：${result.matched} 歧义：${result.ambiguous}")
            return null
        }
        store(key, result.method)
        XLog.i(TAG, "命中重定位回写 ${rule.id}: ${describe(hit)} → ${signature(result.method)}")
        return result.method
    }

    private fun relocateCached(
            value: String,
            loader: ClassLoader,
            key: String,
            rule: AnchorRule
    ): Method? {
        val cached = parseCached(value) ?: return null
        val clazz = loadClass(cached.owner, loader) ?: return null
        val result = Relocator.pick(clazz, cached.name, cached.returnType, cached.paramCount)
        val method = result.method
        if (method == null || !parametersMatch(rule, method)) {
            XLog.w(TAG, "缓存重定位未采纳 ${rule.id}: 候选：${result.matched} 歧义：${result.ambiguous}")
            return null
        }
        store(key, method)
        XLog.i(TAG, "缓存重定位回写 ${rule.id}: $value → ${signature(method)}")
        return method
    }

    /** 加载宿主类，按类名缓存（含加载失败），同一类只反射一次。 */
    protected fun loadClass(raw: String, loader: ClassLoader): Class<*>? {
        val name = toClassName(raw)
        if (classTable.containsKey(name)) return classTable[name]
        return try {
            Class.forName(name, false, loader).also { classTable[name] = it }
        } catch (t: Throwable) {
            classTable[name] = null
            XLog.w(TAG, "宿主类加载失败 $raw: ${t.message}")
            null
        }
    }

    /** 宿主类的声明方法表，按类名缓存，避免同一类被多个目标反复遍历。 */
    protected fun declaredMethodsOf(clazz: Class<*>): List<Method> =
            methodTable.getOrPut(clazz.name) { clazz.declaredMethods.toList() }

    private fun parametersMatch(rule: AnchorRule, method: Method): Boolean =
            rule.paramTypes == null || rule.matchesParameters(method.parameterTypes.map(Relocator::javaTypeName))

    /** 按完整描述符还原方法。 */
    protected fun methodByDescriptor(value: String, loader: ClassLoader): Method? {
        val arrow = value.indexOf(";->")
        if (!value.startsWith("L") || arrow <= 1) return null
        val clazz = loadClass(value.substring(0, arrow + 1), loader) ?: return null
        return descriptorTable.getOrPut(clazz.name) {
            declaredMethodsOf(clazz).associateBy(MethodDescriptor::of)
        }[value]
    }

    private fun store(key: String, method: Method) {
        cache?.write(key, signature(method))
    }

    private fun storeAll(key: String, methods: List<Method>) {
        cache?.write(key, methods.joinToString("|") { signature(it) })
    }

    private fun signature(method: Method): String = MethodDescriptor.of(method)

    private fun resolveCached(value: String, loader: ClassLoader): Method? {
        val arrow = value.indexOf(";->")
        if (value.startsWith("L") && arrow > 1) {
            return methodByDescriptor(value, loader)
        }
        val cached = parseCached(value) ?: return null
        val clazz = loadClass(cached.owner, loader) ?: return null
        val hits = declaredMethodsOf(clazz).filter {
            it.name == cached.name && it.parameterTypes.size == cached.paramCount &&
                    Relocator.javaTypeName(it.returnType) == cached.returnType
        }
        return if (hits.size == 1) hits[0] else null
    }

    /** 提交未落盘的解析结果，会话继续可用。 */
    @Synchronized
    override fun commit() {
        try {
            cache?.flush()
        } catch (t: Throwable) {
            queryError = true
            XLog.w(TAG, "解析缓存提交失败：${t.message}")
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            closeEngine()
        } catch (t: Throwable) {
            XLog.w(TAG, "$engineName 释放失败：${t.message}")
        } finally {
            classTable.clear()
            methodTable.clear()
            descriptorTable.clear()
            commit()
        }
    }
}
