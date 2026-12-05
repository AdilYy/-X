package com.x.dex

/** 命中候选但运行时反解失败。 */
class DexResolveMismatchException(
        val ruleId: String,
        val signature: String
) : IllegalStateException("锚点结果无法反解: $ruleId → $signature")
