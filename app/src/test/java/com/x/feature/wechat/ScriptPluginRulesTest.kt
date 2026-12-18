package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import org.mozilla.javascript.Context
import org.mozilla.javascript.ScriptableObject

class ScriptPluginRulesTest {
    @Test
    fun trimsNamesAndKeepsPluginIds() {
        val plugin = ScriptPlugin(id = "one", name = "  example  ", source = "function onMessage() {}")
        assertEquals(plugin.copy(name = "example"), ScriptPluginRules.normalize(listOf(plugin)).single())
    }

    @Test
    fun rejectsDuplicateNamesAndOversizedSource() {
        assertThrows(IllegalArgumentException::class.java) {
            ScriptPluginRules.normalize(listOf(
                    ScriptPlugin(id = "one", name = "same", source = "1"),
                    ScriptPlugin(id = "two", name = "SAME", source = "2")
            ))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScriptPluginRules.normalize(listOf(
                    ScriptPlugin(name = "large", source = "x".repeat(ScriptPluginRules.MAX_SOURCE_LENGTH + 1))
            ))
        }
    }

    @Test
    fun boundsPluginCount() {
        val values = (0 until ScriptPluginRules.MAX_PLUGINS + 1).map {
            ScriptPlugin(id = "id$it", name = "plugin$it", source = "")
        }
        assertThrows(IllegalArgumentException::class.java) { ScriptPluginRules.normalize(values) }
    }

    @Test
    fun exampleCallbackCompilesAsJavaScript() {
        val context = Context.enter()
        try {
            context.optimizationLevel = -1
            val script = context.compileString(
                    "var captured = ''; function onMessage(message, api) { api.log(message.content); } " +
                            "var api = { log: function(text) { captured = text; } }; " +
                            "onMessage({ content: 'hello' }, api);",
                    "test-plugin", 1, null
            )
            val scope = context.initStandardObjects()
            script.exec(context, scope)
            assertEquals("hello", ScriptableObject.getProperty(scope, "captured"))
        } finally {
            Context.exit()
        }
    }

    @Test
    fun importsJavaScriptAndJsonScripts() {
        val javascript = ScriptPluginImport.parse("hello.js", "function onMessage(message, api) {}")
        assertEquals("hello", javascript.single().name)
        assertFalse(javascript.single().enabled)

        val json = ScriptPluginImport.parse(
                "bundle.json",
                """{"plugins":[{"name":"first","source":"function onMessage() {}"},{"name":"second","code":"function onMessage() {}"}]}"""
        )
        assertEquals(listOf("first", "second"), json.map { it.name })
        assertEquals(2, json.size)
    }

    @Test
    fun importedNamesAreMadeUniqueAndImportsStayDisabled() {
        val existing = ScriptPlugin(id = "saved", name = "Report", enabled = true, source = "1")
        val imported = ScriptPluginImport.parse("report.js", "function onMessage() {}")
        val all = ScriptPluginImport.append(existing = listOf(existing), imported = imported)
        assertEquals(listOf("Report", "report (2)"), all.map { it.name })
        assertTrue(all.first().enabled)
        assertFalse(all.last().enabled)
        assertTrue(all.first().id != all.last().id)
    }

    @Test
    fun rejectsEmptyOrOversizedImportedScripts() {
        assertThrows(IllegalArgumentException::class.java) { ScriptPluginImport.parse("empty.js", "  ") }
        assertThrows(IllegalArgumentException::class.java) {
            ScriptPluginImport.parse("large.js", "x".repeat(ScriptPluginRules.MAX_SOURCE_LENGTH + 1))
        }
    }
}
