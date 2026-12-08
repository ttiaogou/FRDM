package com.freedom.ui.ocr

import com.freedom.observation.event.ObservationResult
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.ocr.OcrPluginFailureKind
import com.freedom.ocr.OcrLineResult
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocrObservationRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPreviewScreensContractTest {
    @Test
    fun imageSamplingKeepsDimensionsAndBitmapBudgetBounded() {
        val width = Int.MAX_VALUE
        val height = Int.MAX_VALUE
        val sample = ocrPreviewSampleSize(width, height)
        assertTrue(width.toDouble() / sample <= OcrPluginContract.MAX_IMAGE_DIMENSION)
        assertTrue(height.toDouble() / sample <= OcrPluginContract.MAX_IMAGE_DIMENSION)
        assertTrue(width.toDouble() / sample * (height.toDouble() / sample) * 4 <= MAX_PREVIEW_IMAGE_BYTES)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidImageBoundsAreRejectedBeforeDecode() {
        ocrPreviewSampleSize(0, 80)
    }

    @Test
    fun lateImageOrRecognitionResultCannotCrossUiGeneration() {
        assertTrue(isOcrUiGenerationCurrent(4, 4, true))
        assertFalse(isOcrUiGenerationCurrent(4, 5, true))
        assertFalse(isOcrUiGenerationCurrent(4, 4, false))
    }

    @Test
    fun successfulEmptyOcrResultRemainsDistinctFromFailure() {
        assertEquals("识别已完成：未检测到文字（空结果）。", formatOcrLines(emptyList()))
        val empty = ocrObservationRecord(event(result = "EMPTY", code = "OCR_CLIENT_REQUEST_EMPTY"))
        val failure = ocrObservationRecord(event(result = "FAILURE", code = "OCR_CLIENT_REQUEST_FAILED"))
        assertEquals(ObservationResult.SUCCESS, empty.result)
        assertEquals(ObservationResult.FAILURE, failure.result)
        assertEquals("EMPTY", empty.attributes["ocr_result"])
    }

    @Test
    fun renderedResultsIncludeTextConfidenceAndCoordinates() {
        val display = formatOcrLines(listOf(OcrLineResult("sample text", .875f, listOf(0f to .25f, .75f to 1f))))
        assertTrue(display.contains("sample text"))
        assertTrue(display.contains("置信度：0.875"))
        assertTrue(display.contains("坐标：(0.000, 0.250)"))
    }

    @Test
    fun observationReceivesOnlyStructuredOcrFactsAndNoBusinessContext() {
        val record = ocrObservationRecord(event(
            result = "FAILURE",
            code = "OCR_CLIENT_BINDER_CALL_FAILED",
            failureKind = OcrPluginFailureKind.BINDER_DIED,
        ))
        assertEquals("ocr.host", record.component)
        assertEquals("OCR_CLIENT_BINDER_CALL_FAILED", record.eventType)
        assertEquals("OCR_CLIENT_BINDER_CALL_FAILED", record.message)
        assertEquals("BINDER_DIED", record.reason)
        assertEquals("ocr-request-7", record.correlation.requestId)
        assertEquals("ocr-ui-run-7", record.correlation.traceId)
        assertEquals(null, record.correlation.runId)
        assertEquals(null, record.correlation.taskId)
        assertEquals(null, record.correlation.pageIdentity)
        assertEquals("2", record.attributes["attempt"])
        assertEquals("BIND", record.stage)
        assertEquals("57", record.attributes["elapsed_ms"])
        assertTrue(record.nonSensitiveContentConfirmed)
    }

    private fun event(
        result: String,
        code: String,
        failureKind: OcrPluginFailureKind? = null,
    ) = OcrDiagnosticEvent(
        code = code,
        requestId = "ocr-request-7",
        attempt = 2,
        phase = "BIND",
        result = result,
        failureKind = failureKind,
        elapsedMs = 57,
        correlationId = "ocr-ui-run-7",
        level = if (failureKind == null) "INFO" else "ERROR",
    )
}
