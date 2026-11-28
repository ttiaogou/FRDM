package com.freedom.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class OcrBindingRegistrationTest {
    @Test fun rejectedBindingReleasesBeforeNextAttempt() {
        val events = mutableListOf<String>()
        repeat(2) {
            val registration = OcrBindingRegistration { events += "unbind" }
            val expected = IllegalStateException("bindService returned false")
            try {
                registration.initialize(registration::close) {
                    events += "bind"
                    throw expected
                }
                fail("Rejected binding must not succeed")
            } catch (actual: IllegalStateException) {
                assertSame(expected, actual)
            }
            registration.close()
        }
        assertEquals(listOf("bind", "unbind", "bind", "unbind"), events)
    }

    @Test fun exceptionalBindingAndInterruptedWaitReleaseExactlyOnce() {
        listOf(SecurityException("denied"), InterruptedException("cancelled")).forEach { expected ->
            var releases = 0
            val registration = OcrBindingRegistration { releases++ }
            try {
                registration.initialize(registration::close) { throw expected }
                fail("Binding initialization must fail")
            } catch (actual: Exception) {
                assertSame(expected, actual)
            }
            registration.close()
            assertEquals(1, releases)
        }
    }

    @Test fun successfulBindingRemainsOwnedUntilExplicitClose() {
        var releases = 0
        val registration = OcrBindingRegistration { releases++ }
        assertEquals("verified", registration.initialize(registration::close) { "verified" })
        assertEquals(0, releases)
        registration.close()
        registration.close()
        assertEquals(1, releases)
    }
}
