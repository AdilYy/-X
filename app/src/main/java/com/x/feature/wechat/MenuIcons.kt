package com.x.feature.wechat

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/** 菜单图标类别。 */
enum class MenuIconKind {
    REPEAT, EDIT, RESTORE, SHARE, DOWNLOAD, LIKE, COMMENT
}

/** 长按菜单自绘图标的公共画笔与尺寸。 */
private abstract class MenuIcon : Drawable() {

    protected val density = Resources.getSystem().displayMetrics.density
    protected val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    protected val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val shape = Path()

    /** 绘制图标内容。 */
    protected abstract fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path)

    /** 绘制图标。 */
    override fun draw(canvas: Canvas) {
        val size = minOf(bounds.width(), bounds.height()).toFloat()
        if (size <= 0f) return
        stroke.strokeWidth = maxOf(2f * density, size * 0.083f)
        drawIcon(canvas, bounds.exactCenterX(), bounds.exactCenterY(), size, shape)
    }

    /** 设置透明度。 */
    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
        fill.alpha = alpha
        text.alpha = alpha
        invalidateSelf()
    }

    /** 设置颜色过滤。 */
    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        fill.colorFilter = colorFilter
        text.colorFilter = colorFilter
        invalidateSelf()
    }

    /** 返回像素格式。 */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    /** 图标宽度。 */
    override fun getIntrinsicWidth(): Int = (24f * density).roundToInt()

    /** 图标高度。 */
    override fun getIntrinsicHeight(): Int = (24f * density).roundToInt()
}

/** 复读图标：圆环内 +1。 */
private class RepeatIcon : MenuIcon() {
    /** 绘制圆环与 +1。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        canvas.drawCircle(cx, cy, size * 0.38f, stroke)
        text.textSize = size * 0.34f
        val baseline = cy - (text.fontMetrics.ascent + text.fontMetrics.descent) / 2f
        canvas.drawText("+1", cx, baseline, text)
    }
}

/** 修改图标：铅笔。 */
private class EditIcon : MenuIcon() {
    /** 绘制笔身与笔尖。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        shape.reset()
        shape.moveTo(cx - 0.32f * size, cy + 0.32f * size)
        shape.lineTo(cx + 0.24f * size, cy - 0.24f * size)
        canvas.drawPath(shape, stroke)
        shape.reset()
        shape.moveTo(cx - 0.32f * size, cy + 0.32f * size)
        shape.lineTo(cx - 0.20f * size, cy + 0.20f * size)
        shape.lineTo(cx - 0.36f * size, cy + 0.20f * size)
        shape.close()
        canvas.drawPath(shape, fill)
    }
}

/** 还原图标：回环箭头。 */
private class RestoreIcon : MenuIcon() {
    /** 绘制回环箭头。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        val radius = size * 0.30f
        canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius,
                -40f, 280f, false, stroke)
        shape.reset()
        shape.moveTo(cx - radius * 0.95f, cy - radius * 0.60f)
        shape.lineTo(cx - radius * 0.35f, cy - radius * 0.72f)
        shape.lineTo(cx - radius * 0.62f, cy - radius * 0.05f)
        shape.close()
        canvas.drawPath(shape, fill)
    }
}

/** 转发图标：右向箭头。 */
private class ShareIcon : MenuIcon() {
    /** 绘制箭头与尾部竖线。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        shape.reset()
        shape.moveTo(cx - 0.34f * size, cy)
        shape.lineTo(cx + 0.30f * size, cy)
        shape.moveTo(cx + 0.06f * size, cy - 0.24f * size)
        shape.lineTo(cx + 0.32f * size, cy)
        shape.lineTo(cx + 0.06f * size, cy + 0.24f * size)
        canvas.drawPath(shape, stroke)
    }
}

/** 保存图标：下向箭头与底线。 */
private class DownloadIcon : MenuIcon() {
    /** 绘制箭头与底线。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        shape.reset()
        shape.moveTo(cx, cy - 0.30f * size)
        shape.lineTo(cx, cy + 0.16f * size)
        shape.moveTo(cx - 0.22f * size, cy - 0.04f * size)
        shape.lineTo(cx, cy + 0.20f * size)
        shape.lineTo(cx + 0.22f * size, cy - 0.04f * size)
        shape.moveTo(cx - 0.28f * size, cy + 0.32f * size)
        shape.lineTo(cx + 0.28f * size, cy + 0.32f * size)
        canvas.drawPath(shape, stroke)
    }
}

/** 点赞图标：心形。 */
private class LikeIcon : MenuIcon() {
    /** 绘制心形。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        shape.reset()
        shape.moveTo(cx, cy + 0.28f * size)
        shape.cubicTo(cx - 0.60f * size, cy - 0.08f * size,
                cx - 0.24f * size, cy - 0.40f * size, cx, cy - 0.12f * size)
        shape.cubicTo(cx + 0.24f * size, cy - 0.40f * size,
                cx + 0.60f * size, cy - 0.08f * size, cx, cy + 0.28f * size)
        shape.close()
        canvas.drawPath(shape, stroke)
    }
}

/** 评论图标：气泡。 */
private class CommentIcon : MenuIcon() {
    /** 绘制气泡与尾巴。 */
    override fun drawIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, shape: Path) {
        shape.reset()
        shape.moveTo(cx - 0.32f * size, cy - 0.24f * size)
        shape.lineTo(cx + 0.32f * size, cy - 0.24f * size)
        shape.lineTo(cx + 0.32f * size, cy + 0.16f * size)
        shape.lineTo(cx - 0.10f * size, cy + 0.16f * size)
        shape.lineTo(cx - 0.24f * size, cy + 0.32f * size)
        shape.lineTo(cx - 0.24f * size, cy + 0.16f * size)
        shape.lineTo(cx - 0.32f * size, cy + 0.16f * size)
        shape.close()
        canvas.drawPath(shape, stroke)
    }
}

/** 长按菜单自绘图标与资源名兜底。 */
object MenuIcons {

    /** 微信菜单图标资源名。 */
    const val ICON_EDIT = "icons_filled_edit_photo_pencil|icons_filled_edit|icons_outlined_edit|icons_filled_compose"
    const val ICON_SHARE = "icons_filled_share"
    const val ICON_DOWNLOAD = "icons_filled_download|icons_filled_save|icons_filled_more"
    const val ICON_LIKE = "icons_filled_like"
    const val ICON_COMMENT = "icons_filled_comment"

    /** 按资源名拆分候选。 */
    fun names(spec: String?): List<String> =
            if (spec.isNullOrEmpty()) emptyList() else spec.split("|").filter { it.isNotEmpty() }

    /** 按资源名推断图标类别。 */
    fun kindOf(names: List<String>): MenuIconKind? {
        val joined = names.joinToString("|")
        return when {
            joined.isEmpty() -> null
            joined.contains("edit") || joined.contains("compose") -> MenuIconKind.EDIT
            joined.contains("share") -> MenuIconKind.SHARE
            joined.contains("download") || joined.contains("save") -> MenuIconKind.DOWNLOAD
            joined.contains("like") -> MenuIconKind.LIKE
            joined.contains("comment") -> MenuIconKind.COMMENT
            else -> null
        }
    }

    /** 构造自绘图标。 */
    fun create(kind: MenuIconKind): Drawable = when (kind) {
        MenuIconKind.REPEAT -> RepeatIcon()
        MenuIconKind.EDIT -> EditIcon()
        MenuIconKind.RESTORE -> RestoreIcon()
        MenuIconKind.SHARE -> ShareIcon()
        MenuIconKind.DOWNLOAD -> DownloadIcon()
        MenuIconKind.LIKE -> LikeIcon()
        MenuIconKind.COMMENT -> CommentIcon()
    }

    /** 资源名找不到时生成对应自绘图标。 */
    fun fallback(names: List<String>): Drawable? {
        val kind = kindOf(names) ?: return null
        return create(kind)
    }
}
