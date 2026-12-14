package com.x.feature.qq

import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.adapt.qq.QqTargets
import com.x.compat.qq.QqAccess
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.Feature
import com.x.feature.FeatureContext
import com.x.feature.wechat.FeatureSwitch
import com.x.feature.wechat.MessageTimeLogic
import io.github.libxposed.api.XposedInterface
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * QQ 消息时间：在每条消息上方显示发送时间。
 *
 * 标签以子视图形式挂在消息行的 ViewGroupOverlay 上，固定画在行顶留出的空档里，空档由行根的
 * 上内边距顶出来，每行高度一致。QQ 自带的时间条与标签显示同一段时间，渲染时隐藏它，功能关闭
 * 或行复用时再恢复。同一行内容没变时不重设样式与排版，滚动复用不会反复重绘。
 */
class QqMessageTimeFeature : Feature {

    override val spec = QqFeatures.MESSAGE_TIME

    private lateinit var config: ConfigSource
    private lateinit var loader: ClassLoader
    private var diagnostics: SharedPreferences? = null

    /** 诊断日志的采样计数。 */
    private val samples = AtomicInteger()

    /** 已挂过标签的消息行，弱引用让回收后的行自己消失。 */
    private val roots = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())

    /** 已经打过画像的会话，避免刷屏。 */
    private val profiled = Collections.synchronizedSet(HashSet<String>())

    override fun install(context: FeatureContext) {
        config = context.config
        loader = context.loader
        diagnostics = context.diagnostics
        val bind = context.target(QqTargets.CHAT_ITEM_BIND)
        if (bind == null) {
            XLog.w(TAG, "气泡绑定钩子未命中，消息时间不可用")
            return
        }
        val hooked = context.hooks.hook(
                bind,
                XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val holder = chain.thisObject
                    if (holder != null) {
                        val root = itemViewOf(holder)
                        if (root != null) decorate(root, messageOf(holder))
                    }
                    result
                },
                "$ID.bind"
        )
        if (hooked != null) XLog.i(TAG, "消息时间钩子已装：气泡绑定")
    }

    /** 从气泡 ViewHolder 取整行的 itemView，取不到时退回气泡容器。 */
    private fun itemViewOf(holder: Any): ViewGroup? {
        val item = try {
            Reflect.field(holder.javaClass, ITEM_VIEW)?.get(holder)
        } catch (_: Throwable) {
            null
        }
        if (item is ViewGroup) return item
        val view = try {
            Reflect.methodOrNull(holder.javaClass, QqTargets.BUBBLE_VIEW)?.invoke(holder)
        } catch (_: Throwable) {
            null
        }
        return view as? ViewGroup
    }

    /** 从气泡 ViewHolder 取当前消息。 */
    private fun messageOf(holder: Any): Any? = try {
        Reflect.methodOrNull(holder.javaClass, QqTargets.BUBBLE_MESSAGE)?.invoke(holder)
    } catch (_: Throwable) {
        null
    }

    override fun onConfigChanged(featureId: String, enabled: Boolean) {
        if (featureId == spec.id) refresh()
    }

    override fun onAppearanceChanged(featureId: String) {
        if (featureId == spec.id) refresh()
    }

    /** 按当前配置重画所有还活着的行。 */
    private fun refresh() {
        MAIN.post {
            val alive = synchronized(roots) { roots.toList() }
            XLog.i(TAG, "外观配置变化，重画 ${alive.size} 行")
            for (root in alive) {
                try {
                    val row = rowOf(root) ?: continue
                    row.invalidate()
                    attach(root, row.item)
                } catch (throwable: Throwable) {
                    XLog.w(TAG, "消息时间重绘失败：${throwable.javaClass.simpleName}")
                }
            }
        }
    }

    /** 每个会话首次出现时打一条记录画像，用来核对过滤规则。 */
    private fun profile(record: Any) {
        if (!profiled.add(QqAccess.peerUid(loader, record))) return
        XLog.i(TAG, "消息画像：${QqAccess.profile(loader, record)}")
    }

    private fun decorate(root: ViewGroup, item: Any?) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                attach(root, item)
            } catch (throwable: Throwable) {
                XLog.w(TAG, "消息时间渲染失败：${throwable.javaClass.simpleName}")
            }
            return
        }
        root.post { decorate(root, item) }
    }

    private fun attach(root: ViewGroup, item: Any?) {
        if (!enabled()) {
            trace { "跳过：开关未开" }
            clear(root)
            return
        }
        val record = QqAccess.msgRecord(loader, item)
        if (record == null) {
            trace { "跳过：取不到消息记录，item=${item?.javaClass?.simpleName}" }
            clear(root)
            return
        }
        profile(record)
        if (QqAccess.isNoticeChat(loader, record)) {
            trace { "跳过：服务号/通知会话，${QqAccess.profile(loader, record)}" }
            clear(root)
            return
        }
        val seconds = QqAccess.msgTime(loader, record)
        if (seconds <= 0L || QqAccess.isAnyGrayTip(loader, record)) {
            trace { "跳过：seconds=$seconds，灰条=${QqAccess.isAnyGrayTip(loader, record)}" }
            clear(root)
            return
        }
        val row = rowOf(root) ?: Row(root).also {
            root.setTag(ROW_TAG, it)
            synchronized(roots) { roots.add(root) }
        }
        val native = row.findNativeTime()
        val sender = QqAccess.sender(loader, record)
        val isSelf = currentUid().let { it.isNotEmpty() && sender == it }
        row.item = item
        if (row.matches(seconds, isSelf, native != null)) return
        row.render(seconds, isSelf, native)
        XDiagnostics.hit(diagnostics, ID)
        trace { "已渲染：文本=${row.label.text}，宿主时间条=${native?.text ?: "无"}" }
    }

    /** 每个进程只记前几条，够定位失败原因又不刷日志。 */
    private fun trace(message: () -> String) {
        if (samples.getAndIncrement() >= SAMPLE_LIMIT) return
        XLog.i(TAG, message())
    }

    private fun rowOf(root: ViewGroup): Row? = root.getTag(ROW_TAG) as? Row

    private fun clear(root: ViewGroup) {
        val row = rowOf(root) ?: return
        root.setTag(ROW_TAG, null)
        synchronized(roots) { roots.remove(root) }
        row.release()
    }

    private fun enabled(): Boolean =
            FeatureSwitch.on(config, XConfig.KEY_MESSAGE_TIME, XConfig.DEFAULT_MESSAGE_TIME)

    private fun currentUid(): String = QqAccess.currentUid(loader, QqAccess.appRuntime(loader))

    private fun night(view: View): Boolean =
            (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES

    private fun sizePx(view: View): Float = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            floatOf(XSettings.KEY_MESSAGE_TIME_TEXT_SIZE, XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE),
            view.resources.displayMetrics
    )

    private fun dp(view: View, value: Float): Int =
            (value * view.resources.displayMetrics.density).toInt()

    private fun floatOf(key: String, default: Float): Float =
            XSettings.messageTimeDimension(key, config.getString(key, "")) ?: default

    /** 一行消息的时间标签：原始内边距在首次挂上时记下，关掉功能时原样还原。 */
    private inner class Row(private val root: ViewGroup) {

        val label = TextView(root.context).apply {
            setSingleLine(true)
            includeFontPadding = false
            visibility = View.VISIBLE
        }

        var item: Any? = null

        private var originalTop = -1

        private var resize: View.OnLayoutChangeListener? = null

        private var band = 0

        /** 标签文字高度与顶部留白，改字号或间距后按新值重摆。 */
        private var textHeight = 0
        private var inset = 0

        /** 让位的宿主时间条，功能关闭或行复用时恢复显示。 */
        private var native: TextView? = null

        private var nativeVisibility = View.VISIBLE

        /** 当前行已经渲染的内容指纹，用来跳过滚动复用的重复设置。 */
        private var signature = Long.MIN_VALUE

        /** 样式指纹缓存，[invalidate] 时作废。 */
        private var style = Long.MIN_VALUE

        /** 行内宿主自带的时间视图。 */
        fun findNativeTime(): TextView? = findTimeView(root)

        fun matches(seconds: Long, isSelf: Boolean, hasNative: Boolean): Boolean {
            if (label.parent == null) return false
            return signature == signatureOf(seconds, isSelf, hasNative)
        }

        fun invalidate() {
            signature = Long.MIN_VALUE
            style = Long.MIN_VALUE
        }

        /** 行内容指纹：时间、方向、宿主时间条与当前样式，任一变化都要重画。 */
        private fun signatureOf(seconds: Long, isSelf: Boolean, hasNative: Boolean): Long {
            val base = (seconds * 2L + if (isSelf) 1L else 0L) * 4L + if (hasNative) 2L else 0L
            return base * STYLE_WEIGHT + styleOf()
        }

        /** 样式指纹：字号、边距、颜色、格式变了，滚动复用的行也要按新样式补画。 */
        private fun styleOf(): Long {
            if (style != Long.MIN_VALUE) return style
            val text = StringBuilder()
                    .append(floatOf(XSettings.KEY_MESSAGE_TIME_TEXT_SIZE,
                            XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE))
                    .append('|').append(floatOf(XSettings.KEY_MESSAGE_TIME_MARGIN_H,
                            XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H))
                    .append('|').append(floatOf(XSettings.KEY_MESSAGE_TIME_MARGIN_V,
                            XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V))
                    .append('|').append(config.getString(XSettings.KEY_MESSAGE_TIME_PATTERN,
                            XSettings.DEFAULT_MESSAGE_TIME_PATTERN))
                    .append('|').append(MessageTimeLogic.color(config, night(root)))
            style = text.toString().hashCode().toLong()
            return style
        }

        /** 写入文案与样式；标签固定在行顶的空档里，宿主自带的时间条让位。 */
        fun render(seconds: Long, isSelf: Boolean, native: TextView?) {
            val color = MessageTimeLogic.color(config, night(root)).let {
                if ((it ushr 24) == 0) FALLBACK_COLOR else it
            }
            val marginH = dp(root, floatOf(XSettings.KEY_MESSAGE_TIME_MARGIN_H,
                    XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H))
            val marginV = dp(root, floatOf(XSettings.KEY_MESSAGE_TIME_MARGIN_V,
                    XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V))
            label.setTextColor(color)
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx(root))
            label.gravity = (if (isSelf) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL
            label.setPadding(marginH, 0, marginH, 0)
            label.text = MessageTimeLogic.format(seconds, config)
            // 与微信同一套算法：垂直间距只留上方一份，标签占位随字号和间距长高。
            textHeight = (label.paint.descent() - label.paint.ascent()).toInt()
            inset = marginV
            band = textHeight + inset
            if (originalTop < 0) originalTop = root.paddingTop
            holdNative(native)
            val padding = originalTop + band
            if (root.paddingTop != padding) {
                root.setPadding(root.paddingLeft, padding, root.paddingRight, root.paddingBottom)
            }
            if (label.parent == null) root.overlay.add(label)
            if (resize == null) {
                // 绑定时行还没测量，宽度为 0；量到尺寸后再摆一次标签。
                val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    layoutLabel()
                }
                root.addOnLayoutChangeListener(listener)
                resize = listener
            }
            layoutLabel()
            signature = signatureOf(seconds, isSelf, native != null)
        }

        /** 宿主时间条和标签显示同一段时间，隐藏它避免一行出现两份时间。 */
        private fun holdNative(view: TextView?) {
            if (native !== view) {
                restoreNative()
                native = view
                // GONE 只会是我们自己设的，记录时按可见处理，避免恢复不回来。
                nativeVisibility = if (view == null || view.visibility == View.GONE) {
                    View.VISIBLE
                } else {
                    view.visibility
                }
            }
            val current = native ?: return
            if (current.visibility != View.GONE) current.visibility = View.GONE
        }

        private fun restoreNative() {
            val current = native ?: return
            if (current.visibility != nativeVisibility) current.visibility = nativeVisibility
            native = null
            nativeVisibility = View.VISIBLE
        }

        private fun layoutLabel() {
            val width = root.width
            if (width <= 0 || textHeight <= 0) return
            val top = (if (originalTop >= 0) originalTop else 0) + inset
            label.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(textHeight, View.MeasureSpec.EXACTLY)
            )
            label.layout(0, top, width, top + textHeight)
        }

        fun release() {
            if (label.parent != null) root.overlay.remove(label)
            resize?.let { root.removeOnLayoutChangeListener(it) }
            resize = null
            restoreNative()
            if (originalTop >= 0) {
                root.setPadding(root.paddingLeft, originalTop, root.paddingRight, root.paddingBottom)
                originalTop = -1
            }
            band = 0
            textHeight = 0
            inset = 0
            signature = Long.MIN_VALUE
        }
    }

    /**
     * 行内宿主自带的时间视图：QQ 把它放在行顶的独立容器里。
     *
     * 不看可见性，隐藏过的行复用回来仍然认得同一个视图，不会在「隐藏 + 重新找到」之间来回切换。
     */
    private fun findTimeView(root: ViewGroup): TextView? {
        fun walk(view: View, depth: Int): TextView? {
            if (view is TextView && isTimeText(view.text) &&
                    topIn(root, view) <= dp(root, NATIVE_TIME_TOP_DP)) return view
            if (view !is ViewGroup || depth >= MAX_TIME_VIEW_DEPTH) return null
            for (index in 0 until view.childCount) {
                val found = walk(view.getChildAt(index), depth + 1)
                if (found != null) return found
            }
            return null
        }
        for (index in 0 until root.childCount) {
            val found = walk(root.getChildAt(index), 0)
            if (found != null) return found
        }
        return null
    }

    private fun isTimeText(raw: CharSequence?): Boolean {
        val text = raw?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.length > TIME_TEXT_MAX) return false
        return TIME_PATTERN.containsMatchIn(text)
    }

    /** 目标视图在行根视图坐标系里的顶部偏移。 */
    private fun topIn(root: View, target: View): Int {
        var offset = 0
        var current: View? = target
        while (current != null && current !== root) {
            offset += current.top
            current = current.parent as? View
        }
        return if (current === root) offset else 0
    }

    companion object {
        private const val ID = "qq_message_time"
        private const val TAG = "X/QqMessageTime"
        /** 行根上的标签槽，避开宿主自己使用的 tag。 */
        private const val ROW_TAG = 0x7F0EFF10
        private const val FALLBACK_COLOR = 0xFF888888.toInt()

        /** ViewHolder 上取整行视图的字段名。 */
        private const val ITEM_VIEW = "itemView"

        /** 每个进程最多记录的诊断条数。 */
        private const val SAMPLE_LIMIT = 4

        /** 指纹里样式部分的权重，避开时间与方向那几位。 */
        private const val STYLE_WEIGHT = 1_000_003L

        /** 宿主时间视图的文本特征。 */
        private val TIME_PATTERN = Regex("\\d{1,2}:\\d{2}")
        private const val TIME_TEXT_MAX = 16

        private const val MAX_TIME_VIEW_DEPTH = 8
        private const val NATIVE_TIME_TOP_DP = 56f

        private val MAIN = Handler(Looper.getMainLooper())
    }
}
