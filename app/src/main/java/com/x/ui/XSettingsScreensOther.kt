package com.x.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.feature.wechat.StepQuietWindow
import com.x.feature.wechat.WeChatStepFeature
import com.x.feature.wechat.WeChatStepMath
import com.x.feature.wechat.WeChatStepRuntime
import com.x.feature.wechat.AiChatSettings
import com.x.feature.wechat.AiChatSettingsStore
import com.x.feature.wechat.AiChatRuntimeStatus
import com.x.feature.wechat.AiChatApi
import com.x.feature.wechat.AiChatRepositoryImport
import com.x.feature.wechat.KeepAliveRootAccess
import com.x.feature.wechat.KeepAliveRuntime
import com.x.feature.wechat.AiChatExternalApi
import com.x.feature.wechat.AiChatExternalApiSupport
import com.x.feature.wechat.AiChatSixtySeconds
import com.x.feature.wechat.AiChatSkillImport
import com.x.feature.wechat.AiChatSkill
import com.x.feature.wechat.AiChatRepository
import com.x.feature.wechat.HostConversation
import com.x.feature.wechat.HostWriteRuntime
import com.x.host.SelfAccount
import com.x.ui.components.XDialogActions
import com.x.ui.components.XDialogForm
import com.x.ui.components.XDialogHint
import com.x.ui.components.XDropdownRow
import com.x.ui.components.XInfoRow
import com.x.ui.components.XPage
import com.x.ui.components.XSliderRow
import com.x.ui.components.XSwitchRow
import com.x.ui.components.XTextFieldRow
import com.x.ui.components.XTextRow
import com.x.ui.components.XArrowRow
import com.x.ui.components.XBottomBar
import com.x.ui.components.XHelpContent
import com.x.ui.components.XTimePicker
import com.x.ui.components.group
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.window.WindowDialog
import org.json.JSONArray

/** 群员头衔显示选项。 */
@Composable
internal fun WeChatKeepAliveDetailScreen(
        tools: ToolsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateFlag: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by rememberSaveable(feature.id) { mutableStateOf(feature.enabled) }
    var foreground by rememberSaveable(feature.id, tools.keepAliveForeground) { mutableStateOf(tools.keepAliveForeground) }
    var wakeLock by rememberSaveable(feature.id, tools.keepAliveWakeLock) { mutableStateOf(tools.keepAliveWakeLock) }
    var watchdog by rememberSaveable(feature.id, tools.keepAliveWatchdog) { mutableStateOf(tools.keepAliveWatchdog) }
    var heartbeat by rememberSaveable(feature.id, tools.keepAliveHeartbeat) { mutableStateOf(tools.keepAliveHeartbeat) }
    var rootDoze by rememberSaveable(feature.id, tools.keepAliveRootDoze) { mutableStateOf(tools.keepAliveRootDoze) }
    var rootAppOps by rememberSaveable(feature.id, tools.keepAliveRootAppOps) { mutableStateOf(tools.keepAliveRootAppOps) }
    var rootGranted by remember { mutableStateOf(false) }
    var rootChecking by remember { mutableStateOf(false) }
    var rootStatus by remember { mutableStateOf("尚未检测 SU 授权") }
    var rootCommandStatus by remember { mutableStateOf(KeepAliveRuntime.rootStatus()) }
    val controlsEnabled = feature.switchEnabled && enabled

    fun detectRoot() {
        if (rootChecking) return
        rootChecking = true
        rootStatus = "正在检测 SU 授权…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { KeepAliveRootAccess.check() }
            rootChecking = false
            rootGranted = result.granted
            rootStatus = result.detail
        }
    }

    LaunchedEffect(Unit) {
        detectRoot()
        while (true) {
            rootCommandStatus = KeepAliveRuntime.rootStatus()
            delay(1_000L)
        }
    }

    FeatureSettingsPage(scrollBehavior, topInset, contentBottomPadding, onBack, save = {
        if (enabled != feature.enabled) onToggleFeature(feature.id, enabled)
        if (foreground != tools.keepAliveForeground) onUpdateFlag(XConfig.KEY_KEEP_ALIVE_FOREGROUND, foreground)
        if (wakeLock != tools.keepAliveWakeLock) onUpdateFlag(XConfig.KEY_KEEP_ALIVE_WAKE_LOCK, wakeLock)
        if (watchdog != tools.keepAliveWatchdog) onUpdateFlag(XConfig.KEY_KEEP_ALIVE_WATCHDOG, watchdog)
        if (heartbeat != tools.keepAliveHeartbeat) onUpdateFlag(XConfig.KEY_KEEP_ALIVE_HEARTBEAT, heartbeat)
        if (rootDoze != tools.keepAliveRootDoze) onUpdateFlag(XConfig.KEY_KEEP_ALIVE_ROOT_DOZE, rootDoze)
        if (rootAppOps != tools.keepAliveRootAppOps) onUpdateFlag(XConfig.KEY_KEEP_ALIVE_ROOT_APP_OPS, rootAppOps)
    }) {
        unavailableNotice(feature, "当前宿主版本没有找到强保活服务入口。")
        group(title = "微信强保活") {
            XSwitchRow(
                    title = feature.title,
                    summary = "启用前台服务及下方选定的保活方式",
                    icon = feature.listIcon(),
                    checked = enabled,
                    enabled = feature.switchEnabled,
                    onCheckedChange = { enabled = it }
            )
            XSwitchRow(
                    title = "前台服务通知",
                    summary = "运行常驻服务并显示低优先级通知",
                    icon = XIcons.Tasks,
                    checked = foreground,
                    enabled = controlsEnabled,
                    onCheckedChange = { foreground = it }
            )
            XSwitchRow(
                    title = "息屏 WakeLock",
                    summary = "请求 CPU 在息屏时保持运行",
                    icon = XIcons.Shield,
                    checked = wakeLock,
                    enabled = controlsEnabled,
                    onCheckedChange = { wakeLock = it }
            )
        }
        group(title = "附加选项") {
            XArrowRow("Root / SU 授权", if (rootChecking) "正在检测…" else rootStatus,
                    icon = XIcons.Shield, enabled = !rootChecking, onClick = ::detectRoot)
            XTextRow("Root 命令状态", rootCommandStatus, XIcons.Tasks)
            XSwitchRow(
                    title = "微信进程看门狗",
                    summary = "检测微信进程退出后尝试重新启动",
                    icon = XIcons.Refresh,
                    checked = watchdog,
                    enabled = controlsEnabled && foreground,
                    onCheckedChange = { watchdog = it }
            )
            XSwitchRow(
                    title = "网络心跳",
                    summary = "定时请求 connectivitycheck.gstatic.com/generate_204",
                    icon = XIcons.Link,
                    checked = heartbeat,
                    enabled = controlsEnabled && foreground,
                    onCheckedChange = { heartbeat = it }
            )
            XSwitchRow(
                    title = "Root Doze 白名单",
                    summary = if (rootGranted) "检测到 Root；通过 su 将微信加入设备空闲白名单" else "检测到 UID 0 授权后可启用",
                    icon = XIcons.Shield,
                    checked = rootDoze,
                    enabled = controlsEnabled && rootGranted,
                    onCheckedChange = { rootDoze = it }
            )
            XSwitchRow(
                    title = "Root AppOps 放行",
                    summary = if (rootGranted) "检测到 Root；通过 su 放行后台运行、唤醒与前台服务操作" else "检测到 UID 0 授权后可启用",
                    icon = XIcons.Settings,
                    checked = rootAppOps,
                    enabled = controlsEnabled && rootGranted,
                    onCheckedChange = { rootAppOps = it }
            )
        }
        featureFooter(feature)
    }
}

@Composable
internal fun FakeLocationDetailScreen(
        tools: ToolsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateText: (String, String) -> Unit,
        onUpdateFlag: (String, Boolean) -> Unit,
        onPickLocation: () -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onBack: () -> Unit
) {
    var enabled by rememberSaveable { mutableStateOf(feature.enabled) }
    var appletEnabled by rememberSaveable { mutableStateOf(tools.appletEnabled) }
    var latitude by rememberSaveable(tools.latitude) { mutableStateOf(tools.latitude) }
    var longitude by rememberSaveable(tools.longitude) { mutableStateOf(tools.longitude) }
    val controlsEnabled = feature.switchEnabled && enabled

    FeatureSettingsPage(scrollBehavior, topInset, contentBottomPadding, onBack, save = {
        if (enabled != feature.enabled) {
            onToggleFeature(feature.id, enabled)
        }
        if (appletEnabled != tools.appletEnabled) {
            onUpdateFlag(XSettings.KEY_FAKE_LOCATION_APPLET, appletEnabled)
        }
        val coordsChanged = latitude != tools.latitude
                || longitude != tools.longitude
        if (latitude != tools.latitude) {
            onUpdateText(XSettings.KEY_FAKE_LOCATION_LAT, latitude)
        }
        if (longitude != tools.longitude) {
            onUpdateText(XSettings.KEY_FAKE_LOCATION_LNG, longitude)
        }
        if ((coordsChanged || (latitude.isBlank() && longitude.isBlank()))
                && tools.locationName.isNotBlank()) {
            onUpdateText(XSettings.KEY_FAKE_LOCATION_NAME, "")
        }
    }) {
        unavailableNotice(feature, "当前宿主版本里没有找到改写定位所需的接口。")
        featureMaster(feature, "关闭后立即恢复真实定位", checked = enabled,
                onChange = { enabled = it }) {
            XSwitchRow(
                    title = "小程序修改定位",
                    icon = XIcons.Location,
                    summary = "关闭后小程序及其中页面都用真实定位",
                    checked = appletEnabled,
                    enabled = feature.switchEnabled && enabled,
                    onCheckedChange = { appletEnabled = it }
            )
        }
        group(title = "位置") {
            XArrowRow(
                    title = "选择位置",
                    icon = XIcons.Location,
                    summary = tools.locationName.ifBlank { "打开宿主自带的地图选点，选完自动填入坐标" },
                    value = if (tools.locationName.isBlank()) "未选择" else null,
                    enabled = controlsEnabled,
                    onClick = onPickLocation
            )
        }
        group(title = "坐标") {
            XTextFieldRow(
                    title = "纬度",
                    icon = XIcons.Location,
                    summary = "−90～90，例如 39.9087",
                    keyboardType = KeyboardType.Decimal,
                    value = latitude,
                    placeholder = "留空表示不修改",
                    enabled = controlsEnabled,
                    onValueChange = { latitude = it }
            )
            XTextFieldRow(
                    title = "经度",
                    icon = XIcons.Location,
                    summary = "−180～180，例如 116.3975",
                    keyboardType = KeyboardType.Decimal,
                    value = longitude,
                    placeholder = "留空表示不修改",
                    enabled = controlsEnabled,
                    onValueChange = { longitude = it }
            )
        }
        featureFooter(feature)
    }
}

private val diceLabels = listOf("不指定", "1 点", "2 点", "3 点", "4 点", "5 点", "6 点")

private val rpsLabels = listOf("不指定", "石头", "剪刀", "布")
private val rpsValues = listOf(0, 2, 1, 3)

@Composable
internal fun GameEmojiDetailScreen(
        tools: ToolsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateText: (String, String) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    val selectable = feature.switchEnabled && feature.enabled
    val dice = (tools.dice.toIntOrNull() ?: 0).coerceIn(diceLabels.indices)
    val rpsIndex = rpsValues.indexOf(tools.rps.toIntOrNull() ?: 0).coerceAtLeast(0)
    val askBeforeSend = tools.gameEmojiMode == XSettings.GAME_EMOJI_MODE_ASK

    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        unavailableNotice(feature, "当前宿主版本里没有找到表情发送的位置。")
        featureMaster(feature, "关闭后骰子、猜拳恢复微信原来的随机结果",
                onChange = { onToggleFeature(feature.id, it) })
        group(title = "发送方式") {
            XDropdownRow(
                    title = "发送时",
                    icon = XIcons.Send,
                    summary = if (askBeforeSend) {
                        "每次先选结果再发送"
                    } else {
                        "直接发送下面设定的结果"
                    },
                    items = listOf("直接发送固定结果", "每次发送前选择"),
                    selectedIndex = if (askBeforeSend) 1 else 0,
                    enabled = selectable,
                    onSelectedIndexChange = { index ->
                        onUpdateText(
                                XSettings.KEY_GAME_EMOJI_MODE,
                                if (index == 1) {
                                    XSettings.GAME_EMOJI_MODE_ASK
                                } else {
                                    XSettings.GAME_EMOJI_MODE_FIXED
                                }
                        )
                    }
            )
        }
        group(title = "固定结果") {
            XDropdownRow(
                    title = "骰子点数",
                    icon = XIcons.Dice,
                    summary = null,
                    items = diceLabels,
                    selectedIndex = dice,
                    enabled = selectable,
                    onSelectedIndexChange = { index ->
                        onUpdateText(
                                XSettings.KEY_GAME_EMOJI_DICE,
                                if (index == 0) "" else index.toString()
                        )
                    }
            )
            XDropdownRow(
                    title = "猜拳结果",
                    icon = XIcons.RockPaperScissors,
                    summary = null,
                    items = rpsLabels,
                    selectedIndex = rpsIndex,
                    enabled = selectable,
                    onSelectedIndexChange = { index ->
                        val value = rpsValues.getOrElse(index) { 0 }
                        onUpdateText(
                                XSettings.KEY_GAME_EMOJI_RPS,
                                if (value == 0) "" else value.toString()
                        )
                    }
            )
        }
        featureFooter(feature)
    }
}

private val balanceModeLabels = listOf("固定金额", "在真实余额上增加", "在真实余额上减少")
private val balanceModeValues = listOf(
        XSettings.FAKE_BALANCE_MODE_FIXED,
        XSettings.FAKE_BALANCE_MODE_INCREASE,
        XSettings.FAKE_BALANCE_MODE_DECREASE
)

@Composable
internal fun FakeBalanceDetailScreen(
        tools: ToolsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateText: (String, String) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onBack: () -> Unit
) {
    val available = feature.switchEnabled
    var enabled by rememberSaveable { mutableStateOf(feature.enabled) }
    var amount by rememberSaveable { mutableStateOf(tools.balanceAmount) }
    var modeIndex by rememberSaveable {
        mutableIntStateOf(balanceModeValues.indexOf(tools.balanceMode).coerceAtLeast(0))
    }

    FeatureSettingsPage(scrollBehavior, topInset, contentBottomPadding, onBack, save = {
        if (enabled != feature.enabled) {
            onToggleFeature(feature.id, enabled)
        }
        if (amount != tools.balanceAmount) {
            onUpdateText(XSettings.KEY_FAKE_BALANCE_AMOUNT, amount)
        }
        val mode = balanceModeValues.getOrElse(modeIndex) {
            XSettings.FAKE_BALANCE_MODE_FIXED
        }
        if (mode != tools.balanceMode) {
            onUpdateText(XSettings.KEY_FAKE_BALANCE_MODE, mode)
        }
    }) {
        unavailableNotice(feature, "当前宿主版本里没有找到零钱金额的显示入口。")
        featureMaster(feature, "关闭后退出页面重进即恢复真实余额", checked = enabled,
                onChange = { enabled = it })
        group(title = "金额") {
            XTextFieldRow(
                    title = "显示金额",
                    icon = XIcons.Wallet,
                    summary = "单位：元，保留两位小数；留空显示 0.00",
                    keyboardType = KeyboardType.Decimal,
                    value = amount,
                    placeholder = "0.00",
                    enabled = available && enabled,
                    onValueChange = { amount = it }
            )
            XDropdownRow(
                    title = "计算方式",
                    icon = XIcons.Calculator,
                    summary = when (modeIndex) {
                        1 -> "真实余额加上面填的金额"
                        2 -> "真实余额减去上面填的金额"
                        else -> "直接显示上面填的金额"
                    },
                    items = balanceModeLabels,
                    selectedIndex = modeIndex,
                    enabled = available && enabled,
                    onSelectedIndexChange = { modeIndex = it }
            )
        }
        featureFooter(feature)
    }
}

@Composable
internal fun ExtLoginDetailScreen(
        tools: ToolsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateFlag: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    XPage(
            scrollBehavior,
            topInset = topInset,
            contentBottomPadding = contentBottomPadding
    ) {
        unavailableNotice(feature, "当前宿主版本里没有找到登录确认页。")
        featureMaster(feature, "关闭后不自动确认，并取消「自动登录该设备」",
                onChange = { onToggleFeature(feature.id, it) }) {
            XSwitchRow(
                    title = "同步最近聊天记录",
                    icon = XIcons.Refresh,
                    summary = "确认页上「从这台手机导入最近的聊天记录」是否勾选",
                    checked = tools.extSyncRecent,
                    enabled = feature.switchEnabled && feature.enabled,
                    onCheckedChange = {
                        onUpdateFlag(XSettings.KEY_EXT_LOGIN_SYNC_RECENT, it)
                    }
            )
            XSwitchRow(
                    title = "自动登录该设备",
                    icon = XIcons.DeviceCheck,
                    summary = "跟随总开关；总开关关闭时这一项也不会勾选，下次仍需确认",
                    checked = tools.extAutoDevice,
                    enabled = feature.switchEnabled && feature.enabled,
                    onCheckedChange = {
                        onUpdateFlag(XSettings.KEY_EXT_LOGIN_AUTO_DEVICE, it)
                    }
            )
        }
        featureFooter(feature)
    }
}

@Composable
internal fun RedPacketDetailsDetailScreen(
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        unavailableNotice(feature, "当前宿主版本里没有找到红包详情的入口。")
        featureMaster(feature, "关闭后详情页恢复原样",
                onChange = { onToggleFeature(feature.id, it) })
        featureFooter(feature)
    }
}

/** 微信步数：自定义步数、自动增加与静默时段。 */
@Composable
internal fun WeChatStepDetailScreen(
        tools: ToolsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateText: (String, String) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    var increment by remember(tools.stepAutoStep) {
        mutableIntStateOf(WeChatStepMath.increment(tools.stepAutoStep))
    }
    var stop by remember(tools.stepAutoStop) {
        mutableIntStateOf(WeChatStepMath.stopAt(tools.stepAutoStop).toInt())
    }
    val quietStart = tools.stepQuietStart
    val quietEnd = tools.stepQuietEnd
    var timeField by rememberSaveable { mutableStateOf(QUIET_START) }
    var timeDialogShown by rememberSaveable { mutableStateOf(false) }
    var timeDraft by rememberSaveable { mutableStateOf(LocalTime.of(23, 0)) }
    val runtime = WeChatStepFeature.current()
    val snapshot = rememberWeChatStep(runtime)
    val progress = snapshot.progress
    val dialogs = remember(runtime, snapshot.owner, progress.day) { XUiDialogs() }
    val controlsEnabled = feature.switchEnabled && feature.enabled
    val quietBlank = quietStart.isBlank() && quietEnd.isBlank()
    val autoEnabled = controlsEnabled && increment > 0
    val draftText = String.format(Locale.US, "%02d:%02d", timeDraft.hour, timeDraft.minute)
    val draftOther = (if (timeField == QUIET_START) quietEnd else quietStart).trim()
    val draftSame = draftOther.isNotBlank() && draftOther == draftText

    fun openQuiet(field: String) {
        val minute = StepQuietWindow.parseMinute(if (field == QUIET_START) quietStart else quietEnd)
        timeDraft = if (minute != null) LocalTime.of(minute / 60, minute % 60)
                else LocalTime.of(if (field == QUIET_START) 23 else 7, 0)
        timeField = field
        timeDialogShown = true
    }

    fun clearQuiet() {
        onUpdateText(XSettings.KEY_WECHAT_STEP_QUIET_START, "")
        onUpdateText(XSettings.KEY_WECHAT_STEP_QUIET_END, "")
    }

    fun saveQuiet() {
        if (draftSame) {
            clearQuiet()
        } else {
            onUpdateText(if (timeField == QUIET_START) XSettings.KEY_WECHAT_STEP_QUIET_START
                    else XSettings.KEY_WECHAT_STEP_QUIET_END, draftText)
        }
        timeDialogShown = false
    }

    fun addSteps() {
        if (runtime == null || snapshot.owner.isBlank()) return
        fun amount(text: String) = text.trim().ifEmpty { "0" }.toIntOrNull()
                ?.takeIf { it in 0..XConfig.MAX_WECHAT_STEP_BOOST }
        dialogs.edit("单次增加", "", hint = "本次增加的步数", keyboardType = KeyboardType.Number,
                description = "只影响今天，每次最多增加 ${stepNumber(XConfig.MAX_WECHAT_STEP_BOOST.toLong())} 步。",
                validate = { if (amount(it) == null) "请输入 0～${XConfig.MAX_WECHAT_STEP_BOOST} 的整数" else null },
                supportingText = { text ->
                    val delta = amount(text)
                    val current = runtime.snapshot.value.progress.total
                    when {
                        delta == null -> null
                        current == null -> "今日手动增加将累计到 ${stepNumber(progress.manual + delta)} 步"
                        else -> "增加后预计共 ${stepNumber(current + delta)} 步"
                    }
                }) { text ->
            amount(text)?.let { runtime.request(snapshot.owner, progress.day, it) }
        }
    }

    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        unavailableNotice(feature, "当前宿主版本里没有找到步数上传的位置。")
        featureMaster(feature, "开启后可手动或自动增加步数",
                onChange = { onToggleFeature(feature.id, it) })
        group(title = "今日步数") {
            fun steps(value: Long?): String = value?.let { "${stepNumber(it)} 步" } ?: "—"
            XInfoRow("预计总步数", steps(progress.total))
            XInfoRow("手机计步", steps(progress.real))
            XInfoRow("手动增加", steps(progress.manual.takeIf { snapshot.owner.isNotBlank() }))
            XInfoRow("自动增加", steps(progress.automatic.takeIf { snapshot.owner.isNotBlank() }))
            if (snapshot.error.isNotBlank()) {
                XTextRow("步数记录", snapshot.error, icon = XIcons.Warning)
            }
        }
        group(title = "单次增加") {
            XArrowRow(
                    title = "增加步数",
                    summary = "在今天的步数上累加，次日清零",
                    icon = XIcons.AddCircle,
                    enabled = controlsEnabled && snapshot.owner.isNotBlank(),
                    onClick = ::addSteps
            )
        }
        group(title = "自动步数") {
            XSliderRow(
                    title = "每次增加",
                    summary = "每 ${WeChatStepMath.MIN_INTERVAL_MINUTES}～${WeChatStepMath.MAX_INTERVAL_MINUTES} 分钟随机增加一次，设为 0 关闭",
                    valueText = if (increment > 0) "$increment 步" else "未开启",
                    value = increment.toFloat(),
                    valueRange = 0f..XConfig.MAX_WECHAT_STEP_AUTO_STEP.toFloat(),
                    steps = XConfig.MAX_WECHAT_STEP_AUTO_STEP / 10 - 1,
                    icon = XIcons.AddCircle,
                    enabled = controlsEnabled,
                    onValueChange = { increment = (it / 10).roundToInt() * 10 },
                    onValueChangeFinished = {
                        onUpdateText(XSettings.KEY_WECHAT_STEP_AUTO_STEP, increment.toString())
                    }
            )
            XSliderRow(
                    title = "自动停止",
                    summary = "总步数达到此值后停止自动增加",
                    valueText = "${stepNumber(stop.toLong())} 步",
                    value = stop.toFloat(),
                    valueRange = XConfig.MIN_WECHAT_STEP_AUTO_STOP.toFloat()..
                            XConfig.MAX_WECHAT_STEP_AUTO_STOP.toFloat(),
                    steps = (XConfig.MAX_WECHAT_STEP_AUTO_STOP - XConfig.MIN_WECHAT_STEP_AUTO_STOP) /
                            STEP_STOP_STEP - 1,
                    icon = XIcons.Clock,
                    enabled = autoEnabled,
                    onValueChange = { stop = (it / STEP_STOP_STEP).roundToInt() * STEP_STOP_STEP },
                    onValueChangeFinished = {
                        onUpdateText(XSettings.KEY_WECHAT_STEP_AUTO_STOP, stop.toString())
                    }
            )
        }
        group(title = "静默时段") {
            XArrowRow(
                    title = "开始时间",
                    summary = "这段时间内不自动增加步数",
                    value = quietStart.ifBlank { "未设置" },
                    icon = XIcons.Clock,
                    enabled = autoEnabled,
                    onClick = { openQuiet(QUIET_START) }
            )
            XArrowRow(
                    title = "结束时间",
                    summary = if (quietBlank) "起止都设置后才生效，可跨零点" else "跨零点也可以，例如 23:00 到 07:00",
                    value = quietEnd.ifBlank { "未设置" },
                    icon = XIcons.Clock,
                    enabled = autoEnabled,
                    onClick = { openQuiet(QUIET_END) }
            )
            if (!quietBlank) {
                XArrowRow(
                        title = "清除静默时段",
                        summary = "改为全天自动增加",
                        icon = XIcons.Delete,
                        enabled = autoEnabled,
                        onClick = ::clearQuiet
                )
            }
        }
        featureFooter(feature)
    }
    WindowDialog(
            show = timeDialogShown,
            title = if (timeField == QUIET_START) "开始时间" else "结束时间",
            onDismissRequest = { timeDialogShown = false }
    ) {
        XDialogForm(actionsSpacing = 16.dp, actions = {
            XDialogActions("确定", onPrimary = ::saveQuiet, onClose = { timeDialogShown = false })
        }) {
            XTimePicker(timeDraft) { timeDraft = it }
            if (draftSame) XDialogHint("起止时间相同，确定后将关闭静默时段")
        }
    }
    dialogs.Render()
}

/** 微信 API + Skill 自主对话配置。 */
@Composable
internal fun AiChatDetailScreen(
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = SelfAccount.wxid(context)
    var enabled by remember(owner) { mutableStateOf(feature.enabled) }
    var settings by remember(owner) { mutableStateOf(AiChatSettingsStore.load(context, owner)) }
    var conversations by remember(owner) { mutableStateOf(emptyList<HostConversation>()) }
    var contactsLoaded by remember(owner) { mutableStateOf(false) }
    var busy by remember(owner) { mutableStateOf(false) }
    var importError by remember(owner) { mutableStateOf("") }
    var runtimeStatus by remember(owner) { mutableStateOf(AiChatRuntimeStatus.get(context, owner)) }
    var skillRetrieval by rememberSaveable(owner) { mutableStateOf(settings.skillRetrieval) }
    var externalApis by remember(owner) { mutableStateOf(settings.externalApis) }
    var editingApi by remember(owner) { mutableStateOf<AiChatExternalApi?>(null) }
    var apiIsNew by remember(owner) { mutableStateOf(false) }
    var sixtyPresetsOpen by remember(owner) { mutableStateOf(false) }
    var sixtyBase by rememberSaveable(owner) { mutableStateOf(AiChatSixtySeconds.DEFAULT_BASE) }
    val apiScrollBehavior = MiuixScrollBehavior()
    val dialogs = remember(owner) { XUiDialogs() }

    LaunchedEffect(owner) {
        while (true) {
            runtimeStatus = AiChatRuntimeStatus.get(context, owner)
            delay(1_000L)
        }
    }

    fun save(): Boolean = runCatching {
        check(owner.isNotBlank() && SelfAccount.wxid(context) == owner) { "当前微信账号已变化" }
        AiChatSettingsStore.save(context, owner, settings.copy(skillRetrieval = skillRetrieval,
                externalApis = externalApis))
        true
    }.getOrElse {
        Toast.makeText(context, it.message ?: "智能对话设置保存失败", Toast.LENGTH_LONG).show()
        false
    }

    fun startEditApi(api: AiChatExternalApi?) {
        apiIsNew = api == null
        editingApi = api ?: AiChatExternalApi("", true, "", "", "", 8)
    }

    fun loadContacts() {
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(HostWriteRuntime.current())
                        .conversations(owner, contacts = true) }
            }
            busy = false
            if (SelfAccount.wxid(context) != owner) return@launch
            result.onSuccess { conversations = it; contactsLoaded = true }
                    .onFailure { Toast.makeText(context, it.message ?: "好友与群聊读取失败", Toast.LENGTH_LONG).show() }
        }
    }

    fun selectConversations() {
        if (!contactsLoaded) {
            loadContacts()
            return
        }
        dialogs.chooseContacts("自动对话会话", conversations, settings.conversations) {
            settings = settings.copy(conversations = it)
        }
    }

    fun fetchModels() {
        if (busy) return
        busy = true
        val endpoint = settings.endpoint
        val key = settings.key
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { AiChatApi.fetchModels(endpoint, key) } }
            busy = false
            if (SelfAccount.wxid(context) != owner) return@launch
            result.onSuccess { models ->
                dialogs.choose("选择模型", models.map { XChoiceOverlay.Choice(it, it) }, settings.model) { model ->
                    settings = settings.copy(model = model)
                }
            }.onFailure { Toast.makeText(context, it.message ?: "获取模型列表失败", Toast.LENGTH_LONG).show() }
        }
    }

    fun addSkill(skill: AiChatSkill, successPrefix: String) {
        val updated = (settings.skills.filterNot { it.name == skill.name } + skill).take(20)
        if (updated.sumOf { it.content.length } > AiChatSkillImport.MAX_TOTAL_CHARS) {
            importError = "已达到 Skill 总容量上限，移除其他 Skill 后再安装"
            return
        }
        settings = settings.copy(skills = updated)
        importError = ""
        Toast.makeText(context, "$successPrefix：${skill.name}", Toast.LENGTH_SHORT).show()
    }

    fun installGithubSkill(url: String) {
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { AiChatRepositoryImport.install(url) } }
            busy = false
            if (SelfAccount.wxid(context) != owner) return@launch
            result.onSuccess { skill ->
                addSkill(skill, "已安装 GitHub Skill")
            }.onFailure { importError = it.message ?: "GitHub Skill 安装失败" }
        }
    }

    fun importSkill() {
        val activity = context.findScriptImportActivity()
        if (activity == null) {
            importError = "无法打开文件选择器"
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (!HostResultBridge.prepare(activity, AI_SKILL_IMPORT_REQUEST) { result ->
                    val uri = result?.data ?: return@prepare
                    val fileName = context.scriptDisplayName(uri)
                    scope.launch {
                        val skill = withContext(Dispatchers.IO) {
                            runCatching {
                                val input = context.contentResolver.openInputStream(uri) ?: error("无法读取 Skill 文件")
                                val bytes = input.use { stream ->
                                    val output = java.io.ByteArrayOutputStream()
                                    val buffer = ByteArray(8192)
                                    while (true) {
                                        val count = stream.read(buffer)
                                        if (count < 0) break
                                        require(output.size() + count <= AiChatSkillImport.MAX_BYTES) { "Skill 文件最大 1 MiB" }
                                        output.write(buffer, 0, count)
                                    }
                                    output.toByteArray()
                                }
                                AiChatSkillImport.parse(fileName, bytes)
                            }
                        }
                        if (SelfAccount.wxid(context) != owner) return@launch
                        skill.onSuccess { value ->
                            addSkill(value, "已导入 Skill")
                        }.onFailure { importError = it.message ?: "Skill 导入失败" }
                    }
                }) {
            importError = "宿主文件选择器尚未就绪"
            return
        }
        try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, AI_SKILL_IMPORT_REQUEST)
        } catch (error: Throwable) {
            HostResultBridge.cancel(AI_SKILL_IMPORT_REQUEST)
            importError = error.message ?: "文件选择器打开失败"
        }
    }

    fun addSixtyPreset(preset: com.x.feature.wechat.AiChatSixtyPreset) {
        val api = runCatching { preset.toApi(sixtyBase) }.getOrElse {
            Toast.makeText(context, it.message ?: "60s API 地址无效", Toast.LENGTH_LONG).show()
            return
        }
        val exists = externalApis.any { it.name == api.name }
        if (!exists && externalApis.size >= AiChatExternalApiSupport.MAX_COUNT) {
            Toast.makeText(context, "最多保存 ${AiChatExternalApiSupport.MAX_COUNT} 个接口，请先删除不用的接口", Toast.LENGTH_LONG).show()
            return
        }
        externalApis = (externalApis.filterNot { it.name == api.name } + api)
                .take(AiChatExternalApiSupport.MAX_COUNT)
        if (save()) {
            Toast.makeText(context,
                    if (exists) "已更新预设：${api.name}" else "已添加预设：${api.name}",
                    Toast.LENGTH_SHORT).show()
        }
    }

    if (sixtyPresetsOpen) {
        AiChatSixtyPresetsScreen(
                baseUrl = sixtyBase,
                onBaseUrlChange = { sixtyBase = it },
                addedNames = externalApis.map { it.name }.toSet(),
                enabled = feature.switchEnabled,
                scrollBehavior = apiScrollBehavior,
                topInset = topInset,
                contentBottomPadding = contentBottomPadding,
                onPick = ::addSixtyPreset,
                onBack = { sixtyPresetsOpen = false }
        )
        return
    }

    val currentApi = editingApi
    if (currentApi != null) {
        AiChatExternalApiDetailScreen(
                initial = currentApi,
                isNew = apiIsNew,
                enabled = feature.switchEnabled,
                scrollBehavior = apiScrollBehavior,
                topInset = topInset,
                contentBottomPadding = contentBottomPadding,
                onSave = { saved ->
                    val updated = (externalApis.filterNot {
                        it.name == currentApi.name || it.name == saved.name
                    } + saved).take(20)
                    externalApis = updated
                    if (save()) {
                        Toast.makeText(context, "接口已保存", Toast.LENGTH_SHORT).show()
                        editingApi = null
                    }
                },
                onDelete = if (apiIsNew) null else ({
                    externalApis = externalApis.filterNot { it.name == currentApi.name }
                    if (save()) {
                        Toast.makeText(context, "接口已删除", Toast.LENGTH_SHORT).show()
                        editingApi = null
                    }
                }),
                onBack = { editingApi = null }
        )
        return
    }

    FeatureSettingsPage(scrollBehavior, topInset, contentBottomPadding, onBack, canSave = !busy, save = {
        if (!save()) return@FeatureSettingsPage
        if (enabled != feature.enabled) onToggleFeature(feature.id, enabled)
    }) {
        unavailableNotice(feature, "当前微信版本缺少消息监听或文本发送接口。")
        featureMaster(feature,
                summary = "接入 Chat Completions / Responses API；支持自定义外部 API 接口，Skill 按问题注入相关内容并可检索 nihaixia 仓库资料。",
                checked = enabled, onChange = { enabled = it })
        group(title = "API") {
            XTextFieldRow("API 地址", icon = XIcons.Link, value = settings.endpoint,
                    placeholder = "https://api.openai.com/v1/chat/completions", enabled = feature.switchEnabled,
                    onValueChange = { settings = settings.copy(endpoint = it) })
            XTextFieldRow("API Key", value = settings.key, placeholder = "sk-…", secret = true,
                    enabled = feature.switchEnabled, onValueChange = { settings = settings.copy(key = it) })
            XTextFieldRow("模型 ID", value = settings.model, placeholder = "例如 gpt-4o-mini",
                    enabled = feature.switchEnabled, onValueChange = { settings = settings.copy(model = it) })
            XArrowRow("获取模型", if (busy) "正在读取模型列表…" else "使用当前 API 地址和密钥获取可选模型",
                    icon = XIcons.Download, enabled = feature.switchEnabled && !busy, onClick = ::fetchModels)
            XArrowRow("接口协议", if (settings.protocol == "responses") "OpenAI Responses" else "OpenAI Chat Completions",
                    icon = XIcons.Settings, enabled = feature.switchEnabled && !busy, onClick = {
                        dialogs.choose("接口协议", listOf(
                                XChoiceOverlay.Choice("chat_completions", "Chat Completions", "兼容 /chat/completions"),
                                XChoiceOverlay.Choice("responses", "Responses", "兼容 /responses")
                        ), settings.protocol) { protocol -> settings = settings.copy(protocol = protocol) }
                    })
            XTextRow("协议支持", "Chat Completions 与 Responses；模型列表通过 /models 获取")
        }
        group(title = "对话行为") {
            XTextFieldRow("系统提示词", icon = XIcons.Messages, value = settings.prompt,
                    placeholder = "设定助手语气、身份和回答规则", singleLine = false,
                    minLines = 5, maxHeight = 300.dp, enabled = feature.switchEnabled,
                    onValueChange = { settings = settings.copy(prompt = it.take(32_000)) })
            XArrowRow("自动回复会话",
                    summary = if (settings.conversations.isEmpty()) "未选择，不会自动回复" else "已选择 ${settings.conversations.size} 个好友或群聊",
                    icon = XIcons.Members, enabled = feature.switchEnabled && !busy,
                    onClick = ::selectConversations)
            XTextRow("最近运行", runtimeStatus, XIcons.Clock)
            if (busy) XTextRow("正在加载…", "读取会话、获取模型或安装 Skill")
        }
        group(title = "Skills · ${settings.skills.size}") {
            XTextRow("安装来源", "支持本地 SKILL.md / ZIP，以及含 SKILL.md 的 GitHub 仓库；nihaixia 会按问题读取相关 modules/data；最多保存 20 个 Skill。")
            XArrowRow("导入 Skill", "Markdown / ZIP，单个文件最大 1 MiB", icon = XIcons.AddCircle,
                    enabled = feature.switchEnabled && settings.skills.size < 20, onClick = ::importSkill)
            XArrowRow("从 GitHub 安装", "粘贴仓库地址或包含 Skill 的目录地址", icon = XIcons.Link,
                    enabled = feature.switchEnabled && !busy && settings.skills.size < 20, onClick = {
                        dialogs.edit("安装 GitHub Skill", "", "https://github.com/owner/repository", limit = 512) {
                            installGithubSkill(it)
                        }
                    })
            if (importError.isNotBlank()) XTextRow("Skill 安装失败", importError, XIcons.Warning)
            settings.skills.forEach { skill ->
                XArrowRow(skill.name, "${skill.content.length} 字 · 点按移除", icon = XIcons.Document,
                        enabled = feature.switchEnabled, onClick = {
                            settings = settings.copy(skills = settings.skills - skill)
                        })
            }
        }
        group(title = "外部接口 · ${externalApis.size}") {
            XTextRow("接口说明", "命中关键词时直接请求 HTTP 接口，可返回文本、图片、音频或视频；地址支持 `{{query}}`，会先去掉关键词和「帮我 / 怎么样」等口语词。")
            XArrowRow("60s API 预设", "天气、60秒新闻图片/文字、热搜、翻译、百科、唱歌语音等一键添加",
                    icon = XIcons.Download, enabled = feature.switchEnabled,
                    onClick = { sixtyPresetsOpen = true })
            XArrowRow("添加接口", if (externalApis.size >= AiChatExternalApiSupport.MAX_COUNT) "已达到 ${AiChatExternalApiSupport.MAX_COUNT} 个接口上限" else "填写地址与参数，命中关键词时自动调用",
                    icon = XIcons.AddCircle,
                    enabled = feature.switchEnabled && externalApis.size < AiChatExternalApiSupport.MAX_COUNT,
                    onClick = { startEditApi(null) })
            externalApis.forEach { api ->
                XArrowRow(api.name, "${api.keywords} · ${api.url}", icon = XIcons.Link,
                        enabled = feature.switchEnabled, onClick = { startEditApi(api) })
            }
        }
        group(title = "外部能力") {
            XSwitchRow("远程 Skill 检索", "命中 GitHub Skill 后按需读取仓库索引与相关资料，不整包塞入提示词",
                    XIcons.Database, skillRetrieval, feature.switchEnabled) { skillRetrieval = it }
        }
        group {
            XTextRow("会话记忆", "每个会话保留最近 6 轮问答，按当前微信账号隔离。API Key 由 Android Keystore 加密保存。")
            XTextRow("自动回复范围", "私聊按已选会话触发；群聊仅在新消息 @ 当前账号时触发。")
            XTextRow("消息处理", "仅处理文字消息；发送失败或 API 异常时记入日志，不循环回复自己发送的消息。")
        }
        featureFooter(feature)
    }
    dialogs.Render()
}

/** 60s API 预设列表页：修改实例地址后点按条目即可添加或更新接口。 */
@Composable
private fun AiChatSixtyPresetsScreen(
        baseUrl: String,
        onBaseUrlChange: (String) -> Unit,
        addedNames: Set<String>,
        enabled: Boolean,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onPick: (com.x.feature.wechat.AiChatSixtyPreset) -> Unit,
        onBack: () -> Unit
) {
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        group(key = "sixty_back") {
            XArrowRow("返回外部接口", "点按下方预设即可添加或更新，并立即保存", icon = XIcons.Back, onClick = onBack)
        }
        group(title = "实例地址") {
            XTextFieldRow("60s API 地址", summary = "只填域名会自动补全 /v2；支持自建或公共实例",
                    value = baseUrl, placeholder = AiChatSixtySeconds.DEFAULT_BASE, icon = XIcons.Link,
                    keyboardType = KeyboardType.Uri, enabled = enabled, onValueChange = onBaseUrlChange)
            XTextRow("格式说明", "预设会拼接为「实例地址 + 端点路径」，最多保存 ${AiChatExternalApiSupport.MAX_COUNT} 个接口")
        }
        group(key = "sixty_help") {
            XHelpContent(
                    "60s API 把很多常用功能放在同一个实例下，每个功能是一个独立端点：/60s 是每日 60 秒新闻，/weather 是实时天气，/changya 是随机唱歌音频，/bing 是必应每日壁纸。\n\n" +
                            "使用步骤：\n1. 确认上方实例地址（默认 ${AiChatSixtySeconds.DEFAULT_BASE}）。\n" +
                            "2. 在下面点按需要的功能，应用会自动生成接口配置并保存；再次点按同一预设会按当前实例地址更新地址。\n" +
                            "3. 在微信会话里发送包含触发关键词的消息即可直接调用，例如「北京天气怎么样」「60秒」「歌词 晴天」「生成二维码 https://example.com」。\n\n" +
                            "命中多个预设时优先调用触发关键词更具体的那个；图片和视频直接发送，音频会转换为微信语音（最长 60 秒）。接口返回业务错误时会显示在「最近运行」里。官方文档：docs.60s-api.viki.moe",
                    summary = "60s API 是什么、怎么添加与怎么触发", title = "60s API 使用说明")
        }
        AiChatSixtySeconds.categories.forEach { category ->
            group(title = "$category · ${AiChatSixtySeconds.byCategory(category).size}") {
                AiChatSixtySeconds.byCategory(category).forEach { preset ->
                    val added = preset.title in addedNames
                    XArrowRow(
                            title = preset.title,
                            summary = preset.summary,
                            value = if (added) "已添加" else null,
                            icon = when (preset.id) {
                                "60s-image", "bing-image", "qrcode" -> XIcons.Image
                                "changya" -> XIcons.Audio
                                else -> XIcons.Link
                            },
                            enabled = enabled,
                            onClick = { onPick(preset) }
                    )
                }
            }
        }
    }
}

/** 外部接口编辑页，布局参考上游 Wliky/X 的 ApiServiceScreen：分组表单 + 底部保存 + 管理删除。 */
@Composable
private fun AiChatExternalApiDetailScreen(
        initial: AiChatExternalApi,
        isNew: Boolean,
        enabled: Boolean,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onSave: (AiChatExternalApi) -> Unit,
        onDelete: (() -> Unit)?,
        onBack: () -> Unit
) {
    val context = LocalContext.current
    var api by remember(initial) { mutableStateOf(initial) }
    var limitText by remember(initial) { mutableStateOf(initial.limit.toString()) }
    var error by remember(initial) { mutableStateOf("") }
    var deleting by remember(initial) { mutableStateOf(false) }
    fun save() {
        runCatching {
            val limit = limitText.trim().toIntOrNull()?.coerceIn(1, 50)
                    ?: error("返回条数需为 1 到 50 的整数")
            AiChatExternalApiSupport.parse(JSONArray().put(
                    AiChatExternalApiSupport.objectJson(api.copy(limit = limit)))).first()
        }.onSuccess {
            error = ""
            onSave(it)
        }.onFailure {
            error = it.message ?: "接口保存失败"
            Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
        }
    }
    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding,
            bottomBar = { XBottomBar("保存接口", enabled = enabled, onPrimary = ::save) }) {
        group(key = "api_back") {
            XArrowRow("返回接口列表", "未保存的修改不会生效", icon = XIcons.Back, onClick = onBack)
        }
        group(title = "基本信息") {
            XTextFieldRow("名称", value = api.name, placeholder = "如 天气查询", icon = XIcons.Edit,
                    enabled = enabled, onValueChange = { api = api.copy(name = it) })
            XTextFieldRow("请求地址", value = api.url, placeholder = "https://example.com/api?q={{query}}",
                    icon = XIcons.Link, keyboardType = KeyboardType.Uri, enabled = enabled,
                    onValueChange = { api = api.copy(url = it.trim()) })
            XTextFieldRow("触发关键词", summary = "多个关键词用空格分开，全部命中时调用接口",
                    value = api.keywords, placeholder = "天气 北京", icon = XIcons.Tag, enabled = enabled,
                    onValueChange = { api = api.copy(keywords = it) })
            XSwitchRow("启用", "关闭后不会在对话中调用", XIcons.Ok, api.enabled, enabled) {
                api = api.copy(enabled = it)
            }
        }
        group(title = "响应解析") {
            XTextFieldRow("数据字段", summary = "支持 data、data.list、data.items[0] 等 JSON 路径，留空返回整个 data",
                    value = api.field, placeholder = "data.list", icon = XIcons.Database, enabled = enabled,
                    onValueChange = { api = api.copy(field = it) })
            XTextFieldRow("返回条数", summary = "数组结果最多返回的条数（1～50）",
                    value = limitText, placeholder = "8", icon = XIcons.Statistics, enabled = enabled,
                    keyboardType = KeyboardType.Number,
                    onValueChange = { limitText = it.filter(Char::isDigit).take(2) })
        }
        if (error.isNotBlank()) group(key = "api_error") {
            XTextRow("无法保存", error, XIcons.Warning)
        }
        group(key = "api_help") {
            XHelpContent("命中触发关键词时直接 GET 请求该地址。地址里的 {{query}} 会替换为去掉触发关键词和「帮我 / 查一下 / 怎么样 / 今天」等口语词后的文本；例如关键词填「天气」，消息「北京天气怎么样」会请求 query=北京。\n\nJSON 响应优先读取 data 字段；填写数据字段后按路径取出内容。若要返回图片、音频或视频地址，可填 data.audio.url、data.image 等媒体链接字段，应用会自动下载并发送：图片和视频走微信原会话快速发送，音频会解码并转换为微信 SILK 语音（最长 60 秒）。接口返回图片/音频/视频二进制、纯媒体链接或 data URL 时也会直接识别。\n\n返回纯文本时直接使用原始内容。60s API 的业务错误（如城市不存在）会显示为「生成失败：接口返回错误：…」。",
                    summary = "地址、字段、媒体返回与触发方式说明")
        }
        if (!isNew && onDelete != null) group(title = "管理") {
            XArrowRow("删除接口", "删除后同时清除该接口的配置", icon = XIcons.Delete,
                    enabled = enabled, onClick = { deleting = true })
        }
    }
    if (deleting) {
        WindowDialog(show = true, title = "删除接口",
                onDismissRequest = { deleting = false }, onDismissFinished = { deleting = false }) {
            XDialogForm(actions = {
                XDialogActions("删除", enabled = enabled, onPrimary = {
                    deleting = false
                    onDelete?.invoke()
                }, onClose = { deleting = false })
            }) { XDialogHint("删除后会清除「${api.name}」的配置，且无法撤销。") }
        }
    }
}

private const val AI_SKILL_IMPORT_REQUEST = 0x58414953
private const val QUIET_START = "start"
private const val QUIET_END = "end"
private fun Context.findScriptImportActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        val next = current.baseContext
        if (next === current) return null
        current = next
    }
    return current as? Activity
}

private fun Context.scriptDisplayName(uri: Uri): String {
    val displayName = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
            ?: "SKILL.md"
}

/** 停止增加滑杆的步进值。 */
private const val STEP_STOP_STEP = 1000

/** 千分位步数。 */
private fun stepNumber(value: Long): String = String.format(Locale.US, "%,d", value)

@Composable
private fun rememberWeChatStep(runtime: WeChatStepRuntime?): WeChatStepRuntime.Snapshot {
    if (runtime == null) return WeChatStepRuntime.Snapshot()
    val snapshot by runtime.snapshot.collectAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(runtime, focused) {
        if (!focused) return@LaunchedEffect
        while (true) {
            runtime.refresh()
            val zone = ZoneId.systemDefault()
            val tomorrow = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant()
            val next = minOf(tomorrow.toEpochMilli(), System.currentTimeMillis() + WeChatStepMath.MINUTE_MILLIS)
            if (runtime.snapshot.value.progress.real == null && next - System.currentTimeMillis() > 2_000L) {
                delay(2_000L)
                if (runtime.snapshot.value.progress.real == null) runtime.refresh()
            }
            delay((next - System.currentTimeMillis()).coerceIn(1L, WeChatStepMath.MINUTE_MILLIS))
        }
    }
    return snapshot
}
