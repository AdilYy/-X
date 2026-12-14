package com.x.rule

import com.x.adapt.RuleTargetSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 内置锚点规则自带目标中文名，并沿目标定义一路带出来。 */
class AnchorRuleNameTest {

    private val hosts = listOf("wechat", "qq")

    private val namedRule = Regex("\"id\"\\s*:\\s*\"([^\"]+)\",\\s*\"name\"\\s*:\\s*\"([^\"]+)\"")

    private fun rulesText(host: String): String {
        val file = listOf(
                File("app/src/main/assets/anchors/$host.json"),
                File("src/main/assets/anchors/$host.json")
        ).firstOrNull { it.isFile }
        assertTrue("缺少锚点规则: $host", file != null)
        return file!!.readText()
    }

    @Test
    fun everyBundledRuleHasName() {
        for (host in hosts) {
            val text = rulesText(host)
            val total = Regex("\"id\"\\s*:").findAll(text).count()
            val named = namedRule.findAll(text).toList()
            assertTrue("$host 规则为空", total > 0)
            assertEquals("$host 有规则没写 name", total, named.size)
        }
    }

    @Test
    fun registeredWechatVersionsKeepTheirOverrides() {
        val root = com.google.gson.JsonParser.parseString(rulesText("wechat")).asJsonObject
        val candidates = root.getAsJsonArray("rules").map { item ->
            val rule = item.asJsonObject
            AnchorRule(
                    id = rule.get("id").asString,
                    name = rule.toString(),
                    minVersionCode = rule.get("minVersionCode")?.asInt,
                    maxVersionCode = rule.get("maxVersionCode")?.asInt
            )
        }
        val rules = RuleSet(1, "wechat", root.get("rulesVersion").asInt, "asset", candidates)
        for (code in listOf(3200L, 3220L)) {
            val before = rules.filterByVersion(code).rules
            val selection = rules.selectForVersion(code)
            assertTrue("$code 有冲突: ${selection.conflictIds}", selection.conflictIds.isEmpty())
            assertEquals(before.toSet(), selection.ruleSet.rules.toSet())
        }
        val unregistered = rules.selectForVersion(3221).ruleSet.rules
        assertTrue(unregistered.isNotEmpty())
        assertEquals(rules.filterByVersion(3221).rules, unregistered)
        assertTrue(unregistered.all { it.matches(3221) })
    }

    @Test
    fun favoriteMenuUsesOneFormBasedRuleAcrossVersions() {
        val root = com.google.gson.JsonParser.parseString(rulesText("wechat")).asJsonObject
        val candidates = root.getAsJsonArray("rules").mapNotNull { item ->
            val json = item.asJsonObject
            if (json.get("id").asString != "fav_menu_click") return@mapNotNull null
            AnchorRule(
                    id = "fav_menu_click",
                    name = "收藏长按菜单点击",
                    strings = json.getAsJsonArray("strings").map { it.asString },
                    methodName = json.get("methodName")?.takeUnless { it.isJsonNull }?.asString,
                    paramCount = json.get("paramCount")?.asInt,
                    returnType = json.get("returnType")?.asString,
                    packagePrefix = json.get("packagePrefix")?.asString,
                    minVersionCode = json.get("minVersionCode")?.asInt,
                    maxVersionCode = json.get("maxVersionCode")?.asInt
            )
        }
        val rules = RuleSet(1, "wechat", root.get("rulesVersion").asInt, "asset", candidates)

        val current = rules.selectForVersion(3220).ruleSet.rules.single()

        assertNull(current.methodName)
        assertEquals(4, current.paramCount)
        assertEquals("void", current.returnType)
        assertNotNull(current.packagePrefix)
        assertNull(current.minVersionCode)
        assertNull(current.maxVersionCode)
        for (version in listOf(3219L, 3220L, 3240L)) {
            assertEquals(version.toString(), current, rules.selectForVersion(version).ruleSet.rules.single())
        }
    }

    @Test
    fun registryCarriesRuleName() {
        val rule = AnchorRule(id = "revoke_entry", name = "撤回入口", methodName = "onRevoke")
        val registry = RuleTargetSpecs.registry(
                RuleSet(1, "wechat", 1, "test", listOf(rule))
        )
        val spec = registry.specifications().single()
        assertEquals("撤回入口", spec.label)
    }
}
