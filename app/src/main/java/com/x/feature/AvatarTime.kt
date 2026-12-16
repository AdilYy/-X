package com.x.feature

import android.content.res.Configuration
import android.graphics.Rect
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
        setSingleLine()
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isLongClickable = false
        isFocusable = false
    }
    private val bounds = Rect()
    private val clip = Rect()
    private var avatar: View? = null
    private var above = false
    private var gap = 0
    private var offset = 0
    private var labelWidth = 0
    private var labelHeight = 0
    private var lastText: String? = null
    private var lastTextSizeSp = Float.NaN
    private var lastColor = Int.MIN_VALUE
    private var appliedScale = 1f
    private var appliedShift = 0f

    private fun render(avatar: View, seconds: Long, config: ConfigSource) {
        if (avatar !== this.avatar) {
            restoreAvatar()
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
        label.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        labelWidth = label.measuredWidth
        labelHeight = label.measuredHeight
        layoutOverlay()
    }

    private fun restoreAvatar() {
        val view = avatar ?: return
        if (appliedScale != 1f && view.scaleX == appliedScale && view.scaleY == appliedScale) {
            view.scaleX = 1f
            view.scaleY = 1f
        }
        if (appliedShift != 0f && view.translationY == appliedShift) view.translationY = 0f
        appliedScale = 1f
        appliedShift = 0f
    }

    private fun layoutOverlay() {
        val view = avatar ?: return
        label.visibility = View.INVISIBLE
        restoreAvatar()
        if (!root.isShown || !view.isShown || view.width <= 0 || view.height <= 0) return
        if (view.scaleX != 1f || view.scaleY != 1f || view.translationY != 0f) return
        view.getDrawingRect(bounds)
        if (runCatching { root.offsetDescendantRectToMyCoords(view, bounds) }.isFailure) return
        // 中间容器可能只包住头像，移动时要避开它的裁剪边界。
        var minY = 0
        var maxY = root.height
        var parent = view.parent as? ViewGroup
        while (parent != null && parent !== root) {
            if (parent.clipChildren) {
                parent.getDrawingRect(clip)
                root.offsetDescendantRectToMyCoords(parent, clip)
                minY = maxOf(minY, clip.top)
                maxY = minOf(maxY, clip.bottom)
            }
            parent = parent.parent as? ViewGroup
        }
        val position = place(root.width, root.height, bounds.left, bounds.top, bounds.right, bounds.bottom,
                labelWidth, labelHeight, above, gap, offset, minY, maxY) ?: return
        val scale = position.avatarHeight.toFloat() / view.height
        val shift = position.avatarTop - bounds.top - view.pivotY * (1f - scale)
        if (scale != 1f || shift != 0f) {
            appliedScale = scale
            appliedShift = shift
            view.scaleX = scale
            view.scaleY = scale
            view.translationY = shift
        }
        label.pivotX = 0f
        label.pivotY = 0f
        label.scaleX = position.textScale
        label.scaleY = position.textScale
        label.layout(position.x, position.y, position.x + labelWidth, position.y + labelHeight)
        label.visibility = View.VISIBLE
    }

    override fun onViewAttachedToWindow(v: View) {
        v.post { if (v.getTag(TAG) === this) layoutOverlay() }
    }

    override fun onViewDetachedFromWindow(v: View) {
        label.visibility = View.INVISIBLE
        restoreAvatar()
    }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
        if (root.getTag(TAG) === this) layoutOverlay()
    }

    internal data class Placement(val x: Int, val y: Int, val textScale: Float,
                                  val avatarTop: Int, val avatarHeight: Int)

    companion object {
        private const val TAG = 0x7F0EFF04

        /** 时间始终留在头像列，先使用空白，再在短消息内为时间让出最少空间。 */
        internal fun place(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int,
                           textWidth: Int, textHeight: Int, above: Boolean, gap: Int, offset: Int,
                           minY: Int = 0, maxY: Int = height): Placement? {
            val size = bottom - top
            if (left < 0 || right > width || left >= right || top < 0 || bottom > height || size <= 0 ||
                    textWidth <= 0 || textHeight <= 0) return null
            val incoming = left + right <= width
            val column = if (incoming) right else width - left
            val minAvatar = (size * 4 + 4) / 5
            if (minY > top || maxY < bottom) return null
            val available = if (above) maxY else height - minY
            val scale = minOf(1f, column.toFloat() / textWidth, (available - minAvatar).toFloat() / textHeight)
            if (scale < 0.6f) return null
            val w = kotlin.math.ceil(textWidth * scale).toInt().coerceAtMost(column)
            val h = kotlin.math.ceil(textHeight * scale).toInt()
            val avatarHeight = minOf(size, available - h)
            val space = gap.coerceIn(0, available - h - avatarHeight)
            val avatarTop = if (above) maxOf(top, h + space)
                    else minOf(top, height - h - space - avatarHeight)
            val y = if (above) avatarTop - h - space else avatarTop + avatarHeight + space
            val center = (left + right - w) / 2
            val x = if (incoming) (center + offset).coerceIn(0, right - w)
                    else (center - offset).coerceIn(left, width - w)
            return Placement(x, y, scale, avatarTop, avatarHeight)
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
            state.restoreAvatar()
            root.overlay.remove(state.label)
            root.setTag(TAG, null)
        }
    }
}
