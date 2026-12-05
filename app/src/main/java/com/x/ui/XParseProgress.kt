package com.x.ui

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import com.x.core.XLog
import com.x.diagnostics.AdaptationCheck
import com.x.diagnostics.AdaptationPromptPolicy
import com.x.host.XActivity
import java.util.concurrent.atomic.AtomicInteger

/** 解析期主线程卡顿：相邻两帧间隔超过阈值的次数，用来量化「卡一下」到底卡了多少。 */
private object ParseFrameMonitor {

    private const val SLOW_FRAME_MS = 200L

    private val main = Handler(Looper.getMainLooper())

    private var callback: Choreographer.FrameCallback? = null

    private var lastFrameNs = 0L

    @Volatile
    private var slowFrames = 0

    @Volatile
    private var running = false

    private val generation = AtomicInteger()

    /** 开始统计；必须从主线程之外可调用，内部自己切主线程。 */
    fun start() {
        if (running) return
        running = true
        val token = generation.incrementAndGet()
        slowFrames = 0
        main.post {
            if (!running || token != generation.get()) return@post
            val choreographer = Choreographer.getInstance()
            callback?.let { choreographer.removeFrameCallback(it) }
            lastFrameNs = 0L
            val frameCallback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!running || token != generation.get()) return
                    val gapMs = if (lastFrameNs == 0L) {
                        0L
                    } else {
                        (frameTimeNanos - lastFrameNs) / 1_000_000L
                    }
                    if (gapMs >= SLOW_FRAME_MS) slowFrames++
                    lastFrameNs = frameTimeNanos
                    choreographer.postFrameCallback(this)
                }
            }
            callback = frameCallback
            choreographer.postFrameCallback(frameCallback)
        }
    }

    /** 结束统计并返回卡顿帧数；停止后不再注册下一帧。 */
    fun stop(): Int {
        if (!running) return slowFrames
        running = false
        val token = generation.incrementAndGet()
        val total = slowFrames
        main.post {
            if (token != generation.get()) return@post
            callback?.let { Choreographer.getInstance().removeFrameCallback(it) }
            callback = null
        }
        return total
    }
}

/**
 * 解析进度与收尾。
 *
 * <p>进度转给适配弹窗显示；解析从宿主启动之后才开始，全量扫描意味着启动期那部分调用已经错过，
 * 收尾时要把「需要重启一次」这件事交给弹窗一起说清楚。</p>
 */
object XParseProgress {

    private const val TAG = "X/Parse"

    @Volatile
    private var running = false

    @Volatile
    private var startedAt = 0L

    @Volatile
    private var indexed = false

    @Volatile
    private var preferences: SharedPreferences? = null

    /** 记录本轮解析，并把进度窗排上；结论出来时从进度条切到完成提示。 */
    fun begin(preferences: SharedPreferences? = null) {
        if (running) return
        this.preferences = preferences
        running = true
        indexed = false
        startedAt = SystemClock.elapsedRealtime()
        ParseFrameMonitor.start()
        XAdaptationOverlay.startParsing()
    }

    /** 上一轮解析的总耗时，供诊断页展示；0 表示还没跑完过。 */
    @Volatile
    var lastCostMs: Long = 0L
        private set

    /** 上一轮解析期主线程卡顿帧数，供诊断页展示。 */
    @Volatile
    var lastSlowFrames: Int = 0
        private set

    /** 解析是否还在进行：适配结论要等目标齐了再出。 */
    fun isRunning(): Boolean = running

    /** 解析进度，可从后台线程调用。 */
    fun progress(done: Int, total: Int, id: String, label: String) {
        if (!running) return
        val step = if (total > 0) total / 10 else 0
        if (done <= 1 || done == total || (step > 0 && done % step == 0)) {
            XLog.d(TAG, "解析进度 $done/$total：$id")
        }
        XAdaptationOverlay.progress(done, total, id, label)
    }

    /** 索引建立状态。 */
    fun indexing(ready: Boolean) {
        if (!running) return
        if (ready) indexed = true
        XAdaptationOverlay.phase(if (ready) ParsePhase.RESOLVING else ParsePhase.INDEXING)
    }

    /** 目标解析后的功能安装阶段。 */
    fun installing() {
        if (running) XAdaptationOverlay.phase(ParsePhase.INSTALLING)
    }

    /** 解析抛异常：收起进度窗，结论交给下一次检查。 */
    fun aborted(reason: String) {
        if (!running) return
        running = false
        lastSlowFrames = ParseFrameMonitor.stop()
        XLog.w(TAG, "解析中断（耗时 ${cost()}ms，卡顿 ${lastSlowFrames} 帧）：$reason")
        AdaptationCheck.noteFailure(preferences, reason)
    }

    /**
     * 钩子安装完成，[summary] 是本次目标汇总。
     *
     * <p>记录钩子安装后的耗时、卡顿帧数与启动状态。</p>
     */
    fun installed(
            summary: String,
            preferences: SharedPreferences?,
            missing: Int,
            resolved: Int
    ) {
        if (!running) return
        running = false
        lastSlowFrames = ParseFrameMonitor.stop()
        val frame = XActivity.firstResumeAt
        val late = AdaptationPromptPolicy.installedLate(indexed, resolved, frame)
        XLog.i(
                TAG,
                "解析完成（耗时 ${cost()}ms，卡顿 ${lastSlowFrames} 帧，" +
                         "首次页面恢复=${frameLabel(frame)}，本轮建索引=$indexed" +
                         "，建议重启=$late，缺失=$missing）：$summary"
        )
        lastCostMs = cost()
        AdaptationCheck.noteParsed(preferences, summary, late, missing)
    }

    /** 首帧相对解析开始的位置，早于解析开始时说明页面已经在了解析才补跑。 */
    private fun frameLabel(frame: Long): String = when {
        frame == 0L -> "未出现"
        frame <= startedAt -> "解析前"
        else -> "${frame - startedAt}ms"
    }

    private fun cost(): Long = SystemClock.elapsedRealtime() - startedAt
}
