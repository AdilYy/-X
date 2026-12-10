package com.x.ai

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 模型有时把工具调用写成正文里的标记而不是标准 tool_calls，这里负责识别、解析与剥离。
 */
internal object AiPseudoCalls {
    private const val PIPE = "[|｜]"
    private const val HEAD = "<\\s*$PIPE\\s*DSML\\s*$PIPE\\s*(?:tool_?|function_?)?calls?\\s*>"
    private const val TAIL = "<\\s*/\\s*$PIPE\\s*DSML\\s*$PIPE\\s*(?:tool_?|function_?)?calls?\\s*>"
    private val BLOCK = Regex("(?is)$HEAD.*?$TAIL")
    private val OPEN_BLOCK = Regex("(?is)$HEAD.*")
    private val TAG = Regex("(?is)<\\s*/?\\s*$PIPE\\s*DSML\\s*$PIPE[^>]*>")
    private val INVOKE = Regex("(?is)<\\s*$PIPE\\s*DSML\\s*$PIPE\\s*invoke\\s+name\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)(?:<\\s*/\\s*$PIPE\\s*DSML\\s*$PIPE\\s*invoke\\s*>|$)")
    private val PARAM = Regex("(?is)<\\s*$PIPE\\s*DSML\\s*$PIPE\\s*parameter\\s+name\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)(?:<\\s*/\\s*$PIPE\\s*DSML\\s*$PIPE\\s*parameter\\s*>|$)")

    /** 正文里的工具调用，按出现顺序给出工具名与参数 JSON。 */
    fun parse(text: String): List<Pair<String, String>> {
        val block = BLOCK.find(text)?.value ?: OPEN_BLOCK.find(text)?.value ?: return emptyList()
        return INVOKE.findAll(block).mapNotNull { match ->
            val name = match.groupValues[1].trim()
            if (name.isEmpty()) return@mapNotNull null
            val params = PARAM.findAll(match.groupValues[2])
                    .associate { it.groupValues[1].trim() to unescape(it.groupValues[2].trim()) }
                    .filterKeys { it.isNotEmpty() }
            name to buildJsonObject { params.forEach { (key, value) -> put(key, value) } }.toString()
        }.toList()
    }

    /** 去掉正文里的调用标记，只留下可发送的内容。 */
    fun strip(text: String): String = text
            .replace(BLOCK, " ")
            .replace(OPEN_BLOCK, " ")
            .replace(TAG, " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{2,}"), "\n")
            .trim()

    private fun unescape(value: String): String = value
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
}
