package com.x.feature.wechat

/**
 * 撤回提示里「原文」的展示文案，按手机微信会话列表的显示规则制造。
 *
 * 微信会话列表对每条消息只有一行摘要，这里逐类对齐：
 * | 消息 | 列表显示 |
 * | --- | --- |
 * | 文本 | 正文 |
 * | 图片 / 视频 / 语音 | `[图片]` `[视频]` `[语音]` |
 * | 动画表情（47、appmsg 8） | `[动画表情]`（表情文字随正文被改写而丢失） |
 * | 位置（48） | `[位置] 地点名`（`poiname`，缺失用 `label`） |
 * | 名片（42） | `[名片] 昵称` |
 * | 链接 5 / 文件 6 / 音乐 3·76·2003 | `[链接] 标题` 等 |
 * | 小程序 33·36 / 视频号 51-54 / 直播 63 / 群公告 87 | `[小程序] 名称` 等 |
 * | 聊天记录 19 | `[聊天记录]` |
 * | 引用 57 | 回复正文（列表不写「[引用消息]」，写「[引用消息]」只在没正文时） |
 * | 未知卡片 | `[链接] 标题` |
 *
 * 转账、红包、语音视频通话、好友验证、系统提示微信本身不允许撤回，
 * 这里不给专门文案，一律落到 `[消息]`。
 *
 * 对方撤回能拿到原消息行，类型完整；自己撤回时微信会把原行改写成 sysmsg 类型
 * （0x37000031 等），原类型丢失，靠长按捕获的原行、正文标签反推。
 */
internal object RevokePreview {

    /** 宿主改写自撤回行时留下的序号正文，不是原文。 */
    private val PLACEHOLDER_BODY = Regex("\\d{1,4}")

    /** 渲染原文：能读正文就读正文，读不出按类型给占位。 */
    fun of(type: Int, content: String?, isSend: Int, selfRow: Boolean): String {
        val raw = content.orEmpty()
        val base = type and 0xFFFF
        // 群聊正文形如「wxid_x:\n<msg>…」，不先剥前缀会把整段 XML 当成正文贴进提示。
        val body = ChatBinding.stripSenderPrefix(raw)
        val xml = body.trimStart().startsWith("<")
        if ((base == 1 || selfRow) && usable(raw)) {
            if (!xml) {
                // 宿主会把自撤回行的正文改写成数字占位（引用、聊天记录常只剩「1」）。
                if (selfRow && body.trim().matches(PLACEHOLDER_BODY)) return "[消息]"
                // 表情行正文会被改写成「wxid:时间戳:0:md5::0」，别把它贴进提示。
                if (base == 47) return "[动画表情]"
                return body.ifBlank { "[消息]" }
            }
            if (base == 1) {
                val text = MessageXml.previewText(body, isSend)
                if (text.isNotEmpty() && !text.trimStart().startsWith("<")) return text
            }
            label(body)?.let { return it }
        }
        if (selfRow) return "[消息]"
        return placeholder(base, body)
    }

    /** 正文是否可用：排除撤回提示本身与未替换的占位名。 */
    fun usable(content: String?): Boolean {
        val text = content?.trim().orEmpty()
        return text.isNotEmpty() &&
                !text.startsWith("你撤回了一条消息") &&
                !text.startsWith('$')
    }

    /** 消息类型对应的列表文案，正文里带名字时拼在后面（「[位置] 某小区」）。 */
    fun placeholder(type: Int, content: String?): String = when (type and 0xFFFF) {
        3 -> "[图片]"
        34 -> "[语音]"
        42 -> withTitle("[名片]", MessageXml.xmlAttr(content, "nickname"))
        43 -> "[视频]"
        // 表情行被撤回后正文会被宿主改写成摘要串，`text` 取不到，只给占位。
        47 -> "[动画表情]"
        48 -> withTitle("[位置]", MessageXml.xmlAttr(content, "poiname")
                .ifBlank { MessageXml.xmlAttr(content, "label") })
        49 -> appMsg(MessageXml.appMsgSubtype(content), content)
        else -> "[消息]"
    }

    /** appmsg 子类型对应的列表前缀。 */
    fun appMsg(subtype: Int): String = when (subtype) {
        3, 76, 2003 -> "[音乐]"
        4 -> "[视频]"
        5 -> "[链接]"
        6 -> "[文件]"
        8 -> "[动画表情]"
        19 -> "[聊天记录]"
        33, 36 -> "[小程序]"
        51, 52, 53, 54 -> "[视频号]"
        57 -> "[引用消息]"
        63 -> "[直播]"
        87 -> "[群公告]"
        // 转账、红包、通话记录微信不允许撤回，只给通用占位，避免被误标成「[链接]」。
        2000, 2001, 2011 -> "[消息]"
        else -> "[链接]"
    }

    /** 卡片按列表显示拼完整文案；引用在列表里显示回复正文。 */
    fun appMsg(subtype: Int, content: String?): String = when (subtype) {
        57 -> appMsgTitle(content).ifBlank { "[引用消息]" }
        8 -> "[动画表情]"
        2000, 2001, 2011 -> "[消息]"
        else -> withTitle(appMsg(subtype), appMsgTitle(content))
    }

    /** appmsg 段自己的标题；引用卡片里 refermsg 也有标题字段，不能读串。 */
    private fun appMsgTitle(content: String?): String {
        val section = MessageXml.xmlSection(content, "appmsg")
        val source = if (section.isEmpty()) content else section
        return MessageXml.xmlTag(source, "title")
    }

    /** 占位后面拼名字；名字为空、是标签本身或与占位重复时只留占位。 */
    private fun withTitle(tag: String, title: String?): String {
        val text = title.orEmpty().trim().replace(Regex("\\s+"), " ")
        if (text.isEmpty() || text.startsWith("<") || text == tag) return tag
        return tag + " " + text
    }

    /** 原生自撤回行的原类型只能从正文标签反推。 */
    private fun label(content: String): String? = when {
        content.contains("<voicemsg") -> "[语音]"
        content.contains("<img") -> "[图片]"
        content.contains("<videomsg") -> "[视频]"
        content.contains("<emoji") -> "[动画表情]"
        content.contains("<location") -> placeholder(48, content)
        content.contains("<appmsg") -> placeholder(49, content)
        content.contains("<msg") && content.contains("nickname=") -> placeholder(42, content)
        else -> null
    }
}
