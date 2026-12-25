package com.example.mpfor200.screens.gallery

import android.content.Context
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.example.mpfor200.ui.effects.MosaicImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.example.mpfor200.imaging.ImageIo
import kotlin.math.abs

private const val MIN_SCALE = 1f
private const val RESTING_SCALE_THRESHOLD = 1.02f
private const val MAX_SCALE = 8f

internal fun zoomedPhotoRequest(context: Context, model: Any?, width: Int, height: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(model)
        .size(
            (width * MAX_SCALE).toInt().coerceIn(1, ImageIo.POST_LONG_EDGE),
            (height * MAX_SCALE).toInt().coerceIn(1, ImageIo.POST_LONG_EDGE)
        )
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .setParameter("zoomablePhoto", true)
        .build()

private fun boundedPhotoOffset(offset: Offset, scale: Float, photo: Size, viewport: Size): Offset {
    val maxX = ((photo.width * scale - viewport.width) / 2f).coerceAtLeast(0f)
    val maxY = ((photo.height * scale - viewport.height) / 2f).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

/** 双指以指尖中点为锚缩放。放大后单指平移，原尺寸下交给父级翻页或处理竖滑。 */
@Composable
fun ZoomablePhoto(
    /** Coil 能吃的任意图片模型：Uri / URL 字符串 / File / Drawable */
    model: Any?,
    contentDescription: String?,
    /** 当前缩放；父层要据此决定 Pager 是否可翻页 */
    onScaleChanged: (Float) -> Unit,
    /** 竖向拖动增量（scale≈1 时）：>0 下滑、<0 上滑 */
    onVerticalDrag: (Float) -> Unit,
    /** 竖向拖动结束，参数是总位移 */
    onVerticalDragEnd: (Float) -> Unit,
    onVerticalDragCancel: () -> Unit,
    onTap: () -> Unit,
    currentPage: Boolean = true,
    sizeHint: Size = Size.Unspecified,
    imageModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    var scale by remember(model, currentPage) { mutableFloatStateOf(MIN_SCALE) }
    var offset by remember(model, currentPage) { mutableStateOf(Offset.Zero) }
    var intrinsicSize by remember(model) { mutableStateOf(Size.Unspecified) }

    val currentOnScale = rememberUpdatedState(onScaleChanged)
    val currentOnVDrag = rememberUpdatedState(onVerticalDrag)
    val currentOnVDragEnd = rememberUpdatedState(onVerticalDragEnd)
    val currentOnVDragCancel = rememberUpdatedState(onVerticalDragCancel)
    val currentOnTap = rememberUpdatedState(onTap)

    BoxWithConstraints(modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val context = LocalContext.current
        val request = remember(context, model, viewport, currentPage) {
            if (currentPage) zoomedPhotoRequest(context, model, constraints.maxWidth, constraints.maxHeight) else model
        }
        val fittedSize = if (intrinsicSize.isSpecified && !intrinsicSize.isEmpty() && !viewport.isEmpty()) {
            val fit = ContentScale.Fit.computeScaleFactor(intrinsicSize, viewport)
            Size(intrinsicSize.width * fit.scaleX, intrinsicSize.height * fit.scaleY)
        } else {
            viewport
        }
        val currentPhotoSize = rememberUpdatedState(fittedSize)
        LaunchedEffect(fittedSize, viewport) {
            offset = boundedPhotoOffset(offset, scale, fittedSize, viewport)
        }

        // 在未缩放的视口里接收事件，手指移动的像素数不会被图片倍率除掉。
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(model, viewport, currentPage) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var pinched = false
                        var panned = false
                        var verticalDrag = false
                        var travel = Offset.Zero
                        val slop = viewConfiguration.touchSlop
                        val center = Offset(viewport.width / 2f, viewport.height / 2f)
                        try {
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size > 1) {
                                    pinched = true
                                    if (verticalDrag) {
                                        verticalDrag = false
                                        currentOnVDragCancel.value()
                                    }
                                    val anchor = event.calculateCentroid(useCurrent = false)
                                    if (anchor.isSpecified) {
                                        val nextScale = (scale * event.calculateZoom()).coerceIn(MIN_SCALE, MAX_SCALE)
                                        val pivot = anchor - center
                                        val nextOffset = pivot + event.calculatePan() +
                                            (offset - pivot) * (nextScale / scale)
                                        offset = boundedPhotoOffset(nextOffset, nextScale, currentPhotoSize.value, viewport)
                                        scale = nextScale
                                        currentOnScale.value(scale)
                                    }
                                    pressed.forEach { it.consume() }
                                } else if (pressed.size == 1) {
                                    val change = pressed.single()
                                    val delta = change.positionChange()
                                    if (pinched) {
                                        offset = boundedPhotoOffset(offset + delta, scale, currentPhotoSize.value, viewport)
                                        change.consume()
                                    } else if (scale > RESTING_SCALE_THRESHOLD) {
                                        travel += delta
                                        if (panned || travel.getDistance() > slop) {
                                            val pan = if (panned) delta else travel
                                            offset = boundedPhotoOffset(offset + pan, scale, currentPhotoSize.value, viewport)
                                            panned = true
                                        }
                                        change.consume()
                                    } else if (verticalDrag) {
                                        travel += delta
                                        currentOnVDrag.value(delta.y)
                                        change.consume()
                                    } else {
                                        travel += delta
                                        if (abs(travel.y) > slop && abs(travel.y) > abs(travel.x) * 1.15f) {
                                            verticalDrag = true
                                            currentOnVDrag.value(travel.y)
                                            change.consume()
                                        }
                                    }
                                }
                            } while (pressed.isNotEmpty())

                            if (pinched) {
                                if (scale <= RESTING_SCALE_THRESHOLD) {
                                    scale = MIN_SCALE
                                    offset = Offset.Zero
                                    currentOnScale.value(scale)
                                }
                            } else if (verticalDrag) {
                                verticalDrag = false
                                currentOnVDragEnd.value(travel.y)
                            } else if (!panned && travel.getDistance() < slop) {
                                currentOnTap.value()
                            }
                        } finally {
                            if (verticalDrag) currentOnVDragCancel.value()
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            MosaicImage(
                model = request,
                sizeHint = sizeHint,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                onSuccess = { intrinsicSize = it.painter.intrinsicSize },
                modifier = Modifier.fillMaxSize().then(imageModifier).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    val translation = boundedPhotoOffset(offset, scale, currentPhotoSize.value, viewport)
                    translationX = translation.x
                    translationY = translation.y
                }
            )
        }
    }
}
