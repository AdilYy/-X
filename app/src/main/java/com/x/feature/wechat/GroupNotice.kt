package com.x.feature.wechat

/** 各事件的默认文案与可用变量。 */
internal enum class GroupNotice(val title: String, val defaultText: String) {
    LEAVE("成员退群", "{oldName} 退群了"),
    RENAME("群昵称变化", "{oldName} 将群昵称改为 {newName}");

    val variables: Map<String, String> by lazy {
        buildMap {
            put("{nickname}", "微信昵称")
            put("{oldName}", "原群昵称")
            if (this@GroupNotice == RENAME) put("{newName}", "新群昵称")
            put("{group}", "群名称")
            if (this@GroupNotice == LEAVE) put("{memberCount}", "群人数")
            put("{time}", "时间")
        }
    }

    fun validate(text: String) {
        require(text.length <= 500) { "${title}模板最多 500 个字符" }
        val unknown = token.find(text)?.value
        require(unknown == null || unknown in variables) { "${title}模板不支持 $unknown" }
    }

    fun render(template: String?, change: GroupActivity.Change, memberCount: Int, time: () -> String,
               group: () -> String, nickname: () -> String): String {
        val publicName by lazy { nickname().ifBlank { "有成员" } }
        val oldName by lazy { change.before.ifBlank { publicName } }
        val text = template?.takeIf { it.isNotBlank() } ?: when {
            this == RENAME && change.after.isNullOrBlank() -> "{oldName} 清除了群昵称"
            else -> defaultText
        }
        return runCatching { token.replace(text) { match ->
            when (match.value) {
                "{nickname}" -> publicName
                "{oldName}" -> oldName
                "{newName}" -> change.after.orEmpty().ifBlank { "未设置" }
                "{group}" -> group()
                "{memberCount}" -> memberCount.toString()
                "{time}" -> time()
                else -> match.value
            }
        } }.getOrDefault(text).trim()
    }

    private companion object {
        val token = Regex("\\{[^{}\\s]+}")
    }
}
