package com.x.ui

import com.x.diagnostics.FeatureHealth
import com.x.diagnostics.HealthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureSearchTest {

    private fun FeatureUi.matchesSearch(query: String) = FeatureSearch(listOf(this)).find(query).isNotEmpty()

    @Test fun choiceSearchCombinesFieldsAndKeepsTheDefaultOptionAcrossTabs() {
        val fallback = XChoiceOverlay.Choice("", "默认")
        val friend = XChoiceOverlay.Choice("Alex", "小明", "北京", "好友")
        val group = XChoiceOverlay.Choice("team", "小明群", "北京", "群聊")
        val choices = listOf(fallback, friend, group)
        assertEquals(listOf(friend), filterChoices(choices, "小明  ALEX 北京", "全部"))
        assertEquals(listOf(fallback, group), filterChoices(choices, "", "群聊"))
        assertTrue(filterChoices(choices, "team", "好友").isEmpty())
    }

    private val feature = FeatureUi(
            id = "fake_sns_like",
            title = "朋友圈伪集赞",
            summary = "在本机动态添加虚构点赞",
            enabled = false,
            switchEnabled = true,
            badge = "已关闭",
            requiredTargets = emptyList(),
            group = FeatureGroup.MOMENTS
    )

    @Test
    fun matchesTitleAndSummary() {
        assertTrue(feature.matchesSearch("朋友圈 本机"))
        assertFalse(feature.matchesSearch("对方"))
    }

    @Test
    fun matchesNormalizedFeatureIdsAndGroup() {
        assertTrue(feature.matchesSearch("fake_sns"))
        assertTrue(feature.matchesSearch("朋友圈"))
    }

    @Test fun visibleSectionTitleMatchesSearch() {
        val group = feature.copy(id = "group_activity", title = "群成员动态", group = FeatureGroup.CONTACTS)
        assertTrue(group.matchesSearch("聊天与成员 群成员"))
        assertFalse(group.matchesSearch("设备与登录"))
    }

    @Test
    fun featureCategoriesSeparateContactsAndUtilities() {
        assertEquals(FeatureGroup.CONTACTS, featureGroup("group_activity", "OTHER"))
        assertEquals(FeatureGroup.CONTACTS, featureGroup("profile_id", "OTHER"))
        assertEquals(FeatureGroup.TOOLS, featureGroup("ai_chat", "OTHER"))
        assertEquals(FeatureGroup.TOOLS, featureGroup("qq_disable_hot_patch", "OTHER"))
        assertEquals(FeatureGroup.CHAT, featureGroup("qq_repeat", "CHAT"))
        assertEquals(FeatureGroup.OTHER, featureGroup("unclassified", "UNKNOWN"))
    }

    @Test
    fun featureSectionTitlesFollowUserFacingTopics() {
        assertEquals("媒体与朋友圈", feature.copy(id = "auto_original_image").sectionTitle())
        assertEquals("聊天与成员", feature.copy(id = "group_activity").sectionTitle())
        assertEquals("广告与小程序", feature.copy(id = "mini_program_video_ads").sectionTitle())
        assertEquals("支付与红包", feature.copy(id = "auto_red_packet").sectionTitle())
        assertEquals("工具与设备", feature.copy(id = "ai_chat").sectionTitle())
        assertEquals("模块入口", feature.copy(id = "unclassified", group = FeatureGroup.OTHER).sectionTitle())
    }

    @Test
    fun requiresEverySearchTermAndAllowsBlankQuery() {
        assertFalse(feature.matchesSearch("点赞 语音"))
        assertTrue(feature.matchesSearch("  "))
    }

    @Test
    fun unavailableReasonIsVisibleAndSearchableUntilFeatureBecomesAvailable() {
        val blocked = feature.copy(
                switchEnabled = false,
                badge = "待适配",
                blockedReason = "缺少 朋友圈详情时间"
        )
        assertTrue(blocked.listSummary().contains("缺少 朋友圈详情时间"))
        assertTrue(blocked.matchesSearch("详情时间"))
        val available = blocked.copy(switchEnabled = true, blockedReason = "")
        assertFalse(available.listSummary().contains("缺少 朋友圈详情时间"))
        assertFalse(available.matchesSearch("详情时间"))
    }

    @Test
    fun installFailureDisablesSwitchButPreservesUserChoice() {
        val enabled = feature.copy(enabled = true)
        val broken = enabled.withHealth(
                FeatureHealth(
                        id = enabled.id,
                        title = enabled.title,
                        state = HealthState.ERROR,
                        hits = 0L,
                        failures = 1L,
                        error = "资料页缺少 initView"
                ),
                ""
        )
        assertTrue(broken.enabled)
        assertFalse(broken.switchEnabled)
        assertTrue(broken.unavailable())
        assertTrue(broken.listSummary().contains("资料页缺少 initView"))
    }

    @Test
    fun issueReasonPrefersBlockedThenLimitationThenPageFallback() {
        val both = feature.copy(blockedReason = "缺少接口 A", limitationReason = "部分受限")
        assertEquals("缺少接口 A", both.issueReason("页面兜底"))
        assertEquals("部分受限", feature.copy(limitationReason = "部分受限").issueReason("页面兜底"))
        assertEquals("页面兜底", feature.issueReason("页面兜底"))
        assertEquals("", feature.issueReason())
    }

    @Test
    fun pendingReasonKeepsRuntimeBadgeWhenNothingIsMissing() {
        assertEquals("运行状态：已关闭", feature.pendingReason())
    }

    @Test
    fun healthStateDoesNotDependOnDisplayBadge() {
        val stateOnly = feature.copy(
                switchEnabled = true,
                badge = "已关闭",
                healthState = HealthState.ERROR
        )
        assertTrue(stateOnly.hasIssue())
        assertTrue(stateOnly.unavailable())
    }

    @Test
    fun diagnosticsStayOffTheGeneralFeatureTab() {
        val diagnostic = feature.copy(id = "host_diagnostics", kind = FeatureKind.DIAGNOSTICS, group = FeatureGroup.OTHER)
        val plus = feature.copy(id = "plus_menu", group = FeatureGroup.OTHER)
        assertFalse(diagnostic.onFeatureTab())
        assertEquals(listOf(feature, plus), featureTabItems(listOf(diagnostic, feature, plus)))
        assertEquals(listOf(feature), featureTabItems(listOf(diagnostic, feature)))
    }
}
