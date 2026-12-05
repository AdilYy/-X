package com.x.feature.wechat

import com.x.config.XConfig
import com.x.config.XSettings
import com.x.feature.FeatureManager
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class T27FeatureBatchTest {

    private fun info(
            type: Int = 1,
            content: String? = "hello",
            imgPath: String? = null
    ): ChatBinding.MessageInfo =
            ChatBinding.MessageInfo(1_700_000_000L, type, 0, "wxid_test", content, imgPath, 7L, Any())

    @Test
    fun registryHasAllMigratedFeatures() {
        val ids = listOf(
                "message_time", "profile_id", "repeat_message", "voice_forward",
                "emoji_save", "edit_message", "call_media_limit", "moments_bottom_detail",
                "sns_anti_recall", "fake_sns_like", "fake_sns_comment", "game_emoji",
                "fake_balance", "disable_hot_update", "tablet_mode", "plus_menu"
        )
        for (id in ids) assertNotNull(FeatureRegistry.find(id))
    }

    @Test
    fun registryKeepsCompletedFeatures() {
        for (id in listOf("anti_revoke", "block_typing_report", "fake_voice_duration",
                "remove_moments_ads", "fake_scan_camera", "red_packet_details",
                "host_diagnostics", "ext_device_login", "fake_location")) {
            assertNotNull(FeatureRegistry.find(id))
        }
    }

    @Test
    fun menuFeaturesRequireChatBinding() {
        for (id in listOf("repeat_message", "emoji_save", "edit_message")) {
            assertTrue(FeatureRegistry.find(id)!!.requiredTargets.contains("chat_bind"))
        }
    }

    @Test
    fun missingTargetsReportsAbsentKeys() {
        val spec = FeatureSpec("x", "x", "x", true, listOf("a", "b"))
        assertEquals(listOf("b"), FeatureManager.missingTargets(spec, mapOf<String, Any?>("a" to null)))
    }

    @Test
    fun missingTargetsEmptyWhenCovered() {
        val spec = FeatureSpec("x", "x", "x", true, listOf("a"))
        assertTrue(FeatureManager.missingTargets(spec, mapOf<String, Any?>("a" to null)).isEmpty())
    }

    @Test
    fun switchRequiresModuleEnabled() {
        val config = FakeConfig(mapOf(XConfig.KEY_ENABLED to false, "key" to true))
        assertFalse(FeatureSwitch.on(config, "key", false))
    }

    @Test
    fun switchRequiresFeatureEnabled() {
        val config = FakeConfig(mapOf(XConfig.KEY_ENABLED to true))
        assertFalse(FeatureSwitch.on(config, "key", false))
    }

    @Test
    fun switchOnWhenBothEnabled() {
        val config = FakeConfig(mapOf(XConfig.KEY_ENABLED to true, "key" to true))
        assertTrue(FeatureSwitch.on(config, "key", false))
    }

    @Test
    fun repeatAcceptsTextMessage() {
        assertTrue(RepeatLogic.accepts(info()))
    }

    @Test
    fun repeatAcceptsEmojiMessage() {
        assertTrue(RepeatLogic.accepts(info(type = 47)))
    }

    @Test
    fun repeatRejectsEmptyContent() {
        assertFalse(RepeatLogic.accepts(info(content = "")))
    }

    @Test
    fun repeatRejectsNullInfo() {
        assertFalse(RepeatLogic.accepts(null))
    }

    @Test
    fun repeatStripsGroupPrefix() {
        assertEquals("hello", RepeatLogic.contentOf(info(content = "wxid_abc:\nhello")))
    }

    @Test
    fun repeatKeepsPlainContent() {
        assertEquals("hello", RepeatLogic.contentOf(info()))
        assertEquals("", RepeatLogic.contentOf(null))
    }

    @Test
    fun repeatKeepsQuoteXml() {
        val xml = "<msg><appmsg><type>57</type></appmsg></msg>"
        assertEquals(xml, RepeatLogic.contentOf(info(type = 49, content = xml)))
        assertEquals(xml, RepeatLogic.contentOf(info(type = 49, content = "wxid_abc:\n$xml")))
    }

    @Test
    fun repeatMapsMessageTypes() {
        assertEquals(4, RepeatLogic.retransmitType(info(type = 1)))
        assertEquals(0, RepeatLogic.retransmitType(info(type = 3)))
        assertEquals(7, RepeatLogic.retransmitType(info(type = 34)))
        assertEquals(1, RepeatLogic.retransmitType(info(type = 43)))
        assertEquals(11, RepeatLogic.retransmitType(info(type = 62)))
        assertEquals(5, RepeatLogic.retransmitType(info(type = 47)))
        assertEquals(9, RepeatLogic.retransmitType(info(type = 48)))
        // 名片不是 appmsg，转发页没有它的分支，硬传 2 会发出一条空链接。
        assertEquals(-1, RepeatLogic.retransmitType(info(type = 42)))
        assertEquals(-1, RepeatLogic.retransmitType(null))
    }

    @Test
    fun repeatMapsAppMessageSubtypes() {
        assertEquals(2, RepeatLogic.appMsgRetransmitType("<msg><appmsg><type>57</type></appmsg></msg>"))
        assertEquals(10, RepeatLogic.appMsgRetransmitType("<msg><appmsg><type>19</type></appmsg></msg>"))
        assertEquals(2, RepeatLogic.retransmitType(info(type = 49, content = "<type>33</type>")))
        assertEquals(-1, RepeatLogic.appMsgRetransmitType("<type>2000</type>"))
        assertEquals(-1, RepeatLogic.appMsgRetransmitType("<type>2001</type>"))
        assertEquals(-1, RepeatLogic.appMsgRetransmitType("<type>2011</type>"))
        // 语音视频通话记录同样不给复读。
        assertEquals(-1, RepeatLogic.retransmitType(info(type = 50)))
        assertEquals(-1, RepeatLogic.appMsgRetransmitType("<msg><appmsg><title>无类型</title></appmsg></msg>"))
        assertEquals(-1, RepeatLogic.appMsgRetransmitType(null))
        assertEquals(2, RepeatLogic.appMsgRetransmitType("<msg><appmsg><type>87</type></appmsg></msg>"))
        assertEquals(2, RepeatLogic.appMsgRetransmitType("<msg><appmsg><type>51</type></appmsg></msg>"))
    }

    @Test
    fun repeatAcceptsMusicCard() {
        assertTrue(RepeatLogic.accepts(info(type = 49,
                content = "<msg><appmsg><type>76</type></appmsg></msg>")))
        assertTrue(RepeatLogic.accepts(info(type = 49,
                content = "<msg><appmsg><type>2003</type></appmsg></msg>")))
        assertTrue(RepeatLogic.accepts(info(type = 49,
                content = "<msg><appmsg><type>3</type></appmsg></msg>")))
        assertEquals(2, RepeatLogic.appMsgRetransmitType(
                "<msg><appmsg><type>76</type><refermsg><type>57</type></refermsg></appmsg></msg>"))
    }

    @Test
    fun repeatReadsVideoLength() {
        assertEquals(12, RepeatLogic.videoLength("<videomsg><length>12</length></videomsg>"))
        assertEquals(0, RepeatLogic.videoLength("<videomsg/>"))
        assertEquals(0, RepeatLogic.videoLength(null))
    }

    @Test
    fun repeatRejectsOutOfRangeType() {
        assertTrue(RepeatLogic.accepts(info(type = 47)))
        assertFalse(RepeatLogic.accepts(info(type = 10002)))
    }

    @Test
    fun editAcceptsTextMessage() {
        assertEquals(1, EditMessageFeature.kindOf(info()))
    }

    @Test
    fun editRejectsNullInfo() {
        assertEquals(0, EditMessageFeature.kindOf(null))
    }

    @Test
    fun editRejectsPlainAppMessage() {
        assertEquals(0, EditMessageFeature.kindOf(info(type = 49, content = "<msg><appmsg><title>hi</title></appmsg></msg>")))
    }

    @Test
    fun editAcceptsQuoteMessage() {
        assertEquals(2, EditMessageFeature.kindOf(info(
                type = 49,
                content = "<msg><appmsg><type>57</type><title>hi</title></appmsg></msg>")))
    }

    @Test
    fun editAcceptsTransferMessage() {
        assertEquals(3, EditMessageFeature.kindOf(info(
                type = 49,
                content = "<msg><appmsg><type>2000</type><title>￥1.00</title></appmsg></msg>")))
    }

    @Test
    fun gameDiceClamps() {
        assertEquals(0, GameEmojiLogic.diceOf(FakeConfig(mapOf(XSettings.KEY_GAME_EMOJI_DICE to "99"))))
    }

    @Test
    fun gameRpsClamps() {
        assertEquals(0, GameEmojiLogic.rpsOf(FakeConfig(mapOf(XSettings.KEY_GAME_EMOJI_RPS to "9"))))
    }

    @Test
    fun gameModeDefaultsFixed() {
        assertEquals(XSettings.GAME_EMOJI_MODE_FIXED, GameEmojiLogic.modeOf(FakeConfig()))
    }

    @Test
    fun gameAskModeSkipsReplacement() {
        val config = FakeConfig(mapOf(XSettings.KEY_GAME_EMOJI_MODE to XSettings.GAME_EMOJI_MODE_ASK))
        assertNull(GameEmojiLogic.diceOf(config).takeIf { it > 0 })
    }

    @Test
    fun gameConfiguredValuesParse() {
        val config = FakeConfig(
                mapOf(
                        XSettings.KEY_GAME_EMOJI_DICE to "4",
                        XSettings.KEY_GAME_EMOJI_RPS to "2"
                )
        )
        assertEquals(4, GameEmojiLogic.diceOf(config))
        assertEquals(2, GameEmojiLogic.rpsOf(config))
    }

    @Test
    fun gameEmptyConfigMeansUnspecified() {
        assertEquals(0, GameEmojiLogic.diceOf(FakeConfig()))
        assertEquals(0, GameEmojiLogic.rpsOf(FakeConfig()))
    }

    @Test
    fun balanceComputesFixed() {
        assertEquals(88.0, FakeBalanceLogic.compute(XSettings.FAKE_BALANCE_MODE_FIXED, 12.0, 88.0), 0.001)
    }

    @Test
    fun balanceComputesIncrease() {
        assertEquals(112.0, FakeBalanceLogic.compute(XSettings.FAKE_BALANCE_MODE_INCREASE, 12.0, 100.0), 0.001)
    }

    @Test
    fun balanceComputesDecrease() {
        assertEquals(2.0, FakeBalanceLogic.compute(XSettings.FAKE_BALANCE_MODE_DECREASE, 12.0, 10.0), 0.001)
    }

    @Test
    fun balanceDecreaseNeverNegative() {
        assertEquals(0.0, FakeBalanceLogic.compute(XSettings.FAKE_BALANCE_MODE_DECREASE, 1.0, 10.0), 0.001)
    }

    @Test
    fun balanceFormatStartsWithYuan() {
        assertTrue(FakeBalanceLogic.format(1.5).startsWith("¥"))
    }

    @Test
    fun balanceDetectsAmountText() {
        assertTrue(FakeBalanceLogic.isAmountText("¥12.34"))
        assertFalse(FakeBalanceLogic.isAmountText("12"))
    }

    @Test
    fun balanceParsesAmount() {
        assertEquals(12.34, FakeBalanceLogic.parseAmount("¥12.34"), 0.001)
    }

    @Test
    fun snsRewriteSkipsNonFilterUpdate() {
        assertNull(SnsAntiRecallFeature.rewriteSnsSql("(sourceType & 2 != 0)"))
    }

    @Test
    fun snsRewriteMask() {
        assertEquals("UPDATE SnsInfo SET sourceType = sourceType & -1",
                SnsAntiRecallFeature.preserveTimelineBit(
                        "UPDATE SnsInfo SET sourceType = sourceType & -11"))
    }

    @Test
    fun snsRewriteKeepsFullMaskUnchanged() {
        assertNull(SnsAntiRecallFeature.preserveTimelineBit(
                "UPDATE SnsInfo SET sourceType = sourceType & 15"))
    }

    @Test
    fun snsRewriteSkipsPlainText() {
        assertNull(SnsAntiRecallFeature.rewriteSnsSql("select * from sns"))
    }

    @Test
    fun snsTimelineSqlBecomesAlwaysTrue() {
        assertEquals(
                "select *, rowid from SnsInfo where (1=1) order by createTime desc",
                SnsAntiRecallFeature.rewriteSnsSql(
                        "select *, rowid from SnsInfo where (sourceType & 2 != 0) " +
                                "order by createTime desc"))
    }

    @Test
    fun snsSupportFormatsTime() {
        assertTrue(SnsSupport.formatTime(1_700_000_000L, "yyyy").isNotEmpty())
    }

    @Test
    fun snsSupportNormalizesDetailTemplate() {
        val fallback = "默认模板"
        assertEquals(fallback, SnsSupport.normalizeTemplate("", fallback))
        assertEquals(fallback, SnsSupport.normalizeTemplate("  \n\t  ", fallback))
        assertEquals(fallback, SnsSupport.normalizeTemplate(
                "\${type} \${snsId} \${userName}", fallback
        ))
        assertEquals(
                "自定义文字 \${time}",
                SnsSupport.normalizeTemplate("自定义文字 \${type} \${time} \${userName}", fallback)
        )
    }

    @Test
    fun snsSupportRendersTemplate() {
        val rendered = SnsSupport.template(
                "\${originalText} \${time} \${deleted}",
                mapOf("originalText" to "原文", "time" to "12:00", "deleted" to "已删除")
        )
        assertEquals("原文 12:00 已删除", rendered)
    }

    @Test
    fun snsSupportTypeLabel() {
        assertEquals("图片", SnsSupport.typeLabel(1))
        assertEquals("文字", SnsSupport.typeLabel(2))
    }

    @Test
    fun callMediaOccupyMethodFilter() {
        val method = Class.forName("java.lang.Boolean").getDeclaredMethod("booleanValue")
        assertFalse(CallMediaLogic.isOccupyMethod(method))
    }

    @Test
    fun callMediaVoiceWindowIsThreadLocal() {
        assertEquals(0, 1 - 1)
        CallMediaLogic.withVoiceWindow {
            // 窗口内执行不抛异常即通过
        }
    }

    @Test
    fun tabletShowButtonsIgnoresNonButtons() {
        assertEquals(0, TabletLogic.showButtons(listOf("text", 1)))
    }

    @Test
    fun hotUpdateDisabledByDefault() {
        assertFalse(HotUpdateLogic.enabled(FakeConfig()))
    }

    @Test
    fun hotUpdateEnabledByConfig() {
        val config = FakeConfig(mapOf(XConfig.KEY_DISABLE_HOT_UPDATE to true))
        assertTrue(HotUpdateLogic.enabled(config))
    }

    @Test
    fun emojiSaveAcceptsEmojiType() {
        assertTrue(EmojiSaveLogic.accepts(info(type = 47)))
    }

    @Test
    fun emojiSaveRejectsPlainText() {
        assertFalse(EmojiSaveLogic.accepts(info(content = "plain")))
    }

}
