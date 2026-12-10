package com.x.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AiImageMarkupTest {
    @Test fun `生图指令被剥离并保留其余正文`() {
        val reply = AiImageMarkup.parse("给你画一张\n[[IMAGE]]一只橘猫趴在键盘上，水彩风格[[/IMAGE]]")
        assertEquals("一只橘猫趴在键盘上，水彩风格", reply.prompt)
        assertEquals("给你画一张", reply.text)
    }

    @Test fun `只有指令时正文为空`() {
        val reply = AiImageMarkup.parse("[[IMAGE]]赛博朋克城市夜景[[/IMAGE]]")
        assertEquals("赛博朋克城市夜景", reply.prompt)
        assertEquals("", reply.text)
    }

    @Test fun `没有指令时原样返回`() {
        val reply = AiImageMarkup.parse("今天天气不错")
        assertEquals("", reply.prompt)
        assertEquals("今天天气不错", reply.text)
    }

    @Test fun `空描述不触发也不改动正文`() {
        val text = "[[IMAGE]]   [[/IMAGE]]你好"
        val reply = AiImageMarkup.parse(text)
        assertEquals("", reply.prompt)
        assertEquals(text, reply.text)
    }

    @Test fun `占位串能还原成本地图片`() {
        val file = File.createTempFile("x-ai-image", ".png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            assertEquals(file, AiImageMarkup.decode(AiImageMarkup.encode(file)))
            assertNull(AiImageMarkup.decode("普通回复"))
            assertNull(AiImageMarkup.decode(AiImageMarkup.encode(File(file.parentFile, "missing.png"))))
        } finally {
            file.delete()
        }
    }
}
