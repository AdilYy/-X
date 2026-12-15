package com.x.ui

/** 按处理阶段与已完成段数把总结进度映射到有界区间。 */
internal object AiProgress {
    fun fraction(stage: String): Float {
        readCount(stage)?.let { count -> return .04f + .16f * count / (count + 900f) }
        chunkRatio(stage)?.let { done -> return .20f + .66f * done }
        groupRatio(stage)?.let { done -> return .86f + .07f * done }
        return when {
            stage.contains("正在排版") -> .96f
            stage.contains("最终总结") || stage.contains("正在生成总结") -> .94f
            stage.contains("合并") || stage.contains("压缩") || stage.contains("复用") -> .86f
            stage.contains("整理") -> .20f
            stage.contains("读取") || stage.contains("扫描") -> .04f
            else -> .02f
        }
    }

    /** 当前步骤的说明文字，显示在进度条上方。 */
    fun hint(stage: String): String = when {
        stage.contains("细分") -> "这段内容超出服务端上下文，正在拆成更小的片段继续整理。"
        stage.contains("重试") -> "上一次请求没有返回正文，正在重试这一处内容。"
        stage.contains("扫描") || stage.contains("已读取") || stage.contains("读取文字") ->
            "按时间读取所选时段的文字、引用、链接、文件与小程序卡片，图片、视频、语音、表情等媒体只计条数，不参与总结。"
        stage.contains("整理第") || stage.contains("已整理") -> "把文字按时间顺序分段交给模型提炼事实，每段完成后再进入下一段。"
        stage.contains("合并") || stage.contains("压缩") -> "把各段事实清单合成一份素材，避免后续逐段重复。"
        stage.contains("复用") -> "命中本地缓存，跳过已整理过的内容直接进入下一步。"
        stage.contains("最终") || stage.contains("正在生成") -> "素材已经备好，模型正在写最终总结，这一步等待最久。"
        stage.contains("排版") -> "在本机把总结排成图片，不消耗接口额度。"
        stage.contains("已发送") || stage.contains("已接收") || stage.contains("已响应") ->
            "请求已发出，正在等待模型返回正文。"
        else -> "读取消息、分段整理、压缩合并、生成总结依次进行。"
    }

    private fun readCount(stage: String): Float? =
            Regex("已读取 ([\\d,]+) 条").find(stage)?.groupValues?.get(1)?.replace(",", "")?.toFloatOrNull()

    /** 分段整理已完成的比例：已整理 i/total 段；正在整理第 i 段时按完成 i-1 段计。 */
    private fun chunkRatio(stage: String): Float? {
        Regex("已整理 (\\d+)/(\\d+) 段").find(stage)?.let { return ratio(it, 0) }
        Regex("正在整理第 (\\d+)/(\\d+) 段").find(stage)?.let { return ratio(it, 1) }
        return null
    }

    /** 压缩合并已完成的比例：正在处理第 i 组时按完成 i-1 组计。 */
    private fun groupRatio(stage: String): Float? {
        Regex("(?:正在合并|正在压缩)第 (\\d+)/(\\d+) 组").find(stage)?.let { return ratio(it, 1) }
        return null
    }

    private fun ratio(match: MatchResult, inFlight: Int): Float? {
        val done = match.groupValues[1].toFloatOrNull() ?: return null
        val total = match.groupValues[2].toFloatOrNull()?.takeIf { it > 0f } ?: return null
        return ((done - inFlight) / total).coerceIn(0f, 1f)
    }
}
