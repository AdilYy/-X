package com.x.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.x.ui.XIcons
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/** 带独立草稿、变量插入与密钥显隐的设置编辑器。 */
@Composable
internal fun XEditorDialog(
        show: Boolean, title: String, initialValue: String, placeholder: String = "",
        description: String = "", limit: Int = Int.MAX_VALUE, multiline: Boolean = false,
        secret: Boolean = false, keyboardType: KeyboardType = KeyboardType.Text,
        inputTransformation: InputTransformation? = null, variables: List<XTemplateVariable> = emptyList(),
        validate: (String) -> String? = { null },
        trailingIcon: (@Composable () -> Unit)? = null,
        supportingText: (String) -> String? = { null },
        onConfirm: (String) -> Unit, onDismiss: () -> Unit, onDismissFinished: () -> Unit
) {
    val input = rememberTextFieldState(initialValue, TextRange(initialValue.length))
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var showSecret by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun close() { keyboard?.hide(); onDismiss() }
    WindowDialog(show = show, title = title, onDismissRequest = ::close, onDismissFinished = onDismissFinished) {
        LaunchedEffect(show) {
            if (!show) return@LaunchedEffect
            withFrameNanos { }
            focus.requestFocus()
            delay(120)
            keyboard?.show()
        }
        XDialogForm(actionsSpacing = 16.dp, actions = {
            XDialogActions("确定", onPrimary = {
                if (show) {
                    val value = input.text.toString()
                    val failure = if (value.length > limit) "最多输入 $limit 个字符" else validate(value)
                    if (failure != null) error = failure else { onConfirm(value); close() }
                }
            }, onClose = ::close)
        }) {
            TextField(state = input, label = placeholder, useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    lineLimits = if (multiline) TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8) else TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
                    inputTransformation = inputTransformation,
                    outputTransformation = if (secret && !showSecret) OutputTransformation { replace(0, length, "•".repeat(length)) } else null,
                    trailingIcon = trailingIcon ?: if (secret) {
                        { IconButton(onClick = { showSecret = !showSecret }) {
                            Icon(if (showSecret) XIcons.Hide else XIcons.Show, if (showSecret) "隐藏密钥" else "显示密钥")
                        } }
                    } else null)
            if (variables.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                variables.forEach { variable ->
                    XVariableChip(label = variable.label, onClick = {
                        input.edit {
                            val start = selection.min
                            replace(start, selection.max, variable.token)
                            selection = TextRange(start + variable.token.length)
                        }
                        focus.requestFocus()
                    })
                }
            }
            if (description.isNotBlank()) XDialogHint(description)
            supportingText(input.text.toString())?.let { XDialogHint(it) }
            if (error.isNotEmpty()) XDialogHint(error, color = MiuixTheme.colorScheme.error)
            XDialogHint("返回页面后保存生效")
        }
    }
}
