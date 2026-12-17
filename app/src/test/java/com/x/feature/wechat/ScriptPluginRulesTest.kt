package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mozilla.javascript.Context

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
            assertNotNull(context.compileString(
                    "function onMessage(message, api) { api.log(message.content); }",
                    "test-plugin", 1, null
            ))
        } finally {
            Context.exit()
        }
    }
}
