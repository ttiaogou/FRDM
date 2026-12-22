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
    private val onSystemInstall: (java.io.File, () -> OcrPluginInstallAction) -> OcrPluginInstallAction,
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
    private var pluginDetail: TextView? = null
    private var testStatus: TextView? = null
    private var selectedImageStatus: TextView? = null
    private var selectedImagePreview: ImageView? = null
    private var previewBitmap: Bitmap? = null
    private var selectImageButton: TextView? = null
    private var cancelButton: TextView? = null
    private var managerSnapshot: ManagerSnapshot? = null
    private var selectedBitmap: Bitmap? = null
    private var selectionPending = false
    private var operationBusy = false
    private var recognizing = false
    private var recognitionCancellation: OcrRequestCancellation? = null
    private var pendingRecognitionBitmap: AtomicReference<Bitmap?>? = null
    private var operation: Future<*>? = null
    private var managerView: View? = null
    private var reviewDialog: android.app.Dialog? = null
    private var testDialog: Dialog? = null
    private var pluginActionsDialog: Dialog? = null
    private var pluginActionStatus: TextView? = null
    private var renderPluginActionFields: ((ManagerSnapshot?) -> Unit)? = null
    private var confirmationDialog: Dialog? = null
    private var installDownloading = false

    private data class ManagerSnapshot(
        val release: OcrPluginReleaseMetadata?,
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
                    managerSnapshot?.release, managerSnapshot?.catalogError,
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
                        release = result.getOrNull()?.singleOrNull(),
                        catalogError = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName },
                    ))
                }
            }
        }
    }

    private fun publishManagerSnapshot(snapshot: ManagerSnapshot) {
        managerSnapshot = snapshot
        renderManager(snapshot)
        if (pluginActionsDialog?.isShowing == true && !installDownloading) {
            renderPluginActionFields?.invoke(snapshot)
        }
    }

    private fun isManagerCurrent(token: Long): Boolean =
        !disposed && token == managerGeneration && managerView?.isAttachedToWindow == true


    private fun catalogNote(snapshot: ManagerSnapshot?): String? = when {
        !installer.catalogConfigured -> "在线发行目录未配置。"
        snapshot?.catalogError != null -> "发行目录读取失败：${snapshot.catalogError}"
        snapshot?.release == null -> "尚未取得在线发行版本。"
        else -> null
    }

    private fun renderManager(snapshot: ManagerSnapshot) {
        val status = ocrConnectionStatusText(snapshot.connectionStatus)
        managerStatus?.apply {
            text = listOfNotNull(status, catalogNote(snapshot)).joinToString("\n")
            visibility = View.VISIBLE
        }
        val release = snapshot.release
        val installedVersion = snapshot.installedVersionCode
        pluginDetail?.text = when {
            installedVersion != null -> buildString {
                append("已安装 versionCode=$installedVersion · $status")
                if (release != null && release.versionCode > installedVersion) append(" · 可更新至 ${release.versionName}")
            }
            release != null -> "未安装 · 可获取 ${release.versionName}"
            else -> "未安装"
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
                    label(context, "查看实际OCR记录", 11f, UiColors.panelMuted),
                    LinearLayout.LayoutParams(-1, context.dp(28))
                )
                addView(
                    label(context, "查看本地运行日志中的实际图片与识别结果。", 11f, UiColors.panelMuted),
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
            addView(horizontal(context).apply {
                setPadding(context.dp(2), context.dp(8), context.dp(2), context.dp(8))
                addView(vertical(context).apply {
                    addView(label(context, "Freedom OCR", 14f, UiColors.background, true),
                        LinearLayout.LayoutParams(-1, context.dp(26)))
                    addView(label(context, "正在读取本机状态…", 11f, UiColors.panelMuted).also { pluginDetail = it },
                        LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(label(context, "›", 25f, UiColors.panelMuted, gravity = Gravity.CENTER),
                    LinearLayout.LayoutParams(context.dp(28), context.dp(42)))
                setOnClickListener { showPluginActions() }
            }, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(line(context, UiColors.panelDivider), LinearLayout.LayoutParams(-1, context.dp(1)))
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
        root.addView(header("OCR 人工核验") { reviewDialog?.dismiss() },
            LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(line(context))
        val content = vertical(context)
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }
        content.addView(image, LinearLayout.LayoutParams(-1, context.dp(320)))
        val status = label(context, "正在读取本地记录…", 12f, UiColors.secondary)
        content.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(ScrollView(context).apply { addView(content) },
            LinearLayout.LayoutParams(-1, context.dp(420)))
        val review = showUiDialog(context, root, 0.92f)
        reviewDialog = review
        var recordCount = 0
        var index = 0
        var displayed: Bitmap? = null
        var loading = false
        val directory = java.io.File(appContext.filesDir, "runtime-log")
        fun render() {
            if (loading) return
            loading = true
            val requested = index
            worker.submit {
                // Both scans use the same open file, even if rolling cleanup replaces its path.
                val selection = runCatching {
                    java.io.FileInputStream(java.io.File(directory, "runtime.jsonl")).use { input ->
                        fun matching(reader: java.io.BufferedReader) = reader.lineSequence()
                            .mapNotNull { runCatching { org.json.JSONObject(it) }.getOrNull() }
                            .filter { it.optString("source") == "OCR" &&
                                it.optString("action") in setOf("识别结果", "裁剪故障") }
                        val count = matching(input.bufferedReader(Charsets.UTF_8)).count()
                        input.channel.position(0)
                        val actual = requested.coerceAtMost((count - 1).coerceAtLeast(0))
                        val record = if (count == 0) null else
                            matching(input.bufferedReader(Charsets.UTF_8)).drop(count - 1 - actual).firstOrNull()
                        Triple(count, actual, record)
                    }
                }.getOrNull()
                val selected = selection?.first ?: 0
                val actual = selection?.second ?: 0
                val record = selection?.third
                if (record == null) {
                    mainHandler.post {
                        loading = false
                        if (reviewDialog === review && review.isShowing) {
                            recordCount = 0
                            index = 0
                            image.setImageDrawable(null)
                            displayed?.recycle()
                            displayed = null
                            status.text = "暂无可读取的OCR记录。"
                        }
                    }
                    return@submit
                }
                val position = actual + 1
                val attachment = record.optString("attachment")
                val bitmap = runCatching {
                    if (!attachment.startsWith("ocr/")) null else {
                        val file = java.io.File(directory, attachment)
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.path, bounds)
                        val options = BitmapFactory.Options()
                        while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > 1600) {
                            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                        }
                        BitmapFactory.decodeFile(file.path, options)
                    }
                }.getOrNull()
                val result = record.optString("result")
                val facts = runCatching { org.json.JSONObject(result) }.getOrNull()
                val lines = facts?.optJSONArray("lines")
                val description = buildString {
                    append("$position / $selected  ")
                    append(if (record.optBoolean("fault")) "故障" else "识别结果")
                    append("\n")
                    append(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(record.optLong("timestamp"))))
                    append("\n")
                    if (bitmap == null) append("图片不可用或已被清理\n")
                    if (record.has("attachmentError")) append(record.optString("attachmentError")).append("\n")
                    if (lines != null) {
                        append("识别行数：${lines.length()}\n")
                        for (n in 0 until lines.length()) {
                            val line = lines.optJSONObject(n) ?: continue
                            append(line.optString("text")).append("\n")
                            append("置信度：").append(line.optString("confidence"))
                            append("  坐标：").append(line.optJSONArray("points")).append("\n")
                        }
                    } else append(result)
                }
                mainHandler.post {
                    loading = false
                    if (disposed || reviewDialog !== review || !review.isShowing) {
                        bitmap?.recycle()
                    } else {
                        image.setImageDrawable(null)
                        displayed?.recycle()
                        recordCount = selected
                        index = actual
                        displayed = bitmap
                        image.setImageBitmap(bitmap)
                        status.text = description
                    }
                }
            }
        }
        val controls = horizontal(context)
        controls.addView(filledAction(context, "上一条", pale = true) {
            if (!loading && index > 0) { index--; render() }
        }, LinearLayout.LayoutParams(0, context.dp(44), 1f))
        controls.addView(filledAction(context, "下一条", pale = true) {
            if (!loading && index + 1 < recordCount) { index++; render() }
        }, LinearLayout.LayoutParams(0, context.dp(44), 1f))
        root.addView(controls)
        review.setOnDismissListener {
            image.setImageDrawable(null)
            displayed?.recycle()
            displayed = null
            if (reviewDialog === review) reviewDialog = null
        }
        render()
    }

    private fun showTest() {
        if (disposed) return
        testGeneration++
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 图片识别") { closeTest() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(
            label(context, "选择图片后立即通过已安装 OCR 插件识别。", 12f, UiColors.muted),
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
        testStatus = label(context, "识别图片与结果纳入本地运行日志。", 12f, UiColors.muted)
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
        beginImageSelection()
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
                } catch (failure: Throwable) {
                    bitmap.recycle()
                    throw failure
                }
            }
            if (!mainHandler.post {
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
            }) decoded.getOrNull()?.let { (bitmap, preview) -> bitmap.recycle(); preview.recycle() }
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
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 插件操作") { closePluginActions() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        val title = label(context, "Freedom OCR", 14f, UiColors.forest, true)
        val status = label(context, "", 12f, UiColors.muted)
        pluginActionStatus = status
        root.addView(title, LinearLayout.LayoutParams(-1, context.dp(32)))
        status.minHeight = context.dp(72)
        root.addView(status, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        var installAction: String? = null
        val installButton = filledAction(context, "", pale = true) {
            if (!installDownloading) installAction?.let { action ->
                confirmPluginAction(action) { startPluginInstall() }
            }
        }
        val uninstallButton = filledAction(context, "卸载插件", pale = true) {
            if (!installDownloading) confirmPluginAction("卸载 OCR 插件") { requestPluginUninstall() }
        }
        val identityNote = label(context, "安装身份未通过核验；如需卸载，请使用 Android 系统应用设置。", 11f, UiColors.muted)
        listOf(installButton, uninstallButton).forEach {
            root.addView(it, LinearLayout.LayoutParams(-1, context.dp(48)).apply { bottomMargin = context.dp(8) })
        }
        root.addView(identityNote, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(
            filledAction(context, "刷新", pale = true) { refreshManager(loadCatalog = true) },
            LinearLayout.LayoutParams(-1, context.dp(48)).apply { bottomMargin = context.dp(8) }
        )
        root.addView(
            filledAction(context, "关闭", pale = false) { closePluginActions() },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )

        renderPluginActionFields = { snapshot ->
            val release = snapshot?.release
            val installedVersion = snapshot?.installedVersionCode
            status.text = buildString {
                when {
                    snapshot == null -> append("正在读取本机状态…")
                    installedVersion != null -> append("已安装 versionCode=$installedVersion · ${ocrConnectionStatusText(snapshot.connectionStatus)}")
                    else -> append("当前未发现已安装插件。")
                }
                if (release != null) append("\n发行目录版本 ${release.versionName} (${release.versionCode})")
                else catalogNote(snapshot)?.let { append("\n$it") }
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

    private fun startPluginInstall() {
        if (disposed || installDownloading) return
        installDownloading = true
        pluginActionStatus?.text = "正在通过 HTTPS 发行目录下载并校验插件…"
        val dialogAtStart = pluginActionsDialog
        networkWorker.submit {
            val result = runCatching { installer.downloadPluginApk(MAIN_PLUGIN_PACKAGE) }
            if (!mainHandler.post {
                installDownloading = false
                val apk = result.getOrNull()
                if (disposed ||
                    dialogAtStart !== pluginActionsDialog ||
                    dialogAtStart?.isShowing != true ||
                    activity.isFinishing ||
                    activity.isDestroyed
                ) {
                    apk?.file?.delete()
                    return@post
                }
                if (apk != null) {
                    val action = runCatching {
                        onSystemInstall(apk.file) { installer.requestSystemInstall(activity, apk, INSTALL_REQUEST_CODE) }
                    }
                    // Ownership moves to the Activity only if Android's installer was opened.
                    if (action.getOrNull() !is OcrPluginInstallAction.InstallerOpened) apk.file.delete()
                    pluginActionStatus?.text = action.fold(onSuccess = {
                        when (it) {
                            is OcrPluginInstallAction.InstallerOpened -> "已打开 Android 安装确认界面；返回后将刷新，不能据此确认安装成功。"
                            OcrPluginInstallAction.UnknownSourcesPermissionRequired -> "Android 要求先在系统设置中允许本应用请求安装；返回后可再次下载并确认安装。"
                        }
                    }, onFailure = { it.message ?: it.javaClass.simpleName })
                } else {
                    val failure = requireNotNull(result.exceptionOrNull())
                    pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
                }
            }) result.getOrNull()?.file?.delete()
        }
    }

    private fun requestPluginUninstall() {
        try {
            require(manager.canUninstallPlugin(MAIN_PLUGIN_PACKAGE)) { "安装身份已变化，请刷新或使用系统设置" }
            activity.startActivityForResult(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$MAIN_PLUGIN_PACKAGE")),
                UNINSTALL_REQUEST_CODE,
            )
            pluginActionStatus?.text = "已打开 Android 卸载确认界面；返回后将刷新。"
        } catch (failure: Exception) {
            pluginActionStatus?.text = failure.message ?: failure.javaClass.simpleName
        }
    }

    fun onHostResumed() {
        if (disposed) return
        if (managerView?.isAttachedToWindow == true &&
            testDialog?.isShowing != true && reviewDialog?.isShowing != true
        ) {
            refreshManager(loadCatalog = false)
        }
    }

    fun onSystemPackageResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != INSTALL_REQUEST_CODE && requestCode != UNINSTALL_REQUEST_CODE) return
        if (requestCode == INSTALL_REQUEST_CODE) {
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
        managerGeneration++
        pendingManagerRefresh = null
        connectionSubscription?.close()
        connectionSubscription = null
        pluginDetail = null
        closeTest(openManager = false)
        closePluginActions()
        reviewDialog?.dismiss()
        managerView = null
        reviewDialog = null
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


private const val MAIN_PLUGIN_PACKAGE = "com.freedom.ocr.plugin"
internal const val INSTALL_REQUEST_CODE = 7303
private const val UNINSTALL_REQUEST_CODE = 7304
private const val MAX_DISPLAYED_LINES = 200
private const val MAX_DISPLAYED_POINTS = 16
private const val MAX_DISPLAYED_TEXT_CHARS = 2_048
