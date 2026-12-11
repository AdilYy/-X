package com.x.ai

import kotlinx.serialization.json.*

/** 接口实际返回的用量；缓存和推理为输入、输出的子集。 */
internal data class AiUsage(val input: Long? = null, val output: Long? = null, val total: Long? = null,
                            val cached: Long? = null, val reasoning: Long? = null) {
    companion object {
        fun parse(root: JsonObject, format: AiFormat): AiUsage {
            val usage = root["usage"] as? JsonObject ?: return AiUsage()
            fun JsonObject.count(key: String): Long? = (this[key] as? JsonPrimitive)
                    ?.takeUnless { it.isString }?.longOrNull?.takeIf { it >= 0 }
            val inputKey = if (format == AiFormat.RESPONSES) "input_tokens" else "prompt_tokens"
            val outputKey = if (format == AiFormat.RESPONSES) "output_tokens" else "completion_tokens"
            val input = usage.count(inputKey)
            val output = usage.count(outputKey)
            val total = usage.count("total_tokens") ?: if (input != null && output != null && input <= Long.MAX_VALUE - output) input + output else null
            val cached = ((usage["${inputKey}_details"] as? JsonObject)?.count("cached_tokens")
                    ?: usage.count("prompt_cache_hit_tokens")
                    ?: usage.count("cache_read_input_tokens"))
                    ?.takeIf { input == null || it <= input }
            val reasoning = (usage["${outputKey}_details"] as? JsonObject)?.count("reasoning_tokens")
                    ?.takeIf { output == null || it <= output }
            return AiUsage(input, output, total, cached, reasoning)
        }
    }
}

/** 模块生成请求的累计用量，不记录正文、账号、地址或密钥。 */
internal data class AiUsageTotals(val input: Long? = null, val output: Long? = null, val total: Long? = null,
                                  val cached: Long? = null, val reasoning: Long? = null,
                                  val reported: Long = 0, val unreported: Long = 0,
                                  val requests: Long = 0, val autoReplies: Long = 0) {
    fun add(usage: AiUsage): AiUsageTotals {
        fun sum(a: Long?, b: Long?): Long? = when {
            b == null -> a
            a == null -> b
            else -> a + minOf(b, Long.MAX_VALUE - a)
        }
        val measured = usage.total != null
        return AiUsageTotals(sum(input, usage.input), sum(output, usage.output), sum(total, usage.total),
                sum(cached, usage.cached), sum(reasoning, usage.reasoning),
                sum(reported, if (measured) 1 else 0)!!, sum(unreported, if (measured) 0 else 1)!!,
                requests, autoReplies)
    }

    fun addRequest(autoReply: Boolean): AiUsageTotals = copy(
            requests = (requests + 1).coerceAtLeast(requests),
            autoReplies = if (autoReply) (autoReplies + 1).coerceAtLeast(autoReplies) else autoReplies)
}

/** 单日用量，用于用量趋势与当天明细。 */
internal data class AiUsageDay(
        val day: Long,
        val tokens: Long = 0,
        val requests: Long = 0,
        val input: Long = 0,
        val output: Long = 0,
        val cached: Long = 0,
        val reasoning: Long = 0
)
