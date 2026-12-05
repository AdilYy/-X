package com.x.feature

import com.x.feature.wechat.SystemNoticeInserter
import com.x.feature.wechat.SystemNoticeSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

private val STRINGS = arrayOf(String::class.java, String::class.java, String::class.java)

class NoticeFixture {
    init {
        constructed++
    }

    fun a(from: String, content: String, extra: String) {
        calls++
        last = listOf(from, content, extra)
    }

    fun failing(from: String, content: String, extra: String) {
        throw IllegalStateException("boom")
    }

    fun returnsInt(from: String, content: String, extra: String): Int = 0

    fun four(a: String, b: String, c: String, d: String) {}

    fun wrongTypes(a: String, b: Int, c: String) {}

    companion object {
        var constructed = 0
        var calls = 0
        var last: List<String> = emptyList()

        fun reset() {
            constructed = 0
            calls = 0
            last = emptyList()
        }
    }
}

private fun fixture(name: String, vararg params: Class<*>): Method =
        NoticeFixture::class.java.getDeclaredMethod(name, *params)

/** 系统提示插入入口单测。 */
class SystemNoticeInserterTest {

    /** 三字符串参数的 void 方法通过校验。 */
    @Test
    fun acceptsThreeStringVoid() {
        assertTrue(SystemNoticeSignature.matches(fixture("a", *STRINGS)))
    }

    /** 参数个数不符时不通过。 */
    @Test
    fun rejectsWrongParamCount() {
        assertFalse(SystemNoticeSignature.matches(fixture("four", *STRINGS, String::class.java)))
    }

    /** 返回类型不符时不通过。 */
    @Test
    fun rejectsNonVoidReturn() {
        assertFalse(SystemNoticeSignature.matches(fixture("returnsInt", *STRINGS)))
    }

    /** 参数类型不符时不通过。 */
    @Test
    fun rejectsWrongParamTypes() {
        assertFalse(SystemNoticeSignature.matches(
                fixture("wrongTypes", String::class.java, java.lang.Integer.TYPE, String::class.java)
        ))
    }

    /** 插入时把第三参数置空并传给入口。 */
    @Test
    fun insertsNoticeWithEmptyThirdArg() {
        NoticeFixture.reset()
        val inserter = SystemNoticeInserter(fixture("a", *STRINGS))
        assertTrue(inserter.insert("wxid_talker", "你撤回了一条消息"))
        assertEquals(1, NoticeFixture.calls)
        assertEquals(listOf("wxid_talker", "你撤回了一条消息", ""), NoticeFixture.last)
    }

    /** 会话名为空时不插入。 */
    @Test
    fun rejectsEmptyTalker() {
        NoticeFixture.reset()
        val inserter = SystemNoticeInserter(fixture("a", *STRINGS))
        assertFalse(inserter.insert("", "提示"))
        assertEquals(0, NoticeFixture.calls)
    }

    /** 内容为空时不插入。 */
    @Test
    fun rejectsEmptyContent() {
        NoticeFixture.reset()
        val inserter = SystemNoticeInserter(fixture("a", *STRINGS))
        assertFalse(inserter.insert("wxid_talker", ""))
        assertEquals(0, NoticeFixture.calls)
    }

    /** 入口抛异常时返回失败。 */
    @Test
    fun invocationFailureReturnsFalse() {
        NoticeFixture.reset()
        val inserter = SystemNoticeInserter(fixture("failing", *STRINGS))
        assertFalse(inserter.insert("wxid_talker", "提示"))
    }

    /** 多次插入复用同一个入口实例。 */
    @Test
    fun cachesOwner() {
        NoticeFixture.reset()
        val inserter = SystemNoticeInserter(fixture("a", *STRINGS))
        assertTrue(inserter.insert("t", "提示一"))
        assertTrue(inserter.insert("t", "提示二"))
        assertEquals(1, NoticeFixture.constructed)
        assertEquals(2, NoticeFixture.calls)
    }
}
