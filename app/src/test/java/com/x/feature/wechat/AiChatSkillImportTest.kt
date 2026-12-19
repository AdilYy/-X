package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AiChatSkillImportTest {
    @Test
    fun parsesMarkdownAndUsesFrontmatterNameWhenPresent() {
        val skill = AiChatSkillImport.parse(
                "friendly.md",
                "---\nname: friendly-assistant\ndescription: friendly\n---\nAnswer naturally.".toByteArray()
        )
        assertEquals("friendly", skill.name)
        assertEquals("---\nname: friendly-assistant\ndescription: friendly\n---\nAnswer naturally.", skill.content)
    }

    @Test
    fun parsesSkillMarkdownFromZip() {
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("demo/SKILL.md"))
                zip.write("# Demo\nBe concise.".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val skill = AiChatSkillImport.parse("demo.zip", bytes)
        assertEquals("demo", skill.name)
        assertEquals("# Demo\nBe concise.", skill.content)
    }

    @Test
    fun keepsScriptsReadmeAndMetaFromZip() {
        val bytes = zipOf(
                "demo/SKILL.md" to "# Demo\nBe concise.",
                "demo/scripts/run.py" to "print('ok')",
                "demo/README.md" to "# Readme",
                "demo/_meta.json" to "{\"slug\":\"demo\"}",
                "demo/icon.png" to "binary"
        )
        val skill = AiChatSkillImport.parse("demo.zip", bytes)
        assertEquals(setOf("demo/README.md", "demo/_meta.json", "demo/scripts/run.py"), skill.resources.keys)
        assertEquals("print('ok')", skill.resources["demo/scripts/run.py"])
    }

    @Test
    fun rejectsZipWithoutSkillMarkdown() {
        val bytes = zipOf("demo/README.md" to "# Readme")
        assertThrows(IllegalArgumentException::class.java) {
            AiChatSkillImport.parse("demo.zip", bytes)
        }
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray =
            ByteArrayOutputStream().also { output ->
                ZipOutputStream(output).use { zip ->
                    entries.forEach { (name, content) ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(content.toByteArray())
                        zip.closeEntry()
                    }
                }
            }.toByteArray()

    @Test
    fun rejectsEmptyAndOversizedSkills() {
        assertThrows(IllegalArgumentException::class.java) {
            AiChatSkillImport.parse("empty.md", "  ".toByteArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AiChatSkillImport.parse("large.md", ByteArray(AiChatSkillImport.MAX_BYTES + 1))
        }
    }

    @Test
    fun acceptsRepositorySizedSkillMarkdown() {
        val content = "# Large Skill\n" + "x".repeat(75_000)
        assertEquals(content, AiChatSkillImport.parse("large.md", content.toByteArray()).content)
    }
}
