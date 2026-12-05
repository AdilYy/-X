package com.x.adapt

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 功能层锚点合规：混淆名只允许出现在适配层的规则与定位器里。
 *
 * 微信保留包名、混淆类名（`com.tencent.mm.storage.f9`）与整段短名（`cq3.r`）都算混淆名；
 * 明文且跨版本稳定的类名（`com.tencent.mm.ui.transmit.MsgRetransmitUI`）不进本测试。
 */
class AnchorComplianceTest {

    /** 功能源码里不出现混淆名。 */
    @Test
    fun featureLayerDoesNotUseObfuscatedNames() {
        val root = sourceRoot()
        assertTrue("找不到功能源码目录: ${root.absolutePath}", root.isDirectory)
        val found = linkedMapOf<String, Int>()
        root.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val hits = STRING_LITERAL.findAll(file.readText())
                            .count { isObfuscated(it.groupValues[1]) }
                    if (hits > 0) {
                        found[file.relativeTo(root).invariantSeparatorsPath] = hits
                    }
                }
        assertTrue("功能代码里的混淆名请移到 adapt/wechat: $found", found.isEmpty())
    }

    /** 一串宿主符号是否属于混淆名。 */
    private fun isObfuscated(symbol: String): Boolean {
        if (!symbol.contains('.')) return false
        if ('_' in symbol) return false
        if (symbol.endsWith('.')) return false
        if ('$' in symbol) return false
        if (PLAIN_PREFIX.any { symbol.startsWith(it) }) return false
        val segments = symbol.substringBefore('#').split('.')
        if (segments.size < 2) return false
        val simple = segments.last()
        if (segments.size >= 3 && simple.length <= 2) return true
        return segments.size == 2 &&
                segments[0].matches(SHORT_PACKAGE) &&
                simple.matches(SHORT_CLASS)
    }

    /** 定位功能源码目录。 */
    private fun sourceRoot(): File {
        val candidates = listOf(
                File("src/main/java/com/x/feature"),
                File("app/src/main/java/com/x/feature")
        )
        return candidates.firstOrNull { it.isDirectory } ?: candidates.first()
    }

    private companion object {

        /** 源码里的字符串字面量。 */
        val STRING_LITERAL = Regex("\"([A-Za-z][A-Za-z0-9_.$#]*)\"")

        /** 非微信宿主的包名前缀。 */
        val PLAIN_PREFIX = listOf("android.", "java.", "kotlin.", "com.x.")

        /** 整段被混淆的包名，如 `cq3`。 */
        val SHORT_PACKAGE = Regex("[a-z]{2,4}\\d?")

        /** 被混淆的短类名，如 `r`、`a3`。 */
        val SHORT_CLASS = Regex("[a-z][A-Za-z0-9]{0,2}")
    }
}
