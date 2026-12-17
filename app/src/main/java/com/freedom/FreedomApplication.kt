package com.freedom

import android.app.Activity
import android.app.Application
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiConfiguration
import com.freedom.observation.api.Observation
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement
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

}
