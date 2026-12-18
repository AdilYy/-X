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
import com.x.feature.wechat.ScriptPlugin
import com.x.feature.wechat.ScriptPluginImport
import com.x.feature.wechat.ScriptPluginRules
import com.x.feature.wechat.ScriptPluginStore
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
import com.x.ui.components.XTimePicker
import com.x.ui.components.group
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.window.WindowDialog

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
    var enabled by rememberSaveable(feature.id) { mutableStateOf(feature.enabled) }
    var foreground by rememberSaveable(feature.id, tools.keepAliveForeground) { mutableStateOf(tools.keepAliveForeground) }
    var wakeLock by rememberSaveable(feature.id, tools.keepAliveWakeLock) { mutableStateOf(tools.keepAliveWakeLock) }
    var watchdog by rememberSaveable(feature.id, tools.keepAliveWatchdog) { mutableStateOf(tools.keepAliveWatchdog) }
    var heartbeat by rememberSaveable(feature.id, tools.keepAliveHeartbeat) { mutableStateOf(tools.keepAliveHeartbeat) }
    var rootDoze by rememberSaveable(feature.id, tools.keepAliveRootDoze) { mutableStateOf(tools.keepAliveRootDoze) }
    var rootAppOps by rememberSaveable(feature.id, tools.keepAliveRootAppOps) { mutableStateOf(tools.keepAliveRootAppOps) }
    val controlsEnabled = feature.switchEnabled && enabled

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
                    summary = "通过 su 将微信加入设备空闲白名单",
                    icon = XIcons.Shield,
                    checked = rootDoze,
                    enabled = controlsEnabled,
                    onCheckedChange = { rootDoze = it }
            )
            XSwitchRow(
                    title = "Root AppOps 放行",
                    summary = "通过 su 放行后台运行、唤醒与前台服务操作",
                    icon = XIcons.Settings,
                    checked = rootAppOps,
                    enabled = controlsEnabled,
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

/** 脚本插件管理。 */
@Composable
internal fun ScriptPluginsDetailScreen(
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by rememberSaveable(feature.id) { mutableStateOf(feature.enabled) }
    var account by remember(context) { mutableStateOf(SelfAccount.wxid(context)) }
    DisposableEffect(context) {
        val stopObserving = SelfAccount.observe(context) { account = SelfAccount.wxid(context) }
        onDispose(stopObserving)
    }
    var plugins by remember(context, account) {
        mutableStateOf(runCatching {
            if (account.isBlank()) emptyList() else ScriptPluginStore.load(context, account)
        }.getOrDefault(emptyList()))
    }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingName by rememberSaveable { mutableStateOf("") }
    var editingSource by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(account) {
        editingId = null
        editingName = ""
        editingSource = ""
    }

    fun persist(next: List<ScriptPlugin>): Boolean = runCatching {
        check(account.isNotBlank() && SelfAccount.wxid(context) == account) { "当前登录账号已变化" }
        ScriptPluginStore.save(context, account, next)
        plugins = ScriptPluginStore.load(context, account)
        true
    }.getOrElse {
        Toast.makeText(context, it.message ?: "脚本插件保存失败", Toast.LENGTH_SHORT).show()
        false
    }

    fun importScript(uri: Uri) {
        val importAccount = account
        scope.launch {
            val parsed = runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.scriptDisplayName(uri)
                    val input = context.contentResolver.openInputStream(uri)
                            ?: error("无法读取所选文件")
                    val source = input.use(::readBoundedScriptFile)
                    ScriptPluginImport.parse(name, source)
                }
            }.getOrElse {
                Toast.makeText(context, "脚本导入失败：${it.message ?: "文件格式无效"}", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (importAccount.isBlank() || SelfAccount.wxid(context) != importAccount) {
                Toast.makeText(context, "当前登录账号已变化，请重新选择文件", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val updated = runCatching {
                ScriptPluginImport.append(ScriptPluginStore.load(context, importAccount), parsed)
            }.getOrElse {
                Toast.makeText(context, "脚本导入失败：${it.message ?: "无法加入脚本"}", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (persist(updated)) {
                Toast.makeText(context, "已导入 ${parsed.size} 个脚本，默认停用", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun chooseScriptFile() {
        if (account.isBlank()) {
            Toast.makeText(context, "当前账号未就绪", Toast.LENGTH_SHORT).show()
            return
        }
        val activity = context.findScriptImportActivity()
        if (activity == null) {
            Toast.makeText(context, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (!HostResultBridge.prepare(activity, SCRIPT_PLUGIN_IMPORT_REQUEST) { result ->
                    result?.data?.let(::importScript)
                }) {
            Toast.makeText(context, "宿主尚未准备好，请稍后再导入", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, SCRIPT_PLUGIN_IMPORT_REQUEST)
        } catch (error: Throwable) {
            HostResultBridge.cancel(SCRIPT_PLUGIN_IMPORT_REQUEST)
            Toast.makeText(context, "打开文件选择器失败：${error.message.orEmpty()}", Toast.LENGTH_LONG).show()
        }
    }

    FeatureSettingsPage(scrollBehavior, topInset, contentBottomPadding, onBack, save = {
        if (enabled != feature.enabled) onToggleFeature(feature.id, enabled)
    }) {
        unavailableNotice(feature, "当前宿主版本没有找到消息入库或文本发送接口。")
        group(title = "运行") {
            XSwitchRow(
                    title = "脚本插件",
                    summary = "新收到的消息触发已启用脚本；脚本可记录日志、提示或回复文本",
                    icon = XIcons.Document,
                    checked = enabled,
                    enabled = feature.switchEnabled,
                    onCheckedChange = { enabled = it }
            )
            XTextRow(
                    title = "脚本入口",
                    summary = "每个脚本实现 onMessage(message, api)。api 提供 log(text)、toast(text)、reply(text)。",
                    icon = XIcons.Info
            )
        }
        group(title = "当前账号的脚本 · ${plugins.size}/${ScriptPluginRules.MAX_PLUGINS}") {
            if (account.isBlank()) XTextRow("当前账号未就绪", "登录微信后才能读取或保存脚本", XIcons.Info)
            if (plugins.isEmpty() && account.isNotBlank()) XTextRow("还没有脚本", "新建后保存并启用即可处理新消息", XIcons.Notes)
            plugins.forEach { plugin ->
                XSwitchRow(
                        title = plugin.name,
                        summary = if (plugin.enabled) "处理收到的新消息 · 点按下方编辑" else "已停用 · 点按下方编辑",
                        icon = XIcons.Document,
                        checked = plugin.enabled,
                        enabled = feature.switchEnabled && account.isNotBlank(),
                        onCheckedChange = { checked ->
                            persist(plugins.map { if (it.id == plugin.id) it.copy(enabled = checked) else it })
                        }
                )
                XArrowRow(
                        title = "编辑 ${plugin.name}",
                        summary = "查看或修改脚本代码",
                        icon = XIcons.Edit,
                        enabled = feature.switchEnabled && account.isNotBlank(),
                        onClick = {
                            editingId = plugin.id
                            editingName = plugin.name
                            editingSource = plugin.source
                        }
                )
            }
            XArrowRow(
                    title = "导入脚本",
                    summary = "选择 .js 文件或包含 name/source 的 JSON 文件；导入后默认停用",
                    icon = XIcons.Document,
                    enabled = feature.switchEnabled && account.isNotBlank() && plugins.size < ScriptPluginRules.MAX_PLUGINS,
                    onClick = ::chooseScriptFile
            )
            XArrowRow(
                    title = "新建脚本",
                    summary = "最多 ${ScriptPluginRules.MAX_PLUGINS} 个，每段代码不超过 ${ScriptPluginRules.MAX_SOURCE_LENGTH} 字符",
                    icon = XIcons.AddCircle,
                    enabled = feature.switchEnabled && account.isNotBlank() && plugins.size < ScriptPluginRules.MAX_PLUGINS,
                    onClick = {
                        editingId = ""
                        editingName = ""
                        editingSource = """function onMessage(message, api) {
    api.log(message.talker + ": " + message.content);
}
"""
                    }
            )
        }
        if (editingId != null) {
            group(title = if (editingId.isNullOrEmpty()) "新建脚本" else "编辑脚本") {
                XTextFieldRow(
                        title = "脚本名称",
                        icon = XIcons.Document,
                        value = editingName,
                        placeholder = "例如：记录群消息",
                        supportingText = { value ->
                            when {
                                value.trim().isEmpty() -> "请输入名称"
                                value.trim().length > ScriptPluginRules.MAX_NAME_LENGTH -> "最多 ${ScriptPluginRules.MAX_NAME_LENGTH} 个字符"
                                else -> null
                            }
                        },
                        onValueChange = { editingName = it }
                )
                XTextFieldRow(
                        title = "JavaScript",
                        summary = "只向脚本提供当前消息对象和 api，不开放 Java 类访问",
                        icon = XIcons.Edit,
                        value = editingSource,
                        placeholder = "function onMessage(message, api) { ... }",
                        singleLine = false,
                        minLines = 8,
                        maxHeight = 420.dp,
                        supportingText = { value -> "${value.length}/${ScriptPluginRules.MAX_SOURCE_LENGTH}" },
                        onValueChange = { editingSource = it.take(ScriptPluginRules.MAX_SOURCE_LENGTH) }
                )
                XArrowRow(
                        title = "保存脚本",
                        summary = "名称和代码不能为空",
                        icon = XIcons.Backup,
                        enabled = account.isNotBlank() && editingName.trim().isNotEmpty() && editingSource.isNotBlank() &&
                                editingName.trim().length <= ScriptPluginRules.MAX_NAME_LENGTH &&
                                editingSource.length <= ScriptPluginRules.MAX_SOURCE_LENGTH,
                        onClick = {
                            val currentId = editingId.orEmpty()
                            val value = ScriptPlugin(
                                    id = currentId.ifEmpty { java.util.UUID.randomUUID().toString() },
                                    name = editingName.trim(),
                                    enabled = plugins.firstOrNull { it.id == currentId }?.enabled ?: false,
                                    source = editingSource
                            )
                            val next = if (currentId.isEmpty()) plugins + value else
                                plugins.map { if (it.id == currentId) value else it }
                            if (persist(next)) editingId = null
                        }
                )
                if (!editingId.isNullOrEmpty()) {
                    XArrowRow(
                            title = "删除脚本",
                            summary = "从当前账号移除这个脚本",
                            icon = XIcons.Delete,
                            enabled = feature.switchEnabled && account.isNotBlank(),
                            onClick = {
                                if (persist(plugins.filterNot { it.id == editingId })) editingId = null
                            }
                    )
                }
                XArrowRow(
                        title = "取消编辑",
                        icon = XIcons.Back,
                        onClick = { editingId = null }
                )
            }
        }
        featureFooter(feature)
    }
}

private const val QUIET_START = "start"
private const val QUIET_END = "end"
private const val SCRIPT_PLUGIN_IMPORT_REQUEST = 0x58535049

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
            ?: "导入脚本.js"
}

private fun readBoundedScriptFile(input: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= ScriptPluginImport.MAX_IMPORT_BYTES) { "脚本文件超过 2 MiB" }
        output.write(buffer, 0, count)
    }
    return String(output.toByteArray(), Charsets.UTF_8)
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
