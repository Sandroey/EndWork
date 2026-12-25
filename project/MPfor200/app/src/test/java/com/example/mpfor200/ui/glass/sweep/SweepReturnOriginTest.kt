package com.example.mpfor200.ui.glass.sweep

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class SweepReturnOriginTest {

    @Test
    fun leftEdgeGestureOriginAnchorsAtLeftEdgeWithTouchY() {
        val (origin, radius) = SweepReturnOrigin.forEdgeGesture(
            swipeEdge = SweepReturnOrigin.EDGE_LEFT,
            touchY = 1420f,
            windowWidth = 1220,
            windowHeight = 2712,
            density = 3f
        )
        assertEquals(0f, origin.x, 1e-4f)
        assertEquals(1420f, origin.y, 1e-4f)
        assertEquals(42f, radius, 1e-4f)
    }

    @Test
    fun rightEdgeGestureOriginAnchorsAtRightEdgeWithTouchY() {
        val (origin, radius) = SweepReturnOrigin.forEdgeGesture(
            swipeEdge = SweepReturnOrigin.EDGE_RIGHT,
            touchY = 860f,
            windowWidth = 1220,
            windowHeight = 2712,
            density = 3f
        )
        assertEquals(1220f, origin.x, 1e-4f)
        assertEquals(860f, origin.y, 1e-4f)
        assertEquals(42f, radius, 1e-4f)
    }

    @Test
    fun edgeGestureFallsBackToVerticalCenterWhenTouchYMissing() {
        val (origin, _) = SweepReturnOrigin.forEdgeGesture(
            swipeEdge = SweepReturnOrigin.EDGE_RIGHT,
            touchY = 0f,
            windowWidth = 1220,
            windowHeight = 2712,
            density = 3f
        )
        assertEquals(1220f, origin.x, 1e-4f)
        assertEquals(1356f, origin.y, 1e-4f)
    }

    @Test
    fun topLeftBackButtonUsesExactButtonCenterAndRadius() {
        val (origin, radius) = SweepReturnOrigin.forBackButton(
            buttonCenter = Offset(117f, 210f),
            buttonRadius = 63f,
            windowWidth = 1220,
            windowHeight = 2712,
            density = 3f
        )
        assertEquals(117f, origin.x, 1e-4f)
        assertEquals(210f, origin.y, 1e-4f)
        assertEquals(63f, radius, 1e-4f)
    }

    @Test
    fun topLeftBackButtonFallsBackCleanlyWhenUnmeasured() {
        val (origin, radius) = SweepReturnOrigin.forBackButton(
            buttonCenter = null,
            buttonRadius = 0f,
            windowWidth = 1220,
            windowHeight = 2712,
            density = 3f
        )
        assertEquals(117f, origin.x, 1e-4f)
        assertEquals(216f, origin.y, 1e-4f)
        assertEquals(63f, radius, 1e-4f)
    }

    @Test
    fun fallbackPrefersLastEntryOriginWhenAvailable() {
        val (origin, radius) = SweepReturnOrigin.forFallback(
            lastEntryOrigin = Offset(144f, 2500f),
            lastEntryRadius = 78f,
            windowHeight = 2712,
            density = 3f
        )
        assertEquals(144f, origin.x, 1e-4f)
        assertEquals(2500f, origin.y, 1e-4f)
        assertEquals(78f, radius, 1e-4f)
    }
}
