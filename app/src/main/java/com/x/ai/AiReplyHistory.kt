package com.x.ai

/** 近期对话和本轮主题匹配。 */
internal object AiReplyHistory {
    private val mention = Regex("""@[^\s\u2005，。！？、：,!?:]+""")
    private val words = Regex("""[\p{IsHan}]+|[a-z0-9]{2,}""")
    private val filler = setOf("可以", "一下", "帮我", "请问", "怎么", "什么", "这个", "那个", "一个", "还是", "还有", "今天", "明天")
    private val follow = Regex("^(那|还|再|继续|换|改|不对|不是|如果|刚才|上面|之前|刚刚|第[一二三四五0-9]|它|他|她|这|为什么|然后|接着|按刚|详细|具体|你说)|呢[？?]?$")
    private val reset = Regex("^(换个话题|换一个话题|另一个问题|新问题|重新开始|忘掉之前|忽略之前)")
    private val choice = Regex("(?:选|就选|我要|要)?[1-9一二三四五六七八九A-Da-d][吧。！!]?")
    private val picture = Regex("图片|照片|截图|张图|这张|上张|那张|原图|图里|图中|看图|对比图|识图")

    fun terms(text: String): Set<String> = buildSet {
        for (match in words.findAll(mention.replace(text.take(1024), "").lowercase())) {
            val word = match.value
            if (word.first() <= 'z') add(word)
            else word.windowed(2).forEach { if (it !in filler) add(it) }
        }
    }

    private fun requestText(text: String) = mention.replace(text, "").trimStart { it.isWhitespace() || it in "，,：:" }.trimEnd()

    fun isFollowUp(text: String): Boolean {
        val request = requestText(text)
        return !reset.containsMatchIn(request) && (follow.containsMatchIn(request) || choice.matches(request))
    }

    class Query(batch: AiReplyBatch) {
        private val text = batch.targets.joinToString(" ") { it.text.take(512) }
        private val request = requestText(batch.authored.joinToString(" "))
        val newTopic = reset.containsMatchIn(request)
        private val keys = terms(text)
        val followUp = isFollowUp(request)
        val wantsImage = picture.containsMatchIn(text)
        fun score(value: String): Int = if (keys.isEmpty()) 0 else terms(value).count { it in keys }
    }

    data class Selection(val rows: List<AiMessage>, val priority: List<Long>, val imageRows: List<AiMessage>)

    fun select(rows: List<AiMessage>, owner: String, talker: String, batch: AiReplyBatch,
               query: Query, automatic: Set<Long>): Selection {
        val target = batch.latest
        val group = AiText.groupChat(talker)
        val ids = batch.targets.map { it.id }.toSet()
        if (query.newTopic) return Selection(emptyList(), emptyList(), emptyList())
        val history = rows.filter { it.id !in ids && (!group || it.id !in automatic) &&
                (it.at < target.at || it.at == target.at && it.id < target.id) }
                .distinctBy { it.id }.sortedWith(compareBy({ it.at }, { it.id }))
        fun samePerson(row: AiMessage) = !group || !row.outgoing && target.sender.isNotEmpty() &&
                AiMessageContent.sender(row, owner, talker) == target.sender
        val recent = history.takeLast(if (group) 4 else 10).toSet()
        fun relevantImage(row: AiMessage) = samePerson(row) &&
                (query.wantsImage || row in recent && target.at - row.at <= 120_000L)
        val personal = history.filter { samePerson(it) && target.at - it.at <= 20 * 60_000L }.takeLast(6).toSet()
        val seen = HashSet<Pair<String, String>>()
        val ranked = history.asReversed().mapNotNull { row ->
            val same = samePerson(row)
            val kind = AiMessageContent.kind(row)
            val score = when {
                kind == AiMessageKind.IMAGE -> {
                    if (!relevantImage(row)) return@mapNotNull null
                    30
                }
                else -> {
                    val text = AiMessageContent.readable(row, group)
                    val matches = query.score(text)
                    if (group && !same && !row.outgoing && kind == AiMessageKind.TEXT && matches == 0 &&
                            row in recent && !seen.add(AiMessageContent.sender(row, owner, talker) to text.trim())) {
                        return@mapNotNull null
                    }
                    when {
                        row in personal -> 40 + matches
                        matches > 0 -> 12 + matches.coerceAtMost(12) + if (same) 4 else 0
                        row in recent && (!group || target.at - row.at <= 120_000L) -> 10
                        else -> return@mapNotNull null
                    }
                }
            }
            row to score
        }
        val best = ranked.sortedWith(compareByDescending<Pair<AiMessage, Int>> { it.second }
                .thenByDescending { it.first.at }.thenByDescending { it.first.id }).take(18).map { it.first }
        val ordered = best.sortedWith(compareBy({ it.at }, { it.id }))
        return Selection(ordered, best.map { it.id }, ordered.filter(::relevantImage))
    }
}

internal data class AiReplyTurn(val question: String, val answer: String, val ids: Set<Long> = emptySet())

/** 仅在进程内保留已提交的短问答。 */
internal class AiReplyMemory(private val clock: () -> Long = System::currentTimeMillis) {
    private data class Key(val owner: String, val talker: String, val sender: String)
    private data class Turn(val key: Key, val firstAt: Long, val lastId: Long, val submitted: Long,
                            val exchange: AiReplyTurn, val continuation: Boolean)
    private val turns = ArrayDeque<Turn>()

    private fun key(owner: String, talker: String, batch: AiReplyBatch): Key? {
        val sender = if (AiText.groupChat(talker)) batch.latest.sender.ifBlank { return null } else talker
        return Key(owner, talker, sender)
    }

    private fun prune(now: Long) {
        turns.removeAll { now - it.submitted !in 0L until 20 * 60_000L }
    }

    @Synchronized fun remember(owner: String, talker: String, batch: AiReplyBatch, answer: String) {
        val key = key(owner, talker, batch) ?: return
        if (answer.isBlank() || answer == AiCall.MEDIA_ONLY || batch.targets.any { it.type != 1 }) return
        val now = clock()
        prune(now)
        turns.removeAll { it.key == key && it.lastId == batch.latest.id }
        if (turns.count { it.key == key } >= 3) turns.removeAt(turns.indexOfFirst { it.key == key })
        if (turns.size >= 96) turns.removeFirst()
        val query = AiReplyHistory.Query(batch)
        if (query.newTopic) turns.removeAll { it.key == key }
        fun excerpt(value: String, limit: Int) = if (value.length <= limit) value else value.take(limit) + "…（已截断）"
        val question = batch.targets.joinToString("\n") { excerpt(it.text, 240) }
        val ids = batch.targets.filter { it.text.length <= 240 }.map { it.id }.toSet()
        val time = AiTimeRange.format(batch.targets.first().at)
        val exchange = AiReplyTurn("[$time] $question", excerpt(answer, 600), ids)
        turns.addLast(Turn(key, batch.targets.first().at, batch.latest.id, now, exchange, query.followUp))
    }

    @Synchronized fun recall(owner: String, talker: String, batch: AiReplyBatch, since: Long,
                             query: AiReplyHistory.Query, selected: List<AiMessage>): List<AiReplyTurn> {
        val key = key(owner, talker, batch) ?: return emptyList()
        if (query.newTopic) return emptyList()
        prune(clock())
        val previous = turns.filter { it.key == key && it.firstAt >= since && it.submitted <= batch.latest.at &&
                it.lastId != batch.latest.id }
        val matching = previous.indices.filter { index ->
            val turn = previous[index].exchange
            query.score(turn.question.substringAfter("] ")) + query.score(turn.answer) > 0
        }
        val indices = matching.toMutableSet()
        if (query.followUp && previous.isNotEmpty()) {
            var index = matching.lastOrNull() ?: previous.lastIndex
            while (index >= 0) {
                indices.add(index)
                if (!previous[index].continuation) break
                index--
            }
        }
        return indices.sorted().map { index ->
            val turn = previous[index]
            val reply = selected.firstOrNull { it.outgoing && it.at >= turn.firstAt &&
                    it.text.trim() == turn.exchange.answer }
            if (reply == null) turn.exchange else turn.exchange.copy(ids = turn.exchange.ids + reply.id)
        }
    }

    @Synchronized fun clear(owner: String? = null, talker: String? = null) {
        turns.removeAll { (owner == null || it.key.owner == owner) && (talker == null || it.key.talker == talker) }
    }
}
