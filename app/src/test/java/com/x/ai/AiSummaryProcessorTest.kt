package com.x.ai

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class AiSummaryProcessorTest {
    @Test fun `短文字只请求一次并完整提交`() {
        val calls = ArrayList<String>()
        val processor = AiSummaryProcessor({ input, instruction -> calls.add(input); assertEquals("最终", instruction); "摘要" })
        assertEquals("摘要", processor.summarize(sequenceOf("第一条", "第二条"), "最终"))
        assertEquals(listOf("第一条\n第二条"), calls)
    }

    @Test fun `超过两千条和三万字符均逐段完整进入请求且顺序一致`() {
        val raw = ArrayList<String>()
        val lines = (1..2500).map { "[ID$it] " + "文字".repeat(20) }
        val processor = AiSummaryProcessor({ input, _ -> if (input.contains("[ID")) raw.add(input); "摘要" }, chunkCharacters = 24_000)
        assertEquals("摘要", processor.summarize(lines.asSequence(), "最终"))
        assertEquals(lines.joinToString("\n"), raw.joinToString(""))
        assertTrue(raw.size > 2)
    }

    @Test fun `超长单消息不截断且表情字符不拆坏`() {
        val input = "😀".repeat(200)
        for (size in listOf(2, 3, 4, 31)) {
            val raw = ArrayList<String>()
            val processor = AiSummaryProcessor({ text, _ ->
                if (text.contains("😀")) {
                    assertFalse(text.first().isLowSurrogate()); assertFalse(text.last().isHighSurrogate()); raw.add(text)
                }
                "摘要"
            }, chunkCharacters = size)
            processor.summarize(sequenceOf(input), "最终")
            assertEquals(input, raw.joinToString(""))
        }
    }

    @Test fun `服务拒绝上下文时拆分后递归整理`() {
        var rejected = 0
        var accepted = 0
        val processor = AiSummaryProcessor({ text, _ ->
            if (text.length > 40) { rejected++; throw AiContextLimitException() }
            accepted++; "摘要"
        })
        assertEquals("摘要", processor.summarize(sequenceOf("字".repeat(150)), "最终"))
        assertTrue(rejected > 1); assertTrue(accepted > 1)
    }

    @Test fun `中间失败或取消不返回局部结果`() {
        var calls = 0
        val processor = AiSummaryProcessor({ _, _ -> if (++calls == 2) error("HTTP 401"); "摘要" }, chunkCharacters = 10)
        assertEquals("HTTP 401", runCatching { processor.summarize(sequenceOf("字".repeat(60)), "最终") }.exceptionOrNull()?.message)
        assertEquals(2, calls)
        calls = 0
        val cancelled = AiSummaryProcessor({ _, _ -> calls++; "摘要" }, check = { if (calls >= 2) throw CancellationException() }, chunkCharacters = 10)
        assertTrue(runCatching { cancelled.summarize(sequenceOf("字".repeat(60)), "最终") }.exceptionOrNull() is CancellationException)
        assertEquals(2, calls)
    }

    @Test fun `模型拒绝压缩时结束递归并说明原因`() {
        val processor = AiSummaryProcessor({ text, _ -> if (text.length > 8) throw AiContextLimitException(); text })
        val error = runCatching { processor.summarize(sequenceOf("字".repeat(16)), "最终") }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("未压缩"))
    }

    @Test fun `跨多层及余下片段的汇总保持先后顺序`() {
        val lines = (1..13).map { "[$it]" }
        val processor = AiSummaryProcessor({ text, _ -> Regex("\\[\\d+]").findAll(text).joinToString("") { it.value } }, chunkCharacters = 6)
        assertEquals(lines.joinToString(""), processor.summarize(lines.asSequence(), "最终"))
    }

    @Test fun `合并未按本地字符变短但服务接受时仍能完成`() {
        val processor = AiSummaryProcessor({ text, instruction ->
            if (instruction == "最终") {
                if ('\n' !in text) throw AiContextLimitException()
                "完成"
            } else text
        })
        assertEquals("完成", processor.summarize(sequenceOf("字".repeat(16)), "最终"))
    }

    @Test fun `末尾换行的最小拆分不越界也不单独请求空白`() {
        val processor = AiSummaryProcessor({ text, _ ->
            assertTrue(text.isNotBlank())
            if (text == "a\n") throw AiContextLimitException()
            "摘要"
        })
        assertEquals("摘要", processor.summarize(sequenceOf("a\n"), "最终"))
    }

    @Test fun `服务始终拒绝时不拆坏最小表情`() {
        val processor = AiSummaryProcessor({ text, _ ->
            assertFalse(text.first().isLowSurrogate()); assertFalse(text.last().isHighSurrogate())
            throw AiContextLimitException()
        })
        val error = runCatching { processor.summarize(sequenceOf("😀a"), "最终") }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("最小片段"))
    }

    @Test fun `空消息不给模型发送请求`() {
        var called = false
        val processor = AiSummaryProcessor({ _, _ -> called = true; "摘要" })
        assertTrue(runCatching { processor.summarize(sequenceOf(" \n"), "最终") }.isFailure)
        assertFalse(called)
    }

    @Test fun `长记录分成有界片段且所有原文均保留`() {
        val raw = ArrayList<String>()
        var calls = 0
        val input = "字".repeat(70_000)
        val processor = AiSummaryProcessor({ text, instruction ->
            calls++
            if (instruction != "最终") raw.add(text)
            "结果"
        })
        assertEquals("结果", processor.summarize(sequenceOf(input), "最终"))
        assertEquals(input, raw.joinToString(""))
        assertEquals(5, calls)
    }

    @Test fun `长文字按总长度均分片段而不是填满前段留下尾段`() {
        val raw = ArrayList<String>()
        val input = "字".repeat(30_000)
        val processor = AiSummaryProcessor({ text, instruction ->
            if (instruction != "最终") raw.add(text)
            "结果"
        })
        assertEquals("结果", processor.summarize(sequenceOf(input), "最终"))
        assertEquals(listOf(15_000, 15_000), raw.map { it.length })
        assertEquals(input, raw.joinToString(""))
    }

    @Test fun `最终总结流式返回时只给最终请求传递累计正文`() {
        val deltas = ArrayList<String>()
        var limited = 0
        var streamed = 0
        val processor = AiSummaryProcessor(
                generate = { _, _ -> error("最终请求应走流式通道") },
                chunkCharacters = 10,
                generateLimited = { _, instruction, _ ->
                    assertNotEquals("最终", instruction); limited++; "摘要"
                },
                generateStream = { _, instruction, _, onDelta ->
                    assertEquals("最终", instruction); streamed++
                    onDelta("前半"); onDelta("前半后半"); "前半后半"
                },
                finalDelta = { deltas.add(it) })
        assertEquals("前半后半", processor.summarize(sequenceOf("字".repeat(30)), "最终"))
        assertEquals(3, limited)
        assertEquals(1, streamed)
        assertEquals(listOf("前半", "前半后半"), deltas)
    }

    @Test fun `单片段直接进入最终阶段不再预压缩`() {
        val instructions = ArrayList<String>()
        val processor = AiSummaryProcessor({ _, instruction -> instructions.add(instruction); "最终摘要" })
        assertEquals("最终摘要", processor.summarize(sequenceOf("原文".repeat(6_000)), "最终"))
        assertEquals(listOf("最终"), instructions)
    }

    @Test fun `单片段被服务拒绝后回退到分段整理`() {
        val instructions = ArrayList<String>()
        val processor = AiSummaryProcessor({ text, instruction ->
            instructions.add(instruction)
            if (text.length > 8_000) throw AiContextLimitException()
            "摘要"
        })
        assertEquals("摘要", processor.summarize(sequenceOf("字".repeat(40_000)), "最终"))
        assertTrue(instructions.size > 1)
        assertTrue(instructions.any { it.contains("提取这部分素材") })
        assertEquals("最终", instructions.last())
    }

    @Test fun `多片段只整理一次并合并一次避免逐对重复请求`() {
        var calls = 0
        var finalCalls = 0
        val progress = ArrayList<String>()
        val processor = AiSummaryProcessor({ _, instruction ->
            calls++
            if (instruction == "最终") finalCalls++
            "摘要"
        }, progress = { progress.add(it) }, chunkCharacters = 10)
        assertEquals("摘要", processor.summarize(sequenceOf("字".repeat(60)), "最终"))
        assertEquals(8, calls)
        assertEquals(1, finalCalls)
        assertTrue(progress.last().contains("最终"))
    }

    @Test fun `模型重写而不压缩时不再重复分层请求`() {
        var merges = 0
        var finals = 0
        val processor = AiSummaryProcessor({ input, instruction ->
            if (instruction == "最终") {
                finals++
                "最终"
            } else {
                if (input.length > 20_000) merges++
                "字".repeat(30_000)
            }
        }, chunkCharacters = 10_000)
        assertEquals("最终", processor.summarize(sequenceOf("字".repeat(40_000)), "最终"))
        assertEquals(1, finals)
        assertEquals(4, merges)
    }

    @Test fun `多片段同时进入模型请求而非逐段等待`() {
        val concurrent = java.util.concurrent.CountDownLatch(2)
        val processor = AiSummaryProcessor({ _, instruction ->
            if (instruction != "最终") {
                concurrent.countDown()
                assertTrue("片段未并行请求", concurrent.await(5, java.util.concurrent.TimeUnit.SECONDS))
            }
            "摘要"
        }, chunkCharacters = 10, parallel = 4)
        assertEquals("摘要", processor.summarize(sequenceOf("字".repeat(30)), "最终"))
    }

    @Test fun `摘要缓存复用整理片段并按摘要形式隔离最终结果`() {
        val cache = AiSummaryCache()
        var calls = 0
        val make = { style: String -> AiSummaryProcessor({ _, instruction ->
            calls++
            if (instruction == style) "$style 结果" else "事实清单"
        }, chunkCharacters = 8, cache = cache, cacheNamespace = "service-model") }
        val lines = sequenceOf("第一段素材", "第二段素材")
        assertEquals("样式A 结果", make("样式A").summarize(lines, "样式A"))
        val firstCalls = calls
        assertEquals("样式B 结果", make("样式B").summarize(lines, "样式B"))
        assertTrue(calls - firstCalls < firstCalls)
    }

    @Test fun `摘要缓存受服务命名空间与输入内容约束`() {
        val cache = AiSummaryCache()
        var calls = 0
        fun run(namespace: String, input: String): String = AiSummaryProcessor({ _, _ -> "结果${++calls}" },
                cache = cache, cacheNamespace = namespace).summarize(sequenceOf(input), "最终")
        assertEquals("结果1", run("model-a", "素材"))
        assertEquals("结果1", run("model-a", "素材"))
        assertEquals("结果2", run("model-b", "素材"))
        assertEquals("结果3", run("model-a", "另一份素材"))
    }

    @Test fun `上下文不足拆分后左右两半并行整理`() {
        val concurrent = java.util.concurrent.CountDownLatch(2)
        val processor = AiSummaryProcessor({ text, instruction ->
            if (instruction != "最终" && text.length in 9..12) {
                concurrent.countDown()
                assertTrue("拆分后的两半未并行请求", concurrent.await(5, java.util.concurrent.TimeUnit.SECONDS))
                throw AiContextLimitException()
            }
            if (text.length > 12) throw AiContextLimitException()
            "摘要"
        }, parallel = 4)
        assertEquals("摘要", processor.summarize(sequenceOf("字".repeat(24)), "最终"))
    }

    @Test fun `递归拆分不会突破并行上限`() {
        val running = java.util.concurrent.atomic.AtomicInteger()
        val peak = java.util.concurrent.atomic.AtomicInteger()
        val processor = AiSummaryProcessor({ text, _ ->
            val active = running.incrementAndGet()
            peak.updateAndGet { maxOf(it, active) }
            try {
                Thread.sleep(5)
                if (text.length > 12) throw AiContextLimitException()
                "摘要"
            } finally { running.decrementAndGet() }
        }, parallel = 2)
        assertEquals("摘要", processor.summarize(sequenceOf("字".repeat(200)), "最终"))
        assertTrue(peak.get() <= 2)
    }

    @Test fun `请求被限流时短暂退避后重试一次`() {
        var calls = 0
        val processor = AiSummaryProcessor({ _, _ ->
            calls++
            if (calls == 1) error("HTTP 429 请求过于频繁")
            "摘要"
        })
        assertEquals("摘要", processor.summarize(sequenceOf("文字"), "最终"))
        assertEquals(2, calls)
    }

    @Test fun `摘要缓存有界且清空后不再命中`() {
        val cache = AiSummaryCache(maxEntries = 2, maxCharacters = 8)
        cache.put("a", "1234")
        cache.put("b", "5678")
        assertEquals("1234", cache.get("a"))
        cache.put("c", "abcd")
        assertNull(cache.get("b"))
        assertEquals("1234", cache.get("a"))
        cache.clear()
        assertNull(cache.get("a"))
        assertNull(cache.get("c"))
    }
}
