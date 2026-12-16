package com.x.feature

import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.config.ConfigSource
import com.x.config.XSettings
import com.x.feature.wechat.MessageTimeLogic

/** 仅在行的覆盖层绘制，保留原生时间和消息布局。 */
internal class AvatarTime private constructor(private val root: ViewGroup) : View.OnLayoutChangeListener, View.OnAttachStateChangeListener {
    private val label = TextView(root.context).apply {
        includeFontPadding = false
        setSingleLine()
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var anchor: View? = null
    private val bounds = Rect()
    private var above = false
    private var gap = 0
    private var offset = 0

    private fun render(avatar: View, seconds: Long, config: ConfigSource) {
        if (avatar !== anchor) {
            anchor?.removeOnLayoutChangeListener(this)
            anchor = avatar
            avatar.addOnLayoutChangeListener(this)
        }
        fun size(key: String, default: Float) =
                XSettings.messageTimeDimension(key, config.getString(key, "")) ?: default
        val density = root.resources.displayMetrics.density
        val night = root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        above = config.getString(XSettings.KEY_TIME_POSITION, "") == "above"
        gap = (size(XSettings.KEY_MESSAGE_TIME_MARGIN_V, XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V) * density).toInt()
        offset = (size(XSettings.KEY_MESSAGE_TIME_MARGIN_H, XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H) * density).toInt()
        label.text = MessageTimeLogic.format(seconds, config)
        label.textSize = size(XSettings.KEY_MESSAGE_TIME_TEXT_SIZE, XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE)
        label.setTextColor(MessageTimeLogic.color(config, night))
        label.measure(0, 0)
        layout()
    }

    private fun layout() {
        val view = anchor ?: return
        label.visibility = View.INVISIBLE
        if (view.width <= 0 || view.height <= 0 || !view.isShown || !root.isShown) return
        view.getDrawingRect(bounds)
        if (runCatching { root.offsetDescendantRectToMyCoords(view, bounds) }.isFailure) return
        val w = label.measuredWidth
        val h = label.measuredHeight
        if (w > root.width || h > root.height || bounds.isEmpty) return
        val left = bounds.centerX() < root.width / 2
        val x = (bounds.centerX() - w / 2 + if (left) offset else -offset).coerceIn(0, root.width - w)
        val y = top(above, bounds.top, bounds.bottom, h, gap, root.height)
        label.layout(x, y, x + w, y + h)
        label.visibility = View.VISIBLE
    }

    override fun onViewAttachedToWindow(v: View) { v.post { if (v.getTag(TAG) === this) layout() } }
    override fun onViewDetachedFromWindow(v: View) { label.visibility = View.INVISIBLE }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                oldL: Int, oldT: Int, oldR: Int, oldB: Int) = layout()

    companion object {
        private const val TAG = 0x7F0EFF04

        internal fun top(above: Boolean, start: Int, end: Int, height: Int, gap: Int, limit: Int) =
                (if (above) start - gap - height else end + gap).coerceIn(0, (limit - height).coerceAtLeast(0))

        private fun find(view: View, qq: Boolean): View? {
            if (view.visibility != View.VISIBLE) return null
            val name = view.javaClass.simpleName
            if (name.contains("ChattingAvatar") || qq && (name.contains("Avatar", true) ||
                    name.contains("HeadIcon", true) || name.contains("HeadImageView", true) ||
                    name.contains("FaceImage", true))) return view
            if (qq && view is android.widget.ImageView && view.id > 0) {
                val id = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
                if (id != null && (id.contains("avatar", true) || id.contains("head_icon", true))) return view
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), qq)?.let { return it }
            return null
        }

        fun bind(root: ViewGroup, seconds: Long, config: ConfigSource, qq: Boolean): Boolean {
            val avatar = find(root, qq)
            if (avatar == null) {
                clear(root)
                return false
            }
            val state = root.getTag(TAG) as? AvatarTime ?: AvatarTime(root).also {
                root.setTag(TAG, it)
                root.overlay.add(it.label)
                root.addOnLayoutChangeListener(it)
                root.addOnAttachStateChangeListener(it)
            }
            state.render(avatar, seconds, config)
            return true
        }

        fun clear(root: ViewGroup) {
            val state = root.getTag(TAG) as? AvatarTime ?: return
            root.removeOnAttachStateChangeListener(state)
            root.removeOnLayoutChangeListener(state)
            state.anchor?.removeOnLayoutChangeListener(state)
            root.overlay.remove(state.label)
            root.setTag(TAG, null)
        }
    }
}
