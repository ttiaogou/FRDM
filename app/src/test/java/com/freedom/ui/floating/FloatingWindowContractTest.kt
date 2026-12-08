package com.freedom.ui.floating

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingWindowContractTest {
    @Test fun idleTuckKeepsOnlyVisibleWidthAtEitherEdge() {
        val size = 54
        val hidden = floatingHiddenWidth(size)
        assertEquals(13, hidden)
        assertEquals(0, floatingEdgeX(1080, size, hidden, false))
        assertEquals(1080, floatingEdgeX(1080, size, hidden, true) + size - hidden)
    }

    @Test fun fullButtonRestoresToTheSameEdge() {
        assertEquals(0, floatingEdgeX(1080, 54, 0, false))
        assertEquals(1026, floatingEdgeX(1080, 54, 0, true))
    }

    @Test fun verticalPlacementRespectsInsetsAndSmallScreens() {
        assertEquals(28, floatingClampY(-100, 1920, 54, 28, 36))
        assertEquals(1830, floatingClampY(2000, 1920, 54, 28, 36))
        assertEquals(0, floatingClampY(100, 20, 54, 28, 36))
        assertEquals(6, floatingClampY(100, 60, 54, 28, 36))
    }
}
