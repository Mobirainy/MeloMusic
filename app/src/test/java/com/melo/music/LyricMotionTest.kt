package com.melo.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Locks the RainMusic row-motion maths that replaced Melo's time-based lyric flight. */
class LyricMotionTest {
    @Test fun visibleRowsFollowVisualOrderAndStayInsideViewport() {
        val rows = listOf(
            LyricVisualRow(3, 240f, 100),
            LyricVisualRow(1, -40f, 100),
            LyricVisualRow(2, 90f, 100),
            LyricVisualRow(0, 400f, 100),
        )
        assertEquals(listOf(1, 2, 3, 0), lyricVisibleRowOrder(rows, 0f, 500f))
    }

    @Test fun rowsStartAtDifferentTimesWithAnUpperCascadeBudget() {
        assertEquals(mapOf(8 to 0L, 7 to 50L, 9 to 100L, 6 to 150L, 10 to 200L),
            lyricCascadeDelays(listOf(8, 7, 9, 6, 10)))
        assertEquals(mapOf(4 to 0L, 5 to 50L), lyricCascadeDelays(listOf(4, 5)))
        assertEquals(mapOf(4 to 0L), lyricCascadeDelays(listOf(4)))
    }

    @Test fun fasterSectionsGetAStifferCenterSpringWithACap() {
        assertEquals(80f, lyricCenteringSpringStiffness(null), 0f)
        assertEquals(80f, lyricCenteringSpringStiffness(0L), 0f)
        assertEquals(80f, lyricCenteringSpringStiffness(1000L), 0f)
        assertEquals(320f, lyricCenteringSpringStiffness(500L), 0f)
        assertEquals(1200f, lyricCenteringSpringStiffness(100L), 0f)
        assertTrue(lyricCenteringSpringStiffness(700L) > lyricCenteringSpringStiffness(900L))
    }

    @Test fun geometryKeepsTheAnchorCenteredAndRetainsOffscreenTravel() {
        assertEquals(0f, lyricCenterScrollDelta(100, 50f, 0, 300), 0f)
        assertEquals(-100, lyricTargetScrollOffset(50f, 0, 300))
        assertEquals(250f, lyricOffscreenTranslationDistance(0, 400, 100), 0f)
        assertEquals(36f, lyricRetainedTravelPx(30f, -60f, 100f), 0f)
        assertEquals(705f, lyricProgrammaticTranslationStart(5f, null, 3, 1, 700f), 0f)
        assertEquals(-695f, lyricProgrammaticTranslationStart(5f, null, 1, 3, 700f), 0f)
        assertEquals(6f, lyricProgrammaticTranslationStart(18f, -12f, 1, 3, 700f), 0f)
        assertEquals(90f, lyricActualPlacementTranslation(10f, 50, -30, 900f), 0f)
        assertEquals(900f, lyricActualPlacementTranslation(10f, null, -30, 900f), 0f)
    }

    @Test fun translationStartsCompactAndOpensSmoothlyWithTheSameFontScale() {
        assertEquals(12f, lyricTranslationPaddingDp(0f), 0f)
        assertEquals(10f, lyricTranslationPaddingDp(1f), 0f)
        assertEquals(11f, lyricTranslationPaddingDp(0.5f), 0f)
        assertEquals(12.5f, lyricTranslationPaddingDp(1f, 2f), 0f)
        assertEquals(15f, lyricTranslationPaddingDp(0f, 2f), 0f)
        assertEquals(10f, lyricTranslationPaddingDp(2f), 0f)
    }

    @Test fun measurementWaitRejectsStaleContentHeight() {
        assertTrue(lyricRetentionIsMeasured(1000, 80, 1160, 580, 580))
        assertFalse(lyricRetentionIsMeasured(1000, 80, 1000, 500, 500))
        assertFalse(lyricRetentionIsMeasured(1000, 80, 1160, 500, 660))
    }
}
