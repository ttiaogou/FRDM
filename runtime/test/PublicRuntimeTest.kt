package com.freedom.runtime

import com.freedom.accessibility.api.*
import com.freedom.runtime.api.*
import com.freedom.runtime.control.PublicRuntimeImpl
import org.junit.Assert.*
import org.junit.Test

class PublicRuntimeTest {
    @Test fun stop_invalidates_lease_and_generation() {
        val runtime = PublicRuntimeImpl(FakeClient())
        val first = runtime.start()
        assertTrue(runtime.register(object : RuntimeBusiness {
            override val id = "business"
            override fun canAdmit(page: PageSnapshot) = true
            override fun onPage(snapshot: PageSnapshot) = Unit
        }))
        assertTrue(runtime.refreshPage() is AccessibilityReadResult.Success)
        val admission = runtime.requestAdmission("business")
        assertTrue(admission is Admission.Granted)
        runtime.stop()
        assertFalse(runtime.isRunning())
        assertNotEquals(first.value, runtime.start().value)
    }

    private class FakeClient : AccessibilityClient {
        private val window = WindowSnapshot(1, "com.example.target", 1, ScreenBounds(0, 0, 1, 1), true, true)
        override fun status() = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0, null, 1, 1, true)
        override fun setTarget(target: AccessibilityTarget?) = status()
        override fun subscribe(observer: AccessibilityObserver) = AccessibilityReadResult.Success(AutoCloseable {})
        override fun eventStats() = AccessibilityReadResult.Rejected(ReadRejection.NOT_READY)
        override fun activeWindow() = AccessibilityReadResult.Success(window)
        override fun targetWindows() = AccessibilityReadResult.Success(listOf(window))
        override fun nodeSnapshot(windowId: Int, includeText: Boolean) = AccessibilityReadResult.Rejected(ReadRejection.NO_WINDOW)
        override fun accessibilitySettingsComponent() = throw UnsupportedOperationException()
        override fun accessibilitySettingsIntent() = throw UnsupportedOperationException()
    }
}
