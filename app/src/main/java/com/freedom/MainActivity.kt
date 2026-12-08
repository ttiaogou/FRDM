package com.freedom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.net.Uri
import android.widget.Toast
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.event.ObservationException
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import com.freedom.ui.UiHost
import com.freedom.ui.theme.UiColors
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class MainActivity : Activity() {
    private lateinit var observation: Observation
    private var previousExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private var installedExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private var pendingExport: File? = null
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observation = Observation(File(filesDir, "observation"))
        installExceptionEvidence()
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
        setContentView(UiHost(this, onExport = ::exportObservation))
    }

    override fun onStart() { super.onStart(); lifecycleEvent("started") }
    override fun onResume() { super.onResume(); lifecycleEvent("resumed") }
    override fun onPause() { lifecycleEvent("paused"); super.onPause() }
    override fun onStop() { lifecycleEvent("stopped"); super.onStop() }

    override fun onDestroy() {
        destroyed = true
        lifecycleEvent("destroyed")
        if (Thread.getDefaultUncaughtExceptionHandler() === installedExceptionHandler) {
            Thread.setDefaultUncaughtExceptionHandler(previousExceptionHandler)
        }
        observation.close()
        pendingExport?.delete()
        pendingExport = null
        super.onDestroy()
    }

    private fun lifecycleEvent(name: String) {
        if (!::observation.isInitialized) return
        observation.submit(ObservationRecord(ObservationLevel.INFO, "app.lifecycle", name,
            ObservationResult.SUCCESS, message = "Main host lifecycle: $name"))
    }

    private fun installExceptionEvidence() {
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        previousExceptionHandler = previous
        installedExceptionHandler = Thread.UncaughtExceptionHandler { thread, error ->
            observation.submit(ObservationRecord(ObservationLevel.FATAL, "app.uncaught", "thread.uncaught",
                ObservationResult.FAILURE, reason = "UNCAUGHT_EXCEPTION", message = "Uncaught exception captured",
                exception = ObservationException.capture(error, "uncaught", uncaught = true)))
            observation.close()
            previous.uncaughtException(thread, error)
        }
        Thread.setDefaultUncaughtExceptionHandler(installedExceptionHandler)
    }

    private fun exportObservation() {
        observation.export(::onExportReady)
    }

    private fun onExportReady(result: ObservationExportResult) {
        if (destroyed) { result.file?.delete(); return }
        runOnUiThread {
            if (destroyed) { result.file?.delete(); return@runOnUiThread }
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
                        pendingExport = null; file.delete(); showExportFailure()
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
        if (requestCode != EXPORT_REQUEST) return
        val archive = pendingExport.also { pendingExport = null } ?: return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            archive.delete()
            Toast.makeText(this, "导出已取消，原始观测数据已保留", Toast.LENGTH_SHORT).show()
            return
        }
        Thread({
            val succeeded = copyAndVerifyExport(archive, uri)
            archive.delete()
            runOnUiThread {
                Toast.makeText(this, if (succeeded) "观测 ZIP 已保存并校验" else "保存或回读校验失败，观测数据已保留",
                    Toast.LENGTH_LONG).show()
            }
        }, "Freedom-Observation-SAF").apply { isDaemon = true; start() }
    }

    private fun copyAndVerifyExport(file: File, uri: Uri): Boolean = try {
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

    companion object { private const val EXPORT_REQUEST = 7301 }
}
