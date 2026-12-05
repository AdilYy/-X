package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 补丁指纹单测。 */
class PatchFingerprintTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `tinker 目录不存在时返回零`() {
        assertEquals("0", PatchFingerprint.of(File(folder.root, "tinker")))
    }

    @Test
    fun `空目录返回零`() {
        val tinker = folder.newFolder("tinker")
        assertEquals("0", PatchFingerprint.of(tinker))
    }

    @Test
    fun `运行时噪音文件不参与指纹`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "safemode_count_rec_1").createNewFile()
        File(tinker, "info.lock").createNewFile()
        File(tinker, "patch_meta.info.tmp").createNewFile()
        assertEquals("0", PatchFingerprint.of(tinker))
    }

    @Test
    fun `补丁目录名参与指纹`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-aaa").mkdirs()
        assertNotEquals("0", PatchFingerprint.of(tinker))
    }

    @Test
    fun `补丁目录顺序不影响指纹`() {
        val a = folder.newFolder("a")
        val b = folder.newFolder("b")
        File(a, "patch-bbb").mkdirs()
        File(a, "patch-aaa").mkdirs()
        File(b, "patch-aaa").mkdirs()
        File(b, "patch-bbb").mkdirs()
        assertEquals(PatchFingerprint.of(a), PatchFingerprint.of(b))
    }

    @Test
    fun `新增补丁目录改变指纹`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-aaa").mkdirs()
        val before = PatchFingerprint.of(tinker)
        File(tinker, "patch-bbb").mkdirs()
        assertNotEquals(before, PatchFingerprint.of(tinker))
    }

    @Test
    fun `patch_meta 信息与长度时间一起参与指纹`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-aaa").mkdirs()
        val withoutMeta = PatchFingerprint.of(tinker)
        val meta = File(tinker, "patch_meta.info")
        meta.writeText("abc")
        val withMeta = PatchFingerprint.of(tinker)
        assertNotEquals(withoutMeta, withMeta)
        meta.writeText("abcdef")
        assertNotEquals(withMeta, PatchFingerprint.of(tinker))
        assertTrue(meta.setLastModified(meta.lastModified() + 10_000L))
        assertNotEquals(withMeta, PatchFingerprint.of(tinker))
    }

    @Test
    fun `指纹为十六进制且与 X 算法一致`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-97f9825e").mkdirs()
        var stamp = 1125899906842597L
        for (c in "patch-97f9825e;") stamp = stamp * 131 + c.code
        assertEquals(java.lang.Long.toHexString(stamp), PatchFingerprint.of(tinker))
    }
}
