package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 群员头衔存储的纯文本校验规则。 */
class MemberTitleStoreTest {

    @Test
    fun cleanTitleLimitsAndCollapsesWhitespace() {
        assertEquals("", MemberTitleStore.cleanTitle(null))
        assertEquals("头 衔", MemberTitleStore.cleanTitle(" 头\n衔\r\t "))
        assertEquals("一二三四五六七八", MemberTitleStore.cleanTitle("一二三四五六七八九"))
        assertEquals("一二三四五六七八", MemberTitleStore.cleanTitle("一二三四五六七八九零"))
    }

    @Test
    fun cleanColorAcceptsOnlyValidHex() {
        assertEquals("", MemberTitleStore.cleanColor(null))
        assertEquals("", MemberTitleStore.cleanColor("zz"))
        assertEquals("#64748B", MemberTitleStore.cleanColor("64748b"))
        assertEquals("#64748B", MemberTitleStore.cleanColor("#64748B"))
    }

    @Test
    fun cleanColorSpecKeepsAtMostTwoColors() {
        assertEquals("", MemberTitleStore.cleanColorSpec(null))
        assertEquals("#F59E0B", MemberTitleStore.cleanColorSpec("F59E0B"))
        assertEquals("#F59E0B,#22C55E", MemberTitleStore.cleanColorSpec("F59E0B,22C55E"))
        assertEquals("", MemberTitleStore.cleanColorSpec("F59E0B,22C55E,112233"))
        assertEquals("", MemberTitleStore.cleanColorSpec("F59E0B,zz"))
        assertEquals("", MemberTitleStore.cleanColorSpec("F59E0B,22C55E,112233,445566"))
    }

    @Test
    fun parseColorSpecReturnsNullForInvalidValue() {
        assertEquals(null, MemberTitleStore.parseColorSpec(null))
        assertEquals(null, MemberTitleStore.parseColorSpec("zz"))
        assertEquals(null, MemberTitleStore.parseColorSpec("64748B,zz"))
    }
}
