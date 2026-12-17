package com.x.feature.wechat

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast
import com.x.config.XConfig
import com.x.core.XLog
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec

private const val TAG = "X/GroupLabel"

/** 群聊标签：在群聊长按菜单里加入、设置或移出标签。 */
class GroupChatLabelFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("group_chat_label")!!

    /** 安装群聊长按菜单入口。 */
    override fun install(context: FeatureContext) {
        ChatMenuHost.register(
            context,
            ChatMenuAction(
                id = MENU_ITEM_ID,
                title = MENU_TITLE,
                key = XConfig.KEY_GROUP_CHAT_LABEL,
                diagId = spec.id,
                moveToFront = true,
                accepts = { info -> info != null && info.talker?.endsWith("@chatroom") == true },
                run = { view, _, info -> runLabel(view, info?.talker.orEmpty()) }
            )
        )
        ChatMenuHost.install(context)
        XLog.i(TAG, "群聊标签菜单入口已接管")
    }

    private fun runLabel(view: android.view.View?, talker: String): Boolean {
        val activity = UiSupport.activityOf(view) ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        return showLabelActions(activity, talker)
    }

    private fun showLabelActions(activity: Activity, talker: String): Boolean {
        val labels = GroupChatLabelStore.load(activity)
        val currentNames = labels.filter { talker in it.groupIds }.map { it.name }
        val titles = listOf(
            "设置已有标签",
            "新建并加入标签"
        ).let { if (currentNames.isNotEmpty()) it + "移出全部标签" else it }
        AlertDialog.Builder(activity)
            .setTitle(MENU_TITLE)
            .setItems(titles.toTypedArray()) { _, which ->
                when (which) {
                    0 -> showExistingPicker(activity, talker, labels)
                    1 -> showCreateInput(activity, talker, labels)
                    else -> removeFromAllLabels(activity, talker, labels)
                }
            }
            .setNegativeButton("取消", null)
            .show()
        return true
    }

    private fun showExistingPicker(activity: Activity, talker: String, labels: List<GroupChatLabel>) {
        if (labels.isEmpty()) {
            showCreateInput(activity, talker, labels)
            return
        }
        val selected = BooleanArray(labels.size) { talker in labels[it].groupIds }
        AlertDialog.Builder(activity)
            .setTitle("设置已有标签")
            .setMultiChoiceItems(
                labels.map { label -> label.name }.toTypedArray(),
                selected
            ) { _, which, isChecked -> selected[which] = isChecked }
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                updateLabels(activity, talker, labels) { label ->
                    label.copy(groupIds = if (selected[labels.indexOf(label)]) label.groupIds + talker else label.groupIds - talker)
                }
            }
            .show()
    }

    private fun showCreateInput(activity: Activity, talker: String, labels: List<GroupChatLabel>) {
        val input = EditText(activity)
        input.hint = "输入标签名称"
        AlertDialog.Builder(activity)
            .setTitle("新建群聊标签")
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("创建并加入") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    toast(activity, "标签名称不能为空")
                    return@setPositiveButton
                }
                val existing = labels.firstOrNull { it.name.equals(name, ignoreCase = true) }
                if (existing == null) {
                    val newLabel = GroupChatLabelStore.newLabel().copy(name = name, groupIds = setOf(talker))
                    if (GroupChatLabelStore.save(activity, labels + newLabel)) toast(activity, "群聊标签已创建")
                    else toast(activity, "群聊标签保存失败")
                } else {
                    val next = labels.map { label ->
                        if (label.id == existing.id) label.copy(groupIds = label.groupIds + talker) else label
                    }
                    toast(activity, if (GroupChatLabelStore.save(activity, next)) "已加入现有群聊标签" else "群聊标签保存失败")
                }
            }
            .show()
    }

    private fun removeFromAllLabels(activity: Activity, talker: String, labels: List<GroupChatLabel>) {
        updateLabels(activity, talker, labels) { label -> label.copy(groupIds = label.groupIds - talker) }
        toast(activity, "已移出群聊标签")
    }

    private fun updateLabels(
        activity: Activity,
        talker: String,
        labels: List<GroupChatLabel>,
        transform: (GroupChatLabel) -> GroupChatLabel
    ) {
        var saved = false
        val next = labels.map { label ->
            val value = transform(label)
            if (value.groupIds != label.groupIds) {
                saved = true
                value
            } else label
        }
        if (!saved) {
            toast(activity, "群聊标签没有变化")
            return
        }
        toast(activity, if (GroupChatLabelStore.save(activity, next)) "群聊标签已更新" else "群聊标签保存失败")
    }

    private fun toast(activity: Activity, text: String) {
        if (!activity.isFinishing && !activity.isDestroyed) {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val MENU_ITEM_ID = 0x474C4F42
        const val MENU_TITLE = "群聊标签"
    }
}
