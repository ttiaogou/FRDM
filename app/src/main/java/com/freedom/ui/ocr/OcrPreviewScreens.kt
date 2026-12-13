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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import com.freedom.ocr.OcrLineResult
import com.freedom.ocr.OcrConnectionStatus
import com.freedom.ocr.OcrManagement
import com.freedom.ocr.OcrRequestCancellation
import com.freedom.ocr.DownloadedOcrPluginApk
import com.freedom.ocr.OcrPluginReleaseMetadata
import com.freedom.ocr.OcrPluginInstallAction
import com.freedom.ocr.OcrPluginInstaller
import com.freedom.ocr.api.OcrOptions
import com.freedom.ui.components.dp
import com.freedom.ui.components.backControl
import com.freedom.ui.components.filledAction
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.Future

/** OCR UI uses the process-owned Manager for both management and foreground image tests. */
class OcrPreviewScreens(
    private val context: Context,
    private val manager: OcrManagement,
    private val installer: OcrPluginInstaller,
    private val onImagePicker: () -> Boolean,
) {
    private val activity = context as Activity
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Freedom-OCR-UI").apply { isDaemon = true }
    }

    // Network work never occupies the local/image worker; both executors belong to this page.
    private val networkWorker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Freedom-OCR-Release-IO").apply { isDaemon = true }
    }
    private var connectionSubscription: Closeable? = null
    private var catalogLoading = false

    @Volatile private var disposed = false
    private var managerGeneration = 0L
    private var localRefreshGeneration: Long? = null
    private var pendingManagerRefresh: Boolean? = null

    @Volatile private var testGeneration = 0L
    private var managerStatus: TextView? = null
    private var pluginRows: LinearLayout? = null
    private val displayedPlugins = mutableMapOf<String, PluginRow>()
    private var testStatus: TextView? = null
    private var selectedImageStatus: TextView? = null
    private var selectedImagePreview: ImageView? = null
    private var previewBitmap: Bitmap? = null
    private var selectImageButton: TextView? = null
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
    private var managerView: View? = null
    private var reviewDialog: android.app.Dialog? = null
    private var detailDialog: android.app.Dialog? = null
    private var testDialog: Dialog? = null
    private var pluginActionsDialog: Dialog? = null
    private var pluginActionStatus: TextView? = null
    private var renderPluginActionFields: ((ManagerSnapshot?) -> Unit)? = null
    private var confirmationDialog: Dialog? = null
    private var pendingInstallApk: DownloadedOcrPluginApk? = null

    private data class PluginRow(val container: LinearLayout, val title: TextView, val detail: TextView)

    private data class ManagerSnapshot(
        val releases: List<OcrPluginReleaseMetadata>,
        val catalogError: String?,
        val installedVersionCode: Long?,
        val connectionStatus: OcrConnectionStatus,
        val uninstallable: Boolean,
    )

    private fun refreshManager(loadCatalog: Boolean) {
        if (disposed || managerView?.isAttachedToWindow != true) return
        if (localRefreshGeneration != null) {
            pendingManagerRefresh = loadCatalog || pendingManagerRefresh == true
            return
        }
        val token = ++managerGeneration
        localRefreshGeneration = token
        worker.submit {
            val installedVersion = manager.installedPluginVersionCode(MAIN_PLUGIN_PACKAGE)
            val connection = manager.connectionStatus()
            val uninstallable = installedVersion != null && manager.canUninstallPlugin(MAIN_PLUGIN_PACKAGE)
            mainHandler.post {
                localRefreshGeneration = null
                if (!isManagerCurrent(token)) return@post
                publishManagerSnapshot(ManagerSnapshot(
                    managerSnapshot?.releases.orEmpty(), managerSnapshot?.catalogError,
                    installedVersion, connection, uninstallable,
                ))
                if (loadCatalog) refreshCatalog()
                pendingManagerRefresh?.let { pending ->
                    pendingManagerRefresh = null
                    refreshManager(pending)
                }
            }
        }
    }

    private fun refreshCatalog() {
        if (catalogLoading) return
        catalogLoading = true
        networkWorker.submit {
            val result = runCatching { installer.loadLatestReleases() }
            mainHandler.post {
                catalogLoading = false
                if (disposed || managerView?.isAttachedToWindow != true) return@post
                // Network owns only release metadata. Never republish an earlier local snapshot.
                managerSnapshot?.let { current ->
                    publishManagerSnapshot(current.copy(
                        releases = result.getOrDefault(emptyList()),
                        catalogError = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName },
                    ))
                }
            }
        }
    }

    private fun publishManagerSnapshot(snapshot: ManagerSnapshot) {
        managerSnapshot = snapshot
        renderManager(snapshot)
        if (pluginActionsDialog?.isShowing == true && !operationBusy) {
            renderPluginActionFields?.invoke(snapshot)
        }
    }

    private fun isManagerCurrent(token: Long): Boolean =
        !disposed && token == managerGeneration && managerView?.isAttachedToWindow == true


    private fun renderManager(snapshot: ManagerSnapshot) {
        val rows = pluginRows ?: return
        val visiblePackages = mutableSetOf<String>()
        fun addPluginRow(title: String, detail: String, packageName: String) {
            if (visiblePackages.add(packageName)) {
                updatePluginRow(rows, title, detail, packageName, visiblePackages.size - 1)
            }
        }
        val status = ocrConnectionStatusText(snapshot.connectionStatus)
        val notes = buildList {
            if (snapshot.catalogError != null) add("发行目录读取失败：${snapshot.catalogError}")
            if (!installer.catalogConfigured && snapshot.releases.isEmpty()) add("未配置在线发行目录；本机已安装状态仍可独立使用。")
            if (installer.catalogConfigured && snapshot.releases.isEmpty() && snapshot.catalogError == null) add("发行目录当前没有可安装的 OCR 插件。")
        }
        val summary = listOf(status, *notes.toTypedArray()).joinToString("\n")
        managerStatus?.let {
            if (it.text.toString() != summary) it.text = summary
            it.visibility = View.VISIBLE
        }
        val release = snapshot.releases.firstOrNull { it.packageName == MAIN_PLUGIN_PACKAGE }
        val installedVersion = snapshot.installedVersionCode
        addPluginRow(
            title = "Freedom OCR",
            detail = when {
                installedVersion != null -> buildString {
                    append("已安装 versionCode=$installedVersion · ${ocrConnectionStatusText(snapshot.connectionStatus)}")
                    if (release != null && release.versionCode > installedVersion) append(" · 可更新至 ${release.versionName}")
                }
                release != null -> "未安装 · 可获取 ${release.versionName}"
                else -> "未安装 · 当前无可用发行版本"
            },
            packageName = MAIN_PLUGIN_PACKAGE,
        )
        (displayedPlugins.keys - visiblePackages).forEach { packageName ->
            displayedPlugins.remove(packageName)?.let { rows.removeView(it.container) }
        }
    }

    private fun updatePluginRow(
        rows: LinearLayout,
        title: String,
        detail: String,
        packageName: String,
        index: Int
    ) {
        val item = displayedPlugins.getOrPut(packageName) {
            val titleView = label(context, "", 14f, UiColors.background, true)
            val detailView = label(context, "", 11f, UiColors.panelMuted)
            val row = horizontal(context).apply {
                setPadding(context.dp(2), context.dp(8), context.dp(2), context.dp(8))
                val text = vertical(context)
                text.addView(titleView, LinearLayout.LayoutParams(-1, context.dp(26)))
                text.addView(detailView, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(
                    label(context, "›", 25f, UiColors.panelMuted, gravity = Gravity.CENTER),
                    LinearLayout.LayoutParams(context.dp(28), context.dp(42))
                )
                setOnClickListener {
                    selectedPackage = packageName
                    showPluginActions()
                }
                isClickable = true
            }
            val container = vertical(context).apply {
                addView(row, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(line(context, UiColors.panelDivider), LinearLayout.LayoutParams(-1, context.dp(1)))
            }
            PluginRow(container, titleView, detailView)
        }
        val titleText = title.take(96)
        val detailText = detail.take(240)
        if (item.title.text.toString() != titleText) item.title.text = titleText
        if (item.detail.text.toString() != detailText) item.detail.text = detailText
        if (rows.indexOfChild(item.container) != index) {
            rows.removeView(item.container)
            rows.addView(item.container, index, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    fun managerContent(): View {
        val root = vertical(context).apply {
            setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14))
        }
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = vertical(context).apply {
            val card = vertical(context).apply {
                setPadding(context.dp(14), context.dp(11), context.dp(14), context.dp(11))
                background = context.roundedBackground(context.color(UiColors.ageInput), 12f)
                addView(
                    label(context, "OCR 原图与识别结果人工核验", 14f, UiColors.background, true),
                    LinearLayout.LayoutParams(-1, context.dp(26))
                )
                addView(
                    label(context, "样本核验暂未接入 · 查看只读预览", 11f, UiColors.panelMuted),
                    LinearLayout.LayoutParams(-1, context.dp(28))
                )
                addView(
                    label(context, "合成示例仅用于布局预览，不会保存图片或识别样本。", 11f, UiColors.panelMuted),
                    LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
                )
                setOnClickListener {
                    showReview()
                }
                isClickable = true
            }
            addView(card, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(line(context, UiColors.panelDivider), LinearLayout.LayoutParams(-1, context.dp(1)).apply { topMargin = context.dp(10) })
            managerStatus = label(context, "", 12f, UiColors.panelMuted).apply {
                visibility = View.GONE
                minHeight = context.dp(42)
            }
            addView(managerStatus, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            displayedPlugins.clear()
            pluginRows = vertical(context)
            addView(pluginRows, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        scroll.addView(body, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(
            horizontal(context).apply {
                val test = filledAction(context, "选择图片并识别", pale = true) { showTest() }
                val refresh = filledAction(context, "刷新", pale = true) { refreshManager(loadCatalog = true) }
                addView(test, LinearLayout.LayoutParams(0, context.dp(48), 1f))
                addView(refresh, LinearLayout.LayoutParams(0, context.dp(48), 1f).apply { marginStart = context.dp(8) })
            },
            LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(10) }
        )
        managerView = root
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                connectionSubscription = manager.observeConnectionChanges { refreshManager(loadCatalog = false) }
                refreshManager(loadCatalog = true)
            }

            override fun onViewDetachedFromWindow(view: View) {
                connectionSubscription?.close()
                connectionSubscription = null
                pendingManagerRefresh = null
            }
        })
        return root
    }

    private fun showReview() {
        if (disposed) return
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        root.addView(
            header("OCR 人工核验") { reviewDialog?.dismiss() },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        root.addView(line(context))
        root.addView(
            label(context, "样本列表", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(42))
        )
        root.addView(
            label(context, "暂未接入真实样本；下方仅为只读预览。", 11f, UiColors.muted),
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
                label(context, "状态：合成示例", 11f, UiColors.muted),
                LinearLayout.LayoutParams(-1, context.dp(22))
            )
            setOnClickListener {
                reviewDialog?.hide()
                showDetail()
            }
            isClickable = true
        }
        root.addView(sample)
        val review = showUiDialog(context, root, 0.92f)
        reviewDialog = review
        review.setOnDismissListener { if (reviewDialog === review) reviewDialog = null }
    }

    private fun showDetail() {
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        root.addView(
            header("OCR 样本详情") { detailDialog?.dismiss() },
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
        root.addView(
            label(context, "更正与删除功能暂未接入", 12f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        val detail = showUiDialog(context, root, 0.92f)
        detailDialog = detail
        detail.setOnDismissListener {
            if (detailDialog === detail) {
                detailDialog = null
                if (!disposed && !activity.isFinishing && !activity.isDestroyed) reviewDialog?.show()
            }
        }
    }

    private fun showTest() {
        if (disposed) return
        testGeneration++
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 图片识别") { closeTest() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(
            label(context, "选择图片后立即通过已安装 OCR 插件识别；图片与结果仅保留在本页面。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        selectedImageStatus = label(context, "尚未选择图片", 12f, UiColors.secondary)
        selectedImageStatus?.minHeight = context.dp(38)
        root.addView(selectedImageStatus, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        selectedImagePreview = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            maxHeight = context.dp(180)
            visibility = View.GONE
        }
        root.addView(selectedImagePreview, LinearLayout.LayoutParams(-1, context.dp(180)))
        testStatus = label(context, "图片仅用于本次本地识别，不会上传或保存为样本。", 12f, UiColors.muted)
        testStatus?.minHeight = context.dp(70)
        root.addView(testStatus, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        selectImageButton = filledAction(context, "选择图片并识别", pale = true) { beginImageSelection() }
        root.addView(selectImageButton, LinearLayout.LayoutParams(-1, context.dp(48)))
        cancelButton = filledAction(context, "取消识别", pale = false) { cancelRecognition() }.apply { visibility = View.GONE }
        root.addView(cancelButton, LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(8) })
        root.addView(
            filledAction(context, "关闭", pale = false) { closeTest() },
            LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(8) }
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
        selectedImagePreview?.setImageDrawable(null)
        previewBitmap?.recycle()
        previewBitmap = null
        selectedImagePreview?.visibility = View.GONE
        selectedImageStatus?.text = "尚未选择图片"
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
            val decoded = runCatching {
                val bitmap = decodeSelectedImage(uri)
                try {
                    bitmap to createPreviewBitmap(bitmap)
                } catch (failure: Exception) {
                    bitmap.recycle()
                    throw failure
                }
            }
            mainHandler.post {
                if (!isTestCurrent(token)) {
                    decoded.getOrNull()?.let { (bitmap, preview) -> bitmap.recycle(); preview.recycle() }
                    return@post
                }
                operationBusy = false
                decoded.fold(onSuccess = { (bitmap, preview) ->
                    selectedBitmap?.recycle()
                    previewBitmap?.recycle()
                    previewBitmap = preview
                    selectedImagePreview?.setImageBitmap(preview)
                    selectedImagePreview?.visibility = View.VISIBLE
                    selectedBitmap = bitmap
                    selectedImageStatus?.text = "已选择图片 · ${bitmap.width} × ${bitmap.height}"
                    testStatus?.text = "图片已就绪，正在提交一次 OCR 请求…"
                    startRecognition(bitmap, token)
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
            throw IOException("图片解码结果超过本次识别的内存上限。")
        }
        return bitmap
    }

    private fun createPreviewBitmap(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        val scale = minOf(1f, 1024f / longest)
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return if (width == bitmap.width && height == bitmap.height) bitmap.copy(Bitmap.Config.ARGB_8888, false)
        else Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun startRecognition(bitmap: Bitmap, token: Long) {
        if (disposed || operationBusy || !isTestCurrent(token)) return
        selectedBitmap = null
        val correlation = newOcrUiCorrelation()
        val cancellation = OcrRequestCancellation()
        val pendingBitmap = AtomicReference<Bitmap?>(bitmap)
        recognitionCancellation = cancellation
        pendingRecognitionBitmap = pendingBitmap
        operationBusy = true
        recognizing = true
        val startedAt = android.os.SystemClock.elapsedRealtime()
        testStatus?.text = "正在识别所选图片…"
        updateTestControls()
        operation = worker.submit {
            val ownedBitmap = pendingBitmap.getAndSet(null) ?: return@submit
            val result = try {
                Result.success(
                    manager.recognize(
                        ownedBitmap,
                        OcrOptions(),
                        correlationId = correlation,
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
                val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
                testStatus?.text = result.fold(
                    onSuccess = { lines -> formatOcrRecognitionResult(lines, elapsed) },
                    onFailure = { failure ->
                        val detail = when (failure) {
                            is CancellationException -> "识别已取消或请求已失效。"
                            else -> failure.message ?: failure.javaClass.simpleName
                        }
                        "识别失败 · ${elapsed} ms\n$detail"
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
        selectedImagePreview?.setImageDrawable(null)
        previewBitmap?.recycle()
        previewBitmap = null
        selectedImagePreview = null
        dialog.dismiss()
        if (openManager && !disposed) refreshManager(loadCatalog = false)
    }

    private fun isTestCurrent(token: Long): Boolean =
        isOcrUiGenerationCurrent(token, testGeneration, !disposed && testDialog?.isShowing == true) &&
            !activity.isFinishing &&
            !activity.isDestroyed

    private fun updateTestControls() {
        selectImageButton?.isEnabled = !operationBusy && !selectionPending && !disposed
        cancelButton?.visibility = if (recognizing) View.VISIBLE else View.GONE
    }

    private fun showPluginActions() {
        if (disposed) return
        closePluginActions()
        val packageName = selectedPackage ?: MAIN_PLUGIN_PACKAGE
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 插件操作") { closePluginActions() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        val title = label(context, packageName, 14f, UiColors.forest, true)
        val status = label(context, "", 12f, UiColors.muted)
        pluginActionStatus = status
        root.addView(title, LinearLayout.LayoutParams(-1, context.dp(32)))
        status.minHeight = context.dp(72)
        root.addView(status, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        var installAction: String? = null
        val installButton = filledAction(context, "", pale = true) {
            if (!operationBusy) installAction?.let { action ->
                confirmPluginAction(action) { startPluginInstall(packageName) }
            }
        }
        val uninstallButton = filledAction(context, "卸载插件", pale = true) {
            if (!operationBusy) confirmPluginAction("卸载 OCR 插件") { requestPluginUninstall(packageName) }
        }
        val identityNote = label(context, "安装身份未通过核验；如需卸载，请使用 Android 系统应用设置。", 11f, UiColors.muted)
        listOf(installButton, uninstallButton).forEach {
            root.addView(it, LinearLayout.LayoutParams(-1, context.dp(48)).apply { bottomMargin = context.dp(8) })
        }
        root.addView(identityNote, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(
            filledAction(context, "重新扫描", pale = true) { refreshManager(loadCatalog = true) },
            LinearLayout.LayoutParams(-1, context.dp(48)).apply { bottomMargin = context.dp(8) }
        )
        root.addView(
            filledAction(context, "关闭", pale = false) { closePluginActions() },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )

        renderPluginActionFields = { snapshot ->
            val release = snapshot?.releases?.firstOrNull { it.packageName == packageName }
            val installedVersion = snapshot?.installedVersionCode
            title.text = release?.title ?: "Freedom OCR"
            status.text = buildString {
                if (installedVersion != null) append("已安装 versionCode=$installedVersion · ${ocrConnectionStatusText(snapshot?.connectionStatus ?: OcrConnectionStatus.NOT_CONNECTED)}")
                else append("当前未发现已验证安装。")
                if (release != null) append("\n发行目录版本 ${release.versionName} (${release.versionCode})")
                else if (installer.catalogConfigured.not()) append("\n在线发行目录未配置。")
                else append("\n当前无可用发行版本。")
            }
            installAction = if (release != null && (installedVersion == null || release.versionCode >= installedVersion)) {
                when {
                    installedVersion == null -> "安装插件"
                    release.versionCode > installedVersion -> "更新插件"
                    else -> "重新安装插件"
                }
            } else null
            installButton.text = installAction.orEmpty()
            installButton.visibility = if (installAction != null) View.VISIBLE else View.GONE
            val uninstallable = snapshot?.uninstallable == true
            uninstallButton.visibility = if (uninstallable) View.VISIBLE else View.GONE
            identityNote.visibility = if (!uninstallable && installedVersion != null) View.VISIBLE else View.GONE
        }
        renderPluginActionFields?.invoke(managerSnapshot)
        pluginActionsDialog = showUiDialog(context, root, 0.92f)
        pluginActionsDialog?.setOnCancelListener { closePluginActions() }
    }

    private fun confirmPluginAction(
        action: String,
        confirm: () -> Unit
    ) {
        confirmationDialog?.dismiss()
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, action, 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(
            label(context, "系统将显示最终安装或卸载确认。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(42))
        )
        root.addView(
            horizontal(context).apply {
                gravity = Gravity.END
                addView(filledAction(context, "取消", pale = false) { confirmationDialog?.dismiss() })
                addView(
                    filledAction(context, "确认", pale = true) {
                        confirmationDialog?.dismiss()
                        confirm()
                    },
                    LinearLayout.LayoutParams(-2, context.dp(48)).apply { marginStart = context.dp(8) }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        val confirmation = showUiDialog(context, root)
        confirmationDialog = confirmation
        confirmation.setOnDismissListener {
            if (confirmationDialog === confirmation) confirmationDialog = null
        }
    }

    private fun closePluginActions() {
        confirmationDialog?.dismiss()
        confirmationDialog = null
        pluginActionsDialog?.setOnCancelListener(null)
        pluginActionsDialog?.dismiss()
        pluginActionsDialog = null
        pluginActionStatus = null
        renderPluginActionFields = null
    }

    private fun startPluginInstall(packageName: String) {
        if (disposed || operationBusy) return
        operationBusy = true
        pluginActionStatus?.text = "正在通过 HTTPS 发行目录下载并校验插件…"
        val dialogAtStart = pluginActionsDialog
        networkWorker.submit {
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
                    runCatching { installer.requestSystemInstall(activity, apk, INSTALL_REQUEST_CODE) }
                        .fold(onSuccess = { action ->
                            pluginActionStatus?.text = when (action) {
                                is OcrPluginInstallAction.InstallerOpened -> "已打开 Android 安装确认界面；返回后将重新扫描，不能据此确认安装成功。"
                                OcrPluginInstallAction.UnknownSourcesPermissionRequired -> {
                                    apk.file.delete()
                                    "Android 要求先在系统设置中允许本应用请求安装；返回后可再次下载并确认安装。"
                                }
                            }
                            if (action is OcrPluginInstallAction.InstallerOpened) pendingInstallApk = apk
                        }, onFailure = { failure ->
                            apk.file.delete()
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
            activity.startActivityForResult(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")),
                UNINSTALL_REQUEST_CODE,
            )
            pluginActionStatus?.text = "已打开 Android 卸载确认界面；返回后将重新扫描。"
        } catch (failure: Exception) {
            pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
        }
    }

    fun onHostResumed() {
        if (disposed) return
        if (managerView?.isAttachedToWindow == true &&
            testDialog?.isShowing != true && reviewDialog?.isShowing != true &&
            detailDialog?.isShowing != true
        ) {
            refreshManager(loadCatalog = false)
        }
    }

    fun onSystemPackageResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != INSTALL_REQUEST_CODE && requestCode != UNINSTALL_REQUEST_CODE) return
        if (requestCode == INSTALL_REQUEST_CODE) {
            pendingInstallApk?.file?.delete()
            pendingInstallApk = null
            val status = data?.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
            pluginActionStatus?.text = when {
                status != null && status == android.content.pm.PackageInstaller.STATUS_SUCCESS ->
                    "系统已报告安装成功，正在复核实际插件状态。"
                resultCode == Activity.RESULT_CANCELED -> "安装已取消或被系统拒绝，正在复核当前插件状态。"
                status != null && status != Int.MIN_VALUE ->
                    "系统安装未完成：${data?.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}"
                else -> "安装流程已结束，正在复核实际插件状态。"
            }
        } else {
            pluginActionStatus?.text = if (resultCode == Activity.RESULT_CANCELED) {
                "卸载已取消或被系统拒绝，正在复核当前插件状态。"
            } else "卸载流程已结束，正在复核实际插件状态。"
        }
        refreshManager(loadCatalog = false)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        // Android may still be reading a submitted APK until its activity result arrives.
        managerGeneration++
        pendingManagerRefresh = null
        connectionSubscription?.close()
        connectionSubscription = null
        displayedPlugins.clear()
        closeTest(openManager = false)
        closePluginActions()
        reviewDialog?.dismiss()
        detailDialog?.dismiss()
        managerView = null
        reviewDialog = null
        detailDialog = null
        worker.shutdownNow()
        networkWorker.shutdownNow()
    }

    private fun header(
        title: String,
        onBack: () -> Unit
    ) = horizontal(context).apply {
        addView(
            backControl(context, UiColors.forest, "返回", onBack),
            LinearLayout.LayoutParams(context.dp(48), context.dp(48))
        )
        addView(label(context, title, 19f, UiColors.forest, true), LinearLayout.LayoutParams(0, -1, 1f))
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

internal fun formatOcrRecognitionResult(lines: List<OcrLineResult>, elapsedMs: Long): String =
    "${formatOcrLines(lines)}\n\n识别耗时：${elapsedMs.coerceAtLeast(0L)} ms"

internal fun ocrConnectionStatusText(status: OcrConnectionStatus): String = when (status) {
    OcrConnectionStatus.NOT_CONNECTED -> "OCR 尚未连接"
    OcrConnectionStatus.CONNECTING -> "OCR 正在连接"
    OcrConnectionStatus.CONNECTED -> "OCR 连接已就绪"
    OcrConnectionStatus.RECOVERING -> "OCR 正在恢复连接"
    OcrConnectionStatus.UNAVAILABLE -> "OCR 当前不可用"
}

private fun newOcrUiCorrelation(): String = "ocr-ui-${UUID.randomUUID()}"

private const val MAIN_PLUGIN_PACKAGE = "com.freedom.ocr.plugin"
private const val INSTALL_REQUEST_CODE = 7303
private const val UNINSTALL_REQUEST_CODE = 7304
private const val MAX_DISPLAYED_LINES = 200
private const val MAX_DISPLAYED_POINTS = 16
private const val MAX_DISPLAYED_TEXT_CHARS = 2_048
