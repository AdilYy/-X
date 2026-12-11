package com.x.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.input.KeyboardType
import com.x.config.XSettings
import com.x.ui.components.XArrowRow
import com.x.ui.components.XBottomBar
import com.x.ui.components.XDropdownRow
import com.x.ui.components.XPage
import com.x.ui.components.XSwitchRow
import com.x.ui.components.XTextFieldRow
import com.x.ui.components.group
import top.yukonga.miuix.kmp.basic.ScrollBehavior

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

    XPage(
            scrollBehavior,
            topInset = topInset,
            contentBottomPadding = contentBottomPadding,
            bottomBar = {
                XBottomBar(
                        primaryText = "保存设置",
                        onPrimary = {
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
                            onBack()
                        }
                )
            }
    ) {
        unavailableNotice(feature, "当前宿主版本里没有找到改写定位所需的接口。")
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "关闭后立即恢复真实定位",
                    icon = feature.listIcon(),
                    checked = enabled,
                    enabled = feature.switchEnabled,
                    onCheckedChange = { enabled = it }
            )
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
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "关闭后骰子、猜拳恢复微信原来的随机结果",
                    icon = feature.listIcon(),
                    checked = feature.enabled,
                    enabled = feature.switchEnabled,
                    onCheckedChange = { onToggleFeature(feature.id, it) }
            )
        }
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
        mutableStateOf(balanceModeValues.indexOf(tools.balanceMode).coerceAtLeast(0))
    }

    XPage(
            scrollBehavior,
            topInset = topInset,
            contentBottomPadding = contentBottomPadding,
            bottomBar = {
                XBottomBar(
                        primaryText = "保存设置",
                        onPrimary = {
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
                            onBack()
                        }
                )
            }
    ) {
        unavailableNotice(feature, "当前宿主版本里没有找到零钱金额的显示入口。")
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "关闭后退出页面重进即恢复真实余额",
                    icon = feature.listIcon(),
                    checked = enabled,
                    enabled = available,
                    onCheckedChange = { enabled = it }
            )
        }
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
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "关闭后不自动确认，并取消「自动登录该设备」",
                    icon = feature.listIcon(),
                    checked = feature.enabled,
                    enabled = feature.switchEnabled,
                    onCheckedChange = { onToggleFeature(feature.id, it) }
            )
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
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "关闭后详情页恢复原样",
                    icon = feature.listIcon(),
                    checked = feature.enabled,
                    enabled = feature.switchEnabled,
                    onCheckedChange = { onToggleFeature(feature.id, it) }
            )
        }
        featureFooter(feature)
    }
}
