package com.x.compat.qq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QqGrayTipTest {

    @Test
    fun textOnlyTipKeepsCenterAlignAndNorItem() {
        val json = QqGrayTip.Builder().text("对方撤回了一条消息").build()
        assertEquals("{\"align\":\"center\",\"items\":[{\"txt\":\"对方撤回了一条消息\",\"type\":\"nor\"}]}", json)
    }

    @Test
    fun validUidBecomesClickableUser() {
        val uid = "u_" + "a".repeat(22)
        val json = QqGrayTip.Builder().user(uid, "小明").text("撤回了一条消息").build()
        assertTrue(json.contains("\"nm\":\"小明\""))
        assertTrue(json.contains("\"uid\":\"$uid\""))
        assertTrue(json.contains("\"jp\":\"$uid\""))
        assertTrue(json.contains("{\"txt\":\"撤回了一条消息\",\"type\":\"nor\"}"))
    }

    @Test
    fun invalidUidFallsBackToPlainName() {
        val json = QqGrayTip.Builder().user("123456", "小明").build()
        assertEquals("{\"align\":\"center\",\"items\":[{\"col\":\"3\",\"nm\":\"小明\"}]}", json)
    }

    @Test
    fun quotesAndNewlinesAreEscaped() {
        val json = QqGrayTip.Builder().text("他说\"撤\"\n回了").build()
        assertTrue(json.contains("他说\\\"撤\\\"\\n回了"))
    }

    @Test
    fun emptyContentProducesNothing() {
        assertEquals("", QqGrayTip.Builder().build())
        assertEquals("", QqGrayTip.Builder().text("").build())
    }

    @Test
    fun busiIdFollowsChatType() {
        assertEquals(2021L, QqGrayTip.busiId(1))
        assertEquals(2022L, QqGrayTip.busiId(2))
        assertFalse(QqGrayTip.clickable("u_short"))
        assertTrue(QqGrayTip.clickable("u_" + "b".repeat(22)))
    }
}
