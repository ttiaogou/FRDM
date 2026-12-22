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
import android.provider.Settings
import com.freedom.business.privatemessages.PrivateReplyConfiguration
import com.freedom.ui.floating.FloatingWindowService
import android.widget.Toast
import com.freedom.ui.UiHost
import com.freedom.ui.components.homeRunRefresh
import com.freedom.ui.components.refreshRunControls
import com.freedom.ui.ocr.INSTALL_REQUEST_CODE
import com.freedom.ocr.OcrPluginInstallAction
import java.io.File
import com.freedom.runtimelog.RuntimeLog

class MainActivity : Activity() {
    private val privateReplyConfiguration by lazy { PrivateReplyConfiguration(applicationContext) }
    private val imagePool by lazy { ImagePoolMediaStore(applicationContext) }

    @Volatile private var destroyed = false

    private var uiHost: UiHost? = null
    private var awaitingOverlayPermission = false
    // The existing system-result owner retains the submitted APK independently of page lifetime.
    private var pendingOcrInstallApk: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        awaitingOverlayPermission = savedInstanceState?.getBoolean("awaiting_overlay_permission") == true
        pendingOcrInstallApk = savedInstanceState?.getString("pending_ocr_install_apk")?.let(::File)
        configureEdgeToEdge()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        uiHost = UiHost(
            this,
            isFloatingEnabled = { FloatingWindowService.isShowing(this) },
            onFloatingChanged = ::setFloatingEnabled,
            onOcrImagePicker = ::launchOcrImagePicker,
            onOcrSystemInstall = ::requestOcrSystemInstall,
            onSystemBarsDark = ::setSystemBarIcons,
            onImageImport = ::launchPrivateImagePicker,
            onImageClear = ::clearPrivateImages,
            onExport = ::launchLogExport,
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
        FloatingWindowService.stateChanged = { uiHost?.refreshFloatingState() }
        homeRunRefresh = { uiHost?.refreshConnectionState(it) }
        refreshRunControls()
    }

    override fun onResume() {
        super.onResume()
        (application as FreedomApplication).prepareOcrAtStartup(this)
        if (awaitingOverlayPermission) {
            awaitingOverlayPermission = false
            if (Settings.canDrawOverlays(this)) setFloatingEnabled(true)
        }
        uiHost?.onHostResumed()
        refreshRunControls()
    }

    override fun onPause() {
        super.onPause()
    }

    override fun onStop() {
        FloatingWindowService.stateChanged = null
        homeRunRefresh = null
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
            } catch (_: Exception) {
                awaitingOverlayPermission = false
                Toast.makeText(this, "无法打开悬浮窗授权设置", Toast.LENGTH_SHORT).show()
            }
        } else {
            try {
                startForegroundService(Intent(this, FloatingWindowService::class.java))
            } catch (_: Exception) {
                Toast.makeText(this, "无法启动悬浮窗", Toast.LENGTH_SHORT).show()
            }
        }
        uiHost?.refreshFloatingState()
    }

    override fun onDestroy() {
        destroyed = true
        uiHost?.dispose()
        uiHost = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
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

    private fun requestOcrSystemInstall(
        file: File,
        launch: () -> OcrPluginInstallAction,
    ): OcrPluginInstallAction {
        check(pendingOcrInstallApk == null) { "上一次 Android 插件安装尚未结束" }
        val action = launch()
        if (action is OcrPluginInstallAction.InstallerOpened) pendingOcrInstallApk = file
        return action
    }

    @Deprecated("Activity result is used for image import and OCR host integration")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: android.content.Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == LOG_EXPORT_REQUEST) {
            val destination = if (resultCode == RESULT_OK) data?.data else null
            if (destination != null) {
                RuntimeLog.export(applicationContext, destination) { result ->
                    runOnUiThread {
                        if (!destroyed) {
                            val message = when {
                                result.saved && result.cleared -> "日志已导出并清理"
                                result.saved -> "日志已导出，但清理未完成"
                                else -> "日志导出失败，原始记录已保留"
                            }
                            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            return
        }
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
        if (requestCode == INSTALL_REQUEST_CODE) {
            pendingOcrInstallApk?.delete()
            pendingOcrInstallApk = null
        }
        uiHost?.onOcrSystemPackageResult(requestCode, resultCode, data)
    }

    private fun launchLogExport() {
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, "freedom-runtime-log_" +
                    java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT)
                        .format(java.util.Date()) + ".zip")
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, LOG_EXPORT_REQUEST)
        } catch (_: Exception) {
            Toast.makeText(this, "无法打开日志保存入口", Toast.LENGTH_SHORT).show()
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

    companion object {
        private const val LOG_EXPORT_REQUEST = 7304
        private const val OCR_IMAGE_REQUEST = 7302
        private const val PRIVATE_IMAGE_REQUEST = 7303
        private val imagePoolBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
