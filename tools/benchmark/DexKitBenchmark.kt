package com.x.dex

import android.os.Build
import android.os.Debug
import com.x.rule.AnchorRule
import com.x.rule.RuleSetParser
import com.x.rule.filterByVersion
import dalvik.system.PathClassLoader
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.io.File
import java.lang.reflect.Modifier

/** 独立进程中的真实 APK 查询与内存基准。 */
object DexKitBenchmark {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 6) { "nativeLibrary apk rules versionCode legacy|optimized|memory output" }
        val rules = RuleSetParser.parse(File(args[2]).readText(), args[2])
                .filterByVersion(args[3].toLong()).rules.filter { rule ->
                    rule.strings.isNotEmpty() || rule.classStrings.isNotEmpty() ||
                            rule.invokes.isNotEmpty() || rule.methodName != null
                }
        val mode = args[4]
        require(mode in setOf("legacy", "optimized", "memory"))
        val events = JSONArray()
        val initialMemory = memory()
        val started = System.nanoTime()
        System.load(args[0])
        val loader = PathClassLoader(args[1], ClassLoader.getSystemClassLoader())
        val results = JSONArray()
        var openedAt = 0L
        var dexCount = 0
        DexKitBridge.create(loader, mode == "memory").use { bridge ->
            bridge.setThreadNum(4)
            dexCount = bridge.getDexNum()
            check(dexCount > 0)
            openedAt = millis(started)
            val queries = DexKitQueries({ bridge }, { rules }) { id, elapsed, candidates ->
                events.put(JSONObject().put("id", id).put("ms", elapsed).put("candidates", candidates))
            }
            for (rule in rules) {
                val queryStart = System.nanoTime()
                val methods = if (mode == "legacy") legacy(bridge, rule)
                    else if (rule.kind == "class") null else queries.methods(rule)
                val candidates = if (rule.kind == "class") {
                    if (methods != null) methods.map { it.className }.distinct().sorted()
                    else queries.classNames(rule).sorted()
                } else methods.orEmpty().map { it.descriptor }.distinct().sorted()
                val accepted = if (rule.kind == "class" || rule.all || candidates.size <= 1) candidates
                    else converge(methods.orEmpty())
                results.put(JSONObject().put("id", rule.id).put("kind", rule.kind ?: "method")
                        .put("ms", millis(queryStart)).put("candidates", JSONArray(candidates))
                        .put("accepted", JSONArray(accepted)))
            }
            queries.clear()
        }
        val report = JSONObject().put("mode", mode).put("model", Build.MODEL).put("sdk", Build.VERSION.SDK_INT)
                .put("versionCode", args[3].toLong()).put("rules", rules.size).put("dex", dexCount)
                .put("openMs", openedAt).put("totalMs", millis(started))
                .put("memoryBefore", initialMemory).put("memoryAfterClose", memory())
                .put("queries", events).put("results", results)
        File(args[5]).writeText(report.toString(2))
        println(JSONObject().put("mode", mode).put("rules", rules.size).put("dex", dexCount)
                .put("openMs", openedAt).put("totalMs", report.getLong("totalMs"))
                .put("memoryAfterClose", report.getJSONObject("memoryAfterClose")))
    }

    private fun legacy(bridge: DexKitBridge, rule: AnchorRule): List<MethodData> {
        val matcher = MethodMatcher()
        if (rule.strings.isNotEmpty()) {
            if (rule.exactStrings) matcher.usingEqStrings(*rule.strings.toTypedArray())
            else matcher.usingStrings(*rule.strings.toTypedArray())
        }
        if (rule.classStrings.isNotEmpty()) matcher.declaredClass(
                ClassMatcher().usingStrings(*rule.classStrings.toTypedArray()))
        rule.methodName?.let { matcher.name(it) }
        rule.paramCount?.let { matcher.paramCount(it) }
        rule.paramTypes?.let { matcher.paramTypes(*it.toTypedArray()) }
        rule.returnType?.let { matcher.returnType(it) }
        rule.invokes.forEach { matcher.addInvoke(it) }
        return bridge.findMethod(FindMethod().matcher(matcher)).filter { data ->
            rule.packagePrefix?.let { ("L" + data.className.replace('.', '/') + ";").startsWith(it) } ?: true
        }
    }

    private fun converge(methods: List<MethodData>): List<String> {
        val concrete = methods.filter { !Modifier.isAbstract(it.modifiers) }
        val owners = concrete.filter { data ->
            data.declaredClass?.modifiers?.let { !Modifier.isAbstract(it) && !Modifier.isInterface(it) } ?: false
        }
        return (owners.singleOrNull() ?: concrete.singleOrNull())?.let { listOf(it.descriptor) }.orEmpty()
    }

    private fun millis(started: Long): Long = (System.nanoTime() - started) / 1_000_000L

    private fun memory(): JSONObject = JSONObject().apply {
        File("/proc/self/status").useLines { lines ->
            lines.filter { it.startsWith("VmRSS:") || it.startsWith("VmHWM:") }.forEach { line ->
                put(line.substringBefore(':'), line.substringAfter(':').trim().substringBefore(' ').toLong())
            }
        }
        put("nativeHeapKb", Debug.getNativeHeapAllocatedSize() / 1024L)
        put("pssKb", Debug.getPss())
    }
}
