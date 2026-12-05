package com.x.feature.wechat

import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.data.SnsMarkStore
import com.x.data.XDataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MomentsStatusTest {

    private val snsId = 7_000_000_001L
    private val feature = MomentsBottomDetailFeature()
    private val config = FakeConfig(mapOf(
            XConfig.KEY_ENABLED to true,
            XConfig.KEY_SNS_ANTI_RECALL to true
    ))
    private val status = MomentsBottomDetailFeature::class.java.getDeclaredMethod(
            "statusMark", ConfigSource::class.java, Any::class.java,
            java.lang.Long.TYPE, java.lang.Boolean.TYPE, java.lang.Boolean.TYPE
    ).apply { isAccessible = true }

    @Before
    fun setUp() = clearState()

    @After
    fun tearDown() = clearState()

    private fun clearState() {
        XDataStore.removeDeleted(snsId)
        SnsSupport.recordTimelineFloor(0L)
        SnsSupport.recordProfileFloor(0L)
    }

    private fun mark(
            info: Any = SnsInfo(snsId),
            profile: Boolean = false,
            detail: Boolean = false,
            settings: ConfigSource = config
    ): String = status.invoke(feature, settings, info, snsId, profile, detail) as String

    @Suppress("UNCHECKED_CAST")
    private fun recordDeletion() {
        val field = XDataStore::class.java.getDeclaredField("deletedIds")
        field.isAccessible = true
        (field.get(XDataStore) as MutableSet<Long>).add(snsId)
    }

    @Test
    fun visibleMomentsHaveNoMark() {
        assertEquals("", mark())
        assertEquals("", mark(profile = true))
    }

    @Test
    fun deletedAndHiddenMomentsUseTheSameMark() {
        assertEquals("已删除", mark(SnsInfo(snsId, 0L)))
        assertEquals("已删除", mark(SnsInfo(snsId, 2L), profile = true))
        recordDeletion()
        assertEquals("已删除", mark())
    }

    @Test
    fun timelineWindowUsesDeletedMarkAndCanBeRemoved() {
        val info = SnsInfo(snsId)
        SnsSupport.recordTimelineFloor(info.field_createTime + 1L)
        assertEquals("已删除", mark(info))
        SnsSupport.recordTimelineFloor(0L)
        assertEquals("", mark(info))
        assertEquals("", mark(info, detail = true))
    }

    @Test
    fun profileWindowUsesDeletedMarkAndCanBeRemoved() {
        SnsSupport.recordProfileFloor(snsId + 1L)
        assertEquals("已删除", mark(profile = true))
        SnsSupport.recordProfileFloor(0L)
        assertEquals("", mark(profile = true))
        assertEquals("", mark(detail = true))
    }

    @Test
    fun partialVisibilityClearsCachedRangeMark() {
        SnsMarkStore.record(snsId, true)
        val info = SnsInfo(snsId, 2L).apply { field_serverExtFlag = 0x20L }
        assertEquals("", mark(info, profile = true))
        assertEquals(false, SnsMarkStore.markOf(snsId))
    }

    @Test
    fun adsDoNotReuseCachedMarks() {
        SnsMarkStore.record(snsId, true)
        recordDeletion()
        assertEquals("", mark(AdInfo(snsId), detail = true))
        assertNull(SnsMarkStore.markOf(snsId))
    }

    @Test
    fun onlyDetailPageReusesListRangeState() {
        assertEquals("已删除", mark(SnsInfo(snsId, 2L), profile = true))
        assertEquals("已删除", mark(detail = true))
        assertEquals("", mark())
        assertEquals("", mark(detail = true))
    }

    @Test
    fun cachedStateUsesCurrentDeletedText() {
        mark(SnsInfo(snsId, 0L))
        val settings = FakeConfig(mapOf(XSettings.KEY_MOMENTS_DETAIL_DELETED_MARK to "已移除"))
        assertEquals("已移除", mark(detail = true, settings = settings))
    }

    @Test
    fun successfulPublicUpdateClearsDeletionAndDetailCache() {
        recordDeletion()
        SnsMarkStore.record(snsId, true)
        SnsAntiRecallFeature.restoreVisible(snsId, 10L, true)
        assertFalse(XDataStore.isDeleted(snsId))
        assertNull(SnsMarkStore.markOf(snsId))
        assertEquals("", mark(detail = true))
    }

    @Test
    fun successfulPublicUpdateClearsRangeOnlyCache() {
        SnsMarkStore.record(snsId, true)
        SnsAntiRecallFeature.restoreVisible(snsId, 10L, true)
        assertNull(SnsMarkStore.markOf(snsId))
        assertEquals("", mark(detail = true))
    }

    @Test
    fun failedPublicUpdateKeepsDeletionAndCache() {
        recordDeletion()
        SnsMarkStore.record(snsId, true)
        SnsAntiRecallFeature.restoreVisible(snsId, 10L, false)
        assertTrue(XDataStore.isDeleted(snsId))
        assertEquals(true, SnsMarkStore.markOf(snsId))
        assertEquals("已删除", mark(detail = true))
    }

    @Test
    fun incompleteVisibilityDoesNotClearDeletion() {
        recordDeletion()
        SnsMarkStore.record(snsId, true)
        for (sourceType in listOf(0L, 2L, 8L)) {
            SnsAntiRecallFeature.restoreVisible(snsId, sourceType, true)
            assertTrue(XDataStore.isDeleted(snsId))
            assertEquals(true, SnsMarkStore.markOf(snsId))
        }
    }

    @Test
    fun hidingAgainAfterPublicUpdateCanBeMarkedAgain() {
        recordDeletion()
        SnsAntiRecallFeature.restoreVisible(snsId, 10L, true)
        assertEquals("", mark(detail = true))
        recordDeletion()
        assertEquals("已删除", mark(detail = true))
        SnsAntiRecallFeature.restoreVisible(snsId, 10L, true)
        assertEquals("", mark(detail = true))
    }

    private open class SnsInfo(
            @JvmField var field_snsId: Long,
            @JvmField var field_sourceType: Long = 10L
    ) {
        @JvmField var field_createTime = 1_700_000_000L
        @JvmField var field_serverExtFlag = 0L
        @JvmField var field_userName = "wxid_friend"
    }

    private class AdInfo(snsId: Long) : SnsInfo(snsId)
}
