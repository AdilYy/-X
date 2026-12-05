// SPDX-License-Identifier: GPL-3.0-only

package com.x.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** XMillet 使用的 Xposed 标识。 */
internal fun xposedIcon(): ImageVector = ImageVector.Builder(
        name = "Xposed",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
).apply {
    addPath(
            pathData = PathParser().parsePathString(
                    "M15.39,12.35 L19.07,16.03 Q19.35,16.31 19.07,16.60 L16.60,19.07 Q16.31,19.35 16.03,19.07 L12.35,15.39 M8.61,11.65 L4.93,7.97 Q4.65,7.69 4.93,7.40 L7.40,4.93 Q7.69,4.65 7.97,4.93 L11.65,8.61"
            ).toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.5f,
            strokeLineCap = StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Round
    )
    addPath(
            pathData = PathParser().parsePathString(
                    "M17.13,4.40 L19.60,6.87 Q20.41,7.69 19.60,8.50 L8.50,19.60 Q7.69,20.41 6.87,19.60 L4.40,17.13 Q3.59,16.31 4.40,15.50 L15.50,4.40 Q16.31,3.59 17.13,4.40 Z M12.78,10.20 A0.78,0.78 0 1,0 11.22,10.20 A0.78,0.78 0 1,0 12.78,10.20 Z M10.98,12.00 A0.78,0.78 0 1,0 9.42,12.00 A0.78,0.78 0 1,0 10.98,12.00 Z M12.78,13.80 A0.78,0.78 0 1,0 11.22,13.80 A0.78,0.78 0 1,0 12.78,13.80 Z M14.58,12.00 A0.78,0.78 0 1,0 13.02,12.00 A0.78,0.78 0 1,0 14.58,12.00 Z"
            ).toNodes(),
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd
    )
}.build()
