package com.x.feature

import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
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
    private val relativeRoot: RelativeLayout? = root as? RelativeLayout
    private val bounds = Rect()
    private var avatar: View? = null
    private var anchor: View? = null
    private var above = false
    private var gap = 0
    private var offset = 0
    private var labelWidth = 0
    private var labelHeight = 0
    private var lastText: String? = null
    private var lastTextSizeSp = Float.NaN
    private var lastColor = Int.MIN_VALUE
    private var originalPadding: IntArray? = null
    private var layoutSignature: Long? = null
    private var pendingLayout: View.OnLayoutChangeListener? = null

    private fun render(avatar: View, seconds: Long, config: ConfigSource) {
        if (avatar !== this.avatar) {
            this.avatar?.removeOnLayoutChangeListener(this)
            this.avatar = avatar
            if (relativeRoot == null) avatar.addOnLayoutChangeListener(this)
            layoutSignature = null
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
        if (relativeRoot != null) renderRelative(avatar) else renderOverlay()
    }

    private fun renderRelative(avatar: View) {
        val rel = relativeRoot ?: return
        val target = directChild(rel, avatar)
        if (target == null) {
            label.visibility = View.INVISIBLE
            return
        }
        anchor = target
        if (label.parent !== rel) {
            (label.parent as? ViewGroup)?.removeView(label)
            rel.addView(label)
        }
        updateRelativeLayout()
        if (rel.width <= 0 || target.width <= 0) ensurePendingLayout(rel)
    }

    private fun updateRelativeLayout() {
        val rel = relativeRoot ?: return
        val anchor = anchor ?: return
        val avatar = avatar ?: return
        val anchorId = if (anchor.id == View.NO_ID) View.generateViewId().also { anchor.id = it } else anchor.id
        avatar.getDrawingRect(bounds)
        if (runCatching { rel.offsetDescendantRectToMyCoords(avatar, bounds) }.isFailure) return
        val leftSide = rel.width > 0 && bounds.centerX() < rel.width / 2
        val inRootLeft = bounds.left
        val inRootRight = bounds.right
        avatar.getDrawingRect(bounds)
        if (anchor === avatar) {
            bounds.set(0, 0, avatar.width, avatar.height)
        } else {
            val group = anchor as? ViewGroup
            if (group == null || runCatching { group.offsetDescendantRectToMyCoords(avatar, bounds) }.isFailure) return
        }
        val anchorWidth = anchor.width
        val rootWidth = rel.width
        val geometryReady = rootWidth > 0 && anchorWidth > 0 && labelWidth > 0 && labelHeight > 0
        val centered = ((bounds.width() - labelWidth) / 2 + offset).coerceAtLeast(0)
        val horizontalMargin = when {
            !geometryReady -> 0
            leftSide -> bounds.left + centered
            else -> (anchorWidth - bounds.right) + centered
        }
        var signature = 17L
        signature = signature * 31 + anchorId
        signature = signature * 31 + if (above) 1 else 0
        signature = signature * 31 + gap
        signature = signature * 31 + offset
        signature = signature * 31 + labelWidth
        signature = signature * 31 + labelHeight
        signature = signature * 31 + anchorWidth
        signature = signature * 31 + rootWidth
        signature = signature * 31 + inRootLeft
        signature = signature * 31 + inRootRight
        signature = signature * 31 + if (leftSide) 1 else 0
        if (layoutSignature != signature) {
            layoutSignature = signature
            val params = RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.WRAP_CONTENT,
                    RelativeLayout.LayoutParams.WRAP_CONTENT
            )
            params.addRule(if (above) RelativeLayout.ABOVE else RelativeLayout.BELOW, anchorId)
            if (above) params.bottomMargin = gap else params.topMargin = gap
            if (leftSide) {
                params.addRule(RelativeLayout.ALIGN_LEFT, anchorId)
                params.leftMargin = horizontalMargin
            } else {
                params.addRule(RelativeLayout.ALIGN_RIGHT, anchorId)
                params.rightMargin = horizontalMargin
            }
            label.layoutParams = params
        }
        if (above) {
            val original = ensureOriginalPadding()
            val top = original[1] + labelHeight + gap
            if (rel.paddingLeft != original[0] || rel.paddingTop != top ||
                    rel.paddingRight != original[2] || rel.paddingBottom != original[3]) {
                rel.setPadding(original[0], top, original[2], original[3])
            }
        } else {
            restoreRootPadding()
        }
        label.visibility = if (geometryReady && avatar.isShown && rel.isShown) View.VISIBLE else View.INVISIBLE
        if (geometryReady) releasePendingLayout(rel)
    }

    private fun ensurePendingLayout(rel: RelativeLayout) {
        if (pendingLayout != null) return
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (rel.getTag(TAG) !== this) {
                releasePendingLayout(rel)
                return@OnLayoutChangeListener
            }
            updateRelativeLayout()
        }
        pendingLayout = listener
        rel.addOnLayoutChangeListener(listener)
    }

    private fun releasePendingLayout(rel: ViewGroup) {
        val listener = pendingLayout ?: return
        pendingLayout = null
        rel.removeOnLayoutChangeListener(listener)
    }

    private fun renderOverlay() {
        applyOverlayPadding()
        layoutOverlay()
    }

    private fun applyOverlayPadding() {
        val original = ensureOriginalPadding()
        val extra = labelHeight + gap
        val top = if (above) original[1] + extra else original[1]
        val bottom = if (above) original[3] else original[3] + extra
        if (root.paddingLeft != original[0] || root.paddingTop != top ||
                root.paddingRight != original[2] || root.paddingBottom != bottom) {
            root.setPadding(original[0], top, original[2], bottom)
        }
    }

    private fun layoutOverlay() {
        val avatar = avatar ?: return
        label.visibility = View.INVISIBLE
        if (!root.isShown || !avatar.isShown || avatar.width <= 0 || avatar.height <= 0) return
        avatar.getDrawingRect(bounds)
        if (runCatching { root.offsetDescendantRectToMyCoords(avatar, bounds) }.isFailure) return
        val w = label.measuredWidth
        val h = label.measuredHeight
        if (w <= 0 || h <= 0 || w > root.width || h > root.height || bounds.isEmpty) return
        val left = bounds.centerX() < root.width / 2
        val x = (bounds.centerX() - w / 2 + if (left) offset else -offset).coerceIn(0, root.width - w)
        val y = top(above, bounds.top, bounds.bottom, h, gap, root.height)
        label.layout(x, y, x + w, y + h)
        label.visibility = View.VISIBLE
    }

    private fun ensureOriginalPadding(): IntArray {
        originalPadding?.let { return it }
        return intArrayOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom).also {
            originalPadding = it
        }
    }

    private fun restoreRootPadding() {
        val original = originalPadding ?: return
        if (root.paddingLeft != original[0] || root.paddingTop != original[1] ||
                root.paddingRight != original[2] || root.paddingBottom != original[3]) {
            root.setPadding(original[0], original[1], original[2], original[3])
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        if (v.getTag(TAG) !== this) return
        v.post {
            if (v.getTag(TAG) !== this) return@post
            if (relativeRoot != null) updateRelativeLayout() else layoutOverlay()
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        if (relativeRoot == null) label.visibility = View.INVISIBLE
    }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
        if (relativeRoot == null && root.getTag(TAG) === this) layoutOverlay()
    }

    companion object {
        private const val TAG = 0x7F0EFF04

        internal fun top(above: Boolean, start: Int, end: Int, height: Int, gap: Int, limit: Int) =
                (if (above) start - gap - height else end + gap).coerceIn(0, (limit - height).coerceAtLeast(0))

        private fun directChild(root: ViewGroup, view: View): View? {
            var current: View = view
            while (current.parent !== root) {
                current = current.parent as? View ?: return null
            }
            return current
        }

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
                root.addOnAttachStateChangeListener(it)
                if (it.relativeRoot == null) {
                    root.overlay.add(it.label)
                    root.addOnLayoutChangeListener(it)
                }
            }
            state.render(avatar, seconds, config)
            return true
        }

        fun clear(root: ViewGroup) {
            val state = root.getTag(TAG) as? AvatarTime ?: return
            root.removeOnAttachStateChangeListener(state)
            root.removeOnLayoutChangeListener(state)
            state.avatar?.removeOnLayoutChangeListener(state)
            state.relativeRoot?.let(state::releasePendingLayout)
            state.restoreRootPadding()
            if (state.relativeRoot != null) {
                (state.label.parent as? ViewGroup)?.removeView(state.label)
            } else {
                root.overlay.remove(state.label)
            }
            root.setTag(TAG, null)
        }
    }
}
