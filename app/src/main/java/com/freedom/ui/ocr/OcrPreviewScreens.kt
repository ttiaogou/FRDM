package com.freedom.ui.ocr

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import com.freedom.ocr.OcrLineResult
import com.freedom.ocr.OcrManager
import com.freedom.ocr.OcrRequestCancellation
import com.freedom.ocr.OcrPluginCatalogEntry
import com.freedom.ocr.OcrPluginDiscoveryReport
import com.freedom.ocr.OcrPluginInstallAction
import com.freedom.ocr.OcrPluginInstaller
import com.freedom.ocr.api.OcrOptions
import com.freedom.ui.components.dp
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** OCR UI uses the process-owned Manager for both management and foreground image tests. */
class OcrPreviewScreens(
    private val context: Context,
    private val manager: OcrManager,
    private val installer: OcrPluginInstaller,
    private val onImagePicker: () -> Boolean,
    private val allowActivityWake: () -> Boolean,
) {
    private val activity = context as Activity
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Freedom-OCR-UI").apply { isDaemon = true }
    }

    @Volatile private var disposed = false
    private var managerVisible = false
    private var managerGeneration = 0L
    private var managerScanGeneration: Long? = null

    @Volatile private var testGeneration = 0L
    private var managerStatus: TextView? = null
    private var pluginRows: LinearLayout? = null
    private var testStatus: TextView? = null
    private var selectedImageStatus: TextView? = null
    private var selectImageButton: TextView? = null
    private var connectionButton: TextView? = null
    private var recognizeButton: TextView? = null
    private var cancelButton: TextView? = null
    private var managerSnapshot: ManagerSnapshot? = null
    private var selectedPackage: String? = null
    private var selectedBitmap: Bitmap? = null
    private var selectionPending = false
    private var operationBusy = false
    private var recognizing = false
    private var recognitionCancellation: OcrRequestCancellation? = null
    private var pendingRecognitionBitmap: AtomicReference<Bitmap?>? = null
    private var operation: Future<*>? = null
    private var managerDialog: android.app.Dialog? = null
    private var reviewDialog: android.app.Dialog? = null
    private var detailDialog: android.app.Dialog? = null
    private var testDialog: Dialog? = null
    private var pluginActionsDialog: Dialog? = null
    private var pluginActionStatus: TextView? = null

    private data class ManagerSnapshot(
        val report: OcrPluginDiscoveryReport,
        val catalog: List<OcrPluginCatalogEntry>,
        val catalogError: String?,
        val installedVersions: Map<String, Long?>,
        val uninstallablePackages: Set<String>,
    )

    private fun dismissManager() {
        managerVisible = false
        managerDialog?.dismiss()
        managerDialog = null
    }

    private fun refreshManager(
        loadCatalog: Boolean,
        allowWake: Boolean = false
    ) {
        if (disposed || !managerVisible) return
        val token = ++managerGeneration
        managerScanGeneration = token
        val cached = managerSnapshot
        managerStatus?.text = "正在读取已安装插件和发行目录…"
        worker.submit {
            val report = runCatching {
                manager.discoverInstalledPluginsWithDiagnostics(allowActivityWake = {
                    allowWake &&
                        canWakeFromDialog {
                            isManagerCurrent(token) && managerDialog?.window?.decorView?.hasWindowFocus() == true
                        }
                }, correlationId = newOcrUiCorrelation())
            }.getOrElse { failure ->
                OcrPluginDiscoveryReport(
                    emptyList(), 0, 0, 0, false,
                    listOf(failure.message ?: failure.javaClass.simpleName),
                )
            }
            var catalog = cached?.catalog.orEmpty()
            var catalogError = cached?.catalogError
            if (loadCatalog) {
                try {
                    catalog = installer.loadCatalog()
                    catalogError = null
                } catch (failure: Exception) {
                    catalogError = failure.message ?: failure.javaClass.simpleName
                }
            }
            val knownPackages = (report.plugins.map { it.packageName } + catalog.map { it.packageName } + MAIN_PLUGIN_PACKAGE).distinct()
            val versions = knownPackages.associateWith { manager.installedPluginVersionCode(it) }
            val uninstallable = knownPackages.filter { manager.canUninstallPlugin(it) }.toSet()
            val snapshot = ManagerSnapshot(report, catalog, catalogError, versions, uninstallable)
            mainHandler.post {
                if (managerScanGeneration == token) managerScanGeneration = null
                if (!isManagerCurrent(token)) return@post
                managerSnapshot = snapshot
                renderManager(snapshot)
            }
        }
    }

    private fun isManagerCurrent(token: Long): Boolean =
        !disposed && managerVisible && token == managerGeneration && managerDialog?.isShowing == true

    // The host probes on a worker; the actual foreground Dialog and its generation are UI-owned.
    // A stalled/dismissed/background window must not authorize an Activity launch.
    private fun canWakeFromDialog(isCurrentFocusedDialog: () -> Boolean): Boolean {
        val check = FutureTask<Boolean> {
            !disposed && allowActivityWake() && isCurrentFocusedDialog()
        }
        if (!mainHandler.post(check)) return false
        return try {
            check.get(500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (_: Exception) {
            false
        } finally {
            check.cancel(false)
        }
    }

    private fun renderManager(snapshot: ManagerSnapshot) {
        val rows = pluginRows ?: return
        rows.removeAllViews()
        val report = snapshot.report
        val status = report.diagnosticMessage()
        val notes = buildList {
            if (report.failures.isNotEmpty()) add(report.failures.first())
            if (snapshot.catalogError != null) add("发行目录读取失败：${snapshot.catalogError}")
            if (!installer.catalogConfigured && snapshot.catalog.isEmpty()) add("未配置在线发行目录；本机已安装状态仍可独立使用。")
            if (installer.catalogConfigured && snapshot.catalog.isEmpty() && snapshot.catalogError == null) add("发行目录当前没有可安装的 OCR 插件。")
        }
        managerStatus?.text = listOf(status, *notes.toTypedArray()).joinToString("\n")
        val installedByPackage = report.plugins.associateBy { it.packageName }
        report.plugins.forEach { installed ->
            val entry = snapshot.catalog.firstOrNull { it.packageName == installed.packageName }
            addPluginRow(
                title = entry?.title?.takeIf { it.isNotBlank() } ?: installed.packageName,
                detail = buildString {
                    append("已安装 ${installed.versionName} · ")
                    append(if (installed.enabled) "已启用" else "已禁用")
                    entry?.latestRelease?.let { release ->
                        val currentCode = snapshot.installedVersions[installed.packageName]
                        if (currentCode != null && release.versionCode > currentCode) append(" · 可更新至 ${release.versionName}")
                    }
                },
                packageName = installed.packageName,
            )
        }
        snapshot.catalog.filter { it.packageName !in installedByPackage }.forEach { entry ->
            val release = entry.latestRelease
            val installedVersion = snapshot.installedVersions[entry.packageName]
            addPluginRow(
                title = entry.title.ifBlank { entry.packageName },
                detail = when {
                    installedVersion != null -> installedOcrFailureDetail(installedVersion, report)
                    release == null -> "未安装 · 发行目录没有有效版本"
                    else -> "未安装 · 可获取 ${release.versionName}"
                },
                packageName = entry.packageName,
            )
        }
        if (MAIN_PLUGIN_PACKAGE !in installedByPackage && MAIN_PLUGIN_PACKAGE !in snapshot.catalog.map { it.packageName }) {
            snapshot.installedVersions[MAIN_PLUGIN_PACKAGE]?.let { version ->
                addPluginRow(
                    title = MAIN_PLUGIN_PACKAGE,
                    detail = installedOcrFailureDetail(version, report),
                    packageName = MAIN_PLUGIN_PACKAGE,
                )
            }
        }
    }

    private fun addPluginRow(
        title: String,
        detail: String,
        packageName: String
    ) {
        val rows = pluginRows ?: return
        val row = horizontal(context).apply {
            setPadding(context.dp(2), context.dp(8), context.dp(2), context.dp(8))
            val text = vertical(context)
            text.addView(
                label(context, title.take(96), 14f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(26))
            )
            text.addView(
                label(context, detail.take(240), 11f, UiColors.muted),
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                label(context, "›", 25f, UiColors.secondary, gravity = Gravity.CENTER),
                LinearLayout.LayoutParams(context.dp(28), context.dp(42))
            )
            setOnClickListener {
                selectedPackage = packageName
                dismissManager()
                showPluginActions()
            }
            isClickable = true
        }
        rows.addView(row, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        rows.addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)))
    }

    private fun runManagerAction(
        action: () -> Unit,
        onComplete: () -> Unit
    ) {
        if (disposed || operationBusy) return
        operationBusy = true
        worker.submit {
            val result = runCatching(action)
            mainHandler.post {
                operationBusy = false
                if (disposed || activity.isFinishing || activity.isDestroyed) return@post
                result.fold(onSuccess = { onComplete() }, onFailure = { failure ->
                    pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
                })
            }
        }
    }

    fun showManager(allowWake: Boolean = false) {
        if (disposed) return
        testDialog?.dismiss()
        pluginActionsDialog?.dismiss()
        managerVisible = true
        val root = vertical(context).apply {
            setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14))
            minimumHeight = context.dp(420)
        }
        root.addView(header("OCR 插件管理") { managerDialog?.dismiss() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(line(context))
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = vertical(context).apply {
            val card = vertical(context).apply {
                setPadding(context.dp(14), context.dp(11), context.dp(14), context.dp(11))
                background = context.roundedBackground(context.color(UiColors.surface), 12f)
                addView(
                    label(context, "OCR 原图与识别结果人工核验", 14f, UiColors.forest, true),
                    LinearLayout.LayoutParams(-1, context.dp(26))
                )
                addView(
                    label(context, "样本数量未接入；本阶段只预览列表页面。", 11f, UiColors.muted),
                    LinearLayout.LayoutParams(-1, context.dp(28))
                )
                addView(
                    label(context, "合成示例仅用于布局预览，不会保存图片或识别样本。", 11f, UiColors.muted),
                    LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                setOnClickListener {
                    managerDialog?.dismiss();
                    showReview()
                }
                isClickable = true
            }
            addView(card, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)).apply { topMargin = context.dp(10) })
            managerStatus = label(context, "正在读取本机插件状态…", 12f, UiColors.muted)
            addView(managerStatus, LinearLayout.LayoutParams(-1, context.dp(42)))
            pluginRows = vertical(context)
            addView(pluginRows, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        scroll.addView(body, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(
            horizontal(context).apply {
                val test = actionButton("测试 OCR", pale = true) {
                    managerVisible = false
                    managerDialog?.dismiss()
                    showTest()
                }
                val refresh = actionButton("刷新", pale = true) {
                    refreshManager(loadCatalog = true, allowWake = true)
                }
                val close = actionButton("关闭", pale = false) { dismissManager() }
                addView(test, LinearLayout.LayoutParams(0, context.dp(44), 1f))
                addView(refresh, LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
                addView(close, LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
            },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(10) }
        )
        managerDialog = showUiDialog(context, root, 0.92f)
        val displayed = managerDialog
        displayed?.setOnDismissListener {
            if (managerDialog === displayed) {
                managerVisible = false
                managerScanGeneration = null
            }
        }
        refreshManager(loadCatalog = true, allowWake = allowWake)
    }

    private fun showReview() {
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        root.addView(
            header("OCR 人工核验") {
                reviewDialog?.dismiss();
                showManager()
            },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        root.addView(line(context))
        root.addView(
            label(context, "样本列表", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(42))
        )
        root.addView(
            label(context, "数量未接入；下方合成示例仅用于预览详情布局。", 11f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(30))
        )
        val sample = vertical(context).apply {
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
            addView(
                label(context, "合成示例 · 不代表实际 OCR 数据", 13f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(28))
            )
            addView(
                label(context, "识别文本：界面预览示例", 11f, UiColors.secondary),
                LinearLayout.LayoutParams(-1, context.dp(24))
            )
            addView(
                label(context, "状态：待核验（示意）", 11f, UiColors.muted),
                LinearLayout.LayoutParams(-1, context.dp(22))
            )
            setOnClickListener {
                reviewDialog?.dismiss();
                showDetail()
            }
            isClickable = true
        }
        root.addView(sample)
        root.addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(
            horizontal(context).apply {
                addView(
                    actionButton("全部删除", pale = false) { showDeletePreview() },
                    LinearLayout.LayoutParams(0, context.dp(44), 1f)
                )
                addView(
                    actionButton("关闭", pale = false) {
                        reviewDialog?.dismiss();
                        showManager()
                    },
                    LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(10) }
        )
        reviewDialog = showUiDialog(context, root, 0.92f)
    }

    private fun showDetail() {
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        root.addView(
            header("OCR 样本详情") {
                detailDialog?.dismiss();
                showReview()
            },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        root.addView(line(context))
        root.addView(
            label(context, "合成示例数据 · 仅展示详情布局", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(36))
        )
        root.addView(
            label(context, "OCR 识别文本", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(30))
        )
        root.addView(
            label(context, "这是一段用于界面预览的合成识别文本。", 14f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, context.dp(42))
        )
        root.addView(
            label(context, "置信度：示意值\n检测行数：示意值\n原图、裁剪图和标注图未接入。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(72))
        )
        val correction = android.widget.EditText(context).apply {
            hint = "纠错文本（仅页面预览）"
            textSize = 14f
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        }
        root.addView(correction, LinearLayout.LayoutParams(-1, context.dp(72)))
        root.addView(
            horizontal(context).apply {
                addView(
                    actionButton("保存更正", pale = true) {
                        Toast.makeText(context, "本阶段不会保存 OCR 更正", Toast.LENGTH_SHORT).show()
                    },
                    LinearLayout.LayoutParams(0, context.dp(44), 1f)
                )
                addView(
                    actionButton("删除样本", pale = false) { showDeletePreview() },
                    LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) }
                )
                addView(
                    actionButton("关闭", pale = false) {
                        detailDialog?.dismiss();
                        showReview()
                    },
                    LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(10) }
        )
        detailDialog = showUiDialog(context, root, 0.92f)
    }

    private fun showTest() {
        if (disposed) return
        testGeneration++
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 独立测试") { closeTest() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(
            label(context, "选择本机图片后，通过已安装插件的本地 Binder 执行单图测试。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(44))
        )
        selectedImageStatus = label(context, "尚未选择图片", 12f, UiColors.secondary)
        root.addView(selectedImageStatus, LinearLayout.LayoutParams(-1, context.dp(38)))
        testStatus = label(context, "图片只在本次测试中读取，不会上传或保存为样本。", 12f, UiColors.muted)
        root.addView(testStatus, LinearLayout.LayoutParams(-1, context.dp(70)))
        selectImageButton = actionButton("选择图片", pale = true) { beginImageSelection() }
        root.addView(selectImageButton, LinearLayout.LayoutParams(-1, context.dp(44)))
        connectionButton = actionButton("本地连接验证", pale = true) { verifyLocalConnection() }
        root.addView(connectionButton, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) })
        recognizeButton = actionButton("开始 OCR 识别", pale = true) { recognizeSelectedImage() }
        root.addView(recognizeButton, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) })
        cancelButton = actionButton("取消识别", pale = false) { cancelRecognition() }.apply { visibility = View.GONE }
        root.addView(cancelButton, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) })
        root.addView(
            actionButton("关闭", pale = false) { closeTest() },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) }
        )
        testDialog = showUiDialog(context, root, 0.92f)
        testDialog?.setOnCancelListener { closeTest() }
        testDialog?.setOnDismissListener {
            if (testDialog?.isShowing != true && !disposed) closeTest(openManager = false)
        }
        updateTestControls()
    }

    private fun beginImageSelection() {
        if (disposed || operationBusy || selectionPending) return
        selectionPending = true
        testStatus?.text = "正在打开系统图片选择器…"
        if (!onImagePicker()) {
            selectionPending = false
            testStatus?.text = "系统图片选择器无法打开。"
        }
        updateTestControls()
    }

    fun onImageSelected(uri: Uri?) {
        if (disposed || !selectionPending || testDialog?.isShowing != true) return
        selectionPending = false
        if (uri == null) {
            testStatus?.text = "图片选择已取消。"
            updateTestControls()
            return
        }
        val token = testGeneration
        operationBusy = true
        testStatus?.text = "正在有界读取图片…"
        updateTestControls()
        operation = worker.submit {
            val decoded = runCatching { decodeSelectedImage(uri) }
            mainHandler.post {
                if (!isTestCurrent(token)) {
                    decoded.getOrNull()?.recycle()
                    return@post
                }
                operationBusy = false
                decoded.fold(onSuccess = { bitmap ->
                    selectedBitmap?.recycle()
                    selectedBitmap = bitmap
                    selectedImageStatus?.text = "已选择图片 · ${bitmap.width} × ${bitmap.height}"
                    testStatus?.text = "图片已在本机解码，可执行插件连接验证或识别。"
                }, onFailure = { failure ->
                    selectedBitmap?.recycle()
                    selectedBitmap = null
                    selectedImageStatus?.text = "尚未选择可用图片"
                    testStatus?.text = failure.message ?: "无法读取所选图片。"
                })
                updateTestControls()
            }
        }
    }

    private fun decodeSelectedImage(uri: Uri): Bitmap {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri) ?: throw IOException("无法打开所选图片。")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sampleSize = ocrPreviewSampleSize(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("所选文件不是可读取的图片。")
        if (bitmap.isRecycled || bitmap.allocationByteCount > MAX_PREVIEW_IMAGE_BYTES) {
            bitmap.recycle()
            throw IOException("图片解码结果超过本次测试的内存上限。")
        }
        return bitmap
    }

    private fun verifyLocalConnection() {
        if (operationBusy) return
        val token = testGeneration
        val correlation = newOcrUiCorrelation()
        operationBusy = true
        testStatus?.text = "正在执行本机 Binder 与 PluginInfo 握手；不会请求网络 OCR。"
        updateTestControls()
        operation = worker.submit {
            val result = runCatching {
                manager.preflight(allowActivityWake = {
                    canWakeFromDialog {
                        isTestCurrent(token) && operationBusy && testDialog?.window?.decorView?.hasWindowFocus() == true
                    }
                }, correlationId = correlation)
            }
            mainHandler.post {
                if (!isTestCurrent(token)) return@post
                operationBusy = false
                testStatus?.text = result.fold(
                    onSuccess = { plugin -> "本地 Binder 验证成功 · ${plugin.versionName} · ${plugin.info.engine ?: "OCR"}" },
                    onFailure = { failure -> failure.message ?: failure.javaClass.simpleName },
                )
                updateTestControls()
            }
        }
    }

    private fun recognizeSelectedImage() {
        val bitmap = selectedBitmap ?: return
        if (disposed || operationBusy) return
        selectedBitmap = null
        val token = testGeneration
        val correlation = newOcrUiCorrelation()
        val cancellation = OcrRequestCancellation()
        val pendingBitmap = AtomicReference<Bitmap?>(bitmap)
        recognitionCancellation = cancellation
        pendingRecognitionBitmap = pendingBitmap
        operationBusy = true
        recognizing = true
        testStatus?.text = "正在通过本地插件识别所选图片…"
        updateTestControls()
        operation = worker.submit {
            val ownedBitmap = pendingBitmap.getAndSet(null) ?: return@submit
            val result = try {
                Result.success(
                    manager.recognize(
                        ownedBitmap,
                        OcrOptions(),
                        correlationId = correlation,
                        allowActivityWake = {
                            canWakeFromDialog {
                                isTestCurrent(token) && recognizing && testDialog?.window?.decorView?.hasWindowFocus() == true
                            }
                        },
                        isRequestCurrent = { !disposed && testGeneration == token },
                        cancellation = cancellation,
                    )
                )
            } catch (failure: Exception) {
                Result.failure(failure)
            } finally {
                ownedBitmap.recycle()
            }
            mainHandler.post {
                if (!isTestCurrent(token)) return@post
                recognitionCancellation = null
                pendingRecognitionBitmap = null
                operationBusy = false
                recognizing = false
                testStatus?.text = result.fold(
                    onSuccess = ::formatOcrLines,
                    onFailure = { failure ->
                        when (failure) {
                            is CancellationException -> "识别已取消或请求已失效。"
                            else -> failure.message ?: failure.javaClass.simpleName
                        }
                    },
                )
                updateTestControls()
            }
        }
    }

    private fun cancelRecognition() {
        if (!recognizing) return
        testGeneration++
        cancelOwnedRecognition()
        operation?.cancel(true)
        recognizing = false
        operationBusy = false
        testStatus?.text = "识别已取消；迟到结果将被丢弃。"
        updateTestControls()
    }

    /** Retire only this screen's request; reclaim an image if its worker never started. */
    private fun cancelOwnedRecognition() {
        recognitionCancellation?.let(manager::cancelRequest)
        recognitionCancellation = null
        pendingRecognitionBitmap?.getAndSet(null)?.recycle()
        pendingRecognitionBitmap = null
    }

    private fun closeTest(openManager: Boolean = true) {
        val dialog = testDialog ?: return
        testDialog = null
        testGeneration++
        selectionPending = false
        cancelOwnedRecognition()
        operation?.cancel(true)
        operation = null
        recognizing = false
        operationBusy = false
        selectedBitmap?.recycle()
        selectedBitmap = null
        testDialog?.dismiss()
        dialog.dismiss()
        if (openManager && !disposed) showManager()
    }

    private fun isTestCurrent(token: Long): Boolean =
        isOcrUiGenerationCurrent(token, testGeneration, !disposed && testDialog?.isShowing == true) &&
            !activity.isFinishing &&
            !activity.isDestroyed

    private fun updateTestControls() {
        selectImageButton?.isEnabled = !operationBusy && !selectionPending && !disposed
        connectionButton?.isEnabled = !operationBusy && !disposed
        recognizeButton?.isEnabled = !operationBusy && selectedBitmap != null && !disposed
        cancelButton?.visibility = if (recognizing) View.VISIBLE else View.GONE
    }

    private fun showPluginActions() {
        if (disposed) return
        pluginActionsDialog?.dismiss()
        val packageName = selectedPackage ?: MAIN_PLUGIN_PACKAGE
        val snapshot = managerSnapshot
        val installed = snapshot?.report?.plugins?.firstOrNull { it.packageName == packageName }
        val entry = snapshot?.catalog?.firstOrNull { it.packageName == packageName }
        val installedVersion = snapshot?.installedVersions?.get(packageName)
        val release = entry?.latestRelease
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 插件操作") { closePluginActions(showManager = true) }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(
            label(context, entry?.title?.ifBlank { packageName } ?: packageName, 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(32))
        )
        pluginActionStatus = label(
            context,
            buildString {
                if (installed != null) append("已验证安装 ${installed.versionName} · ${if (installed.enabled) "已启用" else "已禁用"}")
                else if (installedVersion != null) append(installedOcrFailureDetail(installedVersion, snapshot?.report))
                else append("当前未发现已验证安装。")
                if (release != null) append("\n发行目录版本 ${release.versionName} (${release.versionCode})")
                else if (installer.catalogConfigured.not()) append("\n在线发行目录未配置。")
                else append("\n当前无可用发行版本。")
            },
            12f, UiColors.muted
        )
        root.addView(pluginActionStatus, LinearLayout.LayoutParams(-1, context.dp(72)))
        if (installed != null) {
            root.addView(
                actionButton(if (installed.enabled) "禁用插件" else "启用插件", pale = true) {
                    runManagerAction({ manager.setPluginEnabled(packageName, !installed.enabled) }) {
                        closePluginActions(showManager = true)
                    }
                },
                LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) }
            )
        }
        if (release != null && (installedVersion == null || release.versionCode >= installedVersion)) {
            val action = when {
                installedVersion == null -> "安装插件"
                release.versionCode > installedVersion -> "更新插件"
                else -> "重新安装插件"
            }
            root.addView(
                actionButton(action, pale = true) {
                    confirmPluginAction(action) { startPluginInstall(packageName) }
                },
                LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) }
            )
        }
        if (snapshot?.uninstallablePackages?.contains(packageName) == true) {
            root.addView(
                actionButton("卸载插件", pale = true) {
                    confirmPluginAction("卸载 OCR 插件") { requestPluginUninstall(packageName) }
                },
                LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) }
            )
        } else if (installedVersion != null) {
            root.addView(
                label(context, "安装身份未通过核验；如需卸载，请使用 Android 系统应用设置。", 11f, UiColors.muted),
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
        }
        root.addView(
            actionButton("重新扫描", pale = true) { closePluginActions(showManager = true) },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) }
        )
        root.addView(
            actionButton("关闭", pale = false) { closePluginActions(showManager = false) },
            LinearLayout.LayoutParams(-1, context.dp(44))
        )
        pluginActionsDialog = showUiDialog(context, root, 0.92f)
        pluginActionsDialog?.setOnCancelListener { closePluginActions(showManager = false) }
    }

    private fun confirmPluginAction(
        action: String,
        confirm: () -> Unit
    ) {
        var confirmation: Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, action, 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(
            label(context, "系统将显示最终安装或卸载确认。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(42))
        )
        root.addView(
            horizontal(context).apply {
                gravity = Gravity.END
                addView(actionButton("取消", pale = false) { confirmation?.dismiss() })
                addView(
                    actionButton("确认", pale = true) {
                        confirmation?.dismiss()
                        confirm()
                    },
                    LinearLayout.LayoutParams(-2, context.dp(44)).apply { marginStart = context.dp(8) }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        confirmation = showUiDialog(context, root)
    }

    private fun closePluginActions(showManager: Boolean) {
        pluginActionsDialog?.setOnCancelListener(null)
        pluginActionsDialog?.dismiss()
        pluginActionsDialog = null
        pluginActionStatus = null
        if (showManager && !disposed) showManager()
    }

    private fun startPluginInstall(packageName: String) {
        if (disposed || operationBusy) return
        operationBusy = true
        pluginActionStatus?.text = "正在通过 HTTPS 发行目录下载并校验插件…"
        val dialogAtStart = pluginActionsDialog
        worker.submit {
            val result = runCatching { installer.downloadPluginApk(packageName) }
            mainHandler.post {
                operationBusy = false
                if (disposed ||
                    dialogAtStart !== pluginActionsDialog ||
                    dialogAtStart?.isShowing != true ||
                    activity.isFinishing ||
                    activity.isDestroyed
                ) return@post
                result.fold(onSuccess = { apk ->
                    runCatching { installer.requestSystemInstall(activity, apk) }
                        .fold(onSuccess = { action ->
                            pluginActionStatus?.text = when (action) {
                                is OcrPluginInstallAction.InstallerOpened -> "已打开 Android 安装确认界面；返回后将重新扫描，不能据此确认安装成功。"
                                OcrPluginInstallAction.UnknownSourcesPermissionRequired -> "Android 要求先在系统设置中允许本应用请求安装；返回后可再次确认安装。"
                            }
                        }, onFailure = { failure ->
                            pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
                        })
                }, onFailure = { failure ->
                    pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
                })
            }
        }
    }

    private fun requestPluginUninstall(packageName: String) {
        try {
            require(manager.canUninstallPlugin(packageName)) { "安装身份已变化，请重新扫描或使用系统设置" }
            activity.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
            pluginActionStatus?.text = "已打开 Android 卸载确认界面；返回后将重新扫描。"
        } catch (failure: Exception) {
            pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
        }
    }

    private fun showDeletePreview() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, "删除 OCR 样本", 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(
            label(context, "合成样本仅用于界面预览，不会删除文件或数据。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(42))
        )
        root.addView(
            horizontal(context).apply {
                gravity = Gravity.END
                addView(actionButton("取消", pale = false) { dialog?.dismiss() })
                addView(
                    actionButton("确认", pale = true) {
                        dialog?.dismiss()
                        Toast.makeText(context, "没有执行删除操作", Toast.LENGTH_SHORT).show()
                    },
                    LinearLayout.LayoutParams(-2, context.dp(44)).apply { marginStart = context.dp(8) }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        dialog = showUiDialog(context, root)
    }

    fun onHostResumed() {
        if (disposed) return
        when {
            managerVisible -> if (managerScanGeneration == null) refreshManager(loadCatalog = false)
            pluginActionsDialog?.isShowing == true -> {
                val previous = pluginActionsDialog
                val packageName = selectedPackage
                worker.submit {
                    val report = runCatching { manager.discoverInstalledPluginsWithDiagnostics(correlationId = newOcrUiCorrelation()) }
                        .getOrNull() ?: return@submit
                    val old = managerSnapshot
                    val known = (
                        report.plugins.map {
                            it.packageName
                        } + old?.catalog.orEmpty().map { it.packageName } + MAIN_PLUGIN_PACKAGE
                    ).distinct()
                    val versions = known.associateWith { manager.installedPluginVersionCode(it) }
                    val uninstallable = known.filter { manager.canUninstallPlugin(it) }.toSet()
                    val snapshot = ManagerSnapshot(report, old?.catalog.orEmpty(), old?.catalogError, versions, uninstallable)
                    mainHandler.post {
                        if (disposed || previous !== pluginActionsDialog || previous?.isShowing != true) return@post
                        managerSnapshot = snapshot
                        showPluginActions()
                    }
                }
            }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        managerVisible = false
        managerGeneration++
        closeTest(openManager = false)
        pluginActionsDialog?.setOnCancelListener(null)
        pluginActionsDialog?.dismiss()
        managerDialog?.dismiss()
        reviewDialog?.dismiss()
        detailDialog?.dismiss()
        pluginActionsDialog = null
        managerDialog = null
        reviewDialog = null
        detailDialog = null
        worker.shutdownNow()
    }

    private fun header(
        title: String,
        onBack: () -> Unit
    ) = horizontal(context).apply {
        addView(
            label(context, "‹", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(42);
                setOnClickListener { onBack() }
            }
        )
        addView(label(context, title, 19f, UiColors.forest, true), LinearLayout.LayoutParams(0, -1, 1f))
        addView(
            label(context, "×", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(36);
                setOnClickListener { onBack() }
            }
        )
    }

    private fun actionButton(
        title: String,
        pale: Boolean,
        onClick: () -> Unit
    ) = label(context, title, 13f, if (pale) UiColors.limeDark else UiColors.forest, pale, Gravity.CENTER).apply {
        minHeight = context.dp(44)
        background = if (pale) context.roundedBackground(context.color(UiColors.limeWash), 12f)
        else context.roundedBackground(context.color(UiColors.surface), 12f, context.color(UiColors.divider))
        setOnClickListener { onClick() }
    }
}

internal const val MAX_PREVIEW_IMAGE_BYTES = 32L * 1024L * 1024L
private const val MAX_PREVIEW_IMAGE_DIMENSION = 12_000

internal fun ocrPreviewSampleSize(
    width: Int,
    height: Int
): Int {
    require(width > 0 && height > 0) { "所选文件不是有效图片。" }
    var sample = 1
    while (width.toDouble() / sample > MAX_PREVIEW_IMAGE_DIMENSION ||
        height.toDouble() / sample > MAX_PREVIEW_IMAGE_DIMENSION ||
        width.toDouble() / sample * (height.toDouble() / sample) * 4.0 > MAX_PREVIEW_IMAGE_BYTES
    ) {
        sample *= 2
    }
    return sample
}

internal fun isOcrUiGenerationCurrent(
    expectedGeneration: Long,
    currentGeneration: Long,
    screenActive: Boolean
): Boolean = screenActive && expectedGeneration == currentGeneration

internal fun formatOcrLines(lines: List<OcrLineResult>): String {
    if (lines.isEmpty()) return "识别已完成：未检测到文字（空结果）。"
    val rendered = lines.take(MAX_DISPLAYED_LINES).mapIndexed { index, line ->
        val points = line.points.take(MAX_DISPLAYED_POINTS).joinToString("; ") { (x, y) ->
            "(${"%.3f".format(java.util.Locale.ROOT, x)}, ${"%.3f".format(java.util.Locale.ROOT, y)})"
        }
        "${index + 1}. ${line.text.take(MAX_DISPLAYED_TEXT_CHARS)}\n置信度：${"%.3f".format(java.util.Locale.ROOT, line.confidence)}\n坐标：$points"
    }
    return (
        listOf("识别完成 · ${lines.size} 行") + rendered +
            if (lines.size > MAX_DISPLAYED_LINES) listOf("其余 ${lines.size - MAX_DISPLAYED_LINES} 行未在预览中展开。") else emptyList()
    ).joinToString("\n\n")
}

internal fun installedOcrFailureDetail(
    version: Long,
    report: OcrPluginDiscoveryReport?
): String =
    "已安装 versionCode=$version · " + (
        report?.let {
            listOfNotNull(it.failureKind?.name, it.diagnosticMessage()).joinToString(" · ")
        } ?: "服务状态尚未核验"
    )

private fun newOcrUiCorrelation(): String = "ocr-ui-${UUID.randomUUID()}"

private const val MAIN_PLUGIN_PACKAGE = "com.freedom.ocr.plugin"
private const val MAX_DISPLAYED_LINES = 200
private const val MAX_DISPLAYED_POINTS = 16
private const val MAX_DISPLAYED_TEXT_CHARS = 2_048
