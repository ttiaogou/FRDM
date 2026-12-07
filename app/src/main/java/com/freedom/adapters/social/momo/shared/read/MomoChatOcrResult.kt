package com.freedom.adapters.social.momo.shared.read

import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.OcrContentToken
import com.freedom.features.aireply.domain.message.OcrTextProjection
import com.freedom.ocr.OcrPluginFailureKind

internal enum class MomoChatOcrDisposition {
    SUCCESS,
    EMPTY_RESULT,
    PARTIAL_FAILURE,
    FAILED,
    CANCELLED,
    INVALIDATED,
    RETRYABLE_FAILURE,
    BUSY_DEFERRED,
}

/**
 * Short-lived local OCR outputs. The legacy chineseTextByRowIndex archive field now stores the
 * complete PP-OCRv5 multilingual output for backward-compatible sample serialization;
 * latinTextByRowIndex remains empty because the new engine uses one multilingual model.
 */
internal data class MomoChatOcrResult(
    val textByRowIndex: Map<Int, String>,
    val attemptedTargetCount: Int,
    /** Targets with execution/input failures; a valid empty OCR result is not counted as failed. */
    val failedTargetCount: Int,
    val failureReason: String? = null,
    val chineseTextByRowIndex: Map<Int, String> = emptyMap(),
    val latinTextByRowIndex: Map<Int, String> = emptyMap(),
    val qualityByRowIndex: Map<Int, MessageContentQuality> = emptyMap(),
    val captureDescription: String? = null,
    val sampleScreenshotPath: String? = null,
    val sampleCropPathsByRowIndex: Map<Int, String> = emptyMap(),
    /** Mean plugin confidence per row; this is not a measure of ground-truth accuracy. */
    val confidenceByRowIndex: Map<Int, Float> = emptyMap(),
    /** Number of valid OCR text/box lines returned for each cropped row. */
    val lineCountByRowIndex: Map<Int, Int> = emptyMap(),
    /** Captured batch identity; blank is accepted only for legacy/unit-test callers. */
    val observationBatchId: String = "",
    /** Row-indexed in-memory OCR tokens; legacy text and P0 quality remain unchanged. */
    val tokensByRowIndex: Map<Int, List<OcrContentToken>> = emptyMap(),
    /** P2 evidence-backed text; kept separate from full OCR text and P0 content quality. */
    val textProjectionsByRowIndex: Map<Int, OcrTextProjection> = emptyMap(),
    val admissionDeferred: Boolean = false,
    /** The OCR transport/plugin failed transiently; the owning chat task must reacquire a fresh batch. */
    val retryableFailure: Boolean = false,
    val invalidated: Boolean = false,
    val failureKind: OcrPluginFailureKind? = null,
    /** True only after every requested crop completed normally and the engine returned no text. */
    val emptyResult: Boolean = false
) {
    val disposition: MomoChatOcrDisposition
        get() = when {
            admissionDeferred || failureKind == OcrPluginFailureKind.BUSY_DEFERRED ->
                MomoChatOcrDisposition.BUSY_DEFERRED
            invalidated || failureKind == OcrPluginFailureKind.REQUEST_INVALIDATED ->
                MomoChatOcrDisposition.INVALIDATED
            failureKind == OcrPluginFailureKind.REQUEST_CANCELLED ->
                MomoChatOcrDisposition.CANCELLED
            retryableFailure -> MomoChatOcrDisposition.RETRYABLE_FAILURE
            failureKind != null -> if (textByRowIndex.values.any(String::isNotBlank))
                MomoChatOcrDisposition.PARTIAL_FAILURE else MomoChatOcrDisposition.FAILED
            textByRowIndex.values.any(String::isNotBlank) -> MomoChatOcrDisposition.SUCCESS
            emptyResult -> MomoChatOcrDisposition.EMPTY_RESULT
            else -> MomoChatOcrDisposition.FAILED
        }

    companion object {
        fun hostBatchTimeout(targetCount: Int): MomoChatOcrResult = MomoChatOcrResult(
            textByRowIndex = emptyMap(),
            attemptedTargetCount = targetCount,
            failedTargetCount = targetCount,
            failureReason = "OCR 宿主批次期限已到；旧截图作废，需重新观察",
            retryableFailure = true,
            failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
        )
    }
    override fun toString(): String =
        "MomoChatOcrResult(recognizedRows=${textByRowIndex.values.count(String::isNotBlank)}," +
            "attemptedTargetCount=$attemptedTargetCount,failedTargetCount=$failedTargetCount," +
            "captureDescription=$captureDescription," +
            "failureReason=$failureReason,disposition=$disposition,failureKind=$failureKind,chinese=[REDACTED],latin=[REDACTED],text=[REDACTED])"
}
