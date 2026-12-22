package com.freedom

import android.app.Activity
import android.app.Application
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.ui.components.refreshRunControls
import com.freedom.runtimelog.RuntimeLog
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiConfiguration
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrManagement

/** Composition only: starts before either the Activity or the system accessibility service. */
class FreedomApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        RuntimeLog.initialize(this)
        FreedomAccessibilityService.onRunFactsChanged = { refreshRunControls() }
    }

    /** Process-owned OCR manager; no Activity lifetime coupling. */
    internal val ocrManager: OcrManagement get() = ocrOwner

    internal fun prepareOcrAtStartup(activity: Activity) = ocrOwner.startBackgroundPreflight(activity)

    private val ocrOwner: OcrManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OcrManager.shared(this)
    }

    /** One process-owned AI boundary; neither UI nor future business constructs another store. */
    internal val aiModel: AiConfiguration get() = aiOwner

    private val aiOwner: AiModelSystem by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AiModelSystem.forProcess(this)
    }

}
