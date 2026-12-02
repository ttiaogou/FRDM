package com.freedom.application.ports

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.runtime.RunStateRepository
import com.freedom.core.runtime.RuntimeLogSink
import com.freedom.core.accessibility.overlay.FloatingButtonPosition

/** In-process watermark; clearing never uses text equality or removes newer records. */
data class DisplayLogExportSnapshot(val records: List<String>, val throughSequence: Long?)

/**
 * Application-facing repository for monitor settings, runtime intent, logs and presentation state.
 * Android screens and the AccessibilityService depend on this contract rather than MonitorStore.
 */
interface MonitorControlRepository :
    RunStateRepository,
    RuntimeLogSink {

    fun targetPackage(): String
    fun setTargetPackage(packageName: String)
    fun isKeepAliveEnabled(): Boolean
    fun setKeepAliveEnabled(enabled: Boolean)
    fun isBootCheckEnabled(): Boolean
    fun isBootRecoveryPending(): Boolean
    fun setBootRecoveryPending(pending: Boolean)
    fun setBootCheckEnabled(enabled: Boolean)
    fun isOverlayEnabled(): Boolean
    fun setOverlayEnabled(enabled: Boolean)
    fun isFloatingLogEnabled(): Boolean
    fun setFloatingLogEnabled(enabled: Boolean)
    fun floatingButtonPosition(): FloatingButtonPosition = FloatingButtonPosition()
    fun setFloatingButtonPosition(position: FloatingButtonPosition) = Unit
    fun overlayWidthDp(): Int
    fun setOverlayWidthDp(widthDp: Int)
    fun overlayHeightDp(): Int
    fun setOverlayHeightDp(heightDp: Int)
    fun addLog(line: String)
    /** Non-run diagnostics share the bounded display history without borrowing a business run. */
    fun addDisplayLog(line: String) = addLog(line)
    fun addDiagnosticLog(input: RunDiagnosticInput) = addLog(input.message)
    fun logs(): List<String>
    fun snapshotDisplayLogsForExport(): DisplayLogExportSnapshot = DisplayLogExportSnapshot(logs(), null)
    fun clearExportedDisplayLogs(snapshot: DisplayLogExportSnapshot): Boolean = false
    fun clearLogs()
    fun updateAppPage(appLabel: String? = null, pageLabel: String? = null)
    fun presentationSnapshot(): MonitorPresentationSnapshot

    companion object {
        const val DEFAULT_TARGET_PACKAGE = "com.immomo.momo"
    }
}
