package com.x.feature.wechat

import android.content.res.Configuration
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.FeatureRegistry
import com.x.feature.FeatureSpec
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "X/MessageTime"
private const val LABEL_TAG = "x.message_time.label"
private const val TAG_ANCHOR = 0x7F0EFF02
private const val TAG_ORIGINAL_PADDING = 0x7F0EFF03
private const val TAG_RENDERED = 0x7F0EFF04
private const val TAG_REMEMBERED = 0x7F0EFF05
private const val CHATTING_AVATAR_CLASS = "com.tencent.mm.ui.chatting.view.ChattingAvatarImageView"

/** 指纹里样式部分的权重，避开时间与方向那几位。 */
private const val STYLE_WEIGHT = 1_000_003L

/** 原生时间条向下查找的层数、文本长度上限、诊断条数与时间条形态。 */
private const val NATIVE_TIME_DEPTH = 1
private const val NATIVE_TIME_LENGTH = 16
private const val TRACE_LIMIT = 3
private val TIME_TEXT = Regex("\\d{1,2}:\\d{2}")

/** 消息时间：每条消息上方显示时间。 */
class MessageTimeFeature : Feature {

    /** 功能元数据。 */
    override val spec: FeatureSpec = FeatureRegistry.find("message_time")!!

    @Volatile
    private var settings: ConfigSource? = null

    /** 已渲染的消息行，关开关时清标签。 */
    private val roots = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())

    /** 诊断日志计数。 */
    private val traces = AtomicInteger()

    /** 安装消息时间钩子。 */
    override fun install(context: FeatureContext) {
        val binding = ChatMenuHost.binding
        val config = context.config
        val diagnostics = context.diagnostics
        val id = spec.id
        settings = config
        ChatMenuHost.onBind(context) { view, _ ->
            val root = view as? ViewGroup ?: return@onBind
            remember(root)
            if (FeatureSwitch.on(config, XConfig.KEY_MESSAGE_TIME, XConfig.DEFAULT_MESSAGE_TIME) &&
                    decorate(root, binding, config)) {
                XDiagnostics.hit(diagnostics, id)
            }
        }
        ChatMenuHost.install(context)
        XLog.i(TAG, "消息时间已接管")
    }

    /** 开关切换后立即生效：关掉清标签，打开按当前配置把已渲染的行补上。 */
    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (featureId != spec.id) return
        if (!enabled) {
            // 行本身留在集合里，重新打开时才能把已经在屏幕上的消息当场补画出来。
            for (root in snapshot()) clearLabel(root)
            return
        }
        redraw()
    }

    /** 外观配置改动后按新配置重画。 */
    override fun onAppearanceChanged(featureId: String) {
        if (featureId != spec.id) return
        redraw()
    }

    /** 按当前配置重画已渲染过的行。 */
    private fun redraw() {
        val config = settings ?: return
        if (!FeatureSwitch.on(config, XConfig.KEY_MESSAGE_TIME, XConfig.DEFAULT_MESSAGE_TIME)) return
        val binding = ChatMenuHost.binding
        val alive = snapshot()
        XLog.i(TAG, "外观配置变化，重画 ${alive.size} 行")
        for (root in alive) {
            labelOf(root)?.setTag(TAG_RENDERED, null)
            decorate(root, binding, config)
        }
    }

    /** 行内容指纹：时间、方向与样式，任一变化都要重画。 */
    private fun signatureOf(seconds: Long, isSelf: Boolean, config: ConfigSource): Long {
        val style = StringBuilder()
                .append(config.getString(XSettings.KEY_MESSAGE_TIME_TEXT_SIZE,
                        XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE.toString()))
                .append('|').append(config.getString(XSettings.KEY_MESSAGE_TIME_MARGIN_H,
                        XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H.toString()))
                .append('|').append(config.getString(XSettings.KEY_MESSAGE_TIME_MARGIN_V,
                        XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V.toString()))
                .append('|').append(config.getString(XSettings.KEY_MESSAGE_TIME_PATTERN,
                        XSettings.DEFAULT_MESSAGE_TIME_PATTERN))
                .append('|').append(MessageTimeLogic.color(config, false))
        return (seconds * 2L + if (isSelf) 1L else 0L) * STYLE_WEIGHT + style.toString().hashCode()
    }

    /** 每条行只登记一次，行对象被回收后由弱引用自负其责。 */
    private fun remember(root: ViewGroup) {
        if (root.getTag(TAG_REMEMBERED) != null) return
        synchronized(roots) { roots.add(root) }
        root.setTag(TAG_REMEMBERED, true)
    }

    private fun snapshot(): List<ViewGroup> = synchronized(roots) { roots.toList() }

    /** 时间标签只加在行根容器的直接子层。 */
    private fun labelOf(root: ViewGroup): TextView? {
        for (index in 0 until root.childCount) {
            val child = root.getChildAt(index)
            if (child.tag == LABEL_TAG) return child as? TextView
        }
        return null
    }

    private fun decorate(root: ViewGroup, binding: ChatBinding, config: ConfigSource): Boolean {
        val info = binding.read(binding.messageOf(root))
        if (info == null) {
            clearLabel(root)
            return false
        }
        if (!MessageTimeLogic.accepts(info.createTimeSeconds, info.type, info.talker)) {
            clearLabel(root)
            return false
        }
        if (hasNativeTime(root, 0)) {
            trace("行内已有微信时间条，跳过：" + info.createTimeSeconds)
            clearLabel(root)
            return false
        }
        val isSelf = info.isSend != 0
        val attached = labelOf(root)
        // 行内时间、方向与样式都没变时跳过样式、布局与文案重设。
        val signature = signatureOf(info.createTimeSeconds, isSelf, config)
        if (attached != null && attached.parent != null &&
                attached.getTag(TAG_RENDERED) == signature) {
            return true
        }
        val label = ensureLabel(root, attached, isSelf, config)
        label.text = MessageTimeLogic.format(info.createTimeSeconds, config)
        label.visibility = View.VISIBLE
        label.setTag(TAG_RENDERED, signature)
        return true
    }

    private fun ensureLabel(
            root: ViewGroup,
            attached: TextView?,
            isSelf: Boolean,
            config: ConfigSource
    ): TextView {
        val label = attached ?: TextView(root.context).apply {
            tag = LABEL_TAG
            setSingleLine(true)
            gravity = Gravity.CENTER
        }
        applyStyle(label, config)
        applyLayout(root, label, isSelf, config)
        return label
    }

    private fun applyStyle(label: TextView, config: ConfigSource) {
        val night = (label.context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        var color = MessageTimeLogic.color(config, night)
        if ((color ushr 24) == 0) color = 0xFF888888.toInt()
        val size = config.getString(
                XSettings.KEY_MESSAGE_TIME_TEXT_SIZE,
                XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE.toString()
        ).toFloatOrNull() ?: XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        label.setTextColor(color)
        label.background = null
        label.includeFontPadding = false
    }

    private fun applyLayout(root: ViewGroup, label: TextView, isSelf: Boolean, config: ConfigSource) {
        if (root is RelativeLayout) {
            applyRelativeLayout(root, label, isSelf, config)
            return
        }
        val marginH = dp(root, floatOf(config, XSettings.KEY_MESSAGE_TIME_MARGIN_H,
                XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H))
        val marginV = dp(root, floatOf(config, XSettings.KEY_MESSAGE_TIME_MARGIN_V,
                XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V))
        val params: ViewGroup.LayoutParams = if (root is LinearLayout) {
            LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = marginH
                rightMargin = marginH
                topMargin = marginV
                bottomMargin = marginV
            }
        } else {
            ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = marginH
                rightMargin = marginH
                topMargin = marginV
                bottomMargin = marginV
            }
        }
        label.layoutParams = params
        label.gravity = if (isSelf) Gravity.END else Gravity.START
        if (label.parent == null) {
            try {
                if (root is LinearLayout && root.orientation == LinearLayout.VERTICAL) {
                    root.addView(label, 0)
                } else {
                    root.addView(label)
                }
            } catch (_: Throwable) {
                label.layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
                root.addView(label)
            }
        }
    }

    private fun applyRelativeLayout(
            root: RelativeLayout,
            label: TextView,
            isSelf: Boolean,
            config: ConfigSource
    ) {
        val avatar = findAvatarView(root, true) ?: findAvatarView(root, false) ?: return
        // 相对规则只认根容器的直接子 View，锚点取包裹头像的那层容器。
        val anchor = directChildOf(root, avatar) ?: avatar
        val anchorId = ensureViewId(anchor)
        trace("时间行对齐：方向=" + (if (isSelf) "自己" else "对方") +
                "，锚点=" + anchor.javaClass.simpleName)
        val marginH = dp(root, floatOf(config, XSettings.KEY_MESSAGE_TIME_MARGIN_H,
                XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H))
        val marginV = dp(root, floatOf(config, XSettings.KEY_MESSAGE_TIME_MARGIN_V,
                XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V))
        val params = RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            // 贴头像列顶边，只占头像这一列。
            addRule(RelativeLayout.ALIGN_TOP, anchorId)
            addRule(if (isSelf) RelativeLayout.ALIGN_RIGHT else RelativeLayout.ALIGN_LEFT, anchorId)
            topMargin = marginV
            if (isSelf) rightMargin = marginH else leftMargin = marginH
        }
        label.layoutParams = params
        label.setTag(TAG_ANCHOR, anchor)
        if (label.parent == null) root.addView(label)
        label.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        reservePadding(anchor, label.measuredHeight)
    }

    private fun clearLabel(root: ViewGroup) {
        val label = labelOf(root) ?: return
        val anchor = label.getTag(TAG_ANCHOR) as? View
        if (anchor != null) restorePadding(anchor)
        label.setTag(TAG_ANCHOR, null)
        (label.parent as? ViewGroup)?.removeView(label)
    }

    private fun findAvatarView(view: View?, visibleOnly: Boolean): View? {
        if (view == null) return null
        val name = view.javaClass.name
        if ((name == CHATTING_AVATAR_CLASS || name.contains("ChattingAvatar")) &&
                (!visibleOnly || view.visibility == View.VISIBLE)) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = findAvatarView(view.getChildAt(index), visibleOnly)
                if (found != null) return found
            }
        }
        return null
    }

    /** 行内是否已有微信自己的时间条。 */
    private fun hasNativeTime(view: View, depth: Int): Boolean {
        if (view !is ViewGroup) return false
        for (index in 0 until view.childCount) {
            val child = view.getChildAt(index)
            if (child is TextView && child.tag != LABEL_TAG && child.visibility == View.VISIBLE &&
                    child.background == null && isTimeText(child.text)) {
                return true
            }
            if (depth < NATIVE_TIME_DEPTH && hasNativeTime(child, depth + 1)) return true
        }
        return false
    }

    /** 文本是否为时间条形态。 */
    private fun isTimeText(raw: CharSequence?): Boolean {
        val text = raw?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.length > NATIVE_TIME_LENGTH) return false
        return TIME_TEXT.containsMatchIn(text)
    }

    /** 每个进程只记前几条诊断。 */
    private fun trace(message: String) {
        if (traces.getAndIncrement() >= TRACE_LIMIT) return
        XLog.i(TAG, message)
    }

    private fun directChildOf(root: View, descendant: View): View? {
        var current: View? = descendant
        while (current != null && current.parent !== root) {
            current = current.parent as? View
        }
        return current
    }

    private fun ensureViewId(view: View): Int {
        if (view.id == View.NO_ID) view.id = View.generateViewId()
        return view.id
    }

    private fun dp(view: View, value: Float): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, view.resources.displayMetrics
    ).toInt()

    private fun floatOf(config: ConfigSource, key: String, default: Float): Float =
            config.getString(key, default.toString()).toFloatOrNull() ?: default

    private fun reservePadding(anchor: View, labelHeight: Int) {
        if (labelHeight <= 0) return
        val stored = anchor.getTag(TAG_ORIGINAL_PADDING) as? IntArray
        val original = stored ?: intArrayOf(
                anchor.paddingLeft, anchor.paddingTop, anchor.paddingRight, anchor.paddingBottom
        ).also { anchor.setTag(TAG_ORIGINAL_PADDING, it) }
        // 从原始内边距算起，改字号反复重画时不会把上一次预留的空间累加进去。
        val top = maxOf(original[1], labelHeight)
        if (anchor.paddingLeft == original[0] && anchor.paddingTop == top &&
                anchor.paddingRight == original[2] && anchor.paddingBottom == original[3]) {
            return
        }
        anchor.setPadding(original[0], top, original[2], original[3])
    }

    private fun restorePadding(anchor: View) {
        val original = anchor.getTag(TAG_ORIGINAL_PADDING) as? IntArray ?: return
        anchor.setPadding(original[0], original[1], original[2], original[3])
        anchor.setTag(TAG_ORIGINAL_PADDING, null)
    }
}

/** 消息时间判定与渲染。 */
object MessageTimeLogic {

    private val OFFICIAL_TALKERS = arrayOf(
            "qqmail", "notifymessage", "mphelper", "brandsessionholder",
            "tmessage", "newsapp", "officialaccounts",
            "weixin", "qqsync", "fmessage", "floatbottle"
    )

    /** 是否为需要显示时间的普通消息；公众号与服务号会话整段都是推送，不挂时间。 */
    fun accepts(createTimeSeconds: Long, type: Int, talker: String?): Boolean {
        if (createTimeSeconds <= 0 || (type and 0xFFFF) >= 10000) return false
        if (talker == null) return true
        if (talker.startsWith("gh_")) return false
        return OFFICIAL_TALKERS.none { it == talker }
    }

    /** 按配置格式化时间。 */
    fun format(seconds: Long, config: ConfigSource): String {
        val raw = config.getString(
                XSettings.KEY_MESSAGE_TIME_PATTERN,
                XSettings.DEFAULT_MESSAGE_TIME_PATTERN
        )
        val pattern = raw.trim().ifEmpty { XSettings.DEFAULT_MESSAGE_TIME_PATTERN }
        return format(seconds, pattern, Locale.getDefault(), TimeZone.getDefault())
    }

    internal fun format(seconds: Long, pattern: String, locale: Locale, timeZone: TimeZone): String =
            formatter(pattern, locale, timeZone).format(Date(seconds * 1000L))

    /** 按格式、语言和时区取本线程的格式化器。 */
    private fun formatter(pattern: String, locale: Locale, timeZone: TimeZone): SimpleDateFormat {
        val holder = FORMATTERS.get() ?: FormatterHolder().also { FORMATTERS.set(it) }
        val cached = holder.formatter
        val cachedZone = holder.timeZone
        if (cached != null && holder.pattern == pattern && holder.locale == locale &&
                cachedZone != null && cachedZone.id == timeZone.id && cachedZone.hasSameRules(timeZone)) {
            return cached
        }
        val created = try {
            SimpleDateFormat(pattern, locale)
        } catch (_: Throwable) {
            SimpleDateFormat(XSettings.DEFAULT_MESSAGE_TIME_PATTERN, locale)
        }
        created.timeZone = timeZone.clone() as TimeZone
        holder.pattern = pattern
        holder.locale = locale
        holder.timeZone = timeZone.clone() as TimeZone
        holder.formatter = created
        return created
    }

    /** SimpleDateFormat 不是线程安全的，每个线程各持一份。 */
    private val FORMATTERS = ThreadLocal<FormatterHolder>()

    private class FormatterHolder {
        var pattern: String? = null
        var locale: Locale? = null
        var timeZone: TimeZone? = null
        var formatter: SimpleDateFormat? = null
    }

    /** 按深浅色取文字颜色。 */
    fun color(config: ConfigSource, night: Boolean): Int {
        val key = if (night) {
            XSettings.KEY_MESSAGE_TIME_TEXT_COLOR_DARK
        } else {
            XSettings.KEY_MESSAGE_TIME_TEXT_COLOR
        }
        val raw = config.getString(key, XSettings.DEFAULT_MESSAGE_TIME_TEXT_COLOR)
        return XSettings.parseColor(raw, 0xFF888888.toInt())
    }
}
