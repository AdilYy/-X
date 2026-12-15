package com.x.ui

import android.annotation.SuppressLint
import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.x.config.XSettings
import com.x.ui.components.XChip
import com.x.ui.components.XDialogActions
import com.x.ui.components.XDialogForm
import com.x.ui.components.XDialogHint
import com.x.ui.components.XDialogSummary
import com.x.ui.components.XFieldLabel
import com.x.ui.components.XLabeledInput
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

object SnsFakeOverlay {

    private class Session(val mount: OverlayMount) {
        var visible by mutableStateOf(true)
        var next: (() -> Unit)? = null
    }

    fun interface CommentCallback {
        fun onConfirm(names: String, contents: String): Boolean
    }

    fun interface LikeCallback {
        fun onGenerate(count: Int)
    }

    fun interface ClearCallback {
        fun onClear()
    }

    @SuppressLint("StaticFieldLeak")
    @Volatile
    private var current: Session? = null

    internal fun isShowing(): Boolean = current != null

    @JvmStatic
    fun showComment(
        activity: Activity,
        existing: String,
        clearable: Boolean,
        onConfirm: CommentCallback,
        onClear: ClearCallback
    ) {
        open(activity) { session, close, active ->
            CommentContent(
                show = session.visible,
                existing = existing,
                clearable = clearable,
                onConfirm = CommentCallback { names, contents -> active() && onConfirm.onConfirm(names, contents) },
                onClear = ClearCallback { if (active()) onClear.onClear() },
                onClose = close,
                onDismissFinished = { finish(session) }
            )
        }
    }

    @JvmStatic
    fun showLike(
        activity: Activity,
        existing: String,
        clearable: Boolean,
        initialCount: Int,
        onGenerate: LikeCallback,
        onClear: ClearCallback
    ) {
        open(activity) { session, close, active ->
            LikeContent(
                show = session.visible,
                existing = existing,
                clearable = clearable,
                initialCount = initialCount,
                onGenerate = LikeCallback { if (active()) onGenerate.onGenerate(it) },
                onClear = ClearCallback { if (active()) onClear.onClear() },
                onClose = close,
                onDismissFinished = { finish(session) }
            )
        }
    }

    private fun open(activity: Activity, content: @Composable (Session, close: () -> Unit, active: () -> Boolean) -> Unit) {
        current?.let { previous -> previous.next = { open(activity, content) }; previous.visible = false; return }
        val mount = OverlayMount.create(activity) ?: return
        val session = Session(mount)
        mount.attach()
        current = session
        mount.setThemedContent(activity) {
            content(session, { session.visible = false }) { current === session && session.visible }
        }
    }

    private fun finish(session: Session) {
        if (current !== session || session.visible) return
        session.mount.postAfterDetach {
            if (current !== session || session.visible) return@postAfterDetach
            current = null
            session.mount.detach()
            session.next?.invoke()
            com.x.diagnostics.AdaptationCheck.retryPending()
        }
    }

    @Composable
    private fun CommentContent(
        show: Boolean,
        existing: String,
        clearable: Boolean,
        onConfirm: CommentCallback,
        onClear: ClearCallback,
        onClose: () -> Unit,
        onDismissFinished: () -> Unit
    ) {
        var names by remember { mutableStateOf("") }
        var contents by remember { mutableStateOf("") }
        var confirmingClear by remember { mutableStateOf(false) }

        WindowDialog(show = show, title = if (confirmingClear) "清空本条伪评论" else "伪评论",
                onDismissRequest = { if (confirmingClear) confirmingClear = false else onClose() }, onDismissFinished = onDismissFinished) {
            if (confirmingClear) ClearForm("伪评论", onClose = { confirmingClear = false }) { onClear.onClear(); onClose() }
            else
            XDialogForm(
                contentSpacing = 12.dp,
                actions = {
                    XDialogActions(
                        primaryText = "添加",
                        onPrimary = { if (onConfirm.onConfirm(names, contents)) onClose() },
                        onClose = onClose,
                        secondaryText = if (clearable) "清空本条" else null,
                        onSecondary = { confirmingClear = true }
                    )
                }
            ) {
                XDialogSummary(existing)
                XLabeledInput(
                    label = "评论人昵称",
                    value = names,
                    onValueChange = { names = it },
                    placeholder = "每行一个，留空就随机",
                    minLines = 2
                )
                XLabeledInput(
                    label = "评论内容",
                    value = contents,
                    onValueChange = { contents = it },
                    placeholder = "每行一条，第几行就配上面第几个昵称",
                    minLines = 3
                )
                XDialogHint(
                    text = "例：昵称「张伟」「小布」，评论「点赞」「哈哈」",
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
    }

    @Composable
    private fun LikeContent(
        show: Boolean,
        existing: String,
        clearable: Boolean,
        initialCount: Int,
        onGenerate: LikeCallback,
        onClear: ClearCallback,
        onClose: () -> Unit,
        onDismissFinished: () -> Unit
    ) {
        val options = XSettings.SNS_FAKE_LIKE_COUNTS
        var count by remember { mutableIntStateOf(initialCount.takeIf { it in options } ?: options.first()) }
        var confirmingClear by remember { mutableStateOf(false) }

        WindowDialog(show = show, title = if (confirmingClear) "清空本条伪点赞" else "伪集赞",
                onDismissRequest = { if (confirmingClear) confirmingClear = false else onClose() }, onDismissFinished = onDismissFinished) {
            if (confirmingClear) ClearForm("伪点赞", onClose = { confirmingClear = false }) { onClear.onClear(); onClose() }
            else
            XDialogForm(
                contentSpacing = 12.dp,
                actions = {
                    XDialogActions(
                        primaryText = "随机生成",
                        onPrimary = {
                            onGenerate.onGenerate(count)
                            onClose()
                        },
                        onClose = onClose,
                        secondaryText = if (clearable) "清空本条" else null,
                        onSecondary = { confirmingClear = true }
                    )
                }
            ) {
                XDialogSummary(existing)
                Column(modifier = Modifier.fillMaxWidth()) {
                    XFieldLabel("点赞人数")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        options.forEach { option ->
                            XChip(
                                onClick = { count = option },
                                selected = option == count
                            ) {
                                Text(
                                    text = "$option 人",
                                    style = MiuixTheme.textStyles.footnote1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ClearForm(label: String, onClose: () -> Unit, onConfirm: () -> Unit) {
        XDialogForm(actions = {
            XDialogActions("清空", onConfirm, onClose = onClose, closeText = "返回")
        }) {
            XDialogHint("只清空这条动态的$label，不影响真实互动或其他动态。")
        }
    }
}
