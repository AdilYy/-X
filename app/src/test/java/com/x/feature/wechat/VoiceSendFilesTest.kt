package com.x.feature.wechat

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceSendFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private fun source() = temp.newFile("source").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    private fun target() = File(temp.root, "bucket/target")

    @Test fun `本地收藏复制在宿主失败时回退并校验完整内容`() {
        val source = source()
        val target = target()
        VoiceSendFiles.copy(source, target, { -1L }, true)
        assertArrayEquals(source.readBytes(), target.readBytes())
    }

    @Test fun `宿主报告成功但只有部分文件必须失败`() {
        val source = source()
        val target = target()
        assertThrows(IOException::class.java) {
            VoiceSendFiles.copy(source, target, { target.writeBytes(byteArrayOf(1)); 1L }, true)
        }
    }

    @Test fun `空源文件不触发复制也不生成目标`() {
        val source = temp.newFile("empty")
        val target = target()
        assertThrows(IOException::class.java) { VoiceSendFiles.copy(source, target, { fail(); 0L }, true) }
        assertFalse(target.exists())
    }

    @Test fun `聊天语音宿主复制失败不擅自普通复制`() {
        val source = source()
        val target = target()
        assertThrows(IOException::class.java) { VoiceSendFiles.copy(source, target, { -1L }, false) }
        assertFalse(target.exists())
    }

    @Test fun `成功的宿主VFS复制不要求普通文件路径可见`() {
        val source = File(temp.root, "private-vfs/source")
        val target = target()
        VoiceSendFiles.copy(source, target, { 128L }, false)
        assertFalse(target.exists())
    }

    @Test fun `普通复制失败会向上传播`() {
        val source = source()
        val target = target()
        assertThrows(IOException::class.java) {
            VoiceSendFiles.copy(source, target, { target.mkdirs(); -1L }, true)
        }
    }

    @Test fun `原地复制和已存在目标均拒绝且不能声明副本归属`() {
        val source = source()
        assertThrows(IOException::class.java) {
            VoiceSendFiles.copy(source, source, { fail(); 0L }, true, { fail("不能取得已有文件归属") })
        }
        val target = temp.newFile("existing").apply { writeText("existing") }
        assertThrows(IOException::class.java) {
            VoiceSendFiles.copy(source, target, { fail(); 0L }, true, { fail("不能取得已有文件归属") })
        }
        assertEquals("existing", target.readText())
        assertArrayEquals(byteArrayOf(1, 2, 3), source.readBytes())
    }
}
