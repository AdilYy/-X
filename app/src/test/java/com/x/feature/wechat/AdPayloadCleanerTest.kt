package com.x.feature.wechat

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AdPayloadCleanerTest {
    @Test fun `广告参数清理保留同一请求里的业务内容`() {
        val edit = AdPayloadCleaner.request("""{"api_name":"webapi_getadvert","data":{"ad_unit_id":"abc","pos_id":12,"business":"保留"},"session":"same"}""")!!
        val root = Json.parseToJsonElement(edit.text).jsonObject
        assertEquals("same", root["session"]!!.jsonPrimitive.content)
        assertEquals("保留", root["data"]!!.jsonObject["business"]!!.jsonPrimitive.content)
        assertFalse("ad_unit_id" in root["data"]!!.jsonObject)
        assertEquals(2, edit.changed)
    }

    @Test fun `普通API和缺失data的请求完全保留`() {
        assertNull(AdPayloadCleaner.request("""{"api_name":"fetch_profile","data":{"ad_slot":"normal"}}"""))
        assertNull(AdPayloadCleaner.request("""{"api_name":"webapi_getadvert"}"""))
    }

    @Test fun `只修改类型符合的广告字段`() {
        val text = """{"ad_slot_data":[{"ad":1}],"advertisement_info":"business","advertisement_num":2,"content":{"body":"保留"},"check_ad_resp":{"aid":"12","online_aid":[1],"other":7}}"""
        val edit = AdPayloadCleaner.response(text)!!
        val root = Json.parseToJsonElement(edit.text).jsonObject
        assertEquals(0, root["ad_slot_data"]!!.jsonArray.size)
        assertEquals("business", root["advertisement_info"]!!.jsonPrimitive.content)
        assertEquals(0, root["advertisement_num"]!!.jsonPrimitive.int)
        assertEquals("保留", root["content"]!!.jsonObject["body"]!!.jsonPrimitive.content)
        assertEquals(7, root["check_ad_resp"]!!.jsonObject["other"]!!.jsonPrimitive.int)
    }

    @Test fun `已经无广告时没有修改也不重写原文`() {
        val text = """{ "ad_slot_data": [], "advertisement_num": 0 }"""
        val edit = AdPayloadCleaner.response(text)!!
        assertEquals(0, edit.changed)
        assertEquals(text, edit.text)
    }

    @Test fun `普通内容提及广告字段不会被识别为广告控制块`() {
        assertNull(AdPayloadCleaner.response("""{"body":"ad_slot_data is documented"}"""))
        assertNull(AdPayloadCleaner.response("""{"ad_slot_data":"ordinary text"}"""))
    }

    @Test fun `损坏数据与超限数据不产生修改`() {
        assertNull(AdPayloadCleaner.response("{\"ad_slot_data\":["))
        assertNull(AdPayloadCleaner.request("{" + " ".repeat(AdPayloadCleaner.MAX_JSON_CHARS)))
    }

    @Test fun `小程序响应必须存在广告槽并保留旁边的业务字段`() {
        assertNull(AdPayloadCleaner.response("""{"advertisement_num":2}""", slotOnly = true))
        val edit = AdPayloadCleaner.response("""{"ad_slot_data":[1],"business":[2,3]}""", true)!!
        assertEquals(listOf(2,3), Json.parseToJsonElement(edit.text).jsonObject["business"]!!.jsonArray.map { it.jsonPrimitive.int })
    }

    @Test fun `广告开关只接受指定响应接口`() {
        assertTrue(OfficialAccountAdsFeature.accepts(true, "any", 21909))
        assertFalse(OfficialAccountAdsFeature.accepts(true, "any", 21908))
        assertTrue(OfficialAccountAdsFeature.accepts(false, "/cgi-bin/mmbiz-bin/batchgetmsglist", 0))
        assertFalse(OfficialAccountAdsFeature.accepts(false, "/cgi-bin/mmbiz-bin/batchgetmsglist/extra", 0))
        assertFalse(OfficialAccountAdsFeature.accepts(false, "/cgi-bin/micromsg-bin/finderbatchgetobjectasyncloadinfo", 0))
    }
}
