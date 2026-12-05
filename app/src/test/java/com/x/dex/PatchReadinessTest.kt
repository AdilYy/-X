package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 补丁就绪探测单测。 */
class PatchReadinessTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `没有 tinker 目录时既无补丁目录也无补丁 dex`() {
        val tinker = File(folder.root, "tinker")
        assertEquals(PatchLoadState.NONE, PatchReadiness.state(baseLoader(), tinker))
    }

    @Test
    fun `有补丁目录但 dex 未并入时为待定`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-aaa").mkdirs()
        assertEquals(PatchLoadState.PENDING, PatchReadiness.state(baseLoader(), tinker))
    }

    @Test
    fun `补丁 dex 并入后为已加载`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-aaa").mkdirs()
        assertEquals(PatchLoadState.LOADED, PatchReadiness.state(patchLoader(), tinker))
    }

    @Test
    fun `运行时噪音文件不算补丁目录`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "safemode_count_rec_1").createNewFile()
        File(tinker, "info.lock").createNewFile()
        File(tinker, "patch_meta.info").writeText("x")
        assertFalse(PatchReadiness.hasPatchDir(tinker))
        assertEquals(PatchLoadState.NONE, PatchReadiness.state(baseLoader(), tinker))
    }

    @Test
    fun `base dex 路径不算补丁 dex`() {
        assertFalse(PatchReadiness.hasPatchDex(baseLoader()))
        assertFalse(PatchReadiness.hasPatchDex(null))
    }

    @Test
    fun `补丁 dex 路径可识别`() {
        assertTrue(PatchReadiness.hasPatchDex(patchLoader()))
    }

    @Test
    fun `待定时等待到期仍是待定`() {
        val tinker = folder.newFolder("tinker")
        File(tinker, "patch-aaa").mkdirs()
        val state = PatchReadiness.await(baseLoader(), tinker, 100L)
        assertEquals(PatchLoadState.PENDING, state)
    }

    @Test
    fun `无补丁目录不等待`() {
        val tinker = File(folder.root, "tinker")
        val started = System.currentTimeMillis()
        assertEquals(PatchLoadState.NONE, PatchReadiness.await(baseLoader(), tinker, 1_000L))
        assertTrue(System.currentTimeMillis() - started < 500L)
    }

    @Test
    fun `补丁已并入时不等待`() {
        val tinker = File(folder.root, "tinker")
        assertEquals(PatchLoadState.LOADED, PatchReadiness.await(patchLoader(), tinker, 1_000L))
    }

    private fun baseLoader(): ClassLoader = FakeLoader(
            FakePathList(arrayOf(FakeElement("/data/app/com.tencent.mm/base.apk")))
    )

    private fun patchLoader(): ClassLoader = FakeLoader(
            FakePathList(
                    arrayOf(
                            FakeElement("/data/data/com.tencent.mm/tinker/patch-aaa/classes.dex"),
                            FakeElement("/data/app/com.tencent.mm/base.apk")
                    )
            )
    )

    private class FakeLoader(val pathList: Any) : ClassLoader()

    private class FakePathList(val dexElements: Array<Any?>)

    private class FakeElement(val path: String?)
}
