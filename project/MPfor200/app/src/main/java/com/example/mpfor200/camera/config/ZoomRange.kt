package com.example.mpfor200.camera.config

import com.example.mpfor200.tools.CameraHardware.Lens

/** 拨盘保留 0.5× 快捷档，镜头实际视野用等效焦距换算，保证跨过 1× 时视角连续。 */
internal class ZoomRange(
    val mainId: String,
    lenses: List<Lens>,
    nativeMin: Float
) {
    private val main = lenses.find { it.id == mainId }
    val mainMm = main?.equivalentMm?.takeIf { it > 0f } ?: 26f

    private fun relativeFocal(lens: Lens): Float = when {
        main == null -> 1f
        main.equivalentMm > 0f && lens.equivalentMm > 0f -> lens.equivalentMm / main.equivalentMm
        main.focalMm > 0f && lens.focalMm > 0f -> lens.focalMm / main.focalMm
        else -> 1f
    }

    // 有原生跨焦段缩放时由同一个 CameraX 会话完成切换。
    private val nativeWide = nativeMin in 0.1f..0.95f
    private val wide = if (nativeWide) null else lenses.minByOrNull(::relativeFocal)
        ?.takeIf { relativeFocal(it) < 0.85f }
    val hasWide = nativeWide || wide != null
    private val wideRatio = if (nativeWide) nativeMin else wide?.let(::relativeFocal) ?: 1f

    fun lensId(zoom: Float): String = if (zoom < 1f && wide != null) wide.id else mainId

    fun cameraZoom(zoom: Float): Float {
        if (zoom >= 1f) return zoom
        val ratio = wideRatio + (1f - wideRatio) * (zoom - 0.5f) * 2f
        return if (nativeWide) ratio else ratio / wideRatio
    }

    fun equivalentMm(cameraZoom: Float, lensId: String): Float =
        mainMm * if (lensId == wide?.id) cameraZoom * wideRatio else cameraZoom

    fun displayZoom(cameraZoom: Float, lensId: String): Float {
        val ratio = equivalentMm(cameraZoom, lensId) / mainMm
        if (!hasWide || ratio >= 1f) return ratio
        return 0.5f + 0.5f * ((ratio - wideRatio) / (1f - wideRatio)).coerceIn(0f, 1f)
    }
}
