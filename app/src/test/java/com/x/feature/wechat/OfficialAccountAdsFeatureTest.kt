package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfficialAccountAdsFeatureTest {
    private val feed = "/cgi-bin/mmbiz-bin/timeline/bizmsgresortv2"

    @Test fun `正文响应只使用正文开关和诊断编号`() {
        assertEquals(WeChatFeatures.ARTICLE_ADS,
                OfficialAccountAdsFeature.route("/article", 21909, true, true))
        assertNull(OfficialAccountAdsFeature.route("/article", 21909, false, true))
    }

    @Test fun `信息流响应只使用信息流开关和诊断编号`() {
        assertEquals(WeChatFeatures.OFFICIAL_FEED_ADS,
                OfficialAccountAdsFeature.route(feed, 1, true, true))
        assertNull(OfficialAccountAdsFeature.route(feed, 1, true, false))
    }

    @Test fun `关闭所有开关或非白名单请求直接放行`() {
        assertNull(OfficialAccountAdsFeature.route(feed, 21909, false, false))
        assertNull(OfficialAccountAdsFeature.route("/ordinary", 1, true, true))
    }
}
