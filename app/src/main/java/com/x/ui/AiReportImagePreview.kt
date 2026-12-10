package com.x.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.x.ui.components.XProgressCard

/** 单张总结宽图的缩放与拖动预览。 */
@Composable
internal fun AiReportImagePreview(image: AiReportImageFile, modifier: Modifier = Modifier) {
    var preview by remember(image) { mutableStateOf<ImageBitmap?>(null) }
    var error by remember(image) { mutableStateOf("") }
    var scale by remember(image) { mutableFloatStateOf(1f) }
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { centroid, zoom, pan, _ ->
        val next = (scale * zoom).coerceIn(1f, 8f)
        val factor = next / scale
        val anchor = centroid - Offset(viewport.width / 2f, viewport.height / 2f)
        offset = if (next == 1f) Offset.Zero else offset * factor + anchor * (1f - factor) + pan
        scale = next
    }
    DisposableEffect(image) {
        val job = AiUiWork.run(block = {
            BitmapFactory.decodeFile(image.file.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = if (image.width.toLong() * image.height > 4_000_000) 2 else 1
            })?.asImageBitmap() ?: error("图片预览无法读取")
        }) { response -> response.onSuccess { preview = it }.onFailure { error = "图片预览无法读取，可切换文字后重试" } }
        onDispose { job.cancel() }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(320.dp).onSizeChanged { viewport = it }.graphicsLayer { clip = true }.transformable(transform)) {
            preview?.let { Image(it, "完整聊天总结图片", Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            }, contentScale = ContentScale.Fit) } ?: XProgressCard(error.ifBlank { "正在读取图片预览" })
        }
        AiSupportingText("单张完整图片，可双指缩放并拖动查看。")
    }
}
