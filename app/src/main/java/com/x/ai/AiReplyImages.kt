package com.x.ai

/** 当前提问和历史消息对应的图片附件。 */
internal object AiReplyImages {
    const val MAX_HISTORY = 8

    data class Source(val message: Long, val digest: String?, val path: String, val required: Boolean)
    data class Selection(val attached: List<Source>, val omitted: List<Source>)

    /** 当前消息的图片全部保留，更早的历史图片只保留最近 maxHistory 张，其余归入省略。 */
    fun select(messages: List<AiMessage>, target: AiReplyTarget, maxHistory: Int = MAX_HISTORY,
               originals: List<AiMessage> = messages): Selection {
        require(maxHistory >= 0)
        val current = AiMessage(target.id, target.at, false, target.rawContent ?: target.text, target.type, target.mediaPath)
        val history = messages.asReversed().filter { it.id != target.id &&
                (it.at < target.at || it.at == target.at && it.id < target.id) }
                .mapNotNull { source(it, required = false) }
        val latest = source(current, required = true)?.let { image ->
            if (image.path.isNotBlank() || image.digest == null) return@let image
            val matching = originals.asReversed().firstOrNull {
                it.mediaPath.isNotBlank() && (it.at < target.at || it.at == target.at && it.id < target.id) &&
                        source(it, false)?.digest == image.digest
            }
            image.copy(path = matching?.mediaPath.orEmpty())
        }
        val distinct = (listOfNotNull(latest) + history)
                .distinctBy { it.digest?.takeIf(String::isNotBlank) ?: it.path.ifBlank { "message:${it.message}" } }
        val primary = distinct.filter { it.required }
        val secondary = distinct.filterNot { it.required }
        return Selection(primary + secondary.take(maxHistory), secondary.drop(maxHistory))
    }

    private fun source(message: AiMessage, required: Boolean): Source? {
        val kind = AiMessageContent.kind(message)
        val digest = if (kind == AiMessageKind.IMAGE || kind == AiMessageKind.QUOTE) AiImageFiles.digest(message.text) else null
        if (kind != AiMessageKind.IMAGE && digest == null) return null
        return Source(message.id, digest, message.mediaPath, required)
    }
}
