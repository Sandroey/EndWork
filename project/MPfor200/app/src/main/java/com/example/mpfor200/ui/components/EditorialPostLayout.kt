package com.example.mpfor200.ui.components

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class EditorialPostSurface { HOME, DETAIL }

internal data class EditorialMediaGeometry(
    val itemWidthDp: Float,
    val itemHeightDp: Float,
    val gapDp: Float
)

/**
 * Display geometry only. The viewport is actual available photo content width, not
 * the full device width. A multi-photo album gives the next frame a useful visible
 * portion while preserving scroll and each real image index; a single uses the real
 * aspect (bounded against pathological data). Missing photos do not mint a tile.
 */
internal fun editorialMediaGeometry(
    viewportDp: Float,
    mediaCount: Int,
    pixelWidth: Int,
    pixelHeight: Int,
    surface: EditorialPostSurface
): EditorialMediaGeometry? {
    if (!viewportDp.isFinite() || viewportDp <= 0f || mediaCount <= 0) return null
    val gap = 6f
    if (mediaCount > 1) {
        val width = (viewportDp * 0.53f).coerceAtMost(260f)
        val ratio = if (surface == EditorialPostSurface.HOME) 1.24f else 1.40f
        return EditorialMediaGeometry(width,(width * ratio).coerceAtMost(340f),gap)
    }
    val fallback = if (surface == EditorialPostSurface.HOME) 1.17f else 0.8f
    val aspect = if (pixelWidth > 0 && pixelHeight > 0) {
        (pixelWidth.toFloat() / pixelHeight.toFloat()).coerceIn(0.68f,1.9f)
    } else fallback
    val maxHeight = if (surface == EditorialPostSurface.HOME) 330f else 370f
    return EditorialMediaGeometry(viewportDp,(viewportDp / aspect).coerceAtMost(maxHeight),gap)
}

/** Preserve the existing server image order and single legacy fallback; never invent a URL. */
internal fun editorialImageUrls(images: List<String>, imageUrl: String, thumbnailUrl: String): List<String> =
    images.filter { it.isNotBlank() }.ifEmpty {
        listOfNotNull(imageUrl.takeIf { it.isNotBlank() } ?: thumbnailUrl.takeIf { it.isNotBlank() })
    }

/** DTO uses zero as its unavailable default; it cannot prove a real zero vs missing count. */
internal fun editorialVisibleViewCount(viewCount: Int): Int? = viewCount.takeIf { it > 0 }

/** Render a valid supplied timestamp without fabricating a missing date or converting to an assumed zone. */
internal fun editorialPublishedAt(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty() || value.length > 64) return null
    val normalized = value.replace(' ','T')
    val parsed = runCatching { OffsetDateTime.parse(normalized).toLocalDateTime() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(normalized) }.getOrNull()
        ?: return null
    return parsed.format(DateTimeFormatter.ofPattern("yyyy年M月d日 · HH:mm", Locale.CHINA))
}
