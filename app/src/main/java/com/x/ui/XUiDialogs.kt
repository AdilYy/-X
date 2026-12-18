package com.x.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import com.x.ui.components.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

/** 设置页面共用的编辑、名单选择与说明对话框。 */
internal class XUiDialogs {
    private sealed interface Request {
        data class Editor(val title: String, val value: String, val hint: String, val limit: Int,
                          val multiline: Boolean, val secret: Boolean, val description: String,
                          val validate: (String) -> String?, val supportingText: (String) -> String?,
                          val keyboardType: KeyboardType,
                          val done: (String) -> Unit) : Request
        data class Selection(val title: String, val choices: List<XChoiceOverlay.Choice>, val selected: Set<String>,
                             val multiple: Boolean, val searchable: Boolean, val limit: Int, val done: (Set<String>) -> Unit) : Request
        data class Information(val title: String, val text: String, val copyable: Boolean = false) : Request
    }
    private var request by mutableStateOf<Request?>(null)
    private var visible by mutableStateOf(false)
    private fun open(value: Request) { if (request == null) { request = value; visible = true } }

    fun edit(title: String, value: String, hint: String = "", limit: Int = Int.MAX_VALUE, multiline: Boolean = false,
             secret: Boolean = false, description: String = "", validate: (String) -> String? = { null },
             supportingText: (String) -> String? = { null }, keyboardType: KeyboardType = KeyboardType.Text, done: (String) -> Unit) =
            open(Request.Editor(title, value, hint, limit, multiline, secret, description, validate, supportingText, keyboardType, done))
    fun choose(title: String, choices: List<XChoiceOverlay.Choice>, selected: String, searchable: Boolean = true, done: (String) -> Unit) =
            open(Request.Selection(title, choices, setOf(selected), false, searchable, 1) { it.firstOrNull()?.let(done) })
    fun recipients(choices: List<XChoiceOverlay.Choice>, selected: Set<String>, done: (Set<String>) -> Unit) =
            selectMany("回复对象", choices, selected, Int.MAX_VALUE, done)
    fun selectMany(title: String, choices: List<XChoiceOverlay.Choice>, selected: Set<String>, limit: Int = Int.MAX_VALUE,
                   done: (Set<String>) -> Unit) = open(Request.Selection(title, choices, selected, true, true, limit, done))
    fun information(title: String, text: String, copyable: Boolean = false) =
            open(Request.Information(title, text, copyable))

    @Composable
    fun Render() {
        val context = LocalContext.current
        val current = request ?: return
        val close = { visible = false }
        val finished = { if (request === current && !visible) request = null }
        key(current) {
            when (current) {
                is Request.Selection -> XSelectionDialog(visible, current.title, current.choices, current.selected,
                        multiple = current.multiple, searchable = current.searchable, limit = current.limit, onSelect = current.done,
                        onDismiss = close, onDismissFinished = finished)
                is Request.Information -> WindowDialog(show = visible, title = current.title, onDismissRequest = close, onDismissFinished = finished) {
                    XDialogForm(actions = {
                        if (current.copyable) {
                            XDialogActions(
                                    primaryText = "知道了",
                                    onPrimary = close,
                                    onClose = { copyText(context, current.title, current.text, "已复制") },
                                    closeText = "复制详情"
                            )
                        } else {
                            XDialogSingleAction("知道了", onClick = close)
                        }
                    }) { SupportingText(current.text) }
                }
                is Request.Editor -> XEditorDialog(show = visible, title = current.title, initialValue = current.value,
                        placeholder = current.hint, limit = current.limit, multiline = current.multiline, secret = current.secret,
                        validate = current.validate, description = current.description, supportingText = current.supportingText, keyboardType = current.keyboardType,
                        onConfirm = { if (visible && request === current) current.done(it) },
                        onDismiss = close, onDismissFinished = finished)
            }
        }
    }
}

/** 设置页的辅助说明。 */
@Composable
internal fun SupportingText(value: String, modifier: Modifier = Modifier) {
    if (value.isNotBlank()) Text(value, modifier = modifier.fillMaxWidth(), style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

internal class UiCancellation(private val action: () -> Unit = {}) {
    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) action()
    }

    fun isCancelled(): Boolean = cancelled.get()
}

private object UiWork {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newCachedThreadPool { task ->
        Thread(task, "X-Settings").apply { isDaemon = true }
    }

    fun <T> run(block: () -> T, callback: (Result<T>) -> Unit): UiCancellation {
        val active = AtomicBoolean(true)
        var future: Future<*>? = null
        future = worker.submit {
            val result = runCatching(block)
            main.post {
                if (active.get()) callback(result)
            }
        }
        return UiCancellation {
            active.set(false)
            future?.cancel(true)
        }
    }
}

/** 页面异步操作的取消与迟到回调隔离。 */
internal class UiOperation {
    var label by mutableStateOf("")
        private set
    val busy: Boolean get() = label.isNotEmpty()
    private var revision = 0
    private var job: UiCancellation? = null
    fun cancel() { revision++; job?.cancel(); job = null; label = "" }

    fun <T> run(label: String, block: () -> T, done: (Result<T>) -> Unit) =
            start(label, { callback -> UiWork.run(block, callback) }, done)

    fun <T> start(label: String, submit: ((Result<T>) -> Unit) -> UiCancellation, done: (Result<T>) -> Unit) {
        cancel()
        val token = revision
        this.label = label
        try {
            val started = submit { result ->
                if (token == revision) { revision++; this.label = ""; job = null; done(result) }
            }
            if (token == revision && busy) job = started else started.cancel()
        } catch (error: Exception) {
            if (token == revision) { this.label = ""; done(Result.failure(error)) }
        }
    }
}
