package com.example.mpfor200.imaging.pose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.min

/** 本地生成独立参考图，不合成相机内容、文字或控件。 */
internal fun PosePreset.referenceImage(width: Int = 768, height: Int = 1024, depth: Boolean = false): ImageBitmap {
    require(width in 64..4096 && height in 64..4096)
    val image = ImageBitmap(width, height)
    val sketch = diagram
    CanvasDrawScope().draw(Density(min(width, height) / 240f), LayoutDirection.Ltr, Canvas(image),
        Size(width.toFloat(), height.toFloat())) {
        val paper = if (depth) Color.Black else Color.White
        drawRect(paper)
        drawPose(sketch, sketch.fit(size.width, size.height, 0.86f, Offset.Zero),
            Color.Black, paper, Color.DarkGray, overlay = false, depth = depth)
    }
    return image
}

internal data class Projection(
    val scale: Float, val origin: Offset, val cos: Float = 1f, val sin: Float = 0f
) {
    fun map(p: Point3) = origin + Offset(p.x * cos - p.y * sin, p.x * sin + p.y * cos) * scale
}

internal fun PosePlacement.project(diagram: PoseDiagram, scene: SceneTransform, w: Float, h: Float): Projection {
    val center = Offset(scene.x(cx, cy, w / h) * w, scene.y(cx, cy, w / h) * h)
    val x = (diagram.left + diagram.right) / 2
    val y = (diagram.top + diagram.bottom) / 2
    val origin = center - Offset(scene.a * x - scene.b * y, scene.b * x + scene.a * y) * (scale * h)
    return Projection(scale * h * scene.scale, origin, scene.a / scene.scale, scene.b / scene.scale)
}

internal fun PoseDiagram.fit(width: Float, height: Float, zoom: Float, pan: Offset): Projection {
    val fit = min(width / (right - left), height / (bottom - top)) * zoom
    val center = Offset((right + left) * 0.5f, (top + bottom) * 0.5f)
    return Projection(fit, Offset(width * (0.5f + pan.x), height * (0.5f + pan.y)) - center * fit)
}

/** 同一套投影画缩略图和取景参考。所有图元都只在预览 Canvas 上绘制。 */
internal fun DrawScope.drawPose(
    diagram: PoseDiagram, projection: Projection, ink: Color, paper: Color, accent: Color,
    overlay: Boolean, depth: Boolean = false
) {
    val stroke = if (overlay) 1.2.dp.toPx() else 0.8.dp.toPx()
    val path = Path()
    for (bone in diagram.bones) {
        val a = projection.map(bone.a)
        val b = projection.map(bone.b)
        val r1 = bone.from * projection.scale
        val r2 = bone.to * projection.scale
        val z = ((bone.a.z + bone.b.z) / 240f + 0.5f).coerceIn(0f, 1f)
        val line = if (overlay) ink.copy(alpha = 0.9f) else lerp(paper, ink, 0.5f + z * 0.44f)
        when (bone.part) {
            Part.JOINT -> {
                val radius = maxOf(stroke, r1 * 0.56f)
                drawCircle(if (overlay) Color.Black.copy(alpha = 0.55f) else paper, radius + stroke, a)
                drawCircle(accent, radius, a, style = Stroke(stroke * 1.25f))
            }
            Part.DETAIL -> drawLine(line, a, b, stroke, StrokeCap.Round)
            else -> {
                val delta = b - a
                if (delta.getDistance() < 0.1f) continue
                val normal = Offset(-delta.y, delta.x) / delta.getDistance()
                val angle = Math.toDegrees(atan2(delta.y, delta.x).toDouble()).toFloat()
                path.reset()
                path.moveTo(a.x + normal.x * r1, a.y + normal.y * r1)
                path.arcTo(Rect(a, r1), angle + 90f, 180f, false)
                path.lineTo(b.x - normal.x * r2, b.y - normal.y * r2)
                path.arcTo(Rect(b, r2), angle - 90f, 180f, false)
                path.close()
                val fill = when {
                    overlay -> accent.copy(alpha = 0.09f)
                    depth -> lerp(Color(0xff30373c), Color(0xffeff4f6), z)
                    else -> lerp(paper, accent, 0.04f + 0.11f * z)
                }
                drawPath(path, fill)
                if (overlay) drawPath(path, Color.Black.copy(alpha = 0.42f), style = Stroke(stroke * 2.5f))
                drawPath(path, line, style = Stroke(stroke))
                if (bone.part == Part.LIMB && r2 > 2.5f * projection.scale && !depth) {
                    drawLine(accent.copy(alpha = if (overlay) 0.72f else 0.48f), a, b, stroke, StrokeCap.Round)
                }
            }
        }
    }
}
