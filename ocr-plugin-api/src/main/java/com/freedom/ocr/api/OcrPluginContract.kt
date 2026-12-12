/* Freedom OCR v1 service discovery and Binder contract. */
package com.freedom.ocr.api

object OcrPluginContract {
    const val ACTION_OCR = "com.freedom.ocr.action.RECOGNIZE"
    const val CATEGORY_OCR = "paddle-ocr"
    const val HOST_PERMISSION = "com.freedom.permission.BIND_OCR_PLUGIN"

    // Wire protocol, independent of either APK version. Keep v1 AIDL/Parcelable layout stable.
    const val CAPABILITY_PROTOCOL_VERSION = "com.freedom.ocr.capability.PROTOCOL_VERSION"
    const val PROTOCOL_VERSION = 1
    const val MIN_SUPPORTED_PROTOCOL_VERSION = 1
    const val MAX_SUPPORTED_PROTOCOL_VERSION = 1

    // Existing decoder size limits shared with the producer; independent of model parameters.
    const val MAX_IMAGE_DIMENSION = 12_000
    const val MAX_IMAGE_BYTES = 128 * 1024 * 1024
    const val MAX_IMAGE_READ_MS = 30_000L
    const val MAX_HOST_REQUEST_BUDGET_MS = 60_000L
    const val ENGINE_PADDLE = "paddle-ocr"
    const val EXTRA_QUAD = "quad"
    const val EXTRA_TOTAL_TIME_MS = "totalTimeMs"
    const val EXTRA_DETECTION_TIME_MS = "detectionTimeMs"
    const val EXTRA_RECOGNITION_TIME_MS = "recognitionTimeMs"
    const val EXTRA_COLD_LOAD_TIME_MS = "coldLoadTimeMs"
    const val EXTRA_IMAGE_DECODE_TIME_MS = "freedomImageDecodeTimeMs"
    const val EXTRA_ENGINE_LOCK_WAIT_MS = "freedomEngineLockWaitMs"
    const val EXTRA_MODEL_PREPARE_TIME_MS = "freedomModelPrepareTimeMs"
    const val EXTRA_ENGINE_ACQUIRE_TIME_MS = "freedomEngineAcquireTimeMs"
    const val EXTRA_ENGINE_CACHE_HIT = "freedomEngineCacheHit"
    const val EXTRA_ENGINE_CREATE_COUNT = "freedomEngineCreateCount"
    const val EXTRA_DET_MAX_SIDE_LIMIT = "freedomDetMaxSideLimit"
    const val EXTRA_INFERENCE_WALL_TIME_MS = "freedomInferenceWallTimeMs"
    const val EXTRA_DET_PREPROCESS_MS = "freedomDetPreprocessMs"
    const val EXTRA_DET_INFERENCE_MS = "freedomDetInferenceMs"
    const val EXTRA_DET_POSTPROCESS_MS = "freedomDetPostprocessMs"
    const val EXTRA_REC_PREPROCESS_MS = "freedomRecPreprocessMs"
    const val EXTRA_REC_INFERENCE_MS = "freedomRecInferenceMs"
    const val EXTRA_REC_POSTPROCESS_MS = "freedomRecPostprocessMs"
    const val EXTRA_PIPELINE_OVERHEAD_MS = "freedomPipelineOverheadMs"
    const val EXTRA_LINE_COUNT = "freedomLineCount"
    const val EXTRA_DET_INPUT_SHAPE = "freedomDetInputShape"
    const val EXTRA_REC_INPUT_SHAPES = "freedomRecInputShapes"
    const val EXTRA_PER_LINE_REC_MS = "freedomPerLineRecMs"

    // Stable runtime exception signals keep the existing synchronous AIDL/Parcelable layout unchanged.
    const val INFERENCE_TIMEOUT_SIGNAL = "FREEDOM_OCR_INFERENCE_TIMEOUT" // Legacy v1 plugin
    const val INFERENCE_TOTAL_TIMEOUT_SIGNAL = "FREEDOM_OCR_TOTAL_BUDGET_EXHAUSTED"
    const val INFERENCE_NO_PROGRESS_SIGNAL = "FREEDOM_OCR_NO_PROGRESS"
    const val HOST_REQUEST_TIMEOUT_SIGNAL = "FREEDOM_OCR_HOST_REQUEST_TIMEOUT"
    const val NATIVE_EXIT_TIMEOUT_SIGNAL = "FREEDOM_OCR_NATIVE_EXIT_TIMEOUT"
    const val NATIVE_CLEANUP_FAILURE_SIGNAL = "FREEDOM_OCR_NATIVE_CLEANUP_FAILED"
    const val COLD_LOAD_TIMEOUT_SIGNAL = "FREEDOM_OCR_COLD_LOAD_TIMEOUT"
    const val WATCHDOG_FAILURE_SIGNAL = "FREEDOM_OCR_WATCHDOG_FAILED"
    const val INPUT_INVALID_SIGNAL = "FREEDOM_OCR_INPUT_INVALID"
    const val REQUEST_BUSY_SIGNAL = "FREEDOM_OCR_REQUEST_BUSY"
    // Optional v1 result metadata preference; omission retains the original reply.
    const val EXTRA_INCLUDE_RESULT_PERFORMANCE = "com.freedom.ocr.extra.INCLUDE_RESULT_PERFORMANCE"
    const val EXTRA_DIAGNOSTIC_REQUEST_ID = "com.freedom.ocr.extra.DIAGNOSTIC_REQUEST_ID"
    const val EXTRA_HOST_REQUEST_DEADLINE_ELAPSED_MS = "com.freedom.ocr.extra.HOST_REQUEST_DEADLINE_ELAPSED_MS"
    const val CAPABILITY_DIAGNOSTIC_PIPE = "com.freedom.ocr.capability.DIAGNOSTIC_PIPE"
    const val EXTRA_DIAGNOSTIC_WRITE_FD = "com.freedom.ocr.extra.DIAGNOSTIC_WRITE_FD"
}
