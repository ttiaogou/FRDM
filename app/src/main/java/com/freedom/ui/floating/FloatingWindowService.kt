package com.freedom.ui.floating

import android.animation.ValueAnimator
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import com.freedom.FreedomApplication
import com.freedom.R
import com.freedom.ui.components.dp
import com.freedom.ui.components.runButtonBackground
import com.freedom.ui.components.RunVisual
import com.freedom.ui.components.renderRunVisual
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot
import kotlin.math.roundToInt

/** User-enabled run presentation and explicit stop; never owns business operation rights. */
class FloatingWindowService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    private lateinit var appOps: AppOpsManager
    private var launcher: FrameLayout? = null
    private var image: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private var capsule: View? = null
    private val clicks = FloatingClickPair()
    private var displayedVisual: FloatingPresentation? = null
    private var animation: ValueAnimator? = null
    private var screen = Point()
    private var right = true
    private var tucked = false
    private var pressed = false
    private var dragged = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private val width by lazy { dp(56) }
    private val height by lazy { dp(32) }
    private val hiddenWidth by lazy { floatingHiddenWidth(width, dp(28)) }
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private val idle = Runnable {
        if (!pressed && launcher != null) dock(true)
    }
    private val refreshPosted = AtomicBoolean()
    private val refresh = Runnable {
        refreshPosted.set(false)
        if (launcher != null) refreshIndicator()
    }

    private fun requestRefresh() {
        if (refreshPosted.compareAndSet(false, true)) main.post(refresh)
    }
    private val permissionChanged = AppOpsManager.OnOpChangedListener { op, pkg ->
        if (active === this && op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && pkg == packageName) {
            main.post {
                if (active === this && !Settings.canDrawOverlays(this)) {
                    report("permission.revoked", false, "OVERLAY_PERMISSION_REVOKED")
                    stopSelf()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windows = getSystemService(WINDOW_SERVICE) as WindowManager
        appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (launcher != null && Settings.canDrawOverlays(this)) return START_STICKY
        return try {
            startForeground(NOTIFICATION_ID, notification())
            if (!Settings.canDrawOverlays(this)) {
                report("permission.denied", false, "OVERLAY_PERMISSION_REQUIRED")
                stopSelf()
                return START_NOT_STICKY
            }
            attachLauncher()
            active = this
            appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionChanged)
            refreshIndicator()
            stateChanged?.invoke()
            report("window.attached", true, "WINDOW_ADDED")
            scheduleIdle()
            START_STICKY
        } catch (e: RuntimeException) {
            report("window.failed", false, e.javaClass.simpleName)
            stopSelf()
            START_NOT_STICKY
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Freedom 悬浮窗", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, FloatingWindowService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_freedom)
            .setContentTitle("Freedom 悬浮窗")
            .setContentText("悬浮运行按钮已开启")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(R.drawable.ic_freedom, "关闭悬浮窗", stop).build())
            .build()
    }

    private fun readScreen(): Point = Point().also { windows.defaultDisplay.getRealSize(it) }

    private fun windowParams(
        width: Int,
        height: Int,
        x: Int,
        y: Int
    ) = WindowManager
        .LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = x
            this.y = y
        }

    private fun attachLauncher() {
        screen = readScreen()
        val holder = FrameLayout(this).apply {
            clipChildren = true
            isClickable = true
            isFocusable = true
        }
        // Keep the full capsule's rounded ends; clip the part outside the touchable window.
        val surface = View(this).apply {
            background = runButtonBackground(this@FloatingWindowService, 16f)
            alpha = EXPANDED_BACKGROUND_ALPHA
            isDuplicateParentStateEnabled = true
        }
        val icon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        holder.addView(surface, FrameLayout.LayoutParams(width, height, Gravity.LEFT or Gravity.TOP))
        holder.addView(icon, FrameLayout.LayoutParams(-1, -1))
        val layout = windowParams(
            width, height, floatingEdgeX(screen.x, width, 0, true),
            clampY((screen.y * 0.42f).roundToInt())
        )
        holder.setOnClickListener {
            if (tucked) dock(false)
            // Waking from the tucked state is the FIRST effective click, not a separate action.
            onEffectiveClick(SystemClock.uptimeMillis())
            scheduleIdle()
        }
        holder.setOnTouchListener { view, event -> handleTouch(view, event) }
        windows.addView(holder, layout)
        launcher = holder
        capsule = surface
        image = icon
        params = layout
    }

    private fun refreshIndicator() {
        val next = (application as FreedomApplication).floatingPresentation()
        val previous = displayedVisual
        if (previous?.generation != next.generation) clicks.reset()
        displayedVisual = next
        if (previous?.visual == next.visual) return
        image?.renderRunVisual(next.visual)
        launcher?.contentDescription = image?.contentDescription
    }

    private fun onEffectiveClick(now: Long) {
        // A stop/start can arrive before the posted render; a click must not cross runs.
        refreshIndicator()
        if (!(application as FreedomApplication).isRunningFromFloating()) {
            clicks.reset()
            return
        }
        if (!clicks.click(now)) return
        if (!(application as FreedomApplication).stopFromFloating()) return
        refreshIndicator()
        stateChanged?.invoke()
        // Explicit user action only; do not inject a gesture or use the business navigation path.
        val failure = floatingPlatformFailure {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (failure != null) {
            report("run.home_failed", false, failure.javaClass.simpleName)
            Toast.makeText(this, "运行已停止，无法返回桌面", Toast.LENGTH_SHORT).show()
        } else {
            report("run.home_requested", true, "USER_DOUBLE_CLICK_STOP")
        }
    }

    private fun clampY(y: Int): Int = floatingClampY(y, screen.y, height, dp(28), dp(36))

    private fun handleTouch(
        view: View,
        event: MotionEvent
    ): Boolean {
        val p = params ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                main.removeCallbacks(idle)
                animation?.cancel()
                pressed = true
                dragged = false
                val waking = tucked || p.width != width ||
                    capsule?.alpha != EXPANDED_BACKGROUND_ALPHA
                if (waking) dock(false)
                view.isPressed = true
                downX = event.rawX
                downY = event.rawY
                originX = if (waking) floatingEdgeX(screen.x, width, 0, right) else p.x
                originY = p.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pressed) return false
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragged && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragged = true
                    animation?.cancel()
                    capsule?.alpha = EXPANDED_BACKGROUND_ALPHA
                    clicks.reset()
                    view.isPressed = false
                }
                if (dragged) {
                    applyPosition(
                        (originX + dx).roundToInt().coerceIn(0, (screen.x - width).coerceAtLeast(0)),
                        clampY((originY + dy).roundToInt()), width
                    )
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressed = false
                view.isPressed = false
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) clicks.reset()
                if (dragged) {
                    right = p.x + width / 2 >= screen.x / 2
                    dock(false)
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    view.performClick()
                }
                dragged = false
                scheduleIdle()
                return true
            }
        }
        return true
    }

    private fun applyPosition(
        x: Int,
        y: Int,
        width: Int
    ) {
        val view = launcher ?: return
        val p = params ?: return
        p.x = x
        p.y = y
        p.width = width
        // Only the background follows the off-screen capsule. The icon is always centered
        // in the actual visible window, without scaling or a fixed offset.
        capsule?.translationX = if (right) 0f else (width - this.width).toFloat()
        try {
            windows.updateViewLayout(view, p)
        } catch (e: RuntimeException) {
            report("window.failed", false, e.javaClass.simpleName)
            animation?.cancel()
            stopSelf()
        }
    }

    private fun dock(hide: Boolean) {
        val p = params ?: return
        animation?.cancel()
        tucked = hide
        val startX = p.x
        val startWidth = p.width
        val startAlpha = capsule?.alpha ?: EXPANDED_BACKGROUND_ALPHA
        val endAlpha = if (hide) TUCKED_BACKGROUND_ALPHA else EXPANDED_BACKGROUND_ALPHA
        val endWidth = if (hide) width - hiddenWidth else width
        val endX = floatingEdgeX(screen.x, width, width - endWidth, right)
        animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_MS
            addUpdateListener { frame ->
                val f = frame.animatedValue as Float
                applyPosition(
                    (startX + (endX - startX) * f).roundToInt(), p.y,
                    (startWidth + (endWidth - startWidth) * f).roundToInt()
                )
                capsule?.alpha = startAlpha + (endAlpha - startAlpha) * f
            }
            start()
        }
    }

    private fun scheduleIdle() {
        main.removeCallbacks(idle)
        if (!pressed && !tucked && launcher != null) main.postDelayed(idle, IDLE_MS)
    }

    private fun removeWindow(view: View) {
        // Relinquish local interaction even when the system cannot confirm removal.
        view.setOnClickListener(null)
        view.setOnTouchListener(null)
        view.isClickable = false
        view.isFocusable = false
        view.visibility = View.GONE
        val failure = floatingPlatformFailure { windows.removeViewImmediate(view) }
        if (failure != null) {
            report("window.remove_failed", false, failure.javaClass.simpleName)
            Toast.makeText(this, "悬浮窗移除未确认", Toast.LENGTH_SHORT).show()
        } else {
            report("window.detached", true, "WINDOW_REMOVED")
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val p = params ?: return
        animation?.cancel()
        clicks.reset()
        val fraction = p.y.toFloat() / screen.y.coerceAtLeast(1)
        screen = readScreen()
        val visibleWidth = if (tucked) width - hiddenWidth else width
        capsule?.alpha = if (tucked) TUCKED_BACKGROUND_ALPHA else EXPANDED_BACKGROUND_ALPHA
        applyPosition(floatingEdgeX(screen.x, width, width - visibleWidth, right),
            clampY((fraction * screen.y).roundToInt()), visibleWidth)
        scheduleIdle()
    }

    override fun onDestroy() {
        if (active === this) active = null
        main.removeCallbacksAndMessages(null)
        animation?.cancel()
        animation = null
        clicks.reset()
        val view = launcher
        launcher = null
        image = null
        capsule = null
        displayedVisual = null
        params = null
        try {
            floatingReleaseResources(
                remove = { view?.let(::removeWindow) },
                unwatch = {
                    val failure = floatingPlatformFailure { appOps.stopWatchingMode(permissionChanged) }
                    if (failure != null) {
                        report("permission.unwatch_failed", false, failure.javaClass.simpleName)
                        Toast.makeText(this, "悬浮窗权限监听解除未确认", Toast.LENGTH_SHORT).show()
                    }
                },
                finish = {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stateChanged?.invoke()
                }
            )
        } finally {
            super.onDestroy()
        }
    }

    private fun report(
        event: String,
        success: Boolean,
        reason: String
    ) {
        (application as FreedomApplication).reportFloating(event, success, reason)
    }

    companion object {
        private const val ACTION_STOP = "com.freedom.floating.STOP"
        private const val CHANNEL = "freedom-floating"
        private const val NOTIFICATION_ID = 7401
        private const val IDLE_MS = 3_000L
        private const val SNAP_MS = 240L
        private const val TUCKED_BACKGROUND_ALPHA = 0.08f
        private const val EXPANDED_BACKGROUND_ALPHA = 0.30f
        @Volatile private var active: FloatingWindowService? = null

        internal fun feedbackChanged() {
            active?.requestRefresh()
        }
        internal var stateChanged: (() -> Unit)? = null

        fun isShowing(context: Context): Boolean = active?.launcher != null && Settings.canDrawOverlays(context)
    }
}

/** One system operation; preserve the actual exception, without retry or inferred success. */
internal fun floatingPlatformFailure(operation: () -> Unit): RuntimeException? =
    try {
        operation()
        null
    } catch (e: RuntimeException) {
        e
    }

/** Independent teardown stages must all be attempted, even if an earlier one throws. */
internal fun floatingReleaseResources(remove: () -> Unit, unwatch: () -> Unit, finish: () -> Unit) {
    try {
        remove()
    } finally {
        try {
            unwatch()
        } finally {
            finish()
        }
    }
}

/** Only the visible part of the button owns touchable window area. */
internal fun floatingHiddenWidth(width: Int, minimumVisible: Int): Int =
    (width * 0.5f).toInt().coerceAtMost((width - minimumVisible).coerceAtLeast(0))

internal fun floatingEdgeX(
    screenWidth: Int,
    size: Int,
    hiddenWidth: Int,
    right: Boolean
): Int = if (right) (screenWidth - (size - hiddenWidth)).coerceAtLeast(0) else 0

internal fun floatingClampY(
    y: Int,
    screenHeight: Int,
    size: Int,
    topInset: Int,
    bottomInset: Int
): Int {
    val last = (screenHeight - size).coerceAtLeast(0)
    val top = topInset.coerceIn(0, last)
    val bottom = (last - bottomInset).coerceIn(top, last)
    return y.coerceIn(top, bottom)
}


/** The same pair survives wake-up; drag/cancel reset it at the actual touch boundary. */
internal class FloatingClickPair {
    private var first: Long? = null

    fun click(now: Long): Boolean {
        if (isPending(now)) {
            reset()
            return true
        }
        first = now
        return false
    }

    fun isPending(now: Long): Boolean = first?.let { now - it in 0L..600L } == true

    fun reset() { first = null }
}


/** Presentation facts only. These identities never grant a runtime lease or action authority. */
internal enum class SourceEventNature { NORMAL, UNKNOWN, ANOMALY, FAULT }

internal data class FloatingFactScope(
    val generation: Long,
    val taskId: String? = null,
    val transactionId: String? = null,
    val actionId: String? = null,
    val requestId: String? = null,
    val connectionGeneration: Long? = null,
    val configurationGeneration: Long? = null
)

internal data class FloatingPresentation(val generation: Long?, val visual: RunVisual)

/** Retains only the current run's visual projection, including when the window is hidden.
 * Ordinary successful facts never clear an unrelated issue. No timers, storage or platform reads.
 */
internal class FloatingRunFeedback {
    private data class Issue(
        val scope: FloatingFactScope,
        val component: String,
        val eventType: String,
        val reason: String?,
        val nature: SourceEventNature,
        val series: String?
    )

    private var generation: Long? = null
    private var latestGeneration = -1L
    private var normal = false
    private var overflow = false
    private val unresolved = LinkedHashSet<Issue>()

    private fun attention() = overflow || unresolved.isNotEmpty()

    @Synchronized fun start(run: Long): Boolean {
        if (run <= latestGeneration) return false
        latestGeneration = run
        generation = run
        normal = false
        overflow = false
        unresolved.clear()
        return true
    }

    @Synchronized fun stop(run: Long): Boolean {
        if (generation != run) return false
        generation = null
        normal = false
        overflow = false
        unresolved.clear()
        return true
    }

    @Synchronized fun consume(
        scope: FloatingFactScope,
        component: String,
        eventType: String,
        reason: String?,
        nature: SourceEventNature,
        normalEvidence: Boolean = false,
        series: String? = null,
        boundary: String? = null
    ): Boolean {
        if (generation != scope.generation) return false
        val wasAttention = attention()
        val wasNormal = normal
        when (boundary) {
            "SERIES_RECOVERED" -> if (series != null) unresolved.removeAll {
                it.component == component && it.series == series &&
                    it.scope.taskId == scope.taskId && it.scope.transactionId == scope.transactionId &&
                    it.scope.connectionGeneration == scope.connectionGeneration &&
                    it.scope.configurationGeneration == scope.configurationGeneration
            }
            "TRANSACTION_ENDED" -> if (scope.taskId != null && scope.transactionId != null) unresolved.removeAll {
                it.scope.taskId == scope.taskId && it.scope.transactionId == scope.transactionId
            }
            "ACTION_ENDED" -> if (scope.taskId != null && scope.transactionId != null && scope.actionId != null)
                unresolved.removeAll {
                    it.component == component && it.eventType == "ACTION_RESULT" &&
                        it.scope.taskId == scope.taskId && it.scope.transactionId == scope.transactionId &&
                        it.scope.actionId == scope.actionId
                }
            "ROUND_ENDED" -> if (scope.taskId != null) unresolved.removeAll { it.scope.taskId == scope.taskId }
        }
        if (nature == SourceEventNature.NORMAL) {
            if (normalEvidence) normal = true
        } else {
            val issue = Issue(scope, component, eventType, reason, nature, series)
            if (issue !in unresolved) {
                // Untracked issues must not silently turn the button green on a later closure.
                // If the finite presentation capacity is exhausted, retain attention until stop.
                if (unresolved.size < 128) unresolved.add(issue) else overflow = true
            }
        }
        return wasAttention != attention() || !attention() && wasNormal != normal
    }

    @Synchronized fun presentation(bound: Boolean): FloatingPresentation =
        FloatingPresentation(generation, when {
            attention() -> RunVisual.ATTENTION
            !bound -> RunVisual.DISCONNECTED
            normal -> RunVisual.NORMAL
            else -> RunVisual.CONNECTED
        })
}
