package com.freedom.ocr

import android.content.pm.PackageManager
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocr.api.OcrPluginDiagnosticWire
import com.freedom.ocr.api.PaddleOcrPluginCapabilityKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrHostContractTest {
    @Test
    fun api23Through25AreRejectedBeforePluginPlatformCalls() {
        assertEquals(OcrPluginFailureKind.UNSUPPORTED_PLATFORM, ocrHostPlatformFailure(23))
        assertEquals(OcrPluginFailureKind.UNSUPPORTED_PLATFORM, ocrHostPlatformFailure(25))
        assertNull(ocrHostPlatformFailure(26))
    }

    @Test
    fun v1AdmissionRequiresExplicitProtocolAndRejectsIncompatibleVersion() {
        val capabilities = mapOf(
            OcrPluginContract.CAPABILITY_PROTOCOL_VERSION to 1,
            PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION to true,
            PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION to true,
        )
        assertNull(evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE, 1, capabilities))
        assertEquals(
            OcrCompatibilityIssue.INVALID_PROTOCOL_VERSION,
            evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE, 1,
                capabilities - OcrPluginContract.CAPABILITY_PROTOCOL_VERSION),
        )
        assertEquals(
            OcrCompatibilityIssue.UNSUPPORTED_PROTOCOL_VERSION,
            evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE, 1,
                capabilities + (OcrPluginContract.CAPABILITY_PROTOCOL_VERSION to 2)),
        )
    }

    @Test
    fun wakeRequiresExplicitActivationTrustAndEnabledState() {
        assertEquals("WAKE_SKIPPED_SERVICE_ONLY", ocrActivityWakeRejection(false, true, true, false))
        assertEquals("WAKE_REJECTED_UNTRUSTED_SIGNATURE", ocrActivityWakeRejection(true, false, true, false))
        assertEquals("WAKE_REJECTED_DISABLED", ocrActivityWakeRejection(true, true, false, false))
        assertEquals("WAKE_SKIPPED_STOPPED_STATE_UNKNOWN", ocrActivityWakeRejection(true, true, true, null))
        assertNull(ocrActivityWakeRejection(true, true, true, false))
    }

    @Test
    fun disabledSystemComponentsAreNotEligible() {
        assertTrue(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertTrue(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertTrue(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED))
        assertFalse(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
    }

    @Test
    fun diagnosticFactsKeepRequestIdentityAndDropRawFailureText() {
        val event = ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_BINDER_CALL_FAILED requestId=ocr-9;attempt=2;durationMs=11;message=/private/user/image.png;type=IOException",
            correlationId = "preview-4",
        )
        assertEquals("OCR_CLIENT_BINDER_CALL_FAILED", event.code)
        assertEquals("ocr-9", event.requestId)
        assertEquals(2, event.attempt)
        assertEquals(11L, event.elapsedMs)
        assertEquals("preview-4", event.correlationId)
        assertEquals("FAILURE", event.result)
        assertFalse(event.toString().contains("image.png"))
    }

    @Test
    fun lateRequestDiagnosticsCannotBorrowNewCorrelation() {
        val event = ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_REQUEST_FINISHED requestId=ocr-old;outcome=SUCCESS",
            originalRequestId = "ocr-old",
            correlationId = null,
        )
        assertEquals("ocr-old", event.requestId)
        assertNull(event.correlationId)
    }

    @Test
    fun diagnosticDrainKeepsElapsedTimeAndStopsAtTerminalFrame() {
        val events = mutableListOf<OcrDiagnosticEvent>()
        val drain = OcrPluginDiagnosticDrain(events::add)
        fun frame(level: String, elapsed: Long, message: String) =
            OcrPluginDiagnosticWire.encode(level, elapsed, message)!!.decodeToString().trim()
        drain.read(sequenceOf(
            frame("INFO", 3, "OCR_ENGINE_STARTED"),
            frame("WARN", 7, "OCR_ENGINE_STAGE"),
            frame("INFO", 9, "OCR_PLUGIN_DIAGNOSTIC_END dropped=2"),
            frame("INFO", 10, "OCR_AFTER_TERMINAL"),
        ))
        drain.finish(interrupted = false)
        assertEquals(3, drain.received)
        assertEquals(3L, events.first().elapsedMs)
        assertEquals("OCR_PLUGIN_DIAGNOSTIC_END", events[2].code)
        assertEquals(2, events[2].droppedRecords)
        assertEquals("PLUGIN_END", events.last().result)
        assertEquals(3, events.last().receivedRecords)
    }

    @Test
    fun diagnosticDrainReportsMissingTerminalAndRejectedFrames() {
        val events = mutableListOf<OcrDiagnosticEvent>()
        val drain = OcrPluginDiagnosticDrain(events::add)
        val frame = OcrPluginDiagnosticWire.encode("INFO", 5, "OCR_ENGINE_STARTED")!!.decodeToString().trim()
        drain.read(sequenceOf("malformed frame", frame))
        drain.finish(interrupted = false)
        assertEquals("EOF_WITHOUT_PLUGIN_END", events.last().result)
        assertEquals(1, events.last().droppedRecords)
    }

    @Test
    fun onlyExactPluginSignalsReceiveTypedFailureKinds() {
        assertEquals(
            OcrPluginFailureKind.OCR_TIMEOUT,
            ocrPluginFailureKindFromSignal(IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)),
        )
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("timeout from remote peer")))
    }

    @Test
    fun profileNormalizationRetainsSelectionContract() {
        assertEquals("v6-small", OcrPluginSelection.normalizeProfile(" V6_small "))
        assertNull(OcrPluginSelection.normalizeProfile("   "))
    }
}
