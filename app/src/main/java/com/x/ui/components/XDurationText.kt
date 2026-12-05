package com.x.ui.components

import androidx.compose.foundation.text.input.InputTransformation

/** 毫秒输入只接受最多五位的数字。 */
internal val millisecondInputTransformation = InputTransformation {
    if (length > 5 || asCharSequence().any { !it.isDigit() }) revertAllChanges()
}

/** 毫秒输入对应的精确秒数。 */
internal fun millisecondsHint(value: String): String? {
    val millis = value.trim().toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val seconds = java.math.BigDecimal.valueOf(millis, 3).stripTrailingZeros().toPlainString()
    return "$millis 毫秒 = $seconds 秒" + if (millis == 0L) "，不添加延迟" else ""
}
