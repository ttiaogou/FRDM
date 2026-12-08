package com.freedom.ocr.plugin.runtime

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log
import com.freedom.ocr.plugin.model.OcrModelManager
import com.paddle.ocr.engine.OcrNativeCleanupFailure
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import com.freedom.ocr.api.OcrOptions
import com.freedom.ocr.api.PaddleOcrOptionExtraKeys

/**
 * Freedom adapter of AutoJs6's PpOcrV5EngineHolder. Retains the proven engine reuse/release
 * pattern while sourcing model files from Freedom's plugin-private, hash-verified model store.
 */
internal class OcrEngineHolder(
    context: Context
) {
    private val appContext = context.applicationContext
    private val lock = Any()

    @Volatile private var cachedKey: EngineKey? = null

    @Volatile private var cachedEngine: PaddleOCR? = null

    @Volatile private var engineCreateCount = 0L

    @Volatile private var releaseFailed = false

    /** Lock-free snapshot for lifecycle callbacks; it never waits on inference ownership. */
    val currentCreationCount: Long get() = engineCreateCount

    @Volatile var isLoaded: Boolean = false
        private set

    internal data class Acquisition(
        val engine: PaddleOCR,
        val detMaxSideLimit: Int,
        val cacheHit: Boolean,
        val creationCount: Long,
    )

    fun get(
        files: OcrModelManager.ModelFiles,
        options: OcrOptions
    ): Acquisition {
        val extras = options.extras ?: Bundle().also { options.extras = it }
        val requestLimit = resolveDetectionMaxSideLimit(
            extras.getInt(PaddleOcrOptionExtraKeys.DET_MAX_SIDE_LIMIT, 0), options.detLongSize
        )
        val requestConfig = PaddleOCRConfig(
            detLimitSideLen = extras.getInt(PaddleOcrOptionExtraKeys.DET_LIMIT_SIDE_LEN, 64).coerceAtLeast(1),
            detLimitType = extras.getString(PaddleOcrOptionExtraKeys.DET_LIMIT_TYPE, "min") ?: "min",
            detMaxSideLimit = requestLimit,
            detThresh = extras.getFloat(PaddleOcrOptionExtraKeys.DET_THRESH, 0.3f),
            detBoxThresh = extras.getFloat(PaddleOcrOptionExtraKeys.DET_BOX_THRESH, 0.6f),
            detUnclipRatio = extras.getFloat(PaddleOcrOptionExtraKeys.DET_UNCLIP_RATIO, 1.5f),
            recScoreThresh = if (options.scoreThreshold >= 0f) options.scoreThreshold else 0f,
            recBatchSize = extras.getInt(PaddleOcrOptionExtraKeys.REC_BATCH_SIZE, 1).coerceAtLeast(1),
        )
        val key = EngineKey.from(files.modelId, files.version, options.cpuThreadNum.coerceAtLeast(1), requestConfig)
        synchronized(lock) {
            if (releaseFailed) throw OcrNativeCleanupFailure("ENGINE_STATE", IllegalStateException("Engine health is unknown after failed native release"))
            cachedEngine?.let {
                if (cachedKey == key) {
                    Log
                        .i(LOG_TAG, "OCR_ENGINE_CACHE_HIT modelId=${files.modelId};version=${files.version};creationCount=$engineCreateCount;requestMaxSide=$requestLimit")
                    return Acquisition(it, requestLimit, true, engineCreateCount)
                }
            }
            Log
                .i(LOG_TAG, "OCR_ENGINE_CACHE_MISS modelId=${files.modelId};version=${files.version};reason=${if (cachedEngine == null) "NOT_LOADED" else "ENGINE_KEY_CHANGED"}")
            releaseLocked("ENGINE_KEY_CHANGED")
            val openCvStartedAt = SystemClock.elapsedRealtime()
            Log
                .i(LOG_TAG, "OCR_ENGINE_STAGE stage=OPENCV_INIT_START;modelId=${files.modelId};pid=${android.os.Process.myPid()};thread=${Thread.currentThread().name}")
            val openCvReady = try {
                OpenCVUtils.init(appContext)
            } catch (failure: Throwable) {
                Log.e(
                    LOG_TAG,
                    "OCR_ENGINE_STAGE stage=OPENCV_INIT_FAILED;durationMs=${SystemClock.elapsedRealtime() - openCvStartedAt};" +
                        "abi=${android.os.Build.SUPPORTED_ABIS.joinToString(",")};" +
                        "nativeLibraryDir=${appContext.applicationInfo.nativeLibraryDir};" +
                        "type=${failure.javaClass.name};message=${failure.message}",
                    failure,
                )
                throw IllegalStateException(
                    "OCR 插件 OpenCV 初始化失败：${failure.javaClass.simpleName}: ${failure.message}",
                    failure,
                )
            }
            Log
                .i(LOG_TAG, "OCR_ENGINE_STAGE stage=OPENCV_INIT_END;success=$openCvReady;durationMs=${SystemClock.elapsedRealtime() - openCvStartedAt}")
            check(openCvReady) {
                "OCR 插件中的 OpenCV 运行库初始化失败；abi=${android.os.Build.SUPPORTED_ABIS.joinToString(",")};" +
                    "nativeLibraryDir=${appContext.applicationInfo.nativeLibraryDir}"
            }

            val createStartedAt = SystemClock.elapsedRealtime()
            Log
                .i(LOG_TAG, "OCR_ENGINE_STAGE stage=PADDLE_CREATE_START;modelId=${files.modelId};version=${files.version};threads=${key.threads}")
            val created = try {
                runBlocking(Dispatchers.IO) {
                    PaddleOCR.create(
                        context = appContext,
                        config = key.config,
                        engineConfig = EngineConfig(numThreads = key.threads),
                        detModelAssetPath = files.detectionModel.absolutePath,
                        recModelAssetPath = files.recognitionModel.absolutePath,
                        recConfigAssetPath = files.recognitionConfig.absolutePath,
                    )
                }
            } catch (failure: Throwable) {
                Log
                    .e(LOG_TAG, "OCR_ENGINE_STAGE stage=PADDLE_CREATE_FAILED;durationMs=${SystemClock.elapsedRealtime() - createStartedAt};type=${failure.javaClass.simpleName};message=${failure.message}", failure)
                throw failure
            }
            Log.i(LOG_TAG, "OCR_ENGINE_STAGE stage=PADDLE_CREATE_SUCCESS;durationMs=${SystemClock.elapsedRealtime() - createStartedAt}")
            cachedKey = key
            cachedEngine = created
            isLoaded = true
            engineCreateCount++
            return Acquisition(created, requestLimit, false, engineCreateCount)
        }
    }

    fun release(reason: String) {
        synchronized(lock) { releaseLocked(reason) }
    }

    /** Called under the service engine lock only after the failed inference has returned. */
    fun isolateAfterTimeout(acquisition: Acquisition): Boolean =
        synchronized(lock) {
            check(cachedEngine === acquisition.engine && engineCreateCount == acquisition.creationCount) {
                "Timed-out OCR acquisition is not the current engine"
            }
            runCatching { releaseLocked("INFERENCE_TIMEOUT") }.isSuccess
        }

    private fun releaseLocked(reason: String): Boolean {
        val old = cachedEngine
        cachedEngine = null
        cachedKey = null
        isLoaded = false
        if (old != null) {
            val startedAt = SystemClock.elapsedRealtime()
            Log
                .i(LOG_TAG, "OCR_ENGINE_STAGE stage=ENGINE_RELEASE_START;reason=$reason;creationCount=$engineCreateCount;thread=${Thread.currentThread().name}")
            val released = runCatching { runBlocking(Dispatchers.IO) { old.release() } }
            Log
                .i(LOG_TAG, "OCR_ENGINE_STAGE stage=ENGINE_RELEASE_END;reason=$reason;success=${released.isSuccess};durationMs=${SystemClock.elapsedRealtime() - startedAt}")
            if (released.isFailure) {
                releaseFailed = true
                val failure = requireNotNull(released.exceptionOrNull())
                Log.e(LOG_TAG, "OCR_ENGINE_STAGE stage=ENGINE_RELEASE_FAILED;reason=$reason;state=QUARANTINED", failure)
                throw if (failure is OcrNativeCleanupFailure) failure else OcrNativeCleanupFailure("ENGINE", failure)
            }
            return released.isSuccess
        }
        return true
    }

    internal data class EngineKey(
        val modelId: String,
        val modelVersion: String,
        val threads: Int,
        val config: PaddleOCRConfig,
    ) {
        companion object {
            // Only the per-image resize cap is excluded. All other former cache-key fields
            // remain significant; the actual cap is carried by Acquisition to inference.
            fun from(
                modelId: String,
                modelVersion: String,
                threads: Int,
                request: PaddleOCRConfig
            ) = EngineKey(modelId, modelVersion, threads, request.copy(detMaxSideLimit = 4000))
        }
    }

    companion object {
        private const val LOG_TAG = "FreedomOcrEngine"
    }
}

/** Preserve the old explicit / legacy / default limit precedence for every image. */
internal fun resolveDetectionMaxSideLimit(
    explicit: Int,
    legacy: Int
): Int = explicit.takeIf { it > 0 } ?: legacy.takeIf { it > 0 } ?: 4000
