package com.freedom.adapters.accessibility.android

import android.animation.ValueAnimator
import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.SurfaceControl
import android.media.ImageReader
import android.hardware.HardwareBuffer
import android.graphics.PorterDuff
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GesturePoint
import com.freedom.core.accessibility.gesture.GestureCommand
import com.freedom.core.accessibility.gesture.GestureKind
import com.freedom.runtimelog.RuntimeLog

/**
 * Non-interactive visualization for the exact coordinate path submitted to dispatchGesture().
 * The visual window is an ACCESSIBILITY_OVERLAY and does not require SYSTEM_ALERT_WINDOW.
 */
internal class GestureTrailOverlay {
    private val SWIPE_HOLD_AFTER_COMPLETE_MS = 650L
    private val CANCEL_HOLD_MS = 420L

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var windowManager: WindowManager? = null
    private var trailView: TrailView? = null
    private var attached = false
    private var probeControl: SurfaceControl? = null
    private var probeReader: ImageReader? = null
    private val clearDrawingRunnable = Runnable { isolate("clear_drawing") { trailView?.clearDrawing() } }

    fun showGesture(context: Context, command: GestureCommand) {
        runOnMain {
            val reason = runCatching {
                val renderedStrokes = commandStrokes(command)
                    ?: return@runCatching "visualization_path_unavailable"
                val view = ensureAttached(context)
                    ?: return@runCatching "visualization_overlay_unavailable"
                mainHandler.removeCallbacks(clearDrawingRunnable)
                view.showCommand(command, renderedStrokes)
                null
            }.getOrElse { "visualization_failed: ${it.javaClass.simpleName}" }
            if (reason != null) {
                reportFault(command.description, reason)
            }
        }
    }

    fun completeGesture(commandId: String) {
        runOnMain {
            val view = trailView ?: return@runOnMain
            if (!view.finishCommand(commandId)) return@runOnMain
            mainHandler.removeCallbacks(clearDrawingRunnable)
            mainHandler.postDelayed(clearDrawingRunnable, SWIPE_HOLD_AFTER_COMPLETE_MS)
        }
    }

    fun cancelGesture(commandId: String) {
        runOnMain {
            val view = trailView ?: return@runOnMain
            if (!view.cancelCommand(commandId)) return@runOnMain
            mainHandler.removeCallbacks(clearDrawingRunnable)
            mainHandler.postDelayed(clearDrawingRunnable, CANCEL_HOLD_MS)
        }
    }

    fun rejectGesture(
        commandId: String,
        reason: String
    ) {
        showCommandResult(commandId, "未执行：${reason.take(36)}", CANCEL_HOLD_MS)
    }

    fun failGesture(
        commandId: String,
        reason: String
    ) {
        showCommandResult(commandId, "执行失败：${reason.take(36)}", CANCEL_HOLD_MS)
    }

    private fun showCommandResult(
        commandId: String,
        label: String,
        holdMs: Long
    ) {
        runOnMain {
            val view = trailView ?: return@runOnMain
            if (!view.showCommandResult(commandId, label)) return@runOnMain
            mainHandler.removeCallbacks(clearDrawingRunnable)
            mainHandler.postDelayed(clearDrawingRunnable, holdMs)
        }
    }

    fun clear() {
        closed = true
        mainHandler.removeCallbacksAndMessages(null)
        post("clear") { removeOnMainThread() }
    }

    private fun commandStrokes(command: GestureCommand): List<RenderedStroke>? {
        val specs = buildList {
            add(command.gesture.commands to (command.gesture.startDelayMs to command.gesture.durationMs))
            command.gesture.additionalStrokes.forEach { stroke ->
                add(stroke.commands to (stroke.startDelayMs to stroke.durationMs))
            }
        }
        val rendered = specs.map { (commands, timing) ->
            val path = AndroidGesturePathFactory.create(commands) ?: return null
            RenderedStroke(
                path = path,
                startDelayMs = timing.first,
                durationMs = timing.second,
                startPoint = commands
                    .firstOrNull { it is GesturePathCommand.MoveTo }
                    ?.let { (it as GesturePathCommand.MoveTo).point },
                endPoint = commands.lastOrNull()?.let(::endPointOf)
            )
        }
        return rendered.takeIf { it.isNotEmpty() }
    }

    private fun endPointOf(command: GesturePathCommand): GesturePoint =
        when (command) {
            is GesturePathCommand.MoveTo -> command.point
            is GesturePathCommand.LineTo -> command.point
            is GesturePathCommand.CubicTo -> command.end
        }

    private fun ensureAttached(context: Context): TrailView? {
        if (Build.VERSION.SDK_INT >= 34) return ensureSurfaceAttached(context)
        if (attached && trailView?.isAttachedToWindow == true) return trailView
        if (attached) removeOnMainThread()
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        val view = TrailView(context)
        val params = WindowManager
            .LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                setTitle("FRDM physical gesture visualization")
                gravity = Gravity.TOP or Gravity.START
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

        return try {
            manager.addView(view, params)
            windowManager = manager
            trailView = view
            attached = true
            view
        } catch (failure: Exception) {
            windowManager = null
            trailView = null
            attached = false
            // A missing display permission/token remains a condition failure; preserve
            // unexpected attachment exceptions for the existing action result.
            if (failure is SecurityException || failure is WindowManager.BadTokenException) null
            else throw failure
        }
    }

    @android.annotation.TargetApi(34)
    @Suppress("DEPRECATION")
    private fun ensureSurfaceAttached(context: Context): TrailView? {
        if (probeControl != null) return trailView
        val service = context as? AccessibilityService ?: return null
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        val display = manager.defaultDisplay
        val metrics = android.util.DisplayMetrics()
        display.getRealMetrics(metrics)
        val view = TrailView(context)
        view.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        val control = SurfaceControl.Builder()
            .setName("FRDM pure drawing probe")
            .setBufferSize(160, 160)
            .setFormat(PixelFormat.RGBA_8888)
            .setOpaque(false)
            .build()
        try {
            reportExperimentWindows(service, "before_surface_attach")
            val reader = ImageReader.newInstance(
                160, 160, PixelFormat.RGBA_8888, 2,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_COMPOSER_OVERLAY
            )
            probeReader = reader
            probeControl = control
            trailView = view
            reader.setOnImageAvailableListener({ source ->
                isolate("probe_frame") {
                    val image = source.acquireNextImage() ?: return@isolate
                    if (closed || probeControl !== control) {
                        image.close()
                        return@isolate
                    }
                    try {
                        val buffer = image.hardwareBuffer ?: error("probe_buffer_unavailable")
                        image.fence.use { fence ->
                            SurfaceControl.Transaction().use { transaction ->
                                transaction.setBuffer(control, buffer, fence) { releaseFence ->
                                    releaseFence.use {
                                        try { image.setFence(it) } finally { image.close() }
                                    }
                                }.show(control).apply()
                            }
                        }
                        reportExperimentWindows(service, "probe_buffer_submitted")
                    } catch (failure: Exception) {
                        image.close()
                        throw failure
                    }
                }
            }, mainHandler)
            service.attachAccessibilityOverlayToDisplay(display.displayId, control)
            reportExperimentWindows(service, "surface_attach_requested")
            val canvas = reader.surface.lockCanvas(null)
            try {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.CYAN
                    style = Paint.Style.STROKE
                    strokeWidth = 5f
                }
                canvas.drawCircle(80f, 80f, 30f, paint)
            } finally {
                reader.surface.unlockCanvasAndPost(canvas)
            }
            return view
        } catch (failure: Exception) {
            removeOnMainThread()
            runCatching { control.release() }
            throw failure
        }
    }

    @Suppress("DEPRECATION")
    private fun reportExperimentWindows(service: AccessibilityService, stage: String) {
        runCatching {
            val windows = service.windows
            try {
                val facts = windows.joinToString(";") { w ->
                    "id=${w.id},type=${w.type},active=${w.isActive},focused=${w.isFocused}"
                }
                RuntimeLog.normal("SurfaceControl实验", stage, facts)
            } finally {
                windows.forEach { it.recycle() }
            }
        }
    }

    private fun removeOnMainThread() {
        if (Build.VERSION.SDK_INT >= 34 && probeControl != null) {
            trailView?.stopAnimation()
            val control = probeControl
            probeControl = null
            trailView = null
            if (control != null) {
                runCatching {
                    SurfaceControl.Transaction().use {
                        it.setBuffer(control, null).reparent(control, null).apply()
                    }
                }
                runCatching { control.release() }
            }
            runCatching { probeReader?.close() }
            probeReader = null
            return
        }
        val view = trailView
        val manager = windowManager
        val wasAttached = attached
        attached = false
        trailView = null
        windowManager = null
        view?.stopAnimation()
        if (wasAttached && view != null && manager != null) {
            try {
                manager.removeViewImmediate(view)
            } catch (_: IllegalArgumentException) {
                // The system already detached the view.
            } catch (_: WindowManager.BadTokenException) {
                // The overlay token is no longer valid.
            } catch (_: Exception) {
                // A transient WindowManager failure must not interrupt accessibility work.
            }
        }
    }

    private fun runOnMain(action: () -> Unit) {
        if (!closed) post("update") { if (!closed) action() }
    }

    private fun post(operation: String, action: () -> Unit) {
        if (!mainHandler.post { isolate(operation, action) }) {
            reportFault(operation, "visualization_post_rejected")
        }
    }

    private fun isolate(operation: String, action: () -> Unit) {
        runCatching(action).onFailure {
            reportFault(operation, "visualization_failed: ${it.javaClass.simpleName}")
        }
    }

    private fun reportFault(operation: String, reason: String) {
        runCatching { RuntimeLog.fault("轨迹可视化", operation, reason) }
    }

    private data class RenderedStroke(
        val path: Path,
        val startDelayMs: Long,
        val durationMs: Long,
        val startPoint: GesturePoint?,
        val endPoint: GesturePoint?
    )

    private class TrailView(
        context: Context
    ) : View(context) {
        private enum class Mode { NONE, COMMAND }

        private val density = context.resources.displayMetrics.density
            .coerceAtLeast(1f)
        private val fullPathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x6652B8FF
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF32D6FF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFB74D.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
        }
        private val clickRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF7043.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }
        private val clickFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFF7043.toInt()
            style = Paint.Style.FILL
        }
        private val statusBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6212938.toInt()
            style = Paint.Style.FILL
        }
        private val statusTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14f * density
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        private val progressPath = Path()
        private var mode = Mode.NONE
        private var renderedStrokes: List<RenderedStroke> = emptyList()
        private var commandId: String? = null
        private var commandKind: GestureKind = GestureKind.CUSTOM
        private var commandElapsedMs = 0L
        private var commandTotalDurationMs = 1L
        private var commandAnimator: ValueAnimator? = null
        private var statusLabel = ""

        init {
            isClickable = false
            isFocusable = false
            // Expose only a fixed identity; the WindowManager overlay remains non-touchable.
            // The final window guard must be able to verify its actual root and owner.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = "FRDM physical gesture visualization"
        }

        fun showCommand(
            command: GestureCommand,
            strokes: List<RenderedStroke>
        ) {
            stopAnimation()
            mode = Mode.COMMAND
            commandId = command.id
            commandKind = command.kind
            renderedStrokes = strokes
            commandElapsedMs = 0L
            commandTotalDurationMs = command.plannedDurationMs.coerceAtLeast(1L)
            val first = strokes.first().startPoint
            val last = strokes.last().endPoint
            statusLabel = buildString {
                append(kindLabel(command.kind))
                if (first != null) {
                    append("  ").append(first.x.toInt()).append(',').append(first.y.toInt())
                }
                if (last != null && last != first) {
                    append(" → ").append(last.x.toInt()).append(',').append(last.y.toInt())
                }
                append("  执行中")
            }
            invalidate()
            commandAnimator = ValueAnimator.ofInt(0, commandTotalDurationMs.toInt()).apply {
                duration = commandTotalDurationMs
                interpolator = LinearInterpolator()
                addUpdateListener {
                    commandElapsedMs = (it.animatedValue as Int).toLong()
                    invalidate()
                }
                start()
            }
        }

        fun finishCommand(id: String): Boolean {
            if (commandId != id || mode != Mode.COMMAND) return false
            commandAnimator?.cancel()
            commandAnimator = null
            commandElapsedMs = commandTotalDurationMs
            statusLabel = statusLabel.replace("执行中", "已完成")
            invalidate()
            return true
        }

        fun cancelCommand(id: String): Boolean {
            if (commandId != id || mode != Mode.COMMAND) return false
            commandAnimator?.cancel()
            commandAnimator = null
            statusLabel = statusLabel.replace("执行中", "已中断")
            invalidate()
            return true
        }

        fun showCommandResult(
            id: String,
            label: String
        ): Boolean {
            if (commandId != id || mode != Mode.COMMAND) return false
            commandAnimator?.cancel()
            commandAnimator = null
            statusLabel = label
            invalidate()
            return true
        }

        fun setStatus(label: String) {
            statusLabel = label
            invalidate()
        }

        fun clearDrawing() {
            stopAnimation()
            mode = Mode.NONE
            commandId = null
            renderedStrokes = emptyList()
            commandElapsedMs = 0L
            commandTotalDurationMs = 1L
            statusLabel = ""
            progressPath.reset()
            invalidate()
        }

        fun stopAnimation() {
            commandAnimator?.cancel()
            commandAnimator = null
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (mode == Mode.NONE) return
            val screenLocation = IntArray(2)
            getLocationOnScreen(screenLocation)
            canvas.save()
            canvas.translate(-screenLocation[0].toFloat(), -screenLocation[1].toFloat())
            when (mode) {
                Mode.NONE -> Unit
                Mode.COMMAND -> drawCommand(canvas)
            }
            if (statusLabel.isNotBlank()) drawStatus(canvas, statusLabel)
            canvas.restore()
        }

        private fun drawCommand(canvas: Canvas) {
            renderedStrokes.forEach { stroke ->
                val elapsedFromStart = commandElapsedMs - stroke.startDelayMs
                val active = elapsedFromStart >= 0L && elapsedFromStart <= stroke.durationMs
                val localElapsed = elapsedFromStart.coerceIn(0L, stroke.durationMs)
                val fraction = (localElapsed.toFloat() / stroke.durationMs.toFloat()).coerceIn(0f, 1f)
                if (commandKind == GestureKind.TAP ||
                    commandKind == GestureKind.DOUBLE_TAP ||
                    commandKind == GestureKind.LONG_PRESS
                ) {
                    drawCommandTap(canvas, stroke, fraction, active)
                    return@forEach
                }
                canvas.drawPath(stroke.path, fullPathPaint)
                val measure = PathMeasure(stroke.path, false)
                val length = measure.length
                val start = FloatArray(2)
                val end = FloatArray(2)
                if (length > 0f && measure.getPosTan(0f, start, null) && measure.getPosTan(length, end, null)) {
                    progressPath.reset()
                    val stopDistance = length * fraction
                    if (stopDistance > 0f) {
                        measure.getSegment(0f, stopDistance, progressPath, true)
                        canvas.drawPath(progressPath, progressPaint)
                    }
                    markerPaint.color = 0xFF69F0AE.toInt()
                    canvas.drawCircle(start[0], start[1], 6f * density, markerPaint)
                    markerPaint.color = 0xFFFF8A65.toInt()
                    canvas.drawCircle(end[0], end[1], 6f * density, markerPaint)
                    if (active) {
                        val current = FloatArray(2)
                        val tangent = FloatArray(2)
                        if (measure.getPosTan(stopDistance, current, tangent)) {
                            markerPaint.color = Color.WHITE
                            canvas.drawCircle(current[0], current[1], 8f * density, markerPaint)
                            markerPaint.color = 0xFF00B8D4.toInt()
                            canvas.drawCircle(current[0], current[1], 5f * density, markerPaint)
                            if (stopDistance > length * 0.05f) drawDirectionArrow(canvas, current, tangent)
                        }
                    }
                } else {
                    val point = stroke.startPoint ?: return@forEach
                    markerPaint.color = 0xFFFF7043.toInt()
                    canvas.drawCircle(point.x, point.y, (7f + 8f * fraction) * density, markerPaint)
                    clickRingPaint.alpha = ((1f - fraction) * 230f).toInt().coerceIn(0, 230)
                    canvas.drawCircle(point.x, point.y, (14f + 20f * fraction) * density, clickRingPaint)
                }
            }
        }

        private fun drawCommandTap(
            canvas: Canvas,
            stroke: RenderedStroke,
            fraction: Float,
            active: Boolean
        ) {
            val point = stroke.startPoint ?: return
            val pulse = if (active) fraction else 1f
            clickRingPaint.alpha = if (active) ((1f - pulse) * 230f).toInt().coerceIn(0, 230) else 100
            canvas.drawCircle(point.x, point.y, (10f + pulse * 22f) * density, clickRingPaint)
            clickFillPaint.alpha = if (active) 225 else 150
            canvas.drawCircle(point.x, point.y, 5.5f * density, clickFillPaint)
            drawCrosshair(canvas, point.x, point.y)
            if (commandKind == GestureKind.LONG_PRESS && active) {
                val radius = (15f + fraction * 10f) * density
                canvas.drawCircle(point.x, point.y, radius, outlinePaint)
            }
        }

        private fun drawDirectionArrow(
            canvas: Canvas,
            point: FloatArray,
            tangent: FloatArray
        ) {
            val magnitude = kotlin.math.sqrt(tangent[0] * tangent[0] + tangent[1] * tangent[1])
            if (magnitude <= 0.001f) return
            val ux = tangent[0] / magnitude
            val uy = tangent[1] / magnitude
            val size = 11f * density
            val backX = point[0] - ux * size
            val backY = point[1] - uy * size
            val wing = 5f * density
            val leftX = backX - uy * wing
            val leftY = backY + ux * wing
            val rightX = backX + uy * wing
            val rightY = backY - ux * wing
            canvas.drawLine(point[0], point[1], leftX, leftY, progressPaint)
            canvas.drawLine(point[0], point[1], rightX, rightY, progressPaint)
        }

        private fun drawCrosshair(
            canvas: Canvas,
            x: Float,
            y: Float
        ) {
            val cross = 13f * density
            clickRingPaint.alpha = 255
            canvas.drawLine(x - cross, y, x - 6f * density, y, clickRingPaint)
            canvas.drawLine(x + 6f * density, y, x + cross, y, clickRingPaint)
            canvas.drawLine(x, y - cross, x, y - 6f * density, clickRingPaint)
            canvas.drawLine(x, y + 6f * density, x, y + cross, clickRingPaint)
        }

        private fun drawStatus(
            canvas: Canvas,
            label: String
        ) {
            val paddingX = 12f * density
            val paddingY = 8f * density
            val maxWidth = (width - 24f * density).coerceAtLeast(80f * density)
            val text = ellipsize(label, maxWidth - paddingX * 2f)
            val textWidth = statusTextPaint.measureText(text)
            val boxWidth = (textWidth + paddingX * 2f).coerceAtMost(maxWidth)
            val boxHeight = statusTextPaint.textSize + paddingY * 2f
            val left = 12f * density
            val top = 28f * density
            val rect = RectF(left, top, left + boxWidth, top + boxHeight)
            canvas.drawRoundRect(rect, 9f * density, 9f * density, statusBackgroundPaint)
            canvas.drawText(text, left + paddingX, top + paddingY + statusTextPaint.textSize * 0.82f, statusTextPaint)
        }

        private fun ellipsize(
            text: String,
            maxWidth: Float
        ): String {
            if (statusTextPaint.measureText(text) <= maxWidth) return text
            var result = text
            while (result.isNotEmpty() && statusTextPaint.measureText("$result…") > maxWidth) {
                result = result.dropLast(1)
            }
            return "$result…"
        }

        private fun kindLabel(kind: GestureKind): String =
            when (kind) {
                GestureKind.TAP -> "点击"
                GestureKind.DOUBLE_TAP -> "双击"
                GestureKind.LONG_PRESS -> "长按"
                GestureKind.SWIPE -> "滑动"
                GestureKind.DRAG -> "拖动"
                GestureKind.CUSTOM -> "手势"
                GestureKind.EDGE_BACK -> "边缘返回"
            }
    }
}
