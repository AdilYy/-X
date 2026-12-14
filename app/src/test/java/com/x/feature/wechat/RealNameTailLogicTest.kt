package com.x.feature.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RealNameTailLogicTest {

    @Test
    fun normalizeKeepsMaskAndDropsSpaces() {
        assertEquals("*三", RealNameTailLogic.normalize(" *三 "))
        assertEquals("*张三", RealNameTailLogic.normalize("*张三"))
        assertEquals("买买提·某某", RealNameTailLogic.normalize("买买提·某某"))
        assertEquals("", RealNameTailLogic.normalize(null))
        assertEquals("", RealNameTailLogic.normalize("   "))
    }

    @Test
    fun tailKeepsLastChineseChar() {
        assertEquals("三", RealNameTailLogic.tail("张三"))
        assertEquals("明", RealNameTailLogic.tail("**明"))
        assertEquals("三", RealNameTailLogic.tail("A三"))
        assertEquals("", RealNameTailLogic.tail(""))
    }

    @Test
    fun tailRejectsStatusWords() {
        assertEquals("", RealNameTailLogic.tail("error"))
        assertEquals("", RealNameTailLogic.tail("r"))
        assertEquals("", RealNameTailLogic.tail("Mike"))
    }

    @Test
    fun acceptableKeepsHostMask() {
        assertEquals("*张三", RealNameTailLogic.acceptable("*张三"))
        assertEquals("**涛", RealNameTailLogic.acceptable("**涛"))
        assertEquals("", RealNameTailLogic.acceptable("error"))
        assertEquals("", RealNameTailLogic.acceptable("r"))
        assertEquals("", RealNameTailLogic.acceptable(null))
        assertEquals("", RealNameTailLogic.acceptable("123@chatroom"))
    }

    @Test
    fun displayKeepsMaskedValueAsIs() {
        assertEquals("*涛", RealNameTailLogic.display("*涛"))
        assertEquals("**涛", RealNameTailLogic.display("**涛"))
        assertEquals("*娜", RealNameTailLogic.display("*娜"))
    }

    @Test
    fun displayMasksBareTailAndFullName() {
        assertEquals("*涛", RealNameTailLogic.display("涛"))
        assertEquals("*涛", RealNameTailLogic.display("王涛"))
        assertEquals("**涛", RealNameTailLogic.display("王大涛"))
        assertEquals("***娜", RealNameTailLogic.display("欧阳娜娜"))
        assertEquals("", RealNameTailLogic.display(""))
        assertEquals("", RealNameTailLogic.display("error"))
        assertEquals("", RealNameTailLogic.display(null))
    }

    @Test
    fun looksLikeNameRejectsIds() {
        assertTrue(RealNameTailLogic.looksLikeName("张三"))
        assertTrue(RealNameTailLogic.looksLikeName("*涛"))
        assertFalse(RealNameTailLogic.looksLikeName("wxid_abc"))
        assertFalse(RealNameTailLogic.looksLikeName("error"))
        assertFalse(RealNameTailLogic.looksLikeName(""))
        assertFalse(RealNameTailLogic.looksLikeName("这是一个非常非常非常长的名字超过十六个字符了"))
    }

    @Test
    fun summaryCoversEveryState() {
        assertEquals("点击查询", RealNameTailLogic.summary(RealNameTailLogic.State.Pending))
        assertEquals("查询中…", RealNameTailLogic.summary(RealNameTailLogic.State.Querying))
        assertEquals("未查到", RealNameTailLogic.summary(RealNameTailLogic.State.NotFound))
        assertEquals("查询失败，点此重试", RealNameTailLogic.summary(RealNameTailLogic.State.Failed))
        assertEquals("*涛", RealNameTailLogic.summary(RealNameTailLogic.State.Found("*涛")))
    }

    @Test
    fun noticeSharesTitlePrefix() {
        assertEquals("实名校验：*涛", RealNameTailLogic.notice("*涛"))
        assertEquals("实名校验：查询超时，稍后再试", RealNameTailLogic.notice("查询超时，稍后再试"))
    }

    @Test
    fun emptyValueFallsBackToPending() {
        assertEquals("点击查询", RealNameTailLogic.summary(""))
        assertEquals("*涛", RealNameTailLogic.summary("*涛"))
    }
}
