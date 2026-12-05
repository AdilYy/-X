package com.x.rule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QQ 内置锚点规则与可用性判定单测。 */
class QqAnchorRuleSetTest {

    private fun readAsset(): String {
        val file = File("src/main/assets/anchors/qq.json")
        assertTrue("缺少 QQ 锚点规则文件: ${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /** 内置规则覆盖三个动态适配目标，且不再留空规则表。 */
    @Test
    fun bundledRulesCoverQqTargets() {
        val text = readAsset()
        for (id in listOf("qq.list_update", "qq.list_add", "qq.menu_rows")) {
            assertTrue("缺少规则: $id", text.contains("\"$id\""))
        }
        assertTrue(text.contains("\"onMsgInfoListUpdate\""))
        assertTrue(text.contains("\"onMsgInfoListAdd\""))
        assertTrue(text.contains("QQCustomMenuExpandableLayout"))
        val root = com.google.gson.JsonParser.parseString(text).asJsonObject
        assertFalse(root.has("verifiedVersions"))
        assertFalse(root.has("trialVersions"))
    }

    /** 列表回调靠方法名、参数类型与包前缀定位，不依赖会随版本消失的类内字符串。 */
    @Test
    fun listRulesLocateByMethodShape() {
        val text = readAsset()
        assertFalse(text.contains("\"onAddSendMsg\""))
        val rules = com.google.gson.JsonParser.parseString(text).asJsonObject
                .getAsJsonArray("rules").map { it.asJsonObject }
        for (id in listOf("qq.list_update", "qq.list_add")) {
            val rule = rules.single { it.get("id").asString == id }
            assertEquals(
                    listOf("java.util.ArrayList"),
                    rule.getAsJsonArray("paramTypes").map { it.asString }
            )
            assertTrue(
                    rule.get("packagePrefix").asString
                            .startsWith("Lcom/tencent/qqnt/kernel/api/impl/")
            )
        }
    }

    /** 保留方法名加签名与包前缀足以定位，不再要求字符串常量。 */
    @Test
    fun methodShapeRuleIsUsable() {
        val rule = AnchorRule(
                id = "qq.list_add",
                methodName = "onMsgInfoListAdd",
                paramCount = 1,
                returnType = "void",
                packagePrefix = "Lcom/tencent/qqnt/kernel/api/impl/"
        )
        assertTrue(rule.strings.isEmpty())
        assertTrue(rule.usable())
    }

    /** 只有签名约束没有成员条件的规则不可用。 */
    @Test
    fun shapeOnlyRuleIsUnusable() {
        assertFalse(AnchorRule("shape_only", paramCount = 0, returnType = "void").usable())
    }
}
