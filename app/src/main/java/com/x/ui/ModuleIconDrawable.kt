package com.x.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * 加号菜单与设置页共用的模块图标：粗笔画的「X」被一条倾斜的轨道环穿过，与桌面图标同一造型。
 * 纯代码绘制，不依赖模块资源。
 *
 * 轮廓点按 24×24 网格描述、坐标放大 100 倍，绘制时按 bounds 等比缩放。
 * 加号菜单固定深色底，默认纯白；设置页入口按标题栏深浅色调用 [setIconColor]。
 */
class ModuleIconDrawable(context: Context, iconColor: Int = Color.WHITE) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val outline = buildPath()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = iconColor
        style = Paint.Style.FILL
    }
    private var iconAlpha = 255

    override fun draw(canvas: Canvas) {
        val area = bounds
        val side = minOf(area.width(), area.height()).toFloat()
        if (side <= 0f) return

        val size = side * CONTENT_RATIO
        val save = canvas.save()
        canvas.translate(area.exactCenterX() - size / 2f, area.exactCenterY() - size / 2f)
        canvas.scale(size / DESIGN_SIDE, size / DESIGN_SIDE)
        canvas.drawPath(outline, paint)
        canvas.restoreToCount(save)
    }

    /** 换色：入口图标跟着标题栏深浅色走。 */
    fun setIconColor(value: Int) {
        if (paint.color == value) return
        paint.color = value
        paint.alpha = iconAlpha
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        iconAlpha = alpha
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    /** 该方法在 Drawable 里已过时，但仍是抽象方法必须实现，返回值语义与父类一致。 */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = Math.round(ICON_SIZE_DP * density)

    override fun getIntrinsicHeight(): Int = Math.round(ICON_SIZE_DP * density)

    private fun buildPath(): Path {
        val path = Path()
        path.fillType = Path.FillType.EVEN_ODD
        for (ring in OUTLINE.split('|')) {
            var moved = false
            for (token in ring.trim().split(' ')) {
                val comma = token.indexOf(',')
                if (comma <= 0) continue
                val x = token.substring(0, comma).toFloat() / COORDINATE_SCALE
                val y = token.substring(comma + 1).toFloat() / COORDINATE_SCALE
                if (moved) path.lineTo(x, y) else path.moveTo(x, y)
                moved = true
            }
            path.close()
        }
        return path
    }

    private companion object {
        const val ICON_SIZE_DP = 24f

        /** 图形在目标方框里的占比，与微信自带菜单图标的留白观感对齐。 */
        const val CONTENT_RATIO = 0.94f

        const val DESIGN_SIDE = 24f

        const val COORDINATE_SCALE = 100f

        /** 桌面图标前景里图形的轮廓，每段用 | 分隔，点坐标是 24 网格放大 100 倍后的整数。 */
        val OUTLINE =
            "1821,410 2040,406 2123,422 2239,472 2317,542 2367,617 2392,691 2400,782 2383,865 2342,956 " +
            "2243,1088 1999,1299 1680,1502 1812,1643 1829,1684 1812,1750 1734,1796 1519,1796 1461,1771 " +
            "1353,1672 914,1862 658,1945 393,1994 244,1994 95,1945 33,1883 8,1833 0,1759 33,1626 " +
            "108,1494 269,1316 385,1225 397,1229 257,1386 174,1519 141,1618 141,1726 166,1775 211,1821 " +
            "286,1854 401,1870 625,1846 790,1804 1097,1697 1510,1498 1800,1316 1957,1192 2102,1047 " +
            "2177,948 2226,848 2243,799 2243,683 2210,617 2156,563 2081,521 1957,488 1692,488 1419,546 " +
            "1051,691 1196,596 1378,513 1626,439 1817,414|571,666 782,662 832,679 1154,993 1469,687 " +
            "1535,662 1701,662 1759,687 1796,749 1779,823 1382,1204 1572,1403 1270,1564 1130,1440 " +
            "823,1738 716,1771 583,1779 526,1763 480,1709 480,1643 497,1618 902,1237 902,1221 488,815 " +
            "488,716 542,670 567,670|1034,699 1047,695 1039,703|406,1212 422,1212 410,1225 401,1217"

    }
}
