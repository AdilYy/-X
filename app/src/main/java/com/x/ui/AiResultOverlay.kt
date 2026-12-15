package com.x.ui

import android.app.Activity
import androidx.compose.runtime.*
import com.x.ai.*

/** 聊天中的AI对话框宿主。 */
internal object AiResultOverlay {
    private class Session(val mount: OverlayMount) {
        var show by mutableStateOf(true)
        var conversation by mutableStateOf<AiConversationState?>(null)
        var error by mutableStateOf("")
        var loading: AiCancellation? = null
        var next: (() -> Unit)? = null
    }
    private var current: Session? = null
    internal fun isShowing(): Boolean = current != null

    fun show(activity: Activity, task: AiTask, talker: String, text: String?) = open(activity, task, talker, text)
    fun showActions(activity: Activity, talker: String) = open(activity, null, talker, null)

    private fun open(activity: Activity, task: AiTask?, talker: String, text: String?) {
        current?.let { it.next = { open(activity, task, talker, text) }; it.show = false; return }
        if (activity.isFinishing || activity.isDestroyed) return
        val mount = OverlayMount.create(activity) ?: return
        val session = Session(mount)
        current = session
        val service = AiRuntime.current
        val owner = service?.account().orEmpty()
        val apiEnabled = com.x.feature.wechat.ApiMediaRuntime.current?.enabled() == true
        mount.attach()
        session.loading = service?.conversation(talker) { response ->
            if (current === session && session.show) response.onSuccess { session.conversation = it }
                    .onFailure { session.error = it.message ?: "会话名称暂时无法读取，请稍后重试" }
        }
        mount.setThemedContent(activity) {
            val info = session.conversation
            AiConversationDialog(show = session.show, initialTask = task,
                    conversation = info?.name ?: session.error.ifBlank {
                        when {
                            service != null -> "正在读取会话…"
                            apiEnabled -> talker
                            else -> "AI 通道未就绪"
                        }
                    },
                    summaryEnabled = info?.allowed == true && service?.enabled(AiTask.SUMMARY) == true,
                    replyEnabled = info?.allowed == true && service?.enabled(AiTask.REPLY) == true,
                    replySelected = info?.replySelected == true,
                    group = AiText.groupChat(talker),
                    observe = { callback -> service?.observeReplies(owner) { callback(it[talker]) } ?: AiCancellation {} },
                    generate = { selectedTask, range, progress, stream, callback ->
                        if (service == null || service.account() != owner) {
                            callback(Result.failure(IllegalStateException("账号或 AI 通道已变化，请重新打开")))
                            AiCancellation {}
                        } else {
                            var stats: AiSummaryStats? = null
                            service.generate(selectedTask, talker, text, range, progress = progress, stream = stream,
                                    statistics = { stats = it }) { response -> callback(response.map { AiSummaryResult(it, stats) }) }
                        }
                    },
                    send = { body, callback ->
                        service?.sendResult(owner, talker, body, callback) ?: run {
                            callback(Result.failure(IllegalStateException("AI 通道未就绪"))); AiCancellation {}
                        }
                    },
                    sendText = { body, callback ->
                        service?.sendText(owner, talker, body, null, callback) ?: run {
                            callback(Result.failure(IllegalStateException("AI 通道未就绪"))); AiCancellation {}
                        }
                    },
                     sendImage = { image, callback ->
                        service?.sendImageResult(owner, talker, activity, image, callback) ?: run {
                            callback(Result.failure(IllegalStateException("AI 通道未就绪"))); AiCancellation {}
                         }
                     },
                     clearReplyContext = { callback ->
                         service?.clearReplyContext(owner, talker, callback) ?: run {
                             callback(Result.failure(IllegalStateException("AI 通道未就绪"))); AiCancellation {}
                         }
                     },
                    toggleReply = { selected, callback ->
                        service?.setReplySelected(owner, talker, selected, callback) ?: run {
                            callback(Result.failure(IllegalStateException("AI 通道未就绪"))); AiCancellation {}
                        }
                    },
                    conversationReady = info != null && (task == AiTask.READ || info.allowed),
                    talker = talker,
                    apiEnabled = apiEnabled,
                    onDismiss = { session.loading?.cancel(); session.show = false }, onDismissFinished = {
                        if (current === session && !session.show) {
                            mount.postAfterDetach {
                                if (current === session) current = null
                                mount.detach()
                                if (!activity.isFinishing && !activity.isDestroyed) session.next?.invoke()
                                com.x.diagnostics.AdaptationCheck.retryPending()
                            }
                        }
                    })
        }
    }
}
