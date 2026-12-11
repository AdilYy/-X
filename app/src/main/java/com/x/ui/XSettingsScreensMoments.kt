package com.x.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.x.config.XSettings
import com.x.feature.wechat.WeChatFeatures
import com.x.ui.components.XBottomBar
import com.x.ui.components.XPage
import com.x.ui.components.XSwitchRow
import com.x.ui.components.XTemplateVariable
import com.x.ui.components.XTextFieldRow
import com.x.ui.components.XVariableTextFieldRow
import com.x.ui.components.group
import top.yukonga.miuix.kmp.basic.ScrollBehavior


private val momentsDetailVariables = listOf(
        XTemplateVariable("\${originalText}", "原文"),
        XTemplateVariable("\${time}", "时间"),
        XTemplateVariable("\${deleted}", "状态标记")
)

@Composable
internal fun MomentsBottomDetailScreen(
        moments: MomentsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        onUpdateText: (String, String) -> Unit,
        onUpdateFlag: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp,
        onBack: () -> Unit
) {
    val available = feature.switchEnabled
    var enabled by rememberSaveable { mutableStateOf(moments.bottomDetailEnabled) }
    var hideGroupIcon by rememberSaveable { mutableStateOf(moments.hideGroupIcon) }
    var textFormat by rememberSaveable { mutableStateOf(moments.textFormat) }
    var timeFormat by rememberSaveable { mutableStateOf(moments.timeFormat) }
    var deletedMark by rememberSaveable { mutableStateOf(moments.deletedMark) }

    XPage(
            scrollBehavior,
            topInset = topInset,
            contentBottomPadding = contentBottomPadding,
            bottomBar = {
                XBottomBar(
                        primaryText = "保存设置",
                        onPrimary = {
                            if (enabled != moments.bottomDetailEnabled) {
                                onToggleFeature(WeChatFeatures.MOMENTS_BOTTOM_DETAIL.id, enabled)
                            }
                            if (hideGroupIcon != moments.hideGroupIcon) {
                                onUpdateFlag(XSettings.KEY_MOMENTS_DETAIL_HIDE_GROUP, hideGroupIcon)
                            }
                            if (textFormat != moments.textFormat) {
                                onUpdateText(XSettings.KEY_MOMENTS_DETAIL_TEXT_FORMAT, textFormat)
                            }
                            if (timeFormat != moments.timeFormat) {
                                onUpdateText(XSettings.KEY_MOMENTS_DETAIL_TIME_FORMAT, timeFormat)
                            }
                            if (deletedMark != moments.deletedMark) {
                                onUpdateText(
                                        XSettings.KEY_MOMENTS_DETAIL_DELETED_MARK,
                                        deletedMark
                                )
                            }

                            onBack()
                        }
                )
            }
    ) {
        unavailableNotice(feature, "当前宿主版本里没有找到朋友圈时间的显示位置。")
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "把「几分钟前」换成具体时间",
                    icon = feature.listIcon(),
                    checked = enabled,
                    enabled = available,
                    onCheckedChange = { enabled = it }
            )
            XSwitchRow(
                    title = "隐藏可见范围图标",
                    icon = XIcons.Hide,
                    summary = "不再显示「部分可见」「仅自己可见」的小图标",
                    checked = hideGroupIcon,
                    enabled = available && enabled,
                    onCheckedChange = { hideGroupIcon = it }
            )
        }
        group(title = "显示内容") {
            XVariableTextFieldRow(
                    title = "文本模板",
                    icon = XIcons.Notes,
                    summary = "点击变量插入；原文指宿主原来的时间文字；留空使用默认模板",
                    value = textFormat,
                    variables = momentsDetailVariables,
                    placeholder = XSettings.DEFAULT_MOMENTS_DETAIL_TEXT_FORMAT,
                    enabled = available && enabled,
                    onValueChange = { textFormat = it }
            )
            XTextFieldRow(
                    title = "时间格式",
                    icon = XIcons.Clock,
                    summary = "例如 yyyy-MM-dd HH:mm",
                    value = timeFormat,
                    placeholder = XSettings.DEFAULT_MOMENTS_DETAIL_TIME_FORMAT,
                    enabled = available && enabled,
                    onValueChange = { timeFormat = it }
            )
            XTextFieldRow(
                    title = "删除标记",
                    icon = XIcons.Delete,
                    summary = "删除、隐藏或超出可见范围的动态统一显示这段字",
                    value = deletedMark,
                    placeholder = XSettings.DEFAULT_MOMENTS_DETAIL_DELETED_MARK,
                    enabled = available && enabled,
                    onValueChange = { deletedMark = it }
            )
        }
        featureFooter(feature)
    }
}

@Composable
internal fun SnsAntiRecallDetailScreen(
        moments: MomentsUi,
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    val available = feature.switchEnabled

    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        unavailableNotice(feature, "当前宿主版本里没有找到朋友圈数据的读写位置。")
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = "被删的动态仍留在本机，时间线与个人主页都继续显示",
                    icon = feature.listIcon(),
                    checked = moments.antiRecallEnabled,
                    enabled = available,
                    onCheckedChange = { onToggleFeature(WeChatFeatures.SNS_ANTI_RECALL.id, it) }
            )
        }
        featureFooter(feature)
    }
}

@Composable
internal fun SnsFakeDetailScreen(
        feature: FeatureUi,
        onToggleFeature: (String, Boolean) -> Unit,
        scrollBehavior: ScrollBehavior,
        topInset: Dp,
        contentBottomPadding: Dp
) {
    val likePage = feature.id == WeChatFeatures.FAKE_SNS_LIKE.id
    val available = feature.switchEnabled

    XPage(scrollBehavior, topInset = topInset, contentBottomPadding = contentBottomPadding) {
        unavailableNotice(feature, "当前宿主版本里没有找到朋友圈数据或长按菜单。")
        group(title = "开关") {
            XSwitchRow(
                    title = feature.title,
                    summary = if (likePage) {
                        "长按动态多一项「伪集赞」，弹窗里选人数（5/10/20/50）生成"
                    } else {
                        "长按动态多一项「伪评论」，上面填昵称、下面填评论，一次可加多条"
                    },
                    icon = feature.listIcon(),
                    checked = feature.enabled,
                    enabled = available,
                    onCheckedChange = { onToggleFeature(feature.id, it) }
            )
        }
        featureFooter(feature)
    }
}
