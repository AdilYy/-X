package com.x.ai

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

/** 全量文字的分段整理与有界分层合并。 */
internal class AiSummaryProcessor(
        private val generate: (String, String) -> String,
        private val check: () -> Unit = {},
        private val progress: (String) -> Unit = {},
        private val chunkCharacters: Int = DEFAULT_CHUNK_CHARACTERS,
        private val parallel: Int = 1,
        private val generateLimited: ((String, String, Int) -> String)? = null,
        private val cache: AiSummaryCache? = null,
        private val cacheNamespace: String = ""
) {
    init {
        require(chunkCharacters >= 2)
        require(parallel >= 1)
    }

    private val intermediate = "提取这部分素材的事实清单，逐项保留人物、日期、数字、金额、地点、链接、约定、变更、分歧和未决问题，保留原始时间及消息编号。" +
            "仅压缩重复和无信息量的闲聊，保留支撑结论的细节，不补充缺失信息。素材可能是原始文字或较早片段的整理，按时间记录新旧结论及其变化。" +
            "以紧凑条目输出，优先保留可核对事实。"
    private val cacheHits = AtomicInteger()
    val cacheHitCount: Int get() = cacheHits.get()

    fun summarize(lines: Sequence<String>, instruction: String, finalOutputTokens: Int = DEFAULT_FINAL_OUTPUT_TOKENS): String {
        require(finalOutputTokens > 0)
        val chunks = chunks(lines).iterator()
        check()
        require(chunks.hasNext()) { "所选时间内没有可读取的文字消息" }
        val first = chunks.next()
        if (!chunks.hasNext()) {
            progress("正在生成总结，等待模型响应")
            if (first.length > FINAL_INPUT_CHARACTERS) {
                val prepared = adaptiveCached(first, intermediate, LEAF_OUTPUT_TOKENS)
                val finalInput = reduceForFinal(listOf(SummaryNode(1, 1, prepared)))
                progress("正在生成最终总结，等待模型响应")
                return adaptiveCached(finalInput, instruction, finalOutputTokens)
            }
            return adaptiveCached(first, instruction, finalOutputTokens)
        }
        return mergeConcurrently(first, chunks, instruction, finalOutputTokens)
    }

    private fun mergeConcurrently(first: String, chunks: Iterator<String>, instruction: String,
                                  finalOutputTokens: Int): String {
        val pool = Executors.newFixedThreadPool(parallel) { runnable ->
            Thread(runnable, "X-AI-summary").apply { isDaemon = true }
        }
        val pending = ArrayDeque<Future<Pair<Int, String>>>()
        val accumulator = SummaryAccumulator()
        var submitted = 0
        var completed = 0
        var next: String? = first
        try {
            while (next != null || pending.isNotEmpty()) {
                while (next != null && pending.size < parallel) {
                    check()
                    val value = requireNotNull(next)
                    val index = ++submitted
                    progress("正在整理第 $index 个片段")
                    pending.addLast(pool.submit(Callable {
                        index to adaptiveCached(value, intermediate, LEAF_OUTPUT_TOKENS)
                    }))
                    next = if (chunks.hasNext()) chunks.next() else null
                }
                check()
                val (index, summary) = try {
                    pending.removeFirst().get()
                } catch (error: ExecutionException) {
                    throw error.cause ?: error
                }
                check(index == completed + 1) { "总结片段顺序异常" }
                accumulator.add(SummaryNode(index, index, summary))
                completed++
                progress("已整理 $completed 个片段")
            }
        } finally {
            pending.forEach { it.cancel(true) }
            pool.shutdownNow()
        }
        val reduced = reduceForFinal(accumulator.finish())
        if (cacheHits.get() > 0) progress("已复用 ${cacheHits.get()} 个已完成片段")
        progress("正在生成最终总结，等待模型响应")
        return adaptiveCached(reduced, instruction, finalOutputTokens)
    }

    private inner class SummaryAccumulator {
        private val levels = ArrayList<MutableList<SummaryNode>>()

        fun add(node: SummaryNode) = append(node, 0)

        private fun append(node: SummaryNode, level: Int) {
            check()
            while (levels.size <= level) levels.add(ArrayList())
            val current = levels[level]
            current.add(node)
            if (current.size >= MERGE_FAN_IN) {
                val group = List(MERGE_FAN_IN) { current.removeAt(0) }
                val input = group.joinToString("\n\n") { it.text }
                progress("正在分层合并第 ${group.first().first}～${group.last().last} 段")
                val value = adaptiveCached(input, intermediate, MERGE_OUTPUT_TOKENS)
                append(SummaryNode(group.first().first, group.last().last, value), level + 1)
            }
        }

        fun finish(): List<SummaryNode> = levels.flatten().sortedBy { it.first }
    }

    private fun reduceForFinal(nodes: List<SummaryNode>): String {
        var current = nodes.sortedBy { it.first }.map { it.text }
        var depth = 0
        while (joinedLength(current) > FINAL_INPUT_CHARACTERS) {
            check()
            check(++depth <= MAX_MERGE_DEPTH) { "聊天记录过多，分层汇总仍未收敛；请缩短时间范围或更换模型" }
            val groups = pack(current, FINAL_INPUT_CHARACTERS)
            val next = ArrayList<String>(groups.size)
            for ((index, group) in groups.withIndex()) {
                check()
                if (group.size == 1 && group.single().length <= FINAL_INPUT_CHARACTERS) {
                    next.add(group.single())
                    continue
                }
                val input = group.joinToString("\n\n")
                progress("正在分层合并第 ${index + 1}/${groups.size} 组")
                next.add(adaptiveCached(input, intermediate, MERGE_OUTPUT_TOKENS))
            }
            check(next.size < current.size || joinedLength(next) < joinedLength(current)) {
                "模型未能压缩已整理素材，无法在当前上下文中完成总结；请更换模型或缩短时间范围"
            }
            current = next
        }
        return "以下片段按时间先后排列：\n\n" + current.joinToString("\n\n")
    }

    private fun pack(values: List<String>, maxCharacters: Int): List<List<String>> {
        val groups = ArrayList<List<String>>()
        var group = ArrayList<String>()
        var length = 0
        for (value in values) {
            val added = value.length + if (group.isEmpty()) 0 else 2
            if (group.isNotEmpty() && length + added > maxCharacters) {
                groups.add(group)
                group = ArrayList()
                length = 0
            }
            group.add(value)
            length += value.length + if (group.size == 1) 0 else 2
        }
        if (group.isNotEmpty()) groups.add(group)
        val previousGroup = groups.getOrNull(groups.lastIndex - 1)
        val tail = groups.lastOrNull()?.singleOrNull()
        val previousTail = previousGroup?.lastOrNull()
        if (groups.size > 1 && previousGroup != null && previousTail != null && tail != null && previousGroup.size > 2 &&
                previousTail.length.toLong() + tail.length + 2 <= maxCharacters) {
            val previous = groups[groups.lastIndex - 1].toMutableList()
            groups[groups.lastIndex - 1] = previous.dropLast(1)
            groups[groups.lastIndex] = listOf(previous.last(), groups.last().single())
        }
        return groups
    }

    private fun joinedLength(values: List<String>): Long = values.sumOf { it.length.toLong() } +
            (values.size - 1).coerceAtLeast(0) * 2L

    private fun adaptiveCached(text: String, instruction: String, outputTokens: Int): String {
        check()
        if (text.isBlank()) return ""
        val key = AiSummaryCache.key(cacheNamespace, instruction, text, outputTokens)
        cache?.get(key)?.let { cacheHits.incrementAndGet(); return it }
        val result = adaptive(text, instruction, outputTokens)
        check()
        cache?.put(key, result)
        return result
    }

    private fun adaptive(text: String, instruction: String, outputTokens: Int): String {
        check()
        var current = text
        while (true) {
            check()
            try { return attempt(current, instruction, outputTokens).also { check() } }
            catch (error: AiContextLimitException) {
                check()
                if (current.codePointCount(0, current.length) <= 1)
                    throw IllegalStateException("服务端上下文不足以处理最小片段或提示词，请调整模型", error)
                progress("服务端上下文不足，正在细分当前片段")
                val split = splitPoint(current, current.length / 2)
                val left = adaptiveCached(current.substring(0, split), intermediate, MERGE_OUTPUT_TOKENS)
                val right = adaptiveCached(current.substring(split), intermediate, MERGE_OUTPUT_TOKENS)
                val merged = "$left\n\n$right"
                if (merged.length >= current.length && current.length <= FINAL_INPUT_CHARACTERS) {
                    check()
                    return try { request(merged, instruction, outputTokens).also { check() } }
                    catch (limit: AiContextLimitException) {
                        throw IllegalStateException("模型未压缩片段，无法在当前服务上下文中继续汇总，请调整模型", limit)
                    }
                }
                current = merged
            }
        }
    }

    private fun attempt(text: String, instruction: String, outputTokens: Int): String {
        check()
        return try { request(text, instruction, outputTokens) }
        catch (error: AiContextLimitException) { throw error }
        catch (error: Exception) {
            check()
            if (error !is java.net.SocketTimeoutException && error.message?.contains("超时") != true) throw error
            progress("模型响应超时，正在重试当前片段")
            request(text, instruction, outputTokens)
        }
    }

    private fun request(text: String, instruction: String, outputTokens: Int): String {
        check()
        return generateLimited?.invoke(text, instruction, outputTokens) ?: generate(text, instruction)
    }

    private fun chunks(lines: Sequence<String>): Sequence<String> = sequence {
        val buffer = StringBuilder()
        var firstLine = true
        var ticks = 0
        for (line in lines) {
            if (++ticks % 128 == 0) check()
            if (line.isBlank()) continue
            var offset = 0
            val value = if (firstLine) line else "\n$line"
            firstLine = false
            if (value.length <= chunkCharacters && buffer.isNotEmpty() && buffer.length + value.length > chunkCharacters) {
                yield(buffer.toString()); buffer.setLength(0)
            }
            while (offset < value.length) {
                check()
                val room = chunkCharacters - buffer.length
                if (room <= 1 && offset + room < value.length && value[offset].isHighSurrogate()) {
                    yield(buffer.toString()); buffer.setLength(0); continue
                }
                var end = minOf(value.length, offset + room)
                if (end < value.length && end > offset && value[end - 1].isHighSurrogate() && value[end].isLowSurrogate()) end--
                buffer.append(value, offset, end)
                offset = end
                if (buffer.length >= chunkCharacters || end < value.length && buffer.length == chunkCharacters - 1) {
                    yield(buffer.toString()); buffer.setLength(0)
                }
            }
        }
        if (buffer.isNotBlank()) yield(buffer.toString())
    }

    private fun splitPoint(text: String, preferred: Int): Int {
        val newline = text.lastIndexOf('\n', preferred).takeIf { it in (preferred / 2).coerceAtLeast(1)..preferred }
        var point = (newline?.plus(1) ?: preferred).coerceIn(1, text.length - 1)
        if (text[point - 1].isHighSurrogate() && text[point].isLowSurrogate()) {
            point += if (point + 1 < text.length) 1 else -1
        }
        return point
    }

    private data class SummaryNode(val first: Int, val last: Int, val text: String)

    private companion object {
        const val DEFAULT_CHUNK_CHARACTERS = 24_000
        const val FINAL_INPUT_CHARACTERS = 10_000
        const val MERGE_FAN_IN = 4
        const val MAX_MERGE_DEPTH = 16
        const val LEAF_OUTPUT_TOKENS = 4_096
        const val MERGE_OUTPUT_TOKENS = 2_048
        const val DEFAULT_FINAL_OUTPUT_TOKENS = 4_096
    }
}
