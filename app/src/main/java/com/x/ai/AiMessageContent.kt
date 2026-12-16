package com.x.ai

import com.x.feature.wechat.MessageXml

internal enum class AiMessageKind(val title: String) {
    TEXT("文字"), IMAGE("图片"), VIDEO("视频"), VOICE("语音"), STICKER("表情"),
    FILE("文件"), LINK("链接"), MINI_PROGRAM("小程序"), QUOTE("引用"), CHAT_RECORD("聊天记录"),
    RED_PACKET("红包"), TRANSFER("转账"), CALL("通话"), LOCATION("位置"), CARD("名片"),
    MUSIC("音乐"), OTHER("其他");

    companion object {
        /** 海报图例优先保留的常用类型，数量少时也不折叠进「其他」。 */
        val COMMON = listOf(TEXT, IMAGE, VIDEO, VOICE, STICKER, FILE)
    }
}

/** 聊天消息的内容分类、发送者与可读文字。 */
internal object AiMessageContent {
    /** 聊天总结可上传的文字素材类型：文字、引用、链接、文件和小程序卡片的可读文字。 */
    val SUMMARY_TEXT_KINDS = setOf(AiMessageKind.TEXT, AiMessageKind.QUOTE,
            AiMessageKind.LINK, AiMessageKind.FILE, AiMessageKind.MINI_PROGRAM)
    fun kind(message: AiMessage): AiMessageKind? = when (message.type and 0xFFFF) {
        10000, 10002, 9999 -> null
        1 -> AiMessageKind.TEXT.takeIf { message.text.isNotBlank() }
        3 -> AiMessageKind.IMAGE
        34 -> AiMessageKind.VOICE
        43, 62 -> AiMessageKind.VIDEO
        42 -> AiMessageKind.CARD
        47 -> AiMessageKind.STICKER
        48 -> AiMessageKind.LOCATION
        50 -> AiMessageKind.CALL
        49 -> when (MessageXml.appMsgSubtype(message.text)) {
            3 -> AiMessageKind.MUSIC
            4, 51, 52, 53, 54 -> AiMessageKind.VIDEO
            5 -> AiMessageKind.LINK
            6 -> AiMessageKind.FILE
            8 -> AiMessageKind.STICKER
            19 -> AiMessageKind.CHAT_RECORD
            33, 36 -> AiMessageKind.MINI_PROGRAM
            57 -> AiMessageKind.QUOTE
            2000, 2011 -> AiMessageKind.TRANSFER
            2001 -> AiMessageKind.RED_PACKET
            else -> AiMessageKind.OTHER
        }
        else -> AiMessageKind.OTHER
    }

    fun sender(message: AiMessage, owner: String, talker: String): String {
        if (message.outgoing) return owner
        if (!AiText.groupChat(talker)) return talker
        val prefix = message.text.substringBefore(":\n", "")
        if (AiText.singleChat(prefix)) return prefix
        return MessageXml.xmlAttr(message.text, "fromusername").takeIf(AiText::singleChat).orEmpty()
    }

    fun body(message: AiMessage, group: Boolean): String = if (group && !message.outgoing &&
            AiText.singleChat(message.text.substringBefore(":\n", ""))) message.text.substringAfter(":\n") else message.text

    fun authoredText(message: AiMessage, group: Boolean): String = when (kind(message)) {
        AiMessageKind.TEXT -> body(message, group)
        AiMessageKind.QUOTE -> MessageXml.xmlTag(body(message, group).substringBefore("<refermsg"), "title")
        else -> ""
    }

    fun replyText(message: AiMessage, group: Boolean): String? = readable(message, group).takeIf(String::isNotBlank)
            ?: if (kind(message) == AiMessageKind.IMAGE) "请理解并回复这张图片" else null

    /** 聊天总结上传给模型的可读文字；其余类型只计入统计。 */
    fun summaryText(message: AiMessage, group: Boolean): String? =
            if (kind(message) in SUMMARY_TEXT_KINDS) readable(message, group).takeIf(String::isNotBlank) else null

    fun readable(message: AiMessage, group: Boolean): String {
        val body = body(message, group)
        return when (kind(message)) {
            AiMessageKind.TEXT -> body
            AiMessageKind.QUOTE -> MessageXml.quoteDisplayText(body)
            AiMessageKind.LINK, AiMessageKind.FILE, AiMessageKind.MINI_PROGRAM -> {
                val card = MessageXml.xmlSection(body, "appmsg")
                listOf(MessageXml.xmlTag(card, "title"), MessageXml.xmlTag(card, "des"), MessageXml.xmlTag(card, "url"))
                        .filter(String::isNotBlank).distinct().joinToString("\n").let { value ->
                            if (value.isBlank()) "" else "[${kind(message)!!.title}] $value"
                        }
            }
            else -> ""
        }
    }
}
