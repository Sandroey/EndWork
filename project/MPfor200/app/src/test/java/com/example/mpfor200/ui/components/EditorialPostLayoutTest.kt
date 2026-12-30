package com.example.mpfor200.ui.components

import org.junit.Assert.*
import org.junit.Test

class EditorialPostLayoutTest {
    @Test fun homeAlbumShowsTwoUsefulTilesWithRealOverflow() {
        val layout = requireNotNull(editorialMediaGeometry(310f,2,0,0,EditorialPostSurface.HOME))
        assertTrue(layout.itemWidthDp > 155f)
        assertTrue(layout.itemWidthDp + layout.gapDp < 310f)
        assertTrue(2 * layout.itemWidthDp + layout.gapDp > 310f)
        assertEquals(6f,layout.gapDp,0.001f)
        assertTrue(layout.itemHeightDp > layout.itemWidthDp)
    }

    @Test fun detailAlbumUsesFullAvailableWidthAndTallerPhotoComposition() {
        val home = requireNotNull(editorialMediaGeometry(310f,3,0,0,EditorialPostSurface.HOME))
        val detail = requireNotNull(editorialMediaGeometry(368f,3,0,0,EditorialPostSurface.DETAIL))
        assertTrue(detail.itemWidthDp > home.itemWidthDp)
        assertTrue(detail.itemHeightDp > home.itemHeightDp)
        assertTrue(detail.itemWidthDp + detail.gapDp < 368f)
    }

    @Test fun narrowAndLargeWindowsKeepValidBoundedGeometry() {
        for (surface in EditorialPostSurface.entries) {
            for (width in listOf(90f,180f,240f,320f,400f,840f)) {
                val layout = requireNotNull(editorialMediaGeometry(width,9,0,0,surface))
                assertTrue(layout.itemWidthDp in 0.1f..minOf(width,260f))
                assertTrue(layout.itemHeightDp in 0.1f..340f)
                val single = requireNotNull(editorialMediaGeometry(width,1,6000,1,surface))
                assertEquals(width,single.itemWidthDp,0.001f)
                assertTrue(single.itemHeightDp in 0.1f..370f)
            }
        }
    }

    @Test fun invalidViewportAndEmptyAlbumDoNotInventImage() {
        for (width in listOf(0f,-5f,Float.NaN,Float.POSITIVE_INFINITY)) {
            assertNull(editorialMediaGeometry(width,2,100,100,EditorialPostSurface.HOME))
        }
        assertNull(editorialMediaGeometry(310f,0,100,100,EditorialPostSurface.DETAIL))
    }

    @Test fun singleActualAspectIsLargerAndMalformedDimensionsUseOnlyLayoutFallback() {
        val landscape = requireNotNull(editorialMediaGeometry(312f,1,1600,1000,EditorialPostSurface.HOME))
        val portrait = requireNotNull(editorialMediaGeometry(312f,1,800,1600,EditorialPostSurface.HOME))
        val fallback = requireNotNull(editorialMediaGeometry(312f,1,0,-1,EditorialPostSurface.HOME))
        assertEquals(312f,landscape.itemWidthDp,0.001f)
        assertTrue(portrait.itemHeightDp > landscape.itemHeightDp)
        assertEquals(330f,portrait.itemHeightDp,0.001f)
        assertTrue(fallback.itemHeightDp in 180f..330f)
    }

    @Test fun galleryKeepsActualAlbumOrderAndNoFakeFallbackWhenUnavailable() {
        assertEquals(listOf("second","first","third"),editorialImageUrls(
            listOf("","second","first","  ","third"),"legacy","thumb"))
        assertEquals(listOf("legacy"),editorialImageUrls(emptyList(),"legacy","thumb"))
        assertEquals(listOf("thumb"),editorialImageUrls(listOf(""),"","thumb"))
        assertTrue(editorialImageUrls(emptyList(),""," ").isEmpty())
    }

    @Test fun viewsUseActualPositiveServerNumberOnly() {
        assertEquals(1208,editorialVisibleViewCount(1208))
        assertEquals(Int.MAX_VALUE,editorialVisibleViewCount(Int.MAX_VALUE))
        assertNull(editorialVisibleViewCount(0))
        assertNull(editorialVisibleViewCount(-1))
    }

    @Test fun dateFormattingPreservesSuppliedWallClockAndNoInventedTimezone() {
        assertEquals("2026年12月30日 · 12:20",editorialPublishedAt("2026-12-30 12:20:34"))
        assertEquals("2026年12月30日 · 12:20",editorialPublishedAt("2026-12-30T12:20:34.123+09:00"))
        assertEquals("2026年12月30日 · 03:20",editorialPublishedAt("2026-12-30T03:20:34Z"))
    }

    @Test fun absentInvalidOrUnboundedTimeHasNoMetadataLabel() {
        for (raw in listOf("","  ","未知","2026-02-30 12:20:34","2026-12-30","not a time","x".repeat(65))) {
            assertNull(raw,editorialPublishedAt(raw))
        }
    }
}
