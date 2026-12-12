package com.freedom.accessibility.service

import com.freedom.accessibility.api.AccessibilityDiagnostic
import com.freedom.accessibility.api.AccessibilityDiagnosticKind
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.CapturePurpose

/** Optional host adapter, not a log store or a second observation pipeline. */
internal class AccessibilityDiagnostics {
    @Volatile private var sink: ((AccessibilityDiagnostic) -> Unit)? = null
    @Volatile private var connectionChanged: (() -> Unit)? = null

    fun install(onConnectionChanged: (() -> Unit)? = null, sink: ((AccessibilityDiagnostic) -> Unit)? = null) {
        this.connectionChanged = onConnectionChanged
        this.sink = sink
    }

    fun hasArchiveConsumer(): Boolean = sink != null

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

    fun emit(connectionTransition: Boolean = false, fact: () -> AccessibilityDiagnostic) {
        val consumer = sink
        // Capture the source fact before notifying UI, only for an actual archive consumer.
        val record = try {
            consumer?.let { fact() }
        } catch (_: Exception) {
            null
        }
        if (connectionTransition) {
            try {
                connectionChanged?.invoke()
            } catch (_: Exception) {
                // A presentation failure cannot suppress the actual platform fact.
            }
        }
        if (record != null) {
            try {
                consumer?.invoke(record)
            } catch (_: Exception) {
                // Observation failure must not alter platform operation or query results.
            }
        }
    }

}
