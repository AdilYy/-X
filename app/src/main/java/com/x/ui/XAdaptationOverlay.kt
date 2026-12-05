package com.x.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.MessageQueue
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.x.core.XLog
import com.x.diagnostics.AdaptationCheck
import com.x.diagnostics.AdaptationFacts
import com.x.diagnostics.AdaptationIssue
import com.x.host.XActivity
import com.x.ui.components.XDialogActions
import com.x.ui.components.XDialogForm
import com.x.ui.components.XDialogHint
import com.x.ui.components.XDialogSingleAction
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/** 适配连续进度、完成操作与异常报告。 */
object XAdaptationOverlay {

    private const val TAG = "X/AdaptOverlay"

    /** 解析开始到立窗的等待：只留一帧让宿主的页面先落定，解析结论一律走进度条。 */
    private const val SHOW_DELAY_MS = 400L

    private const val RETRY_INTERVAL_MS = 500L

    /** 弹窗首帧之后再开始实时重查，避免DEX索引与首帧绘制抢主线程。 */
    private const val RECHECK_DELAY_MS = 1_200L

    /** 等主线程空闲的上限，超过就直接组合。 */
    private const val IDLE_WAIT_MS = 1_200L

    /** 进度刷新节流，避免每个目标都触发一次重组。 */
    private const val PROGRESS_THROTTLE_MS = 80L

    private val main = Handler(Looper.getMainLooper())

    // 弹窗要能被外部（宿主页面失效）关掉，只能由单例持有。
    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var current: OverlayMount? = null
    private val dialogVisible = mutableStateOf(false)
    private var afterDismiss: (() -> Unit)? = null

    /** 用户点按钮 / 返回关掉的报告窗，不算「页面失效」，调用方不要再把报告写回去重弹。 */
    @Volatile
    private var dismissedByUser = false

    /** 解析阶段还在等页面：为 false 时说明解析结束或窗口已交出去。 */
    @Volatile
    private var waitingParse = false

    /** 排队令牌：解析结束、窗口关闭都会作废尚未执行的挂载计划。 */
    @Volatile
    private var ticket = 0

    private val progressQueue = ParseProgressQueue()

    /** 窗口开始挂载的时刻，用来统计首帧耗时。 */
    @Volatile
    private var shownAt = 0L

    /** true 表示窗口停在解析阶段，false 表示已换成结论。 */
    private val parsing = mutableStateOf(false)

    private val parseDialog = mutableStateOf(false)

    private val progressState = mutableStateOf(ParseProgress())

    private var finishAction: (() -> Unit)? = null

    private var recheckStarted = false

    /** 结论正文：结构化事实缺失时退回这段整文本。 */
    private val body = mutableStateOf("")

    /** 结论正文的逐行事实。 */
    private val facts = mutableStateOf(AdaptationFacts.EMPTY)

    /** 底部状态行：实时重查结论。 */
    private val status = mutableStateOf("")

    /** 实时重查把缺失项救回来了，主按钮换成重启。 */
    private val improved = mutableStateOf(false)

    /** 这一轮是全量解析，重启才能接管启动期调用。 */
    private val restart = mutableStateOf(false)

    /** 解析结束、缓存命中且无需重启：窗口停在「适配完成」而不是普通的检查结论。 */
    private val completed = mutableStateOf(false)

    /** 问题明细，与正文一起展示，并一起写进「复制诊断」。 */
    private val issues = mutableStateOf<List<AdaptationIssue>>(emptyList())

    /** 受影响的功能数量，按功能去重；与明细条数不是一回事。 */
    private val attentionCount = mutableStateOf(0)

    /** 受影响功能的名字，弹窗直接列出，避免只说数量。 */
    private val attentionFeatures = mutableStateOf<List<String>>(emptyList())

    /** 本轮适配没跑完，正文只说原因，不列功能。 */
    private val initializationFailed = mutableStateOf(false)

    private val restarting = mutableStateOf(false)

    /** 解析开始：等页面可用再立窗，首页回来的结论都从进度窗里切换过去。 */
    fun startParsing() {
        val session = progressQueue.begin()
        main.post {
            if (progressQueue.isActive(session)) startParsingOnMain()
        }
    }

    private fun startParsingOnMain() {
        if (current != null || waitingParse) return
        waitingParse = true
        val token = ++ticket
        progressState.value = progressQueue.latest()
        XLog.i(TAG, "解析开始，${SHOW_DELAY_MS}ms 内没结束就立窗")
        main.postDelayed({
            if (token != ticket || !waitingParse) return@postDelayed
            attachParsing(token)
        }, SHOW_DELAY_MS)
    }

    /** 解析进度，可从后台线程调用；窗口还没挂上时先记下来，挂载时直接显示。 */
    fun progress(done: Int, total: Int, target: String, label: String) {
        val token = progressQueue.offer(ParseProgress(done, total, target, label)) ?: return
        main.postDelayed({ applyProgress(token) }, PROGRESS_THROTTLE_MS)
    }

    internal fun phase(value: ParsePhase) {
        val token = progressQueue.phase(value) ?: return
        main.postDelayed({ applyProgress(token) }, PROGRESS_THROTTLE_MS)
    }

    private fun applyProgress(token: Int) {
        val progress = progressQueue.take(token) ?: return
        if (current == null || !parsing.value) return
        progressState.value = progress
    }

    /** 解析结束（成功或中断）：撤掉还没弹的计划，仍在解析阶段的窗口收起来。 */
    fun endParsing() {
        val token = progressQueue.stop()
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { if (progressQueue.isCurrent(token)) endParsingOnMain() }
            return
        }
        endParsingOnMain()
    }

    private fun endParsingOnMain() {
        finishAction = null
        waitingParse = false
        ticket++
        if (current == null) return
        if (!parsing.value) return
        dialogVisible.value = false
        XLog.i(TAG, "解析结束，未弹出的进度窗收起")
    }

    /**
     * 解析结束且有结论：窗口还停在解析阶段就地切换，返回是否切换成功。
     *
     * <p>返回 false 时调用方自己排队重挂，避免报告被一个正在关闭的窗口吞掉。</p>
     */
    fun showReportInPlace(
            report: String,
            reportFacts: AdaptationFacts,
            detail: List<AdaptationIssue>,
            needsRestart: Boolean = true,
            attention: Int = detail.count { !it.expected },
            features: List<String> = emptyList()
    ): Boolean {
        val mount = current
        if (mount == null || !dialogVisible.value) {
            XLog.w(TAG, "解析结论无法就地切换：还没有进度窗")
            return false
        }
        if (!parsing.value) {
            XLog.w(TAG, "解析结论无法就地切换：窗口已经是结论")
            return false
        }
        if (isLost(mount)) {
            XLog.w(TAG, "解析结论无法就地切换：进度窗不在前台页面")
            return false
        }
        finishProgress(mount) {
            parsing.value = false
            completed.value = false
            restart.value = needsRestart
            improved.value = false
            issues.value = detail
            attentionCount.value = attention
            attentionFeatures.value = features
            initializationFailed.value = detail.any { it.id == "initialization" }
            body.value = report
            facts.value = reportFacts
            status.value = ""
        }
        XLog.i(TAG, "解析结束，原窗显示完成操作：需重启=$needsRestart")
        return true
    }

    /**
     * 解析结束时无需重启（缓存命中）：进度窗就地换成「适配完成」，返回是否切换成功。
     *
     * <p>解析窗已经出现就说明这一轮不算秒结束，收窗不给结论会让人以为解析没跑完；
     * 没有进度窗的快速解析返回 false，调用方直接静默收尾。</p>
     */
    fun showParsingDone(summary: String, result: AdaptationCheck.Result? = null): Boolean {
        val mount = current
        if (mount == null || !dialogVisible.value || !parsing.value) return false
        if (isLost(mount)) {
            XLog.w(TAG, "解析完成提示挂不上：进度窗不在前台页面")
            return false
        }
        finishProgress(mount) { fillCompleted(summary, result) }
        XLog.i(TAG, "解析结束，窗口切到完成提示：$summary")
        return true
    }

    private fun finishProgress(mount: OverlayMount, showResult: () -> Unit) {
        waitingParse = false
        val token = ++ticket
        val latest = progressQueue.latest()
        progressQueue.stop()
        finishAction = {
            if (current === mount && dialogVisible.value && token == ticket) {
                finishAction = null
                showResult()
            }
        }
        progressState.value = latest.copy(done = latest.total, phase = ParsePhase.COMPLETE)
    }

    private fun fillCompleted(summary: String, result: AdaptationCheck.Result?) {
        parsing.value = false
        completed.value = true
        restart.value = false
        improved.value = false
        attentionCount.value = 0
        attentionFeatures.value = emptyList()
        initializationFailed.value = false
        issues.value = result?.issues.orEmpty()
        body.value = result?.body() ?: "适配已完成，已就绪功能可继续使用。"
        facts.value = result?.facts() ?: AdaptationFacts(
                listOf(
                        AdaptationFacts.Row("适配方式", summary),
                        AdaptationFacts.Row("生效时机", "本次启动已生效")
                )
        )
        status.value = ""
    }

    /**
     * @param report 本次适配检查的内容（多行文本，由 [AdaptationCheck] 生成）
     * @param reportFacts 正文的逐行事实，为空时展示 [report] 整文本
     * @param detail 逐条问题，与正文一起展示，并一起写进「复制诊断」
     * @param needsRestart 这一轮是否需要重启宿主才生效
     * @return 是否真的挂上了弹窗；false 时调用方会把报告留着下次再弹
     */
    fun show(
            activity: Activity,
            report: String,
            reportFacts: AdaptationFacts = AdaptationFacts.EMPTY,
            detail: List<AdaptationIssue> = emptyList(),
            needsRestart: Boolean = false,
            attention: Int = detail.count { !it.expected },
            features: List<String> = emptyList()
    ): Boolean {
        val startedAt = SystemClock.elapsedRealtime()
        if (hasForegroundUi() || current != null) return false
        val mount = OverlayMount.create(activity) ?: return false
        closeCurrent()
        waitingParse = false
        ticket++
        dismissedByUser = false
        parsing.value = false
        parseDialog.value = false
        completed.value = false
        restart.value = needsRestart
        improved.value = "recovered" in PendingRestartState.pending.reasons
        issues.value = detail
        attentionCount.value = attention
        attentionFeatures.value = features
        initializationFailed.value = detail.any { it.id == "initialization" }
        restarting.value = false
        body.value = report
        facts.value = reportFacts
        status.value = ""
        recheckStarted = false
        mount.attach()
        current = mount
        dialogVisible.value = true
        XLog.i(TAG, "弹窗容器挂载完成，耗时 ${SystemClock.elapsedRealtime() - startedAt}ms")
        // 首次组合要加载 Compose 运行时与主题，等主线程空下来再做，别和宿主的启动任务互相拖帧。
        shownAt = startedAt
        whenIdle {
            if (current !== mount) return@whenIdle
            val composeAt = SystemClock.elapsedRealtime()
            mount.setThemedContent(activity) { DialogContent(activity, mount) }
            XLog.i(TAG, "弹窗内容提交完成，耗时 ${SystemClock.elapsedRealtime() - composeAt}ms")
        }
        return true
    }

    /** 是否已有弹窗挂在宿主页面上。 */
    fun isShowing(): Boolean = current != null

    internal fun hasForegroundUi(): Boolean = SettingsOverlay.isShowing() ||
            MessageEditOverlay.isShowing() || SnsFakeOverlay.isShowing() || XChoiceOverlay.isShowing() || AiResultOverlay.isShowing()

    /** 弹窗是否是用户自己关掉的（点按钮 / 返回键）。 */
    fun wasDismissedByUser(): Boolean = dismissedByUser

    /**
     * 用户点了「立即重启」：窗口跟着进程一起消失，不算「页面失效」。
     *
     * <p>置位后 [com.x.diagnostics.AdaptationCheck] 的收尾检查不会再把这轮报告写回 SP，
     * 否则宿主重启回来会发现待展示报告还在，于是把同一份结论又弹一遍。</p>
     */
    fun markRestarting() {
        dismissedByUser = true
    }

    /**
     * 弹窗是否还挂在指定页面的窗口上。
     *
     * <p>宿主切页或重建窗口后 decorView 换了一个，之前的 root 等于已经消失，
     * 调用方要据此决定是否把报告写回去重弹。</p>
     */
    fun isAttachedTo(activity: Activity): Boolean = current?.isAttachedTo(activity) ?: false

    internal fun hostActivity(): Activity? = current?.activity

    /**
     * 窗口是否已经不在前台页面上。
     *
     * <p>宿主换页会把窗口一起带走，但容器仍挂在旧 decorView 上，只看 parent 判不出来，
     * 得比对当前前台页面。</p>
     */
    private fun isLost(mount: OverlayMount): Boolean {
        if (mount.activity.isFinishing || mount.activity.isDestroyed || !mount.isAttachedTo(mount.activity)) {
            return true
        }
        // 取不到前台页面时不能判丢：宿主正在切页不代表窗口已经失效，判丢会让结论白丢一次。
        val host = XActivity.current() ?: return false
        return !mount.isAttachedTo(host)
    }

    /**
     * 主线程空下来再执行：冷启动期宿主还在忙着建界面，这时插入 Compose 首次组合会被拖成一段长卡顿。
     *
     * <p>最多等 [IDLE_WAIT_MS]，等不到就直接执行，弹窗晚一点出来无碍。</p>
     */
    private fun whenIdle(action: Runnable) {
        val queue = Looper.getMainLooper().queue
        val fired = AtomicBoolean(false)
        val idle = object : MessageQueue.IdleHandler {
            override fun queueIdle(): Boolean {
                if (fired.compareAndSet(false, true)) {
                    queue.removeIdleHandler(this)
                    action.run()
                }
                return false
            }
        }
        queue.addIdleHandler(idle)
        main.postDelayed({
            if (fired.compareAndSet(false, true)) {
                queue.removeIdleHandler(idle)
                action.run()
            }
        }, IDLE_WAIT_MS)
    }

    /** 主动关掉弹窗，供宿主页面失效时回收。 */
    fun close() {
        closeCurrent()
    }

    private fun attachParsing(token: Int) {
        if (token != ticket || !waitingParse) return
        current?.let { mount ->
            if (isLost(mount)) {
                current = null
                mount.detach()
                XLog.i(TAG, "解析页面已切换，等待新的前台窗口")
            } else {
                main.postDelayed({ attachParsing(token) }, RETRY_INTERVAL_MS)
                return
            }
        }
        val activity = XActivity.current()
        if (activity != null && AdaptationCheck.canHost(activity) && !hasForegroundUi()) {
            val mount = OverlayMount.create(activity)
            if (mount != null) {
                parsing.value = true
                parseDialog.value = true
                completed.value = false
                progressState.value = progressQueue.latest()
                restart.value = false
                improved.value = false
                issues.value = emptyList()
                attentionCount.value = 0
                attentionFeatures.value = emptyList()
                initializationFailed.value = false
                restarting.value = false
                body.value = ""
                facts.value = AdaptationFacts.EMPTY
                status.value = ""
                dismissedByUser = false
                current = mount
                dialogVisible.value = true
                recheckStarted = false
                val startedAt = SystemClock.elapsedRealtime()
                shownAt = startedAt
                mount.attach()
                XLog.i(TAG, "进度窗容器挂载完成，耗时 ${SystemClock.elapsedRealtime() - startedAt}ms")
                whenIdle {
                    if (current !== mount) return@whenIdle
                    val composeAt = SystemClock.elapsedRealtime()
                    mount.setThemedContent(activity) { DialogContent(activity, mount) }
                    XLog.i(
                            TAG,
                            "进度窗内容提交完成，耗时 ${SystemClock.elapsedRealtime() - composeAt}ms"
                    )
                }
                XLog.i(TAG, "解析进度窗已显示，挂载页面：" + activity.javaClass.name)
            }
        }
        main.postDelayed({ attachParsing(token) }, RETRY_INTERVAL_MS)
    }

    /** 收起解析窗：解析不受影响，结论出来时再弹一次。 */
    private fun dismissParsing(mount: OverlayMount) {
        if (current !== mount || !dialogVisible.value) return
        finishAction = null
        dialogVisible.value = false
        waitingParse = false
        ticket++
        progressQueue.stop()
        XLog.i(TAG, "解析进度窗已收起，解析继续")
        afterDismiss = { AdaptationCheck.retryPending() }
    }

    private fun startRecheck(mount: OverlayMount) {
        if (current !== mount || !dialogVisible.value || recheckStarted) return
        recheckStarted = true
        val activity = mount.activity
        AdaptationCheck.recheckAsync { result ->
            // 正文与事实的拼接留在后台，主线程只赋值，弹窗动画期间不额外掉帧。
            val updated = result.result
            val bodyText = updated?.body()
            val factRows = updated?.facts()
            val issueList = updated?.issues
            val attention = updated?.attentionFeatureCount ?: 0
            val titles = updated?.affectedFeatureTitles.orEmpty()
            val initFailed = issueList?.any { it.id == "initialization" } == true
            activity.runOnUiThread {
                if (current !== mount || !dialogVisible.value) return@runOnUiThread
                if (result.ran) {
                    status.value = result.text
                    if (updated != null) {
                        restart.value = result.needsRestart
                        improved.value = result.improved
                        bodyText?.let { body.value = it }
                        factRows?.let { facts.value = it }
                        issueList?.let { issues.value = it }
                        attentionCount.value = attention
                        attentionFeatures.value = titles
                        initializationFailed.value = initFailed
                        completed.value = !updated.requiresAttention && !restart.value && !result.improved
                    }
                } else {
                    status.value = "实时重查未执行，以上是启动时的结果"
                }
            }
        }
    }

    private fun dismiss(
            mount: OverlayMount,
            resumePending: Boolean = true,
            after: (() -> Unit)? = null
    ) {
        if (current !== mount || !dialogVisible.value || restarting.value) return
        dialogVisible.value = false
        dismissedByUser = true
        AdaptationCheck.acknowledgeReport()
        afterDismiss = {
            after?.invoke()
            if (resumePending) AdaptationCheck.retryPending()
        }
    }

    private fun finishDismiss(mount: OverlayMount) {
        if (current !== mount || dialogVisible.value) return
        mount.postAfterDetach {
            if (current !== mount || dialogVisible.value) return@postAfterDetach
            current = null
            val next = afterDismiss
            afterDismiss = null
            issues.value = emptyList()
            mount.detach()
            next?.invoke()
        }
    }

    private fun closeCurrent() {
        finishAction = null
        val mount = current ?: return
        current = null
        dialogVisible.value = false
        afterDismiss = null
        recheckStarted = false
        parsing.value = false
        parseDialog.value = false
        issues.value = emptyList()
        mount.detach()
    }

    @Composable
    private fun DialogContent(activity: Activity, mount: OverlayMount) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            val start = shownAt
            if (start != 0L) {
                XLog.i(TAG, "弹窗首帧已渲染，距挂载 ${SystemClock.elapsedRealtime() - start}ms")
            }
        }
        LaunchedEffect(mount, parsing.value, completed.value) {
            if (!parsing.value && !completed.value && attentionCount.value > 0) {
                withFrameNanos { }
                delay(RECHECK_DELAY_MS)
                if (current === mount) startRecheck(mount)
            }
        }
        val title = when {
            parsing.value -> "正在适配"
            attentionCount.value > 0 -> "适配检查"
            restart.value || improved.value || completed.value -> "适配完成"
            else -> "适配检查"
        }
        WindowDialog(show = dialogVisible.value, title = title, onDismissRequest = {
            if (restarting.value) return@WindowDialog
            if (parsing.value) {
                if (progressState.value.phase != ParsePhase.COMPLETE) dismissParsing(mount)
            } else {
                dismiss(mount)
            }
        }, onDismissFinished = { finishDismiss(mount) }) {
            if (parseDialog.value) ParsingBody(activity, mount) else ReportBody(activity, mount)
        }
    }

    @Composable
    private fun ParsingBody(activity: Activity, mount: OverlayMount) {
        val progress = progressState.value
        val done = progress.done
        val total = progress.total
        val label = progress.label
        val latest by rememberUpdatedState(progress)
        val motion = remember(mount) { ParseProgressMotion() }
        var displayed by remember(mount) { mutableFloatStateOf(0f) }
        val percent by remember(mount) { derivedStateOf { (displayed * 100).toInt() } }
        LaunchedEffect(mount) {
            var previous = withFrameNanos { it }
            while (isActive) {
                val now = withFrameNanos { it }
                displayed = motion.advance(latest, (now - previous) / 1_000_000L)
                previous = now
                if (displayed >= 1f && latest.phase == ParsePhase.COMPLETE) {
                    withFrameNanos { }
                    delay(160L)
                    finishAction?.invoke()
                    break
                }
            }
        }
        val needsRestart = restart.value || improved.value
        val phaseText = when (progress.phase) {
            ParsePhase.PREPARING -> "正在准备适配环境"
            ParsePhase.INDEXING -> "正在建立索引"
            ParsePhase.RESOLVING -> if (total > 0) "已解析 $done / $total" else "正在定位目标"
            ParsePhase.INSTALLING -> "正在安装功能"
            ParsePhase.COMPLETE -> when {
                parsing.value -> "正在完成适配"
                attentionCount.value > 0 -> "部分功能待适配"
                improved.value -> "部分功能待重启生效"
                needsRestart -> "适配完成，建议重启"
                else -> "适配已完成"
            }
        }
        XDialogForm(
                contentSpacing = 12.dp,
                actions = {
                    if (status.value.isNotEmpty()) XDialogHint(status.value)
                    DialogActions(activity, mount)
                }
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                        modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                            text = when (progress.phase) {
                                ParsePhase.INDEXING -> "正在扫描宿主，完成后自动继续适配。"
                                ParsePhase.INSTALLING -> "目标已定位，正在安装功能并保存结果。"
                                ParsePhase.COMPLETE -> if (parsing.value) "正在整理适配结果。" else resultSummary()
                                else -> "正在检查当前版本，适配在后台进行。"
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            minLines = 2
                    )
                    LinearProgressIndicator(
                            progress = { displayed },
                            modifier = Modifier.fillMaxWidth(),
                            height = 6.dp
                    )
                    Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                                text = phaseText,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                        )
                        Text(
                                text = "$percent%",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(56.dp)
                        )
                    }
                    Text(
                            text = when (progress.phase) {
                                ParsePhase.RESOLVING -> label.ifBlank { "正在定位功能目标" }
                                ParsePhase.PREPARING -> "准备适配环境"
                                ParsePhase.INDEXING -> "建立宿主索引"
                                ParsePhase.INSTALLING -> "整理功能与适配结果"
                                ParsePhase.COMPLETE -> if (parsing.value) "正在收尾" else "完整适配记录可在诊断页查看"
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            minLines = 1,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    @Composable
    private fun ReportBody(activity: Activity, mount: OverlayMount) {
        XDialogForm(
                contentSpacing = 12.dp,
                actions = {
                    if (status.value.isNotEmpty()) {
                        XDialogHint(
                                text = status.value,
                                color = if (improved.value) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                                }
                        )
                    }
                    DialogActions(activity, mount)
                }
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                        modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                            text = summaryTitle(),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface
                    )
                    val names = attentionFeatures.value
                    if (names.isNotEmpty() && !initializationFailed.value) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            names.forEach { name ->
                                Text(
                                        text = "· $name",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    Text(
                            text = summaryHint(),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }

    /** 结论标题：只说功能数量，不再用目标条目数。 */
    private fun summaryTitle(): String = when {
        initializationFailed.value -> "适配未完成"
        attentionCount.value > 0 -> "${attentionCount.value} 个功能暂不可用"
        else -> "适配已完成"
    }

    /** 结论说明：受影响功能已在上面逐条列出，这里只补入口与重启提示。 */
    private fun summaryHint(): String = buildString {
        when {
            initializationFailed.value -> append("宿主适配没有跑完，可在诊断页查看原因。")
            attentionCount.value > 0 -> append("其余功能不受影响，完整明细见诊断页。")
            else -> append("已就绪功能可继续使用。")
        }
        if (improved.value) append("恢复的功能重启后生效。")
        else if (restart.value) append("适配晚于页面出现，建议重启，让已就绪功能从启动时完整加载。")
    }

    /** 解析完成阶段的一句话结论，正文与进度窗共用同一套口径。 */
    private fun resultSummary(): String = summaryTitle() + "。" + summaryHint()

    @Composable
    private fun DialogActions(activity: Activity, mount: OverlayMount) {
        val action = adaptationDialogAction(
                parsing = parsing.value,
                finishing = progressState.value.phase == ParsePhase.COMPLETE,
                needsRestart = restart.value || improved.value,
                requiresAttention = attentionCount.value > 0
        )
        when (action) {
            AdaptationDialogAction.BACKGROUND -> XDialogSingleAction("后台继续") { dismissParsing(mount) }
            AdaptationDialogAction.FINISHING -> XDialogSingleAction("正在完成适配", enabled = false) {}
            AdaptationDialogAction.RESTART -> XDialogActions(
                    primaryText = if (restarting.value) "正在重启" else "立即重启",
                    onPrimary = { if (current === mount) restartNow(activity, mount) },
                    onClose = { dismiss(mount) },
                    closeText = "稍后重启",
                    enabled = !restarting.value
            )
            AdaptationDialogAction.DIAGNOSTICS -> XDialogActions(
                    primaryText = "查看诊断",
                    onPrimary = { openSettings(activity, mount) },
                    onClose = { dismiss(mount) },
                    closeText = "我知道了"
            )
            AdaptationDialogAction.DONE -> XDialogSingleAction("完成") { dismiss(mount) }
        }
    }

    private fun restartNow(activity: Activity, mount: OverlayMount) {
        if (current !== mount || restarting.value) return
        restarting.value = true
        AdaptationCheck.requestRestart(activity) { reason ->
            if (current === mount) {
                restarting.value = false
                status.value = reason
            }
        }
    }

    private fun openSettings(activity: Activity, mount: OverlayMount) {
        if (current !== mount || restarting.value) return
        dismiss(mount, resumePending = false) {
            // 隔一帧再挂设置页：同一帧里 detach 一个 ComposeView、再 attach 另一个，
            // 新页面的触摸节点可能没注册上。
            mount.postAfterDetach { SettingsOverlay.showDiagnostics(activity) }
        }
    }

}
