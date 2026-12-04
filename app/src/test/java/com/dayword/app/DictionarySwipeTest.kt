package com.dayword.app

import org.junit.Assert.*
import org.junit.Test

class DictionarySwipeTest {
    @Test fun horizontalSwipeSwitchesOnceAndShortDragsDoNotSwitch() {
        val swipe = DictionarySwipe(8f, 56f)
        swipe.start(100f, 100f)
        assertTrue(swipe.move(30f, 102f))
        assertEquals(1, swipe.finish(30f))
        assertEquals(0, swipe.finish(30f))
        swipe.start(100f, 100f)
        swipe.move(170f, 100f)
        assertEquals(-1, swipe.finish(170f))
        swipe.start(100f, 100f)
        swipe.move(80f, 100f)
        assertEquals(0, swipe.finish(80f))
    }

    @Test fun verticalOrDiagonalReadingCannotTurnIntoSourceSwitching() {
        for ((x, y) in listOf(102f to 120f, 115f to 115f)) {
            val swipe = DictionarySwipe(8f, 56f)
            swipe.start(100f, 100f)
            assertFalse(swipe.move(x, y))
            assertFalse(swipe.move(0f, 150f))
            assertEquals(0, swipe.finish(0f))
        }
    }

    @Test fun tapsAndCancelledMultitouchCannotSwitch() {
        val swipe = DictionarySwipe(8f, 56f)
        swipe.start(100f, 100f)
        assertFalse(swipe.move(103f, 102f))
        assertEquals(0, swipe.finish(103f))
        swipe.start(100f, 100f)
        swipe.move(20f, 100f)
        swipe.cancel()
        assertFalse(swipe.move(0f, 100f))
        assertEquals(0, swipe.finish(0f))
    }
}
