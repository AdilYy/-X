package com.x.adapt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 3220 的目标描述符基线与内置规则保持同步，规则增删后必须重新抓基线。 */
class TargetBaselineTest {

    private fun locate(relative: String): String {
        val file = listOf(relative, "app/$relative", "../$relative")
                .map(::File)
                .firstOrNull { it.isFile }
        assertTrue("缺少文件: $relative", file != null)
        return file!!.readText()
    }

    private fun ruleIds(): List<String> {
        val root = com.google.gson.JsonParser.parseString(
                locate("src/main/assets/anchors/wechat.json")).asJsonObject
        return root.getAsJsonArray("rules").mapNotNull { item ->
            val rule = item.asJsonObject
            val min = rule.get("minVersionCode")?.asLong
            val max = rule.get("maxVersionCode")?.asLong
            val applies = (min == null || VERSION_CODE >= min) && (max == null || VERSION_CODE <= max)
            if (applies) rule.get("id").asString else null
        }.distinct()
    }

    private fun baseline(): Map<String, String> = locate("tools/fixtures/wechat-3220-targets.txt")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .associate { line ->
                val index = line.indexOf('=')
                assertTrue("基线行缺少等号: $line", index > 0)
                line.substring(0, index) to line.substring(index + 1)
            }

    @Test
    fun `每条可注册规则都有 3220 基线`() {
        val ids = baseline().keys
        val missing = ruleIds().filter { it !in ids }
        assertEquals("规则没抓基线: ${missing.joinToString(",")}", emptyList<String>(), missing)
    }

    @Test
    fun `基线不包含规则里没有的目标`() {
        val known = ruleIds().toSet()
        val extra = baseline().keys.filter { it !in known }
        assertEquals("基线里有未知目标: ${extra.joinToString(",")}", emptyList<String>(), extra)
    }

    @Test
    fun `基线描述符不为空`() {
        val blank = baseline().filterValues { it.isBlank() }.keys.toList()
        assertEquals("基线描述符为空: ${blank.joinToString(",")}", emptyList<String>(), blank)
    }

    private companion object {
        /** 基线抓取时的微信版本。 */
        const val VERSION_CODE = 3220L

    }
}
