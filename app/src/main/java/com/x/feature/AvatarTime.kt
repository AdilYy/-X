package com.x.feature

import android.content.res.Configuration
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.x.config.ConfigSource
import com.x.config.XSettings
import com.x.feature.wechat.MessageTimeLogic

/** 在消息行内按头像位置摆放时间，保留原生时间和宿主消息布局。 */
internal class AvatarTime private constructor(private val root: ViewGroup) : View.OnLayoutChangeListener, View.OnAttachStateChangeListener {
    private val label = TextView(root.context).apply {
        includeFontPadding = false
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        setPadding(0, 0, 0, 0)
        setSingleLine(false)
        breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isLongClickable = false
        isFocusable = false
    }
    private val bounds = Rect()
    private val ink = Rect()
    private var avatar: View? = null
    private var above = false
    private var gap = 0
    private var offset = 0
    private var lastText: String? = null
    private var lastTextSizeSp = Float.NaN
    private var lastColor = Int.MIN_VALUE
    private var baseTop = root.paddingTop
    private var baseBottom = root.paddingBottom
    private var extraTop = 0
    private var extraBottom = 0
    private val edge = (2 * root.resources.displayMetrics.density).toInt()
    private val updateSpacing = Runnable {
        if (root.getTag(TAG) === this && root.isAttachedToWindow) layoutOverlay(true)
    }

    private fun render(avatar: View, seconds: Long, config: ConfigSource) {
        if (avatar !== this.avatar) {
            this.avatar?.removeOnLayoutChangeListener(this)
            this.avatar = avatar
            avatar.addOnLayoutChangeListener(this)
        }
        fun size(key: String, default: Float) =
                XSettings.messageTimeDimension(key, config.getString(key, "")) ?: default
        val density = root.resources.displayMetrics.density
        val night = root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        above = config.getString(XSettings.KEY_TIME_POSITION, "") == "above"
        gap = (size(XSettings.KEY_MESSAGE_TIME_MARGIN_V, XSettings.DEFAULT_MESSAGE_TIME_MARGIN_V) * density).toInt()
        offset = (size(XSettings.KEY_MESSAGE_TIME_MARGIN_H, XSettings.DEFAULT_MESSAGE_TIME_MARGIN_H) * density).toInt()
        val text = MessageTimeLogic.format(seconds, config)
        if (lastText != text) {
            label.text = text
            lastText = text
        }
        val textSizeSp = size(XSettings.KEY_MESSAGE_TIME_TEXT_SIZE, XSettings.DEFAULT_MESSAGE_TIME_TEXT_SIZE)
        if (lastTextSizeSp != textSizeSp) {
            label.textSize = textSizeSp
            lastTextSizeSp = textSizeSp
        }
        val color = MessageTimeLogic.color(config, night)
        if (lastColor != color) {
            label.setTextColor(color)
            lastColor = color
        }
        layoutOverlay()
    }

    private fun syncPadding() {
        if (root.paddingTop != baseTop + extraTop) {
            baseTop = root.paddingTop
            extraTop = 0
        }
        if (root.paddingBottom != baseBottom + extraBottom) {
            baseBottom = root.paddingBottom
            extraBottom = 0
        }
    }

    private fun setSpacing(top: Int, bottom: Int) {
        if (extraTop == top && extraBottom == bottom) return
        extraTop = top
        extraBottom = bottom
        if (root.isPaddingRelative) {
            root.setPaddingRelative(root.paddingStart, baseTop + top, root.paddingEnd, baseBottom + bottom)
        } else {
            root.setPadding(root.paddingLeft, baseTop + top, root.paddingRight, baseBottom + bottom)
        }
    }

    private fun layoutOverlay(applySpacing: Boolean = false) {
        val view = avatar ?: return
        label.visibility = View.INVISIBLE
        if (!root.isShown || !view.isShown || view.width <= 0 || view.height <= 0 || root.width <= 0) return
        view.getDrawingRect(bounds)
        if (runCatching { root.offsetDescendantRectToMyCoords(view, bounds) }.isFailure) return
        val column = columnWidth(root.width, bounds.left, bounds.right)
        if (column <= 0) return
        label.measure(
                View.MeasureSpec.makeMeasureSpec(column, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val lines = label.layout ?: return
        val text = lines.text.toString()
        var first = label.measuredHeight
        var last = 0
        for (i in 0 until lines.lineCount) {
            label.paint.getTextBounds(text, lines.getLineStart(i), lines.getLineVisibleEnd(i), ink)
            if (ink.isEmpty) continue
            val baseline = lines.getLineBaseline(i)
            first = minOf(first, baseline + ink.top)
            last = maxOf(last, baseline + ink.bottom)
        }
        if (last <= first) return
        // 同字号的数字共用高度，时间位置按实际字形边缘对齐。
        label.paint.getTextBounds("0123456789", 0, 10, ink)
        val reserve = maxOf(last - first, ink.height() + lines.getLineBaseline(lines.lineCount - 1) -
                lines.getLineBaseline(0))
        syncPadding()
        val position = place(root.width, root.height, bounds.left, bounds.top, bounds.right, bounds.bottom,
                label.measuredWidth, first, last, above, gap, offset, reserve, edge,
                if (above) extraTop else extraBottom)
        label.layout(position.x, position.y, position.x + label.measuredWidth, position.y + label.measuredHeight)
        label.visibility = View.VISIBLE
        val top = if (above) position.extra else 0
        val bottom = if (above) 0 else position.extra
        if (applySpacing) {
            setSpacing(top, bottom)
        } else if (top != extraTop || bottom != extraBottom) {
            root.removeCallbacks(updateSpacing)
            root.post(updateSpacing)
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        v.post { if (v.getTag(TAG) === this) layoutOverlay() }
    }

    override fun onViewDetachedFromWindow(v: View) {
        label.visibility = View.INVISIBLE
        root.removeCallbacks(updateSpacing)
    }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
        if (root.getTag(TAG) === this) layoutOverlay()
    }

    internal data class Placement(val x: Int, val y: Int, val extra: Int)

    companion object {
        private const val TAG = 0x7F0EFF04

        internal fun columnWidth(width: Int, left: Int, right: Int): Int =
                if (left + right <= width) right else width - left

        /** 时间留在头像列，消息行只补足字形与外侧间距所需的空间。 */
        internal fun place(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int,
                           textWidth: Int, first: Int, last: Int, above: Boolean, gap: Int, offset: Int,
                           reserve: Int, edge: Int, applied: Int): Placement {
            val center = (left + right - textWidth) / 2
            val x = if (left + right <= width) (center + offset).coerceIn(0, right - textWidth)
                    else (center - offset).coerceIn(left, width - textWidth)
            val y = if (above) top - gap - last else bottom + gap - first
            val available = (if (above) top else height - bottom) - applied
            val extra = (reserve + gap + edge - available.coerceAtLeast(0)).coerceAtLeast(0)
            return Placement(x, y, extra)
        }

        private fun find(view: View, qq: Boolean): View? {
            if (view.visibility != View.VISIBLE) return null
            val name = view.javaClass.simpleName
            val named = name.contains("ChattingAvatar") || qq && (name.contains("Avatar", true) ||
                    name.contains("HeadIcon", true) || name.contains("HeadImageView", true) ||
                    name.contains("FaceImage", true))
            if (named && view !is ViewGroup) return view
            if (qq && view is android.widget.ImageView && view.id > 0) {
                val id = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
                if (id != null && (id.contains("avatar", true) || id.contains("head_icon", true))) return view
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), qq)?.let { return it }
            return view.takeIf { named }
        }

        fun bind(root: ViewGroup, seconds: Long, config: ConfigSource, qq: Boolean): Boolean {
            val avatar = find(root, qq)
            if (avatar == null) {
                clear(root)
                return false
            }
            val state = root.getTag(TAG) as? AvatarTime ?: AvatarTime(root).also {
                root.setTag(TAG, it)
                root.addOnAttachStateChangeListener(it)
                root.overlay.add(it.label)
                root.addOnLayoutChangeListener(it)
            }
            state.render(avatar, seconds, config)
            return true
        }

        fun clear(root: ViewGroup) {
            val state = root.getTag(TAG) as? AvatarTime ?: return
            root.removeOnAttachStateChangeListener(state)
            root.removeOnLayoutChangeListener(state)
            state.avatar?.removeOnLayoutChangeListener(state)
            root.removeCallbacks(state.updateSpacing)
            state.syncPadding()
            state.setSpacing(0, 0)
            root.overlay.remove(state.label)
            root.setTag(TAG, null)
        }
    }
}
