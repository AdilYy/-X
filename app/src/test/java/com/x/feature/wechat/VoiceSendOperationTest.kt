package com.x.feature.wechat

import com.x.feature.wechat.VoiceSendOperation.Recovery
import com.x.feature.wechat.VoiceSendOperation.Stage
import org.junit.Assert.*
import org.junit.Test

class VoiceSendOperationTest {
    private class Work : VoiceSendWork {
        val calls = mutableListOf<String>()
        var enabled = true
        var accountMatches = true
        var rejected = ""
        var throws = ""
        var after: (String) -> Unit = {}
        private fun call(name: String): Boolean {
            calls += name
            after(name)
            if (throws == name) error(name)
            return rejected != name
        }
        override fun allowed() = enabled && accountMatches
        override fun sameAccount() = accountMatches
        override fun insert() = call("insert")
        override fun copy() { if (!call("copy")) error("copy") }
        override fun record() = call("record")
        override fun submit() = call("submit")
        override fun remove() = call("remove")
        override fun deleteCopy() = call("delete")
        override fun markFailed() = call("fail")
    }

    @Test fun `只有所有步骤明确通过才是已提交`() {
        val work = Work()
        assertTrue(VoiceSendOperation.run(work).queued)
        assertEquals(listOf("insert", "copy", "record", "submit"), work.calls)
    }

    @Test fun `关闭后不开始任何宿主写入`() {
        val work = Work().apply { enabled = false }
        val result = VoiceSendOperation.run(work)
        assertFalse(result.queued)
        assertEquals(Stage.READY, result.stage)
        assertTrue(work.calls.isEmpty())
    }

    @Test fun `插库失败不复制或提交`() {
        val work = Work().apply { rejected = "insert" }
        assertFalse(VoiceSendOperation.run(work).queued)
        assertEquals(listOf("insert", "remove", "delete"), work.calls)
    }

    @Test fun `插库异常仍尝试清理本次新建记录`() {
        val work = Work().apply { throws = "insert" }
        assertEquals(Recovery.REMOVED, VoiceSendOperation.run(work).recovery)
        assertEquals(listOf("insert", "remove", "delete"), work.calls)
    }

    @Test fun `复制中途异常清理新记录与专属副本`() {
        val work = Work().apply { throws = "copy" }
        val result = VoiceSendOperation.run(work)
        assertEquals(Stage.COPY, result.stage)
        assertEquals(Recovery.REMOVED, result.recovery)
        assertEquals(listOf("insert", "copy", "remove", "delete"), work.calls)
    }

    @Test fun `metadata返回false保留文件并标记失败`() {
        val work = Work().apply { rejected = "record" }
        val result = VoiceSendOperation.run(work)
        assertFalse(result.queued)
        assertEquals(Recovery.MARKED_FAILED, result.recovery)
        assertEquals(listOf("insert", "copy", "record", "fail"), work.calls)
    }

    @Test fun `metadata抛异常也视作可能生成消息`() {
        val work = Work().apply { throws = "record" }
        assertEquals(Recovery.MARKED_FAILED, VoiceSendOperation.run(work).recovery)
        assertFalse(work.calls.contains("remove"))
        assertFalse(work.calls.contains("delete"))
    }

    @Test fun `队列拒绝或异常都不报成功且不重放`() {
        for (throwing in listOf(false, true)) {
            val work = Work().apply { if (throwing) throws = "submit" else rejected = "submit" }
            assertFalse(VoiceSendOperation.run(work).queued)
            assertEquals(listOf("insert", "copy", "record", "submit", "fail"), work.calls)
        }
    }

    @Test fun `复制期间关闭开关清理且不进入消息写入`() {
        val work = Work().apply { after = { if (it == "copy") enabled = false } }
        assertEquals(Recovery.REMOVED, VoiceSendOperation.run(work).recovery)
        assertEquals(listOf("insert", "copy", "remove", "delete"), work.calls)
    }

    @Test fun `消息写入期间关闭开关不提交队列并保留可重试文件`() {
        val work = Work().apply { after = { if (it == "record") enabled = false } }
        assertEquals(Recovery.MARKED_FAILED, VoiceSendOperation.run(work).recovery)
        assertEquals(listOf("insert", "copy", "record", "fail"), work.calls)
    }

    @Test fun `切号后停止旧任务也不操作新账号资源`() {
        val work = Work().apply { after = { if (it == "copy") accountMatches = false } }
        assertEquals(Recovery.RETAINED, VoiceSendOperation.run(work).recovery)
        assertEquals(listOf("insert", "copy"), work.calls)
    }

    @Test fun `清理失败保留文件且不宣称已回滚`() {
        val work = Work().apply { throws = "copy"; rejected = "remove" }
        assertEquals(Recovery.RETAINED, VoiceSendOperation.run(work).recovery)
        assertEquals(listOf("insert", "copy", "remove"), work.calls)
    }

    @Test fun `删除副本失败反馈保留状态`() {
        val work = Work().apply { throws = "copy"; rejected = "delete" }
        assertEquals(Recovery.RETAINED, VoiceSendOperation.run(work).recovery)
    }

    @Test fun `失败标记失败反馈资源保留而非回滚成功`() {
        val work = Work().apply { rejected = "record"; throws = "fail" }
        assertEquals(Recovery.RETAINED, VoiceSendOperation.run(work).recovery)
    }
}
