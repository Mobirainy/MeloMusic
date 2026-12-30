package com.melo.music

import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression checks for the sheet's own motion. System predictive back is covered on-device. */
class SwipeBackTest {
    private fun opened(scope: kotlinx.coroutines.CoroutineScope): PlayerSheetState = PlayerSheetState(scope).apply {
        windowHeight = 1600f
        barBounds = Rect(16f, 1300f, 704f, 1400f)
        reduceMotion = true
        open()
        reduceMotion = false
    }

    @Test fun backCompletesIntoTheOrdinaryCloseAnimation() = runBlocking {
        val sheet = opened(this)
        assertTrue(sheet.targetOpen)
        assertEquals(1f, sheet.progress, 0f)
        assertTrue(sheet.isMounted)

        // In reduced-motion mode the normal close destination is applied synchronously.
        sheet.reduceMotion = true
        sheet.close()
        assertFalse(sheet.targetOpen)
        assertEquals(0f, sheet.progress, 0f)
        assertFalse(sheet.isMounted)
    }

    @Test fun verticalDragDownClosesAndSmallDragReturnsOpen() = runBlocking {
        val sheet = opened(this)
        sheet.dragStart()
        sheet.dragBy(520f)
        assertTrue(sheet.isDragging)
        assertEquals(.6f, sheet.progress, .0001f)
        sheet.reduceMotion = true
        sheet.dragEnd(0f, 2f)
        assertFalse(sheet.targetOpen)
        assertFalse(sheet.isMounted)

        sheet.reduceMotion = true
        sheet.open()
        sheet.reduceMotion = false
        sheet.dragStart()
        sheet.dragBy(80f)
        sheet.reduceMotion = true
        sheet.dragEnd(0f, 2f)
        assertTrue(sheet.targetOpen)
        assertEquals(1f, sheet.progress, 0f)
    }

    @Test fun aFastDownFlingClosesEvenAfterAShortDrag() = runBlocking {
        val sheet = opened(this)
        sheet.dragStart()
        sheet.dragBy(80f)
        sheet.reduceMotion = true
        sheet.dragEnd(300f, 2f)
        assertFalse(sheet.targetOpen)
        assertFalse(sheet.isMounted)
    }

    @Test fun cancelledDragReturnsToTheOpenSheet() = runBlocking {
        val sheet = opened(this)
        sheet.dragStart()
        sheet.dragBy(300f)
        assertTrue(sheet.progress < .9f)
        sheet.reduceMotion = true
        sheet.dragCancel()
        assertFalse(sheet.isDragging)
        assertTrue(sheet.targetOpen)
        assertEquals(1f, sheet.progress, 0f)
    }
}
