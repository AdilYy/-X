package com.x.ai

import java.io.File

/** 自动回复里的生图指令：[[IMAGE]]画面描述[[/IMAGE]]，发送前从正文中剥离。 */
internal object AiImageMarkup {
    private const val PREFIX = "\u200B[[x-image]]"
    private val block = Regex("\\[\\[image]]([\\s\\S]{1,2000}?)\\[\\[/image]]", RegexOption.IGNORE_CASE)
    private val spaces = Regex("[ \\t]{2,}")

    /** 返回生图描述（没有则为空）与剥离指令后的正文。 */
    fun parse(reply: String): AiImageReply {
        val match = block.find(reply) ?: return AiImageReply("", reply)
        val prompt = match.groupValues[1].trim().takeIf(String::isNotEmpty) ?: return AiImageReply("", reply)
        return AiImageReply(prompt, spaces.replace(reply.removeRange(match.range), " ").trim())
    }

    /** 只发图片时用这个占位串让回复通过非空校验，发送前用 [decode] 还原。 */
    fun encode(file: File): String = PREFIX + file.absolutePath

    fun decode(text: String): File? {
        val value = text.trim()
        if (!value.startsWith(PREFIX)) return null
        return value.removePrefix(PREFIX).trim().let(::File).takeIf { it.isFile }
    }
}

internal data class AiImageReply(val prompt: String, val text: String)
