package com.x.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.x.ai.AiUsageStore
import com.x.ai.AiStore
import com.x.ai.AiCall
import com.x.ai.AiOptions
import com.x.ai.AiTask
import com.x.ai.AiCapability
import com.x.ai.AiModel
import com.x.ai.AiModelRoute
import com.x.ai.AiProviderKind
import com.x.ai.AiProviderProfile
import com.x.ai.AiProviderRouter
import com.x.ai.AiProviderSettings
import com.x.ui.components.XDialogActions
import com.x.ui.components.XDialogForm
import com.x.ui.components.XDialogSingleAction
import com.x.ui.components.XProgressCard
import top.yukonga.miuix.kmp.window.WindowDialog

internal enum class AiConnectionKind(val title: String) { MODELS("获取模型"), TEST("测试连接") }
internal class AiConnectionRequest(val kind: AiConnectionKind, val options: AiOptions,
                                   val profileId: String = "default", val profileName: String = "默认接口",
                                   val providerKind: AiProviderKind = AiProviderKind.OPENAI_COMPATIBLE)

/** 模型获取与连接测试的连续状态弹窗。 */
@Composable
internal fun AiConnectionDialog(
        show: Boolean, request: AiConnectionRequest,
        onSelect: (String) -> Unit,
        onDismiss: () -> Unit, onDismissFinished: () -> Unit,
        persist: Boolean = true,
        onProfilesUpdated: (List<AiProviderProfile>) -> Unit = {},
        onModelsLoaded: (List<String>) -> Unit = {},
        onConnectionTested: () -> Unit = {},
        execute: (AiCall, AiConnectionRequest) -> List<String> = { call, action ->
            val router = AiProviderRouter()
            val settings = AiProviderSettings(action.options.address, action.options.key, action.options.format, action.options.userAgent)
            if (action.kind == AiConnectionKind.MODELS) router.models(action.providerKind, call, settings).map { it.id }
            else {
                val model = AiModel(action.options.model)
                val profile = AiProviderProfile(action.profileId, action.profileName, action.providerKind, settings, listOf(model), model.id)
                router.generate(profile, AiModelRoute(profile.id, model.id), AiCapability.CHAT, call,
                        AiTask.READ, "连接测试：请只回复 OK。")
                emptyList()
            }
        }
) {
    val context = LocalContext.current
    val operation = remember { AiUiOperation() }
    var completed by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    var models by remember { mutableStateOf(emptyList<String>()) }
    val requesting = !completed && failure.isBlank()
    val load by rememberUpdatedState(execute)
    fun close() { operation.cancel(); onDismiss() }
    fun begin() {
        completed = false; failure = ""
        val usage = AiUsageStore(context)
        val call = AiCall(recordRequest = usage::recordRequest, recordUsage = { usage.record(it) })
        operation.run(request.kind.title, call, {
            val ids = load(call, request)
            val profiles = if (!persist) emptyList() else {
                val store = AiStore(context)
                call.check()
                if (request.kind == AiConnectionKind.MODELS) {
                    val catalog = store.mergeModels(request.profileId, ids, request.providerKind)
                    store.saveProfile(request.profileId, request.profileName, request.options, catalog, request.providerKind)
                } else store.markModelTested(request.profileId, request.options.model, setOf(AiCapability.CHAT))
                store.profiles()
            }
            ids to profiles
        }) { result ->
            result.onSuccess {
                models = it.first; completed = true
                if (request.kind == AiConnectionKind.MODELS) onModelsLoaded(it.first)
                if (request.kind == AiConnectionKind.TEST) onConnectionTested()
                if (persist) onProfilesUpdated(it.second)
            }.onFailure { failure = it.message?.takeIf(String::isNotBlank) ?: "请求失败" }
        }
    }
    LaunchedEffect(Unit) { if (show) begin() }
    LaunchedEffect(show) { if (!show) operation.cancel() }
    DisposableEffect(Unit) { onDispose { operation.cancel() } }
    WindowDialog(show = show, title = if (completed && request.kind == AiConnectionKind.MODELS) "选择模型" else request.kind.title,
            onDismissRequest = { if (!requesting) close() }, onDismissFinished = onDismissFinished) {
        if (completed && request.kind == AiConnectionKind.MODELS) {
            XSelectionContent(models.map { XChoiceOverlay.Choice(it, it) }, setOf(request.options.model),
                    onSelect = { it.firstOrNull()?.let(onSelect) }, onDismiss = ::close)
        } else XDialogForm(actions = {
            when {
                requesting -> XDialogSingleAction("取消", onClick = ::close)
                failure.isNotBlank() -> XDialogActions("重试", onPrimary = ::begin, onClose = ::close, closeText = "返回")
                else -> XDialogSingleAction("完成", onClick = ::close)
            }
        }) {
            when {
                requesting -> XProgressCard(if (request.kind == AiConnectionKind.MODELS) "正在读取模型列表" else "正在验证模型生成能力",
                        description = if (request.kind == AiConnectionKind.MODELS) "正在连接已配置的服务。" else "${request.options.model} · ${request.options.format.title}")
                failure.isNotBlank() -> AiSupportingText(failure)
                completed -> AiSupportingText("连接成功，当前模型可用。")
            }
        }
    }
}
