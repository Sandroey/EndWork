package com.example.mpfor200.screens.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ZoomablePhotoTest {
    @get:Rule val compose = createComposeRule()

    @Test fun zoomsToEightAndPansByScreenDistanceWithinPhotoEdges() {
        var zoom = 1f
        val viewer = showPhoto(onScale = { zoom = it })
        viewer.performTouchInput {
            pinch(point(0.35f, 0.5f), point(0.05f, 0.5f), point(0.65f, 0.5f), point(0.95f, 0.5f))
        }
        compose.runOnIdle { assertEquals(3f, zoom, 0.05f) }
        viewer.performTouchInput { swipe(point(0.16f, 0.5f), point(0.82f, 0.5f)) }
        assertEquals(Color.Red, viewer.colorAt(0.5f, 0.5f))

        viewer.performTouchInput {
            pinch(point(0.35f, 0.5f), point(0.05f, 0.5f), point(0.65f, 0.5f), point(0.95f, 0.5f))
        }
        compose.runOnIdle { assertEquals(8f, zoom, 0.01f) }
        repeat(10) {
            viewer.performTouchInput { swipe(point(0.9f, 0.5f), point(0.1f, 0.5f)) }
        }
        repeat(5) {
            viewer.performTouchInput { swipe(point(0.5f, 0.12f), point(0.5f, 0.88f)) }
        }
        // 横图拖到右上角后，右边和上边仍完整覆盖视口。
        assertEquals(Color.Blue, viewer.colorAt(0.98f, 0.02f))
    }

    @Test fun offCenterPinchKeepsDetailUnderTheFingers() {
        val viewer = showPhoto()
        viewer.performTouchInput {
            pinch(point(0.27f, 0.45f), point(0.27f, 0.35f), point(0.27f, 0.55f), point(0.27f, 0.65f))
        }
        assertEquals(Color.Red, viewer.colorAt(0.27f, 0.5f))
        assertEquals(Color.Green, viewer.colorAt(0.7f, 0.5f))
    }

    @Test fun verticalDragAtRestReportsEachPartOfTheDistanceOnce() {
        var sum = 0f
        var finished = 0f
        var expected = 0f
        val viewer = showPhoto(onVerticalDrag = { sum += it }, onDragEnd = { finished = it })
        viewer.performTouchInput {
            val start = point(0.5f, 0.25f)
            val end = point(0.5f, 0.65f)
            expected = end.y - start.y
            swipe(start, end)
        }
        compose.runOnIdle {
            assertEquals(expected, sum, 2f)
            assertEquals(expected, finished, 2f)
        }
    }

    @Test fun swipesPanWhenZoomedAndTurnPagesAtRest() {
        val photo = stripes()
        var selected = 0
        compose.setContent {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(240.dp)) {
                val pager = rememberPagerState { 2 }
                var zoom by remember { mutableFloatStateOf(1f) }
                selected = pager.currentPage
                HorizontalPager(state = pager, userScrollEnabled = zoom <= 1.02f) { page ->
                    ZoomablePhoto(
                        model = photo,
                        contentDescription = "测试照片",
                        currentPage = page == pager.currentPage,
                        onScaleChanged = { if (page == pager.currentPage) zoom = it },
                        onVerticalDrag = {},
                        onVerticalDragEnd = {},
                        onVerticalDragCancel = {},
                        onTap = {},
                        modifier = Modifier.testTag("page-$page")
                    )
                }
            }
        }
        val first = compose.onNodeWithTag("page-0")
        compose.waitUntil(5_000) { first.colorAt(0.5f, 0.5f) == Color.Green }
        first.performTouchInput {
            pinch(point(0.35f, 0.5f), point(0.05f, 0.5f), point(0.65f, 0.5f), point(0.95f, 0.5f))
        }
        first.performTouchInput { swipe(point(0.9f, 0.5f), point(0.1f, 0.5f)) }
        compose.runOnIdle { assertEquals(0, selected) }
        first.performTouchInput {
            pinch(point(0.05f, 0.5f), point(0.45f, 0.5f), point(0.95f, 0.5f), point(0.55f, 0.5f))
        }
        first.performTouchInput { swipe(point(0.9f, 0.5f), point(0.1f, 0.5f)) }
        compose.runOnIdle { assertEquals(1, selected) }
    }

    private fun showPhoto(
        onScale: (Float) -> Unit = {},
        onVerticalDrag: (Float) -> Unit = {},
        onDragEnd: (Float) -> Unit = {}
    ): SemanticsNodeInteraction {
        val photo = stripes()
        compose.setContent {
            Box(Modifier.size(240.dp)) {
                ZoomablePhoto(
                    model = photo,
                    contentDescription = "测试照片",
                    onScaleChanged = onScale,
                    onVerticalDrag = onVerticalDrag,
                    onVerticalDragEnd = onDragEnd,
                    onVerticalDragCancel = {},
                    onTap = {},
                    modifier = Modifier.testTag("photo")
                )
            }
        }
        return compose.onNodeWithTag("photo").also { viewer ->
            compose.waitUntil(5_000) { viewer.colorAt(0.5f, 0.5f) == Color.Green }
        }
    }

    private fun stripes(): Bitmap = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this)
        val paint = Paint()
        listOf(Color.Red, Color.Green, Color.Blue).forEachIndexed { index, color ->
            paint.color = color.toArgb()
            canvas.drawRect(index * 200f, 0f, (index + 1) * 200f, 300f, paint)
        }
    }

    private fun TouchInjectionScope.point(x: Float, y: Float): Offset = Offset(width * x, height * y)

    private fun SemanticsNodeInteraction.colorAt(x: Float, y: Float): Color {
        val pixels = captureToImage().toPixelMap()
        return pixels[(pixels.width * x).toInt(), (pixels.height * y).toInt()]
    }
}
