package com.example.mpfor200.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.mpfor200.ui.theme.AppColor

/**
 * 线条风地图标记。
 *
 * 顶栏正中用它替代原来的 Logo：细线勾出的城市路网 + 一条高亮路线，
 * 纯静态绘制（不做动效），后续要做动态只在这里加时间参数即可。
 *
 * 坐标全按画布比例算，换任何尺寸都不会走形。
 */
@Composable
fun LineMapMark(
    modifier: Modifier = Modifier,
    lineColor: Color = AppColor.textSecondary.copy(alpha = 0.42f),
    accentColor: Color = AppColor.accent
) {
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val stroke = (h * 0.05f).coerceIn(0.8f, 2.2f)

        drawGrid(w, h, stroke, lineColor)
        drawRoads(w, h, stroke, lineColor)
        drawRoute(w, h, stroke, accentColor)
        drawPin(w, h, accentColor, lineColor)
    }
}

/** 底纹网格：横三条竖四条，弱到只作为质感 */
private fun DrawScope.drawGrid(w: Float, h: Float, stroke: Float, lineColor: Color) {
    val gridColor = lineColor.copy(alpha = 0.13f)
    for (i in 1..2) {
        val y = h * i / 3f
        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = stroke * 0.6f)
    }
    for (i in 1..3) {
        val x = w * i / 4f
        drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = stroke * 0.6f)
    }
}

/** 两条主干道：用二次贝塞尔做出城市里的斜向道路 */
private fun DrawScope.drawRoads(w: Float, h: Float, stroke: Float, lineColor: Color) {
    val road = lineColor.copy(alpha = 0.34f)

    val a = Path().apply {
        moveTo(-w * 0.05f, h * 0.78f)
        quadraticBezierTo(w * 0.32f, h * 0.52f, w * 0.58f, h * 0.60f)
        quadraticBezierTo(w * 0.82f, h * 0.66f, w * 1.04f, h * 0.34f)
    }
    drawPath(a, road, style = Stroke(width = stroke, cap = StrokeCap.Round))

    val b = Path().apply {
        moveTo(w * 0.22f, -h * 0.06f)
        quadraticBezierTo(w * 0.30f, h * 0.38f, w * 0.44f, h * 1.06f)
    }
    drawPath(b, road.copy(alpha = 0.26f), style = Stroke(width = stroke * 0.85f, cap = StrokeCap.Round))
}

/** 高亮路线：一条从起点到终点的行程，末端带光点 */
private fun DrawScope.drawRoute(w: Float, h: Float, stroke: Float, accent: Color) {
    val start = Offset(w * 0.14f, h * 0.80f)
    val end = Offset(w * 0.86f, h * 0.30f)

    val route = Path().apply {
        moveTo(start.x, start.y)
        cubicTo(
            w * 0.34f, h * 0.88f,
            w * 0.42f, h * 0.42f,
            w * 0.58f, h * 0.46f
        )
        cubicTo(
            w * 0.72f, h * 0.50f,
            w * 0.74f, h * 0.26f,
            end.x, end.y
        )
    }
    drawPath(route, accent.copy(alpha = 0.92f), style = Stroke(width = stroke * 1.7f, cap = StrokeCap.Round))

    // 起点小圆点
    drawCircle(accent.copy(alpha = 0.55f), radius = stroke * 1.5f, center = start)
    drawCircle(Color.White.copy(alpha = 0.85f), radius = stroke * 0.7f, center = start)
}

/** 终点定位针：上半圆 + 收窄的尖 */
private fun DrawScope.drawPin(w: Float, h: Float, accent: Color, lineColor: Color) {
    val cx = w * 0.86f
    val cy = h * 0.30f
    val r = (h * 0.16f).coerceAtLeast(2.2f)

    val pin = Path().apply {
        moveTo(cx - r, cy - r * 0.35f)
        cubicTo(cx - r, cy - r * 2.1f, cx + r, cy - r * 2.1f, cx + r, cy - r * 0.35f)
        cubicTo(cx + r * 0.6f, cy + r * 0.45f, cx, cy + r * 1.05f, cx, cy + r * 1.05f)
        cubicTo(cx, cy + r * 1.05f, cx - r * 0.6f, cy + r * 0.45f, cx - r, cy - r * 0.35f)
        close()
    }
    drawPath(pin, accent)
    drawCircle(Color.White.copy(alpha = 0.92f), radius = r * 0.36f, center = Offset(cx, cy - r * 0.42f))
    drawCircle(lineColor.copy(alpha = 0.5f), radius = r * 0.36f, center = Offset(cx, cy - r * 0.42f),
        style = Stroke(width = r * 0.12f))
}