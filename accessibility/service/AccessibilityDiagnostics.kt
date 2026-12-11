package com.freedom.accessibility.service

import com.freedom.accessibility.api.AccessibilityDiagnostic
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.CapturePurpose

/** Optional host adapter, not a log store or a second observation pipeline. */
internal class AccessibilityDiagnostics {
    @Volatile private var sink: ((AccessibilityDiagnostic) -> Unit)? = null

    fun install(sink: (AccessibilityDiagnostic) -> Unit) {
        this.sink = sink
    }

    fun captureRejected(
        scope: AccessibilityStatus,
        purpose: CapturePurpose,
        windowId: Int?,
        rejection: AccessibilityReadResult.Rejected
    ): AccessibilityReadResult.Rejected {
        emit {
            AccessibilityDiagnostic(
                AccessibilityDiagnosticKind.SCREENSHOT_REJECTED,
                scope.connectionGeneration, scope.configurationGeneration,
                reason = rejection.reason, capturePurpose = purpose,
                captureStage = rejection.captureStage, screenshotErrorCode = rejection.screenshotErrorCode,
                requestedWindowId = windowId
            )
        }
        return rejection
    }

    fun emit(fact: () -> AccessibilityDiagnostic) {
        try {
            sink?.invoke(fact())
        } catch (_: Exception) {
            // Observation failure must not alter platform operation or query results.
        }
    }

}
