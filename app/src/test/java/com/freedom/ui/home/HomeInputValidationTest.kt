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

    @Test fun greetingCardChangesOnlyOnDirectionalHorizontalSwipe() {
        assertTrue(greetingCardPage(false, -70f, 5f, 48f))
        assertFalse(greetingCardPage(true, 70f, 5f, 48f))
        assertTrue(greetingCardPage(true, -70f, 5f, 48f))
        assertFalse(greetingCardPage(false, -20f, 0f, 48f))
        assertFalse(greetingCardPage(false, -70f, 100f, 48f))
        assertFalse(greetingCardPage(false, 70f, 0f, 48f))
        assertTrue(greetingCardPage(true, 20f, 0f, 48f))
        assertTrue(greetingCardPage(false, -48f, 0f, 48f))
        assertFalse(greetingCardPage(true, 48f, 0f, 48f))
    }
    @Test fun privateReplyThresholdKeepsImageBeforeInterceptionAndRequiresResource() {
        assertNull(com.freedom.PrivateReplyConfiguration.Settings(0).validationError())
        assertNull(com.freedom.PrivateReplyConfiguration.Settings(3).validationError())
        assertTrue(com.freedom.PrivateReplyConfiguration.Settings(-1).validationError() != null)
    }

}
