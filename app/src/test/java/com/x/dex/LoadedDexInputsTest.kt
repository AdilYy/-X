package com.x.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 实际加载 dex 的指纹与补丁路径识别。 */
class LoadedDexInputsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun fingerprintTracksPatchSplitAndLoadOrder() {
        val base = folder.newFile("base.apk")
        val split = folder.newFile("split.apk")
        val patch = folder.newFile("patch.dex")
        val initial = inputs(base, split)
        assertEquals(initial.fingerprint(), inputs(base, split).fingerprint())
        assertNotEquals(initial.fingerprint(), inputs(base).fingerprint())
        assertNotEquals(initial.fingerprint(), inputs(split, base).fingerprint())
        assertNotEquals(initial.fingerprint(), inputs(patch, base, split).fingerprint())
        split.writeText("updated")
        assertNotEquals(initial.fingerprint(), inputs(base, split).fingerprint())
    }

    @Test
    fun readsDexFileNameAndDeduplicatesElements() {
        val base = folder.newFile("base.apk")
        val snapshot = inputs(base, base)
        assertEquals(listOf(base.path), snapshot.paths)
        assertFalse(snapshot.memoryBacked)
    }

    @Test
    fun patchDetectionUsesDexFileNameWhenElementHasNoPath() {
        val loader = FakeLoader(arrayOf(Element(DexFile("/data/user/0/com.tencent.mm/tinker/patch-a/classes.dex"))))
        assertTrue(PatchReadiness.hasPatchDex(loader))
    }

    @Test
    fun memoryDexDoesNotReuseAnotherLoadersCache() {
        val first = LoadedDexInputs.capture(FakeLoader(arrayOf(Element(DexFile(null)))))
        val second = LoadedDexInputs.capture(FakeLoader(arrayOf(Element(DexFile(null)))))
        assertTrue(first.memoryBacked)
        assertNotEquals(first.fingerprint(), second.fingerprint())
    }

    @Test
    fun memoryDexReplacementInSameLoaderChangesFingerprint() {
        val loader = FakeLoader(arrayOf(Element(DexFile(null))))
        val first = LoadedDexInputs.capture(loader)
        assertEquals(first.fingerprint(), LoadedDexInputs.capture(loader).fingerprint())
        loader.pathList.dexElements[0] = Element(DexFile(null))
        assertNotEquals(first.fingerprint(), LoadedDexInputs.capture(loader).fingerprint())
    }

    private fun inputs(vararg files: File): LoadedDexInputs = LoadedDexInputs.capture(
            FakeLoader(files.map { Element(DexFile(it.path)) }.toTypedArray())
    )

    private class FakeLoader(elements: Array<Element>) : ClassLoader() {
        val pathList = PathList(elements)
    }
    private class PathList(val dexElements: Array<Element>)
    private class Element(val dexFile: DexFile)
    private class DexFile(val mFileName: String?)
}
