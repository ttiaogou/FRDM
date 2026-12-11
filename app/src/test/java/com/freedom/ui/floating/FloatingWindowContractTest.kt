package com.freedom.ui.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingWindowContractTest {
    @Test fun idleTuckKeepsOnlyVisibleWidthAtEitherEdge() {
        val size = 56
        val hidden = floatingHiddenWidth(size, 28)
        assertEquals(28, hidden)
        assertEquals(28, size - hidden)
        assertEquals(20, floatingHiddenWidth(48, 28))
        assertEquals(0, floatingHiddenWidth(24, 28))
        assertEquals(0, floatingEdgeX(1080, size, hidden, false))
        assertEquals(1080, floatingEdgeX(1080, size, hidden, true) + size - hidden)
    }

    @Test fun fullButtonRestoresToTheSameEdge() {
        assertEquals(0, floatingEdgeX(1080, 56, 0, false))
        assertEquals(1024, floatingEdgeX(1080, 56, 0, true))
    }

    @Test fun verticalPlacementRespectsInsetsAndSmallScreens() {
        assertEquals(28, floatingClampY(-100, 1920, 32, 28, 36))
        assertEquals(1852, floatingClampY(2000, 1920, 32, 28, 36))
        assertEquals(0, floatingClampY(100, 20, 32, 28, 36))
        assertEquals(28, floatingClampY(100, 60, 32, 28, 36))
    }

    @Test fun wakeClickCountsAsFirstAndSecondStopsWithin600Millis() {
        val clicks = FloatingClickPair()
        assertFalse(clicks.click(1000))
        assertTrue(clicks.isPending(1600))
        assertFalse(clicks.isPending(1601))
        assertTrue(clicks.click(1600))
        assertFalse(clicks.isPending(1600))
        assertFalse(clicks.click(1700))
    }

    @Test fun lateClickStartsNewPairAndDragOrCancelClearsPair() {
        val clicks = FloatingClickPair()
        assertFalse(clicks.click(1000))
        assertFalse(clicks.click(1601))
        clicks.reset()
        assertFalse(clicks.click(1700))
        assertTrue(clicks.click(2200))
        assertFalse(clicks.click(2250))
        clicks.reset()
        assertFalse(clicks.click(2300))
    }
}
