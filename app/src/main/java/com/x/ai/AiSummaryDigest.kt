package com.x.ai

internal data class AiDigestTopic(val name: String, val count: Int?, val summary: String = "")
internal data class AiDigestFact(val title: String, val body: String)
internal data class AiDigestQuote(val text: String, val speaker: String)

/** 图片版式所需的槽位：从总结原文里按固定分节取值，缺块返回空，由排版决定不画。 */
internal data class AiSummaryDigest(val headline: String, val keys: List<String>, val topics: List<AiDigestTopic>,
                                    val facts: List<AiDigestFact>, val quotes: List<AiDigestQuote>) {
    companion object {
        private val bullet = Regex("^\\s*(?:\\d+\\s*[.、)）]|[-*·•>])\\s*")
        private val topicCount = Regex("^(.*?)\\s*(?:约|共)?\\s*(\\d+)\\s*条(?:消息|讨论)?\\s*(?:[：:]\\s*(.*))?$")
        private val speaker = Regex("[（(]\\s*([^（()）]{1,16})\\s*[)）]\\s*$")
        private val speakerDecor = Regex("^[—–\\-－·*•\\s]+|[—–\\-－·*•\\s]+$")
        private val quoteMark = Regex("^[\"“”'‘’「」]+|[\"“”'‘’「」]+$")
        private val factPrefixes = listOf(
                "已达成的共识" to "已达成的共识", "已达成共识" to "已达成的共识", "共识" to "已达成的共识",
                "待办与后续" to "待办与后续", "待办事项" to "待办与后续", "待办" to "待办与后续", "约定与后续" to "待办与后续",
                "分歧与待确认" to "分歧与待确认", "未定的分歧" to "分歧与待确认", "待确认" to "分歧与待确认", "分歧" to "分歧与待确认")

        fun of(document: AiSummaryDocument): AiSummaryDigest {
            val sections = document.sections
            fun pick(vararg keys: String): AiSummarySection? = sections.firstOrNull { section ->
                keys.any { section.title.contains(it) } && section.body.isNotBlank()
            }
            fun lines(section: AiSummarySection?): List<String> = section?.body?.lineSequence().orEmpty()
                    .map { it.replace(bullet, "").trim() }.filter { it.isNotBlank() && !it.startsWith("【") }.toList()

            val lead = sections.firstOrNull { it.title == "内容概览" && it.body.isNotBlank() }
                    ?: sections.firstOrNull { it.body.isNotBlank() }
            val headline = lines(lead).firstOrNull()?.take(60)
                    ?: document.plainText().lineSequence().firstOrNull { it.isNotBlank() }?.take(60).orEmpty()

            val keys = lines(pick("核心摘要", "摘要", "结论", "要点")).take(4)
                    .map { if (it.length > 48) it.take(47) + "…" else it }
            val topics = lines(pick("主要话题", "话题")).mapNotNull { line ->
                val match = topicCount.matchEntire(line)
                if (match != null && match.groupValues[1].isNotBlank()) {
                    AiDigestTopic(match.groupValues[1].trim().take(20), match.groupValues[2].toIntOrNull(),
                            match.groupValues.getOrNull(3)?.trim().orEmpty().take(40))
                } else if (line.length <= 26) AiDigestTopic(line, null) else null
            }.take(5)
            val facts = run {
                val rows = lines(pick("重要事项", "事项", "共识", "待办", "约定"))
                val buckets = LinkedHashMap<String, StringBuilder>()
                for (row in rows) {
                    val hit = factPrefixes.firstOrNull { (prefix, _) -> row.startsWith(prefix) }
                    if (hit != null) {
                        val title = hit.second
                        val value = row.removePrefix(hit.first).trimStart(':', '：', ' ', '　')
                        buckets.getOrPut(title) { StringBuilder() }.apply { if (isNotEmpty()) append(' '); append(value) }
                    } else if (buckets.isNotEmpty()) {
                        buckets.values.last().append(' ').append(row)
                    } else {
                        buckets.getOrPut("已达成的共识") { StringBuilder() }.append(row)
                    }
                }
                buckets.map { (title, body) -> AiDigestFact(title, body.toString().trim().take(120)) }.take(3)
            }
            val quotes = lines(pick("精彩观点", "观点", "金句", "引用")).take(5).map { line ->
                val speakerMatch = speaker.find(line)
                val name = speakerMatch?.groupValues?.get(1)?.replace(speakerDecor, "").orEmpty()
                val text = (if (speakerMatch != null) line.removeRange(speakerMatch.range) else line).trim()
                        .replace(quoteMark, "")
                AiDigestQuote(text.take(90), name)
            }.filter { it.text.isNotBlank() }

            if (keys.isEmpty() && topics.isEmpty() && facts.isEmpty() && quotes.isEmpty()) {
                val fallback = sections.flatMap { lines(it) }.filter { it != headline }.take(4)
                        .map { if (it.length > 48) it.take(47) + "…" else it }
                return AiSummaryDigest(headline, fallback, emptyList(), emptyList(), emptyList())
            }
            return AiSummaryDigest(headline, keys, topics, facts, quotes)
        }
    }
}
