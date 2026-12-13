package com.freedom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.graphics.Color
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import com.freedom.ui.floating.FloatingWindowService
import com.freedom.observation.api.ObservationExportHandle
import android.widget.Toast
import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExportResult
import com.freedom.observation.api.ObservationExportStatus
import com.freedom.observation.event.ObservationRecord
import com.freedom.ui.UiHost
import com.freedom.ui.ocr.INSTALL_REQUEST_CODE
import com.freedom.ocr.OcrPluginInstallAction
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class MainActivity : Activity() {
    private var observation: Observation? = null
    private var choosingExportPath = false
    private var exportDestination: Uri? = null
    private var exportHandle: ObservationExportHandle? = null
    private var saving = false
    private val privateReplyConfiguration by lazy { PrivateReplyConfiguration(applicationContext) }
    private val imagePool by lazy { ImagePoolMediaStore(applicationContext) }

    @Volatile private var destroyed = false

    private var uiHost: UiHost? = null
    private var awaitingOverlayPermission = false
    // The existing system-result owner retains the submitted APK independently of page lifetime.
    private var pendingOcrInstallApk: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observation = (application as FreedomApplication).observationOwner
        choosingExportPath = savedInstanceState?.getBoolean("choosing_export_path") == true
        awaitingOverlayPermission = savedInstanceState?.getBoolean("awaiting_overlay_permission") == true
        pendingOcrInstallApk = savedInstanceState?.getString("pending_ocr_install_apk")?.let(::File)
        lifecycleEvent("created")
        configureEdgeToEdge()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        uiHost = UiHost(
            this,
            onExport = ::exportObservation,
            isFloatingEnabled = { FloatingWindowService.isShowing(this) },
            onFloatingChanged = ::setFloatingEnabled,
            onUiEvent = { event, success, detail ->
                uiEvent(event, success, detail)
            },
            onOcrImagePicker = ::launchOcrImagePicker,
            onOcrSystemInstall = ::requestOcrSystemInstall,
            onSystemBarsDark = ::setSystemBarIcons,
            onImageImport = ::launchPrivateImagePicker,
            onImageClear = ::clearPrivateImages,
        )
        setContentView(requireNotNull(uiHost))
        uiHost?.requestApplyInsets()
        setSystemBarIcons(false)
        if (savedInstanceState?.getBoolean("settings_open") == true) {
            uiHost?.restoreSettings(savedInstanceState.getString("settings_destination"))
        } else if (savedInstanceState?.getBoolean("personalization_open") == true) {
            uiHost?.openPersonalization()
        }
    }

    private fun configureEdgeToEdge() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 28) {
            window.navigationBarDividerColor = Color.TRANSPARENT
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private fun setSystemBarIcons(darkBackground: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (darkBackground) 0 else mask, mask)
        } else {
            val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val current = window.decorView.systemUiVisibility
            val next = if (darkBackground) current and mask.inv() else current or mask
            if (current != next) window.decorView.systemUiVisibility = next
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleEvent("started")
        FloatingWindowService.stateChanged = { uiHost?.refreshFloatingState() }
        (application as FreedomApplication).onAccessibilityConnectionChanged = {
            uiHost?.post { uiHost?.refreshConnectionState() }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleEvent("resumed")
        (application as FreedomApplication).prepareOcrAtStartup(this)
        if (awaitingOverlayPermission) {
            awaitingOverlayPermission = false
            if (Settings.canDrawOverlays(this)) setFloatingEnabled(true)
            else uiEvent("floating.permission", false, "Overlay permission not granted", cancelled = true)
        }
        uiHost?.onHostResumed()
    }

    override fun onPause() {
        lifecycleEvent("paused");
        super.onPause()
    }

    override fun onStop() {
        FloatingWindowService.stateChanged = null
        (application as FreedomApplication).onAccessibilityConnectionChanged = null
        lifecycleEvent("stopped")
        super.onStop()
    }

    private fun setFloatingEnabled(enabled: Boolean) {
        if (!enabled) {
            awaitingOverlayPermission = false
            stopService(Intent(this, FloatingWindowService::class.java))
            uiHost?.refreshFloatingState()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            if (awaitingOverlayPermission) return
            awaitingOverlayPermission = true
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                uiEvent("floating.permission", true, "Overlay permission settings launched")
            } catch (_: Exception) {
                awaitingOverlayPermission = false
                uiEvent("floating.permission", false, "Overlay permission settings unavailable")
                Toast.makeText(this, "无法打开悬浮窗授权设置", Toast.LENGTH_SHORT).show()
            }
        } else {
            try {
                startForegroundService(Intent(this, FloatingWindowService::class.java))
            } catch (_: Exception) {
                uiEvent("floating.start", false, "Floating window service start rejected")
                Toast.makeText(this, "无法启动悬浮窗", Toast.LENGTH_SHORT).show()
            }
        }
        uiHost?.refreshFloatingState()
    }

    override fun onDestroy() {
        destroyed = true
        lifecycleEvent("destroyed")
        uiHost?.dispose()
        uiHost = null
        // Activity recreation is not a process exit; the process owns the observation session.
        exportHandle?.close()
        exportHandle = null
        exportDestination?.let { discardDocumentAsync(it) }
        exportDestination = null
        super.onDestroy()
    }

    private fun lifecycleEvent(name: String) {
        observation?.submit(ObservationRecord.fromLifecycle(name), runtimeHandoff = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("choosing_export_path", choosingExportPath)
        outState.putBoolean("settings_open", uiHost?.isSettingsOpen == true)
        outState.putBoolean("personalization_open", uiHost?.isPersonalizationOpen == true)
        outState.putString("settings_destination", uiHost?.settingsDestination)
        outState.putBoolean("awaiting_overlay_permission", awaitingOverlayPermission)
        outState.putString("pending_ocr_install_apk", pendingOcrInstallApk?.absolutePath)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Platform Activity back handling")
    override fun onBackPressed() {
        if (uiHost?.back() != true) super.onBackPressed()
    }

    private fun uiEvent(
        event: String,
        success: Boolean,
        detail: String,
        cancelled: Boolean = false
    ) {
        observation?.submit(ObservationRecord.fromUi(event, success, detail, cancelled), runtimeHandoff = true)
    }

    private fun exportObservation() {
        uiEvent("export.clicked", true, "Comprehensive export requested")
        if (choosingExportPath || exportHandle != null || exportDestination != null || saving) {
            uiEvent("export.picker", false, "Export already in progress")
            Toast.makeText(this, "导出正在进行，请稍后重试", Toast.LENGTH_SHORT).show()
            return
        }
        choosingExportPath = true
        try {
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/zip"
                    putExtra(Intent.EXTRA_TITLE, Observation.exportFileName(System.currentTimeMillis()))
                },
                EXPORT_REQUEST
            )
            uiEvent("export.picker", true, "System save picker launched")
        } catch (_: Exception) {
            choosingExportPath = false
            uiEvent("export.picker", false, "System save picker unavailable")
            Toast.makeText(this, "无法打开系统保存位置选择器", Toast.LENGTH_LONG).show()
        }
    }

    private fun generateExport(uri: Uri) {
        exportDestination = uri
        val source = observation
        if (source == null) {
            exportDestination = null
            failExport(uri, null, "Observation unavailable")
            return
        }
        uiEvent("export.generate", true, "Archive generation requested")
        try {
            exportHandle = source.export { result ->
                android.os.Handler(android.os.Looper.getMainLooper()).post { onExportReady(result) }
            }
        } catch (_: Exception) {
            exportDestination = null
            failExport(uri, null, "Archive generation could not start")
        }
    }

    private fun discardAsync(file: File?) {
        if (file != null) Thread({ file.delete() }, "Freedom-Observation-Cleanup").apply {
            isDaemon = true;
            start()
        }
    }

    private fun deleteIncompleteDestination(uri: Uri): Boolean {
        val cleaned = runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.getOrDefault(false)
        uiEvent(
            "export.cleanup", cleaned,
            if (cleaned) "Incomplete destination removed" else "Incomplete destination may remain"
        )
        return cleaned
    }

    private fun discardDocumentAsync(uri: Uri) {
        Thread({ deleteIncompleteDestination(uri) }, "Freedom-Observation-Cleanup").apply {
            isDaemon = true;
            start()
        }
    }

    private fun onExportReady(result: ObservationExportResult) {
        exportHandle = null
        val uri = exportDestination.also { exportDestination = null }
        if (destroyed || uri == null) {
            discardAsync(result.file)
            return
        }
        val archive = result.file
        if (result.status == ObservationExportStatus.SUCCESS && archive != null) {
            uiEvent("export.generated", true, "Verified archive generated")
            saveExport(result, archive, uri)
        } else {
            failExport(
                uri, archive,
                "Archive generation result: ${result.status.name}",
                cancelled = result.status == ObservationExportStatus.CANCELLED
            )
        }
    }

    private fun failExport(
        uri: Uri,
        archive: File?,
        detail: String,
        cancelled: Boolean = false
    ) {
        uiEvent("export.generated", false, detail, cancelled)
        saving = true
        Thread({
            archive?.delete()
            val cleaned = deleteIncompleteDestination(uri)
            runOnUiThread {
                saving = false
                if (!destroyed) Toast
                    .makeText(
                        this,
                        if (cleaned) "导出未完成，原始观测数据已保留"
                        else "导出未完成，可能留有空文件；原始观测数据已保留",
                        Toast.LENGTH_LONG
                    ).show()
            }
        }, "Freedom-Observation-Cleanup").apply {
            isDaemon = true;
            start()
        }
    }

    private fun requestOcrSystemInstall(
        file: File,
        launch: () -> OcrPluginInstallAction,
    ): OcrPluginInstallAction {
        check(pendingOcrInstallApk == null) { "上一次 Android 插件安装尚未结束" }
        val action = launch()
        if (action is OcrPluginInstallAction.InstallerOpened) pendingOcrInstallApk = file
        return action
    }

    @Deprecated("Activity result is used for the existing SAF host integration")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: android.content.Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PRIVATE_IMAGE_REQUEST) {
            if (resultCode == RESULT_OK && data != null) {
                val uris = data.clipData?.let { clip ->
                    (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                } ?: listOfNotNull(data.data)
                if (uris.isNotEmpty()) importPrivateImages(uris.distinct().map(Uri::toString))
            }
            return
        }
        if (requestCode == OCR_IMAGE_REQUEST) {
            uiHost?.onOcrImageSelected(if (resultCode == RESULT_OK) data?.data else null)
            return
        }
        if (requestCode != EXPORT_REQUEST) {
            if (requestCode == INSTALL_REQUEST_CODE) {
                pendingOcrInstallApk?.delete()
                pendingOcrInstallApk = null
            }
            uiHost?.onOcrSystemPackageResult(requestCode, resultCode, data)
            return
        }
        if (!choosingExportPath) return
        choosingExportPath = false
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            uiEvent("export.path", false, "No destination selected", cancelled = true)
            Toast.makeText(this, "导出已取消，原始观测数据已保留", Toast.LENGTH_SHORT).show()
            return
        }
        uiEvent("export.path", true, "Destination selected")
        generateExport(uri)
    }

    private fun saveExport(
        result: ObservationExportResult,
        archive: File,
        uri: Uri
    ) {
        saving = true
        Thread({
            val succeeded = copyAndVerifyExport(archive, uri)
            val purged = succeeded && result.confirmSaved()
            // ACTION_CREATE_DOCUMENT creates a new user-selected document; remove incomplete output if possible.
            val cleaned = succeeded || deleteIncompleteDestination(uri)
            val temporaryRemoved = archive.delete() || !archive.exists()
            uiEvent(
                "export.saved", succeeded,
                when {
                    succeeded && purged && temporaryRemoved -> "ZIP saved, verified and exported source records cleared"
                    succeeded -> "ZIP saved and verified; source cleanup incomplete"
                    cleaned -> "Save or verification failed; incomplete destination removed"
                    else -> "Save or verification failed; incomplete destination may remain"
                }
            )
            runOnUiThread {
                saving = false
                if (!destroyed) Toast
                    .makeText(
                        this,
                        when {
                            succeeded && purged && temporaryRemoved -> "观测 ZIP 已保存并校验，已导出数据已清理"
                            succeeded -> "观测 ZIP 已保存并校验，部分原始数据仍保留"
                            cleaned -> "保存或回读校验失败，已清理不完整文件，原始观测数据已保留"
                            else -> "保存或回读校验失败，可能留有不完整文件；原始观测数据已保留"
                        },
                        Toast.LENGTH_LONG
                    ).show()
            }
        }, "Freedom-Observation-SAF").apply {
            isDaemon = true;
            start()
        }
    }

    private fun launchPrivateImagePicker() {
        if (imagePoolBusy.get()) {
            Toast.makeText(this, "图片池正在处理", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, PRIVATE_IMAGE_REQUEST)
        } catch (_: Exception) {
            Toast.makeText(this, "无法打开图片选择器", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importPrivateImages(uris: List<String>) = runImagePoolOperation {
        val result = imagePool.importImages(uris)
        if (!privateReplyConfiguration.addResources(result.publishedUris.toSet()))
            "图片已处理，但配置保存失败"
        else if (result.unsupportedSystem) "Android 9 及以下不支持当前公共相册导入"
        else "导入成功 ${result.publishedUris.size} 张，失败 ${result.failedCount} 张"
    }

    private fun clearPrivateImages() = runImagePoolOperation {
        val settings = privateReplyConfiguration.read() ?: error("配置不可读取")
        val failed = imagePool.removeFromPool(settings.resources.toList()).toSet()
        if (!privateReplyConfiguration.removeResources(settings.resources - failed))
            "图片已处理，但配置保存失败"
        else if (failed.isEmpty()) "图片池已清空" else "部分图片无法移除，保留 ${failed.size} 张"
    }

    /** Explicit, bounded resource IO, independent of the runtime. The completed edit is
     * saved even if the Activity was recreated; no detached Activity receives UI callbacks. */
    private fun runImagePoolOperation(work: () -> String) {
        if (!imagePoolBusy.compareAndSet(false, true)) {
            Toast.makeText(this, "图片池正在处理", Toast.LENGTH_SHORT).show()
            return
        }
        Thread({
            val message = try { work() } catch (_: Exception) { "图片池处理失败" }
            finally { imagePoolBusy.set(false) }
            runOnUiThread {
                if (!destroyed) {
                    uiHost?.refreshFollowUpSettings()
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
            }
        }, "Freedom-Image-Pool").apply { isDaemon = true }.start()
    }

    private fun launchOcrImagePicker(): Boolean =
        try {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                OCR_IMAGE_REQUEST
            )
            true
        } catch (_: Exception) {
            false
        }

    private fun copyAndVerifyExport(
        file: File,
        uri: Uri
    ): Boolean =
        try {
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
        } catch (_: Exception) {
            false
        }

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

    companion object {
        private const val EXPORT_REQUEST = 7301
        private const val OCR_IMAGE_REQUEST = 7302
        private const val PRIVATE_IMAGE_REQUEST = 7303
        private val imagePoolBusy = java.util.concurrent.atomic.AtomicBoolean(false)
        private val EXPORT_NAME = Regex("export-[a-f0-9-]{36}-[a-f0-9-]{36}\\.zip")
    }
}
