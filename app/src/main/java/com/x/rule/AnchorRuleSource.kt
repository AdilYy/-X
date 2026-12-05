package com.x.rule

import com.x.core.XLog
import java.util.zip.ZipFile

private const val TAG = "X/Rule"

/** 当前宿主版本的规则与冲突目标。 */
@ConsistentCopyVisibility
data class RuleSelection internal constructor(
        val ruleSet: RuleSet,
        val versionCode: Long?,
        val conflictIds: Set<String>
)

/** 读取模块内置规则并选择当前版本的目标。 */
class RuleRepository(private val source: AnchorRuleSource) {
    fun select(hostId: String, versionCode: Long?): RuleSelection {
        val full = try {
            source.read(hostId)?.let { RuleSetParser.parse(it, source.origin) }?.also {
                require(it.hostId == hostId) { "规则宿主不匹配: ${it.hostId}" }
            }
        } catch (e: Exception) {
            XLog.w(TAG, "规则集无效 $hostId: ${e.message}")
            null
        }
        return (full ?: RuleSet.empty(hostId)).selectForVersion(versionCode)
    }
}

/** 按目标选择最窄的适用规则，版本未知时仅使用共用规则，同优先级冲突记入报告。 */
fun RuleSet.selectForVersion(versionCode: Long?): RuleSelection {
    val code = versionCode?.takeIf { it > 0L }
    val candidates = LinkedHashMap<String, Pair<Long, AnchorRule?>>()
    for (rule in rules) {
        val shared = rule.minVersionCode == null && rule.maxVersionCode == null
        if (!shared && (code == null || !rule.matches(code))) continue
        val width = if (shared) Long.MAX_VALUE else
            (rule.maxVersionCode?.toLong() ?: Long.MAX_VALUE) -
                    (rule.minVersionCode?.toLong() ?: 1L).coerceAtLeast(1L)
        val previous = candidates[rule.id]
        when {
            previous == null || width < previous.first -> candidates[rule.id] = width to rule
            width == previous.first -> candidates[rule.id] = width to null
        }
    }
    val conflicts = conflictIds + candidates.filterValues { it.second == null }.keys
    return RuleSelection(
            copy(rules = candidates.values.mapNotNull { it.second }, conflictIds = conflicts),
            code, conflicts
    )
}

/** 规则来源。 */
interface AnchorRuleSource {
    val origin: String

    fun read(hostId: String): String?
}

/** 内置规则来源，直接读模块 APK 里的 assets。 */
class AssetRuleSource(private val moduleApkPath: String) : AnchorRuleSource {
    override val origin = "asset"

    override fun read(hostId: String): String? = try {
        ZipFile(moduleApkPath).use { zip ->
            val entry = zip.getEntry("assets/anchors/$hostId.json")
            if (entry == null) null
            else zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    } catch (t: Throwable) {
        XLog.w(TAG, "内置规则读取失败 $hostId: ${t.message}")
        null
    }
}
