package com.x.ui

/** 将总结处理阶段映射为有界的阶段进度。 */
internal object AiProgress {
    fun fraction(stage: String): Float {
        val reading = Regex("已读取 (\\d+) 条").find(stage)?.groupValues?.get(1)?.toFloatOrNull()
        if (reading != null) return (.02f + .28f * reading / (reading + 2_000f)).coerceIn(.02f, .30f)
        val chunk = Regex("(?:整理第 |已整理 )(\\d+) 个片段").find(stage)?.groupValues?.get(1)?.toFloatOrNull()
        if (chunk != null) return (.32f + .40f * chunk / (chunk + 3f)).coerceIn(.32f, .72f)
        return when {
            stage.contains("正在排版") -> .94f
            stage.contains("最终总结") || stage.contains("正在生成总结") -> .76f
            stage.contains("正在整理") -> .32f
            else -> .02f
        }
    }
}
