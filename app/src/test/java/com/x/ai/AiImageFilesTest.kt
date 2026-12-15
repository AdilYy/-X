package com.x.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiImageFilesTest {
    @Test fun `宿主图片路径解析能读取与正文摘要不同名的真实文件`() {
        val root = Files.createTempDirectory("ai-host-image").toFile()
        try {
            val actual = File(root, "th_local_cache").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertEquals(actual, AiImageFiles.locate(null, "THUMBNAIL://123") { listOf(actual.absolutePath) })
        } finally { root.deleteRecursively() }
    }

    @Test fun `摘要只读图片md5不误取cdnthumbmd5`() {
        val actual = "0123456789abcdef0123456789abcdef"
        assertEquals(actual, AiImageFiles.digest("<img cdnthumbmd5=\"ffffffffffffffffffffffffffffffff\" md5='$actual'/>") )
        assertNull(AiImageFiles.digest("<img cdnthumbmd5=\"ffffffffffffffffffffffffffffffff\"/>"))
    }

    @Test fun `文字追问保留历史图片真实路径且当前引用图片排在首位`() {
        val md5 = "0123456789abcdef0123456789abcdef"
        val messages = listOf(
                AiMessage(1, 1000, false, "<img md5=\"$md5\"/>", 3, "cached-original"),
                AiMessage(2, 2000, false, "<img md5=\"$md5\"/>", 3, "cached-again"),
                AiMessage(4, 4000, false, "<img md5=\"ffffffffffffffffffffffffffffffff\"/>", 3, "future"))
        val text = AiReplyTarget(3, 3000, text = "看图说一下")
        val history = AiReplyImages.select(messages, text).attached
        assertEquals(1, history.size)
        assertEquals("cached-again", history.single().path)
        assertFalse(history.single().required)
        val quote = text.copy(type = 49, rawContent = "<appmsg><type>57</type><refermsg><content>&lt;img md5=\"$md5\"/&gt;</content></refermsg></appmsg>")
        val current = AiReplyImages.select(messages, quote).attached
        assertEquals(3L, current.single().message)
        assertTrue(current.single().required)
        assertEquals("cached-again", current.single().path)
    }

    @Test fun `历史附图只保留最近八张且当前图片优先`() {
        val messages = (1..12).map { index ->
            val md5 = "%032x".format(index)
            AiMessage(index.toLong(), index * 1000L, false, "<img md5=\"$md5\"/>", 3, "path-$index")
        }
        val selection = AiReplyImages.select(messages, AiReplyTarget(20, 20_000, text = "看看"))
        assertEquals((12 downTo 5).map { it.toLong() }, selection.attached.map { it.message })
        assertEquals((4 downTo 1).map { it.toLong() }, selection.omitted.map { it.message })
        val current = AiReplyImages.select(messages, AiReplyTarget(20, 20_000, type = 3, mediaPath = "current"))
        assertEquals(9, current.attached.size)
        assertEquals(20L, current.attached.first().message)
        assertTrue(current.attached.first().required)
        assertEquals(4, current.omitted.size)
    }

    @Test fun `当前图片没有摘要也保留路径且缓存随文件变化失效`() {
        val image = AiReplyImages.select(emptyList(), AiReplyTarget(1, 1000, type = 3, mediaPath = "actual-file")).attached
        assertEquals("actual-file", image.single().path)
        val file = File.createTempFile("ai-cache", ".jpg")
        try {
            val cache = AiImageCache(4)
            var decodes = 0
            fun read() = cache.read(file) { decodes++; file.readBytes() }
            file.writeBytes(byteArrayOf(1, 2))
            assertEquals(listOf<Byte>(1, 2), read()!!.toList())
            assertEquals(listOf<Byte>(1, 2), read()!!.toList())
            assertEquals(1, decodes)
            file.writeBytes(byteArrayOf(3, 4, 5))
            assertEquals(listOf<Byte>(3, 4, 5), read()!!.toList())
            assertEquals(2, decodes)
            cache.clear(); read()
            assertEquals(3, decodes)
        } finally { file.delete() }
    }

    @Test fun `本条消息的微信媒体路径优先于摘要猜测`() {
        val root = Files.createTempDirectory("ai-image-path").toFile()
        try {
            val actual = File(root, "wechat-media").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            assertEquals(actual, AiImageFiles.locate("0123456789abcdef0123456789abcdef", actual.absolutePath))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `图片摘要包含微信缩略图路径`() {
        val account = Files.createTempDirectory("ai-image-cache").toFile()
        try {
            val md5 = "20fc40f073e975db04e2eac7b46bfc6d"
            val thumbnail = File(account, "image2/20/fc/th_$md5")
            assertEquals(thumbnail, AiImageFiles.candidateFiles(account, md5)
                    .first { it.relativeTo(account).invariantSeparatorsPath == "image2/20/fc/th_$md5" })
        } finally {
            account.deleteRecursively()
        }
    }
}
