package com.x.dex

/** 引擎整体不可用（native 库加载失败、数据集打不开）：调用方应整体切到备用引擎，而不是逐条记未命中。 */
class AnchorEngineUnavailableException(
        val engine: String,
        message: String,
        cause: Throwable? = null
) : IllegalStateException("$engine 不可用: $message", cause)
