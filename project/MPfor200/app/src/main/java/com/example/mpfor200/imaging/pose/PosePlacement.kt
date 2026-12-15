package com.example.mpfor200.imaging.pose

import com.example.mpfor200.imaging.CropRect
import com.example.mpfor200.imaging.PortraitTarget
import com.example.mpfor200.server.AgentGround

/** 站位用原预览坐标。不能证明双脚都能落地时，界面只显示小样。 */
internal data class StandingArea(val rect: CropRect, val height: Float, val feetY: Float) {

    companion object {
        fun parse(raw: AgentGround?): StandingArea? {
            if (raw == null || raw.surface !in setOf("floor", "path", "grass", "sand") ||
                raw.zone.size != 4 || raw.zone.any { it !in 0f..1f } || raw.height !in 0.28f..0.86f) return null
            val (l, t, r, b) = raw.zone
            if (r - l < 0.16f || b - t < 0.055f || b < 0.64f || t > 0.90f || b - raw.height < 0.055f) return null
            val y = raw.feet_y ?: return null
            if (y !in maxOf(0.62f, t + 0.015f, raw.height + 0.045f)..minOf(0.95f, b - 0.015f)) return null
            return StandingArea(CropRect(l, t, r, b), raw.height, y)
        }
    }
}

/** 保留锁定时真实的眼位和身高，之后只接受背景变换。 */
internal data class PortraitAnchor(val x: Float, val y: Float, val headHeight: Float, val feetY: Float?) {

    companion object {
        fun from(people: PortraitTarget, feetVisible: Boolean) = PortraitAnchor(
            people.eyesX, people.eyesY, people.heads.height,
            if (feetVisible) people.body?.bottom else null
        )
    }
}

/** 以画面高度为单位的骨架缩放系数。横坐标换算时需要除以预览宽高比。 */
internal data class PosePlacement(val cx: Float, val cy: Float, val scale: Float)

internal fun PoseAdvice.place(diagram: PoseDiagram, aspect: Float): PosePlacement? {
    val width = diagram.right - diagram.left
    val height = diagram.bottom - diagram.top
    val maxScale = minOf(0.89f * aspect / width, 0.88f / height)
    val centerX = (diagram.left + diagram.right) * 0.5f
    val centerY = (diagram.top + diagram.bottom) * 0.5f
    if (anchor != null) {
        // 用眼位而非外接框中心对齐。伸出一只手不会把整个躯干挤到一边。
        val footDistance = diagram.bottom - diagram.eyes.y
        val observed = if (!preset.pose.upperOnly && anchor.feetY != null && footDistance > height * 0.52f)
            (anchor.feetY - anchor.y) / footDistance else anchor.headHeight / 28f
        val scale = observed.coerceIn(0.14f / height, maxScale)
        return PosePlacement(
            anchor.x + (centerX - diagram.eyes.x) * scale / aspect,
            anchor.y + (centerY - diagram.eyes.y) * scale, scale
        )
    }
    val site = ground ?: return null
    if (preset.pose.group != "站姿" || diagram.shoes.size != 2) return null
    val zone = site.rect
    if (x !in (zone.left + 0.04f)..(zone.right - 0.04f)) return null
    val scale = minOf(maxScale, site.height / height)
    if (scale * height < site.height * 0.88f) return null
    val k = scale / aspect
    val shoeCenter = diagram.shoes.map { it.a.x }.average().toFloat()
    // 先固定双脚中点和鞋底，再由此反算整个人的位置。禁止为塞进屏幕而平移。
    fun px(u: Float) = x + (u - shoeCenter) * k
    fun py(v: Float) = site.feetY + (v - diagram.bottom) * scale
    if (px(diagram.left) < 0.025f || px(diagram.right) > 0.975f || py(diagram.top) < 0.035f) return null
    for (shoe in diagram.shoes) {
        val left = px(minOf(shoe.a.x - shoe.from, shoe.b.x - shoe.to))
        val right = px(maxOf(shoe.a.x + shoe.from, shoe.b.x + shoe.to))
        val contact = py(maxOf(shoe.a.y + shoe.from, shoe.b.y + shoe.to))
        if (left < zone.left || right > zone.right || contact !in zone.top..zone.bottom) return null
    }
    return PosePlacement(px(centerX), py(centerY), scale)
}
