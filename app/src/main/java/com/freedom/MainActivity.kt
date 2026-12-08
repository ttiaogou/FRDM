package com.freedom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.net.Uri
import android.provider.DocumentsContract
import com.freedom.observation.api.ObservationExportHandle
import android.widget.Toast
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.ocr.OcrDiagnosticEvent
import com.freedom.ui.UiHost
import com.freedom.ui.theme.UiColors
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class MainActivity : Activity() {
    private var observation: Observation? = null
    private var pendingExport: File? = null
    private var exportHandle: ObservationExportHandle? = null
    private var saving = false
    @Volatile private var destroyed = false
    @Volatile private var foregroundResumed = false
    private var uiHost: UiHost? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observation = try { Observation.forProcess(File(filesDir, "observation")) } catch (_: Exception) { null }
        val savedName = savedInstanceState?.getString("observation_export_file")
        if (savedName != null && EXPORT_NAME.matches(savedName)) pendingExport = File(File(filesDir, "observation/export"), savedName)
        lifecycleEvent("created")
        window.statusBarColor = getColor(UiColors.background)
        window.navigationBarColor = getColor(UiColors.background)
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        uiHost = UiHost(
            this,
            onExport = ::exportObservation,
            onOcrImagePicker = ::launchOcrImagePicker,
            onOcrDiagnostic = ::submitOcrDiagnostic,
            allowOcrActivityWake = { foregroundResumed && hasWindowFocus() && !isFinishing && !isDestroyed },
        )
        setContentView(requireNotNull(uiHost))
    }

    override fun onStart() { super.onStart(); lifecycleEvent("started") }
    override fun onResume() { super.onResume(); foregroundResumed = true; lifecycleEvent("resumed"); uiHost?.onHostResumed() }
    override fun onPause() { foregroundResumed = false; lifecycleEvent("paused"); super.onPause() }
    override fun onStop() { lifecycleEvent("stopped"); super.onStop() }

    override fun onDestroy() {
        destroyed = true
        foregroundResumed = false
        lifecycleEvent("destroyed")
        uiHost?.dispose()
        uiHost = null
        // Activity recreation is not a process exit; the process owns the observation session.
        exportHandle?.close()
        exportHandle = null
        if (!isChangingConfigurations) discardAsync(pendingExport)
        pendingExport = null
        super.onDestroy()
    }

    private fun lifecycleEvent(name: String) {
        observation?.submit(ObservationRecord(ObservationLevel.INFO, "app.lifecycle", name,
            ObservationResult.SUCCESS, message = "Main host lifecycle: $name", nonSensitiveContentConfirmed = true))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingExport?.let { outState.putString("observation_export_file", it.name) }
        super.onSaveInstanceState(outState)
    }

    private fun exportObservation() {
        if (exportHandle != null || pendingExport != null || saving) {
            Toast.makeText(this, "导出正在进行，请稍后重试", Toast.LENGTH_SHORT).show()
            return
        }
        val source = observation ?: return showExportFailure()
        exportHandle = source.export { result ->
            // Post even when the exporter rejects synchronously, so handle assignment precedes callback.
            if (destroyed) discardAsync(result.file)
            else android.os.Handler(android.os.Looper.getMainLooper()).post { onExportReady(result) }
        }
    }

    private fun discardAsync(file: File?) {
        if (file != null) Thread({ file.delete() }, "Freedom-Observation-Cleanup").apply { isDaemon = true; start() }
    }

    private fun onExportReady(result: ObservationExportResult) {
        exportHandle = null
        if (destroyed) { discardAsync(result.file); return }
        runOnUiThread {
            if (destroyed) { discardAsync(result.file); return@runOnUiThread }
            when (result.status) {
                ObservationExportStatus.SUCCESS -> {
                    val file = result.file ?: return@runOnUiThread showExportFailure()
                    pendingExport = file
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/zip"
                        putExtra(Intent.EXTRA_TITLE, "freedom-observation.zip")
                    }
                    try { startActivityForResult(intent, EXPORT_REQUEST) } catch (_: Exception) {
                        pendingExport = null; discardAsync(file); showExportFailure()
                    }
                }
                ObservationExportStatus.BUSY -> Toast.makeText(this, "导出正在进行，请稍后重试", Toast.LENGTH_SHORT).show()
                ObservationExportStatus.CANCELLED -> Toast.makeText(this, "导出已取消", Toast.LENGTH_SHORT).show()
                ObservationExportStatus.FAILED -> showExportFailure()
            }
        }
    }

    @Deprecated("Activity result is used for the existing SAF host integration")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == OCR_IMAGE_REQUEST) {
            uiHost?.onOcrImageSelected(if (resultCode == RESULT_OK) data?.data else null)
            return
        }
        if (requestCode != EXPORT_REQUEST) return
        val archive = pendingExport.also { pendingExport = null } ?: return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            discardAsync(archive)
            Toast.makeText(this, "导出已取消，原始观测数据已保留", Toast.LENGTH_SHORT).show()
            return
        }
        saving = true
        Thread({
            val succeeded = copyAndVerifyExport(archive, uri)
            // ACTION_CREATE_DOCUMENT creates a new user-selected document; remove incomplete output if possible.
            val cleaned = succeeded || runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.getOrDefault(false)
            archive.delete()
            runOnUiThread {
                saving = false
                if (!destroyed) Toast.makeText(this, when {
                    succeeded -> "观测 ZIP 已保存并校验"
                    cleaned -> "保存或回读校验失败，已清理不完整文件，原始观测数据已保留"
                    else -> "保存或回读校验失败，可能留有不完整文件；原始观测数据已保留"
                }, Toast.LENGTH_LONG).show()
            }
        }, "Freedom-Observation-SAF").apply { isDaemon = true; start() }
    }

    private fun launchOcrImagePicker(): Boolean = try {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, OCR_IMAGE_REQUEST)
        true
    } catch (_: Exception) {
        false
    }

    private fun submitOcrDiagnostic(event: OcrDiagnosticEvent) {
        val source = observation ?: return
        // Only bounded host-generated codes/enums/counters are forwarded. Observation rejection
        // is isolated from OCR result delivery and raw image/text/URI/exception messages stay out.
        runCatching { source.submit(ocrObservationRecord(event)) }
    }

    private fun copyAndVerifyExport(file: File, uri: Uri): Boolean = try {
        val directory = File(filesDir, "observation/export").canonicalFile
        require(file.canonicalFile.parentFile == directory && EXPORT_NAME.matches(file.name) && file.isFile)
        val expectedSize = file.length()
        require(expectedSize in 1..(64L * 1024 * 1024))
        val expected = digest(file)
        contentResolver.openOutputStream(uri, "w")!!.use { output ->
            FileInputStream(file).use { input ->
                val buffer = ByteArray(8192)
                var copied = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    copied += read
                    require(copied <= expectedSize)
                    output.write(buffer, 0, read)
                }
                output.flush()
                require(copied == expectedSize)
            }
        }
        val actual = MessageDigest.getInstance("SHA-256")
        var readBack = 0L
        contentResolver.openInputStream(uri)!!.use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                readBack += read
                require(readBack <= expectedSize)
                actual.update(buffer, 0, read)
            }
        }
        readBack == expectedSize && actual.digest().contentEquals(expected)
    } catch (_: Exception) { false }

    private fun digest(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest()
    }

    private fun showExportFailure() {
        Toast.makeText(this, "观测 ZIP 创建失败，原始数据已保留", Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val EXPORT_REQUEST = 7301
        private const val OCR_IMAGE_REQUEST = 7302
        private val EXPORT_NAME = Regex("export-[a-f0-9-]{36}-[a-f0-9-]{36}\\.zip")
    }
}

internal fun ocrObservationRecord(event: OcrDiagnosticEvent): ObservationRecord {
    val result = when (event.result) {
        "SUCCESS", "EMPTY", "INFO", "PLUGIN_END" -> ObservationResult.SUCCESS
        "CANCELLED" -> ObservationResult.CANCELLED
        "FAILURE", "TIMEOUT" -> ObservationResult.FAILURE
        else -> ObservationResult.UNKNOWN
    }
    val level = when (event.level) {
        "ERROR" -> ObservationLevel.ERROR
        "WARN" -> ObservationLevel.WARN
        "DEBUG" -> ObservationLevel.DEBUG
        else -> ObservationLevel.INFO
    }
    val attributes = buildMap {
        put("ocr_result", event.result)
        event.attempt?.let { put("attempt", it.toString()) }
        event.phase?.let { put("phase", it) }
        event.failureKind?.let { put("failure_kind", it.name) }
        event.elapsedMs?.let { put("elapsed_ms", it.toString()) }
        event.receivedRecords?.let { put("diagnostic_records_received", it.toString()) }
        event.droppedRecords?.let { put("diagnostic_records_dropped", it.toString()) }
    }
    return ObservationRecord(
        level = level,
        component = "ocr.host",
        eventType = event.code,
        result = result,
        reason = event.failureKind?.name,
        message = event.code,
        correlation = ObservationCorrelation(requestId = event.requestId, traceId = event.correlationId),
        stage = event.phase,
        attributes = attributes,
        nonSensitiveContentConfirmed = true,
    )
}
