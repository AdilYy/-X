package com.x

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 仓库结构约定：能由源码或构建脚本验证的规则不依赖说明文字。 */
class RepoConventionsTest {

    @Test
    fun mainSourcesAreKotlinOnly() {
        val javaFiles = File(root(), "app/src/main").walkTopDown()
                .filter { it.isFile && it.extension == "java" }
                .map { it.relativeTo(root()).invariantSeparatorsPath }
                .toList()
        assertTrue("主源码只写 Kotlin: $javaFiles", javaFiles.isEmpty())
    }

    @Test
    fun uiStackHasNoMaterial3OrXmlLayouts() {
        val material3 = File(root(), "app/src/main").walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { it.readText().contains("androidx.compose.material3") }
                .map { it.relativeTo(root()).invariantSeparatorsPath }
                .toList()
        assertTrue("不引 Material3: $material3", material3.isEmpty())

        val build = File(root(), "app/build.gradle.kts").readText()
        assertFalse("不引 Material3 依赖", build.contains("material3"))
        assertFalse("不写 XML 布局", File(root(), "app/src/main/res/layout").exists())
    }

    @Test
    fun xposedEntriesAreHandWritten() {
        val entries = File(root(), "app/src/main/resources/META-INF/xposed")
        for (name in listOf("java_init.list", "module.prop", "scope.list")) {
            val file = File(entries, name)
            assertTrue("缺少 $name", file.isFile)
            assertTrue("$name 为空", file.readText().isNotBlank())
        }
    }

    @Test
    fun buildScriptsDoNotUseKsp() {
        val scripts = listOf("build.gradle.kts", "settings.gradle.kts", "app/build.gradle.kts")
                .map { File(root(), it) }
        val ksp = Regex("\\bksp\\b", RegexOption.IGNORE_CASE)
        for (script in scripts) {
            assertFalse("${script.name} 用了 KSP", ksp.containsMatchIn(script.readText()))
        }
    }

    @Test
    fun changelogsTrackCurrentVersion() {
        val buildVersion = version(
                "app/build.gradle.kts",
                Regex("val\\s+moduleVersionName\\s*=\\s*\"([^\"]+)\"")
        )
        val uiVersion = version(
                "app/src/main/java/com/x/ui/Changelog.kt",
                Regex("ChangelogEntry\\(\\s*version\\s*=\\s*\"([^\"]+)\"")
        )
        val siteVersion = version(
                "site/docs/changelog.md",
                Regex("(?m)^##\\s+(\\d+\\.\\d+\\.\\d+)")
        )
        assertEquals("构建版本不等于界面更新日志", buildVersion, uiVersion)
        assertEquals("站点更新日志缺少当前版本", buildVersion, siteVersion)
    }

    /** 更新日志副标题只占一行，宽度按全角 1、半角 0.55 计。 */
    @Test
    fun changelogSummariesFitOneLine() {
        val text = File(root(), "app/src/main/java/com/x/ui/Changelog.kt").readText()
        val summaries = Regex("summary\\s*=\\s*\"([^\"]*)\"").findAll(text)
                .map { it.groupValues[1] }
                .toList()
        assertTrue("没有读到更新日志摘要", summaries.isNotEmpty())
        val wide = summaries.filter { summary -> summary.sumOf {
            if (it.code < 0x2E80) 0.55 else 1.0
        } > SUMMARY_WIDTH_LIMIT }
        assertEquals("摘要超出一行: $wide", emptyList<String>(), wide)
    }

    /** 读取首个匹配的版本号。 */
    private fun version(path: String, pattern: Regex): String {
        val file = File(root(), path)
        assertTrue("缺少 $path", file.isFile)
        val value = pattern.find(file.readText())?.groupValues?.get(1)
        assertTrue("$path 里没有版本号", value != null)
        return value!!
    }

    /** 从当前目录向上找到仓库根目录。 */
    private fun root(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        return requireNotNull(dir) { "找不到仓库根目录" }
    }

    private companion object {
        /** 副标题单行宽度上限，按全角字符计。 */
        const val SUMMARY_WIDTH_LIMIT = 18.0
    }
}
