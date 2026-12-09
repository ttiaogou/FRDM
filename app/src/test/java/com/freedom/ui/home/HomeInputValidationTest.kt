package com.freedom.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeInputValidationTest {
    @Test
    fun emptyIntegerUsesZeroAndRejectsOverflow() {
        assertEquals(0, parseIntegerInput(""))
        assertEquals(0, parseIntegerInput("  "))
        assertEquals(12, parseIntegerInput(" 12 "))
        assertNull(parseIntegerInput("2147483648"))
    }

    @Test
    fun packageNameFeedbackChecksOnlyTheEnteredFormat() {
        assertTrue(isAndroidPackageName("com.immomo.momo"))
        assertTrue(isAndroidPackageName("org.example_app.client2"))
        assertFalse(isAndroidPackageName("com"))
        assertFalse(isAndroidPackageName("com..client"))
        assertFalse(isAndroidPackageName("com.client/other"))
    }
}
