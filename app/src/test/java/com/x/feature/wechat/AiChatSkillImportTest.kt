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
