package com.x.ai

/** 当前提问和历史消息对应的图片附件。 */
internal object AiReplyImages {
    data class Source(val message: Long, val digest: String?, val path: String, val required: Boolean)

    fun sources(messages: List<AiMessage>, target: AiReplyTarget): List<Source> {
        val current = AiMessage(target.id, target.at, false, target.rawContent ?: target.text, target.type, target.mediaPath)
        val history = messages.asReversed().filter { it.id != target.id &&
                (it.at < target.at || it.at == target.at && it.id < target.id) }
                .mapNotNull { source(it, required = false) }
        val latest = source(current, required = true)?.let { image ->
            val matching = history.firstOrNull { it.digest != null && it.digest == image.digest && it.path.isNotBlank() }
            if (image.path.isBlank() && matching != null) image.copy(path = matching.path) else image
        }
        return (listOfNotNull(latest) + history)
                .distinctBy { it.digest?.takeIf(String::isNotBlank) ?: it.path.ifBlank { "message:${it.message}" } }
    }

    private fun source(message: AiMessage, required: Boolean): Source? {
        val kind = AiMessageContent.kind(message)
        val digest = if (kind == AiMessageKind.IMAGE || kind == AiMessageKind.QUOTE) AiImageFiles.digest(message.text) else null
        if (kind != AiMessageKind.IMAGE && digest == null) return null
        return Source(message.id, digest, message.mediaPath, required)
    }
}
