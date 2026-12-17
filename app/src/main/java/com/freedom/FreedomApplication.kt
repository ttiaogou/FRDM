package com.freedom

import android.app.Activity
import android.app.Application
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationRecord
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiConfiguration
import com.freedom.observation.api.Observation
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
import com.freedom.gesture.api.AndroidGestureSystem
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureStatus
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationFailureClass
import java.io.File

/** Composition only: starts before either the Activity or the system accessibility service. */
class FreedomApplication : Application() {
    /** Single optional archive owner. Visual fact consumption remains independent. */
    internal val observationOwner: Observation? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        try {
            Observation.forProcess(File(filesDir, "observation"))
        } catch (_: Exception) {
            null
        }
    }

    @Volatile private var gestureHost: GestureApi? = null

    @Volatile private var running = false
    private fun reportLifecycle(event: String) = runCatching {
        observationOwner?.submit(ObservationRecord(
            ObservationLevel.INFO, "app.lifecycle", event, ObservationResult.SUCCESS,
            nonSensitiveContentConfirmed = true
        ), occurredAtNanos = System.nanoTime())
    }

    internal fun isRunning(): Boolean = running

    internal fun start() {
        if (running) return
        running = true
        reportLifecycle("RUN_STARTED")
    }

    internal fun stop() {
        if (!running) return
        running = false
        reportLifecycle("RUN_STOPPED")
    }

    /** Process-owned OCR manager and one diagnostic listener; no Activity lifetime coupling. */
    internal val ocrManager: OcrManagement get() = ocrOwner

    internal fun prepareOcrAtStartup(activity: Activity) = ocrOwner.startBackgroundPreflight(activity)

    private val ocrOwner: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OcrManager.shared(
            this,
            observation = observationOwner
        )
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    internal val aiModel: AiConfiguration get() = aiOwner

    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiModelSystem.forProcess(
            this,
            observation = observationOwner
        )
    }

    override fun onCreate() {
        super.onCreate()
        FreedomAccessibilityService.connectionChanged = ::serviceChanged
        FreedomAccessibilityService.connected?.let(::serviceChanged)
    }

    private fun serviceChanged(service: FreedomAccessibilityService?) {
        val old = gestureHost
        gestureHost = null
        observationOwner?.bindNativeService(null)
        old?.close()
        observationOwner?.bindNativeService(service)
        if (service != null) {
            val engine = AndroidGestureSystem.create(service) { result, late ->
                observationOwner?.submit(ObservationRecord(
                    if (result.faultConfirmed) ObservationLevel.WARN else ObservationLevel.INFO,
                    "gesture.execution", if (late) "ACTION_LATE_RESULT" else "ACTION_RESULT",
                    when (result.status) {
                        GestureStatus.COMPLETED -> ObservationResult.SUCCESS
                        GestureStatus.CANCELLED -> ObservationResult.CANCELLED
                        GestureStatus.UNKNOWN -> ObservationResult.UNKNOWN
                        else -> ObservationResult.FAILURE
                    },
                    reason = result.reason,
                    correlation = ObservationCorrelation(actionId = result.id),
                    faultClass = ObservationFailureClass.UNKNOWN.takeIf { result.faultConfirmed },
                    nonSensitiveContentConfirmed = true
                ), sourceService = service)
            }
            gestureHost = engine
        }
    }
}
