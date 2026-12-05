package com.x.feature.wechat

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.regex.Matcher
import java.util.regex.Pattern

/** 消息正文的 XML 与金额处理。 */
object MessageXml {

    /** 群聊前缀匹配。 */
    private val GROUP_PREFIX = Pattern.compile("^([A-Za-z0-9_@.\\-]{1,64}):\\n")
    /** appmsg 子类型匹配。 */
    private val APP_MSG_TYPE = Pattern.compile("<type>\\s*(\\d+)\\s*</type>")
    /** 展示文案里的金额数字匹配。 */
    private val AMOUNT_NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]{1,2})?")
    /** 输入框金额匹配。 */
    private val AMOUNT_INPUT = Pattern.compile("[0-9]+(?:\\.[0-9]{0,2})?")
    /** 引用标题匹配。 */
    private val QUOTE_TITLE = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL)
    /** 金额文案里的货币写法匹配。 */
    private val AMOUNT_CURRENCY = Pattern.compile("[￥¥]\\s*\\d+(?:\\.\\d+)?|\\d+(?:\\.\\d+)?\\s*元")

    /** 日志里的消息摘要。 */
    fun brief(content: String?): String {
        if (content == null || content.isEmpty()) {
            return "空"
        }
        if (content[0] == '<') {
            return "XML " + content.length + " 字"
        }
        val flat = content.replace(Regex("\\s+"), " ")
        val shown = if (flat.length > 20) flat.substring(0, 20) + "…" else flat
        return "长度 ${content.length}，「$shown」"
    }

    /** 群聊消息前缀。 */
    fun groupPrefix(content: String?, isSend: Int): String? {
        if (content == null || isSend == 1) {
            return null
        }
        val matcher = GROUP_PREFIX.matcher(content)
        return if (matcher.find()) matcher.group(0) else null
    }

    /** 去掉群聊前缀的正文。 */
    fun bodyOf(content: String?, isSend: Int): String {
        if (content == null) {
            return ""
        }
        val prefix = groupPrefix(content, isSend)
        return if (prefix == null) content else content.substring(prefix.length)
    }

    /** 把群聊前缀拼回正文。 */
    fun withGroupPrefix(original: String?, isSend: Int, body: String): String {
        val prefix = groupPrefix(original, isSend)
        return if (prefix == null) body else prefix + body
    }

    fun appMsgSubtype(content: String?): Int {
        if (content == null || content.isEmpty()) {
            return -1
        }
        // 只认 appmsg 段里的 type：引用、聊天记录这类会在 refermsg 里再嵌一层 <type>，
        // 全文取第一个会读到被引用消息的类型，把音乐卡片认成引用。
        val section = xmlSection(content, "appmsg")
        val source = if (section.isEmpty()) content else section
        val matcher = APP_MSG_TYPE.matcher(source)
        if (!matcher.find()) {
            return -1
        }
        return matcher.group(1)?.toIntOrNull() ?: -1
    }

    /** 转账消息判定。 */
    fun isTransfer(body: String?): Boolean {
        if (body == null || body.isEmpty()) {
            return false
        }
        val subtype = appMsgSubtype(body)
        if (subtype == 2000 || subtype == 2011) {
            return true
        }
        if (body.contains("<wcpayinfo>")) {
            return containsIgnoreCase(body, "<transferid>")
                    || containsIgnoreCase(body, "<transcationid>")
                    || containsIgnoreCase(body, "<transactionid>")
                    || containsIgnoreCase(body, "transfer_id=")
                    || containsIgnoreCase(body, "trans_id=")
                    || containsIgnoreCase(body, "transferoperation")
        }
        return false
    }

    /** 引用消息判定。 */
    fun isQuote(body: String?): Boolean {
        return body != null && appMsgSubtype(body) == 57
                && QUOTE_TITLE.matcher(body).find()
    }

    /** 对话框里的引用展示文本。 */
    fun quoteDisplayText(body: String?): String {
        val reply = xmlTag(body, "title")
        val quoted = quoteReferText(body)
        return if (quoted.isEmpty()) reply else reply + "\n\n引用：" + quoted
    }

    /** 被引用的内容。 */
    fun quoteReferText(body: String?): String {
        val refer = xmlSection(body, "refermsg")
        val rawContent = xmlRawTag(refer, "content")
        val referType = xmlTag(refer, "type")
        if ("49".equals(referType) || "57".equals(referType)) {
            val nestedTitle = xmlTag(unescapeXml(rawContent), "title")
            if (!nestedTitle.isEmpty()) {
                return nestedTitle
            }
        }
        val content = unescapeXml(rawContent).trim()
        if (!content.isEmpty() && !content.startsWith("<")) {
            return content
        }
        return firstNotBlank(xmlTag(refer, "title"), xmlTag(refer, "displayname"))
    }

    /** refermsg 里指回原消息的服务端消息 id，取不到返回空串。 */
    fun referSvrId(body: String?): String {
        val refer = xmlSection(body, "refermsg")
        return if (refer.isEmpty()) "" else xmlTag(refer, "svrid")
    }

    /** refermsg 段落的长度，0 表示这条消息没有引用结构。 */
    fun referLength(body: String?): Int = xmlSection(body, "refermsg").length

    /**
     * 会话列表要显示的摘要：纯文本用正文，引用用回复正文，转账用金额描述。
     *
     * XML 不能直接进 rconversation——那里是给用户看的纯文本，写进去会在
     * 会话列表显示成一串标签名。识别不了的 appmsg 返回空串，保留微信自己的预览。
     */
    fun previewText(content: String?, isSend: Int): String {
        val body = bodyOf(content, isSend)
        if (body.isEmpty()) {
            return ""
        }
        if (body[0] != '<') {
            return body
        }
        val subtype = appMsgSubtype(body)
        if (subtype == 57) {
            return xmlTag(body, "title")
        }
        if (subtype == 2000 || subtype == 2011) {
            return transferDisplayText(body)
        }
        return ""
    }

    /** 改写引用消息正文。 */
    fun updateQuoteBody(body: String, replyText: String?, quotedText: String?): String {
        var updated = replaceFirstTag(body, "title", replyText)
        val refer = xmlSection(updated, "refermsg")
        if (!refer.isEmpty() && quotedText != null && !quotedText.trim().isEmpty()) {
            var referUpdated = updateReferContent(refer, quotedText)
            if (referUpdated == refer) {
                // content 里没有可替换的正文时，显示值落在 refermsg 自己的 title 上；
                // content 存在时其中的嵌套 XML 也带 title，直接替换会把结构冲成裸文本。
                referUpdated = replaceFirstTag(refer, "title", quotedText)
            }
            if (referUpdated != refer) {
                updated = updated.replace(refer, referUpdated)
            }
        }
        return updated
    }

    /** 改写 refermsg 的 content。 */
    private fun updateReferContent(refer: String, newText: String): String {
        val rawContent = xmlRawTag(refer, "content")
        if (rawContent.isEmpty()) {
            return refer
        }
        val escaped = escapeXml(newText)
        val newContent: String
        val lower = rawContent.lowercase(Locale.ROOT)
        if (lower.contains("&lt;title&gt;") && lower.contains("&lt;/title&gt;")) {
            newContent = Pattern.compile("&lt;title&gt;.*?&lt;/title&gt;",
                            Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
                    .matcher(rawContent)
                    .replaceAll(Matcher.quoteReplacement("&lt;title&gt;" + escaped + "&lt;/title&gt;"))
        } else if (lower.contains("<title>") && lower.contains("</title>")) {
            newContent = Pattern.compile("<title>.*?</title>",
                            Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
                    .matcher(rawContent)
                    .replaceAll(Matcher.quoteReplacement("<title>" + escaped + "</title>"))
        } else {
            newContent = escaped
        }
        return replaceFirstTagRaw(refer, "content", newContent)
    }

    /** 对话框里的转账展示文本。 */
    fun transferDisplayText(body: String?): String {
        val amount = transferAmountYuan(body)
        val desc = firstNotBlank(
                xmlTag(body, "feedesc"),
                xmlTag(body, "title"),
                xmlTag(body, "desc"),
                xmlTag(body, "des")
        )
        return if (amount.isEmpty()) desc else "￥" + amount
    }

    /** 转账金额（元）。 */
    fun transferAmountYuan(body: String?): String {
        val display = transferDisplayAmountYuan(body)
        if (display != null) {
            return display
        }
        var fen: Long? = null
        for (tag in arrayOf("total_fee", "feederval", "fee")) {
            fen = parseLong(xmlTag(body, tag))
            if (fen != null) {
                break
            }
        }
        if (fen == null) {
            val text = firstNotBlank(
                    xmlTag(body, "feedesc"),
                    xmlTag(body, "title"),
                    xmlTag(body, "desc"),
                    xmlTag(body, "des")
            )
            val numeric = amountTextToDisplayYuan(text)
            return if (numeric == null) "" else numeric
        }
        return formatYuan(fen)
    }

    /** 改写转账金额。 */
    fun updateTransferBody(body: String, amountText: String?): String? {
        val yuan = amountInputToDisplayYuan(amountText)
        if (yuan == null) {
            return null
        }
        val fen = amountInputToFen(yuan)
        if (fen == null) {
            return null
        }
        val amountDisplay = "￥" + yuan
        var updated = body
        var changed = false
        for (tag in arrayOf("total_fee", "feederval", "fee")) {
            val next = replaceTagIfPresent(updated, tag, fen.toString())
            if (!next.equals(updated)) {
                changed = true
                updated = next
            }
        }
        val feedesc = replaceTagIfPresent(updated, "feedesc", amountDisplay)
        if (!feedesc.equals(updated)) {
            changed = true
            updated = feedesc
        }
        for (tag in arrayOf("title", "desc", "des", "payerdes", "receiverdes")) {
            val old = xmlTag(updated, tag)
            if (old.isEmpty() || !looksLikeAmountText(old)) {
                continue
            }
            val replacement = if (hasTextAroundAmount(old))
                replaceAmountInText(old, amountDisplay) else amountDisplay
            val next = replaceTagIfPresent(updated, tag, replacement)
            if (!next.equals(updated)) {
                changed = true
                updated = next
            }
        }
        return if (changed) updated else body
    }

    /** 金额文案是否带前后文。 */
    private fun hasTextAroundAmount(value: String): Boolean {
        return !AMOUNT_CURRENCY.matcher(value).replaceAll("").trim().isEmpty()
    }

    /** 只替换文案里的金额片段。 */
    private fun replaceAmountInText(value: String, amountDisplay: String): String {
        val matcher = AMOUNT_CURRENCY.matcher(value)
        val out = StringBuffer()
        while (matcher.find()) {
            val hit = matcher.group()
            val replacement = if (hit.trim().endsWith("元"))
                amountDisplay.replace("￥", "") + "元" else amountDisplay
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement))
        }
        matcher.appendTail(out)
        return out.toString()
    }

    /** 从展示字段取金额（元）。 */
    private fun transferDisplayAmountYuan(body: String?): String? {
        for (tag in arrayOf("feedesc", "title", "desc", "des", "payerdes", "receiverdes")) {
            val display = amountTextToDisplayYuan(xmlTag(body, tag))
            if (display != null) {
                return display
            }
        }
        return null
    }

    /** 输入金额转规范元字符串。 */
    fun amountInputToDisplayYuan(value: String?): String? {
        val normalized = normalizedAmountInput(value)
        if (normalized == null) {
            return null
        }
        val dot = normalized.indexOf('.')
        val scale = if (dot < 0) 0 else normalized.length - dot - 1
        return try {
            val amount = BigDecimal(normalized)
            if (amount.signum() < 0) {
                null
            } else {
                amount.setScale(scale, RoundingMode.UNNECESSARY).toPlainString()
            }
        } catch (ignored: Throwable) {
            null
        }
    }

    /** 元转分。 */
    fun amountInputToFen(value: String?): Long? {
        val normalized = normalizedAmountInput(value)
        if (normalized == null || normalized.isEmpty()) {
            return null
        }
        return try {
            val amount = BigDecimal(normalized)
            if (amount.signum() < 0) {
                null
            } else {
                amount.movePointRight(2)
                        .setScale(0, RoundingMode.HALF_UP)
                        .longValueExact()
            }
        } catch (ignored: Throwable) {
            null
        }
    }

    /** 从展示文案抠金额转元。 */
    private fun amountTextToDisplayYuan(value: String?): String? {
        if (value == null || value.isEmpty()) {
            return null
        }
        val matcher = AMOUNT_NUMBER.matcher(value.replace(",", ""))
        if (!matcher.find()) {
            return null
        }
        return amountInputToDisplayYuan(matcher.group())
    }

    /** 规范化金额输入。 */
    private fun normalizedAmountInput(value: String?): String? {
        if (value == null) {
            return null
        }
        var normalized = value.trim()
                .replace("￥", "")
                .replace("¥", "")
                .replace("元", "")
                .replace(",", "")
                .trim()
        if (normalized.isEmpty()) {
            return null
        }
        if (!AMOUNT_INPUT.matcher(normalized).matches()) {
            return null
        }
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length - 1)
        }
        return normalized
    }

    /** 分转元字符串。 */
    fun formatYuan(fen: Long): String {
        return BigDecimal.valueOf(fen)
                .movePointLeft(2)
                .stripTrailingZeros()
                .toPlainString()
    }

    /** 金额文案判定。 */
    private fun looksLikeAmountText(value: String): Boolean {
        val normalized = value.trim().replace(",", "")
        return value.contains("￥") || value.contains("¥") || value.contains("元")
                || AMOUNT_NUMBER.matcher(normalized).matches()
    }

    /** 解析 long。 */
    private fun parseLong(value: String?): Long? {
        if (value == null || value.isEmpty()) {
            return null
        }
        return try {
            value.trim().toLong()
        } catch (ignored: NumberFormatException) {
            null
        }
    }

    /** 含标签的 XML 片段。 */
    fun xmlSection(source: String?, tag: String): String {
        if (source == null || source.isEmpty()) {
            return ""
        }
        val matcher = tagPattern(tag).matcher(source)
        return if (matcher.find()) matcher.group() else ""
    }

    /** 标签内文本并反转义。 */
    fun xmlTag(source: String?, tag: String): String {
        if (source == null || source.isEmpty()) {
            return ""
        }
        val matcher = tagPattern(tag).matcher(source)
        if (!matcher.find()) {
            return ""
        }
        val value = matcher.group(1)
        if (value == null) {
            return ""
        }
        var stripped = value
        if (stripped.startsWith("<![CDATA[")) {
            stripped = stripped.substring(9)
        }
        if (stripped.endsWith("]]>")) {
            stripped = stripped.substring(0, stripped.length - 3)
        }
        return unescapeXml(stripped)
    }

    /** 标签属性的值，取不到返回空串。 */
    fun xmlAttr(source: String?, name: String): String {
        if (source == null || source.isEmpty()) {
            return ""
        }
        val matcher = attrPattern(name).matcher(source)
        if (!matcher.find()) {
            return ""
        }
        val value = matcher.group(2) ?: matcher.group(3) ?: return ""
        return unescapeXml(value)
    }

    /** 标签内原始文本。 */
    fun xmlRawTag(source: String?, tag: String): String {
        if (source == null || source.isEmpty()) {
            return ""
        }
        val matcher = tagPattern(tag).matcher(source)
        if (!matcher.find()) {
            return ""
        }
        val value = matcher.group(1)
        if (value == null) {
            return ""
        }
        var stripped = value
        if (stripped.startsWith("<![CDATA[")) {
            stripped = stripped.substring(9)
        }
        if (stripped.endsWith("]]>")) {
            stripped = stripped.substring(0, stripped.length - 3)
        }
        return stripped
    }

    /** 替换首个同名标签。 */
    fun replaceFirstTag(source: String, tag: String, value: String?): String {
        return replaceFirstTagRaw(source, tag, escapeXml(value))
    }

    /** 替换首个同名标签的原始内容。 */
    private fun replaceFirstTagRaw(source: String, tag: String, rawValue: String): String {
        if (source.isEmpty()) {
            return source
        }
        val matcher = tagPattern(tag).matcher(source)
        if (!matcher.find()) {
            return source
        }
        val prefixEnd = source.indexOf('>', matcher.start())
        val prefix = source.substring(matcher.start(), prefixEnd + 1)
        // refermsg 的 content 里嵌的是未转义 XML，靠 CDATA 包着才合法，丢包裹外层文档就出现裸尖括号。
        val old = matcher.group(1)
        val value = if (old != null && old.startsWith("<![CDATA[")) {
            "<![CDATA[" + rawValue + "]]>"
        } else {
            rawValue
        }
        return source.substring(0, matcher.start()) + prefix + value +
                "</" + tag + ">" + source.substring(matcher.end())
    }

    /** 替换全部同名标签。 */
    fun replaceTagIfPresent(source: String, tag: String, value: String): String {
        if (source.isEmpty()) {
            return source
        }
        val matcher = tagPattern(tag).matcher(source)
        val out = StringBuffer()
        var changed = false
        while (matcher.find()) {
            val prefixEnd = source.indexOf('>', matcher.start())
            val prefix = source.substring(matcher.start(), prefixEnd + 1)
            matcher.appendReplacement(out,
                    Matcher.quoteReplacement(prefix + escapeXml(value) + "</" + tag + ">"))
            changed = true
        }
        if (!changed) {
            return source
        }
        matcher.appendTail(out)
        return out.toString()
    }

    /** 按属性名构造匹配正则，双引号单引号都认。 */
    private fun attrPattern(name: String): Pattern {
        return Pattern.compile("\\b" + Pattern.quote(name) + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)')",
                Pattern.CASE_INSENSITIVE)
    }

    /** 按标签名构造匹配正则。 */
    private fun tagPattern(tag: String): Pattern {
        return Pattern.compile("<" + Pattern.quote(tag) + "(?:\\s[^>]*)?>(.*?)</"
                + Pattern.quote(tag) + ">", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)
    }

    /** 转义 XML 文本。 */
    fun escapeXml(value: String?): String {
        if (value == null) {
            return ""
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }

    /** 反转义 XML 文本。 */
    fun unescapeXml(value: String?): String {
        if (value == null) {
            return ""
        }
        return value.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
    }

    /** 首个非空值。 */
    private fun firstNotBlank(vararg values: String?): String {
        for (value in values) {
            if (value != null && !value.trim().isEmpty()) {
                return value
            }
        }
        return ""
    }

    /** 忽略大小写的包含判定。 */
    private fun containsIgnoreCase(source: String, needle: String): Boolean {
        return source.lowercase(Locale.ROOT).contains(needle.lowercase(Locale.ROOT))
    }
}
