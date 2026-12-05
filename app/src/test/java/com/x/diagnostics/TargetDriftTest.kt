package com.x.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

/** 目标描述符比对：命中数不变时靠它发现「目标偷偷换了」。 */
class TargetDriftTest {

    @Test
    fun `完全相同不算漂移`() {
        val lines = listOf("a=x.y#A()", "b=x.y#B()")
        assertEquals(emptyList<String>(), XDiagnostics.diffEntries(lines, lines))
    }

    @Test
    fun `新增与消失分别记正负号`() {
        val before = listOf("a=x.y#A()", "b=x.y#B()")
        val after = listOf("a=x.y#A()", "c=x.y#C()")
        assertEquals(listOf("+c", "-b"), XDiagnostics.diffEntries(before, after))
    }

    @Test
    fun `同名目标换了描述符记波浪号`() {
        val before = listOf("revoke=com.tencent.mm.model#a(int)")
        val after = listOf("revoke=com.tencent.mm.model#a(java.lang.String)")
        assertEquals(listOf("~revoke"), XDiagnostics.diffEntries(before, after))
    }

    @Test
    fun `描述符里的等号不参与拆分`() {
        val before = listOf("a=x#A(java.lang.String=)")
        val after = listOf("a=x#A(int)")
        assertEquals(listOf("~a"), XDiagnostics.diffEntries(before, after))
    }

    @Test
    fun `乱序输入不影响结论`() {
        val before = listOf("b=x.y#B()", "a=x.y#A()")
        val after = listOf("a=x.y#A()", "b=x.y#B()")
        assertEquals(emptyList<String>(), XDiagnostics.diffEntries(before, after))
    }

    @Test
    fun `没有等号的行被忽略而不是当成新目标`() {
        val before = listOf("a=x.y#A()", "坏数据")
        val after = listOf("a=x.y#A()")
        assertEquals(emptyList<String>(), XDiagnostics.diffEntries(before, after))
    }
}
