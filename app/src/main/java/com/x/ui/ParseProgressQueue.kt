package com.x.ui

import kotlin.math.exp

/** 适配解析的显示阶段。 */
internal enum class ParsePhase { PREPARING, INDEXING, RESOLVING, INSTALLING, COMPLETE }

/** 当前解析目标与计数。 */
internal data class ParseProgress(
        val done: Int = 0,
        val total: Int = 0,
        val target: String = "",
        val label: String = "",
        val phase: ParsePhase = if (total > 0) ParsePhase.RESOLVING else ParsePhase.PREPARING
) {
    val fraction: Float
        get() = when (phase) {
            ParsePhase.PREPARING -> 0f
            ParsePhase.INDEXING -> 0.03f
            ParsePhase.RESOLVING -> if (done == 0) 0.03f else
                0.30f + 0.62f * (done.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
            ParsePhase.INSTALLING -> 0.94f
            ParsePhase.COMPLETE -> 1f
        }
}

/** 全流程连续进度与阶段内的有界平滑显示。 */
internal class ParseProgressMotion {
    var fraction = 0f
        private set

    private var target = 0f

    fun advance(progress: ParseProgress, elapsedMs: Long): Float {
        val elapsed = elapsedMs.coerceIn(0L, 64L).toFloat()
        target = maxOf(target, progress.fraction)
        if (progress.phase != ParsePhase.COMPLETE) {
            val ceiling = when (progress.phase) {
                ParsePhase.PREPARING -> 0.03f
                ParsePhase.INDEXING -> 0.28f
                ParsePhase.RESOLVING -> 0.92f
                ParsePhase.INSTALLING -> 0.99f
                ParsePhase.COMPLETE -> 1f
            }
            val period = if (progress.phase == ParsePhase.RESOLVING) 25_000f else 10_000f
            target += (ceiling - target).coerceAtLeast(0f) * (1f - exp(-elapsed / period))
        }
        fraction = minOf(target, fraction + elapsed / 1_800f).coerceIn(fraction, 1f)
        return fraction
    }
}

/** 按解析轮次合并尚未显示的进度。 */
internal class ParseProgressQueue {
    private var generation = 0
    private var running = false
    private var pending = false
    private var progress = ParseProgress()

    @Synchronized
    fun begin(): Int {
        generation++
        running = true
        pending = false
        progress = ParseProgress()
        return generation
    }

    @Synchronized
    fun offer(value: ParseProgress): Int? {
        if (!running) return null
        if (progress.phase >= ParsePhase.INSTALLING && value.phase < progress.phase) return null
        val total = value.total.coerceAtLeast(0)
        val next = value.copy(done = value.done.coerceIn(0, total), total = total)
        if (next == progress) return null
        if (next.total == progress.total && next.done < progress.done) return null
        progress = next
        return enqueue()
    }

    @Synchronized
    fun phase(value: ParsePhase): Int? {
        if (!running || value == progress.phase) return null
        if (progress.phase >= ParsePhase.INSTALLING && value < progress.phase) return null
        progress = progress.copy(phase = value)
        return enqueue()
    }

    private fun enqueue(): Int? {
        if (pending) return null
        pending = true
        return generation
    }

    @Synchronized
    fun take(token: Int): ParseProgress? {
        if (!isActive(token) || !pending) return null
        pending = false
        return progress
    }

    @Synchronized
    fun latest(): ParseProgress = progress

    @Synchronized
    fun isActive(token: Int): Boolean = running && token == generation

    @Synchronized
    fun isCurrent(token: Int): Boolean = token == generation

    @Synchronized
    fun stop(): Int {
        generation++
        running = false
        pending = false
        return generation
    }
}
