package com.example.mpfor200.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class ReadableUiRolesTest {
    private fun contrast(foreground: Color, background: Color): Float {
        val a = PostTone.luminance(foreground.compositeOver(background))
        val b = PostTone.luminance(background)
        return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
    }

    private fun palettes() = listOf(false, true).flatMap { dark ->
        (listOf(null) + (0..359)).map { hue -> AiPalettes.palette(hue, dark) }
    }

    @Test fun activeTextReadableAcrossBothThemesAndAllDynamicHues() {
        var worstOld = Float.MAX_VALUE
        var worstNew = Float.MAX_VALUE
        for (p in palettes()) {
            val surfaces = listOf(
                p.background,
                p.backgroundElevated,
                p.surface.compositeOver(p.background),
                p.surfaceRaised.compositeOver(p.background),
                p.surfaceSunken.compositeOver(p.background)
            )
            for (surface in surfaces) {
                val oldRatio = contrast(p.textDisabled, surface)
                val newRatio = contrast(p.activeHintText, surface)
                worstOld = min(worstOld, oldRatio)
                worstNew = min(worstNew, newRatio)
                assertTrue("hint contrast $newRatio dark=${p.isDark}", newRatio >= 4.5f)
                assertTrue("hint weaker than disabled", newRatio > oldRatio)
            }
            assertEquals(1f, p.activeHintText.alpha, 0.001f)
        }
        println("Active roles across 722 palettes/5 surfaces: old min=$worstOld new min=$worstNew")
    }

    @Test fun allStatusBadgePairsReadableAndKeepOriginalReadableHue() {
        var oldWarning = Float.MAX_VALUE
        var newWorst = Float.MAX_VALUE
        for (p in palettes()) {
            for (tone in StatusBadgeTone.entries) {
                val base = when(tone) {
                    StatusBadgeTone.Accent -> p.accent
                    StatusBadgeTone.Warning -> p.warning
                    StatusBadgeTone.Error -> p.danger
                }
                val oldBackground = base.copy(alpha = 0.14f).compositeOver(p.background)
                val oldRatio = contrast(base, oldBackground)
                val badge = p.statusBadge(tone)
                val actual = contrast(badge.content, badge.container)
                if (tone == StatusBadgeTone.Warning) oldWarning = min(oldWarning, oldRatio)
                newWorst = min(newWorst, actual)
                assertEquals(oldBackground, badge.container)
                assertEquals(1f, badge.container.alpha, 0.001f)
                assertTrue("$tone contrast $actual dark=${p.isDark}", actual >= 4.5f)
                if (oldRatio >= 4.5f) assertEquals(base, badge.content)
            }
        }
        println("Status palettes: old warning min=$oldWarning new all-status min=$newWorst")
    }

    @Test fun photoOverlayTextReadableEvenOnBrightImage() {
        val oldContainer = Color.Black.copy(alpha = 0.48f).compositeOver(Color.White)
        val newContainer = PhotoOverlayText.container.compositeOver(Color.White)
        val oldRatio = contrast(Color.White, oldContainer)
        val newRatio = contrast(PhotoOverlayText.content, newContainer)
        assertTrue(oldRatio < 4.5f)
        assertTrue(newRatio >= 4.5f)
        println("Photo overlay on white: old=$oldRatio new=$newRatio")
        for (p in palettes()) {
            assertTrue(contrast(p.accentOn, p.accent) >= 4.5f)
        }
    }
}
