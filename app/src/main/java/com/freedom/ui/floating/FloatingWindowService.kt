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
import com.freedom.R
import com.freedom.MainActivity
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.ui.components.dp
import com.freedom.ui.components.runButtonBackground
import com.freedom.ui.components.renderHostRunControl
import com.freedom.ui.components.toggleRunControl
import kotlin.math.hypot
import kotlin.math.roundToInt

/** User-enabled floating presentation and shared run control. */
class FloatingWindowService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    private lateinit var appOps: AppOpsManager
    private var launcher: FrameLayout? = null
    private var image: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private var capsule: View? = null
    private var captureNotice: View? = null
    private val clicks = FloatingClickPair()
    private var wakeOnly = false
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
    private val permissionChanged = AppOpsManager.OnOpChangedListener { op, pkg ->
        if (active === this && op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && pkg == packageName) {
            main.post {
                if (active === this && !Settings.canDrawOverlays(this)) {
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
                stopSelf()
                return START_NOT_STICKY
            }
            attachLauncher()
            active = this
            appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionChanged)
            stateChanged?.invoke()
            scheduleIdle()
            START_STICKY
        } catch (e: RuntimeException) {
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
            if (tucked) {
                clicks.reset()
                dock(false)
            } else if (clicks.click(SystemClock.uptimeMillis())) {
                val stopping = FreedomAccessibilityService.isRunning
                toggleRunControl(this)
                if (stopping) {
                    val failure = floatingPlatformFailure {
                        startActivity(Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    }
                    if (failure != null) Toast.makeText(this, "无法返回宿主首页", Toast.LENGTH_SHORT).show()
                }
            }
            scheduleIdle()
        }
        holder.setOnTouchListener { view, event -> handleTouch(view, event) }
        windows.addView(holder, layout)
        launcher = holder
        capsule = surface
        image = icon
        icon.renderHostRunControl()
        params = layout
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
                wakeOnly = tucked
                if (wakeOnly) clicks.reset()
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
                    clicks.reset()
                    animation?.cancel()
                    capsule?.alpha = EXPANDED_BACKGROUND_ALPHA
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
                } else if (event.actionMasked == MotionEvent.ACTION_UP && !wakeOnly) {
                    if (event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout() &&
                        hypot((event.rawX - downX).toDouble(), (event.rawY - downY).toDouble()) <= touchSlop) {
                        clicks.reset()
                        val feedback = if (FreedomAccessibilityService.isWechatCaptureRunning) {
                            FreedomAccessibilityService.stopWechatCapture()
                            "微信研究采集已停止"
                        } else if (FreedomAccessibilityService.startWechatCapture()) {
                            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            dock(true)
                            showCaptureNotice()
                            null
                        } else {
                            "无法启动微信研究采集：请确认采集功能已开放、无障碍已连接、陌陌业务已停止且当前为微信"
                        }
                        if (feedback != null) Toast.makeText(this, feedback, Toast.LENGTH_SHORT).show()
                    } else {
                        view.performClick()
                    }
                }
                dragged = false
                wakeOnly = false
                scheduleIdle()
                return true
            }
        }
        return true
    }

    private fun showCaptureNotice() {
        captureNotice?.let(::removeWindow)
        captureNotice = null
        val notice = android.widget.TextView(this).apply {
            text = "正在采集"
            textSize = 16f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xE6333333.toInt())
                cornerRadius = dp(12).toFloat()
            }
        }
        val layout = windowParams(dp(144), dp(48), 0, 0).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(80)
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        try {
            windows.addView(notice, layout)
            captureNotice = notice
            main.postDelayed({
                if (captureNotice === notice) {
                    captureNotice = null
                    removeWindow(notice)
                }
            }, 3_000L)
        } catch (e: RuntimeException) {
            Toast.makeText(this, "正在采集", Toast.LENGTH_LONG).show()
        }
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
            animation?.cancel()
            stopSelf()
        }
    }

    private fun dock(hide: Boolean) {
        val p = params ?: return
        animation?.cancel()
        tucked = hide
        if (hide) clicks.reset()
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
            Toast.makeText(this, "悬浮窗移除未确认", Toast.LENGTH_SHORT).show()
        } else {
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
        captureNotice?.let(::removeWindow)
        captureNotice = null
        animation?.cancel()
        animation = null
        clicks.reset()
        val view = launcher
        launcher = null
        image = null
        capsule = null
        params = null
        try {
            floatingReleaseResources(
                remove = { view?.let(::removeWindow) },
                unwatch = {
                    val failure = floatingPlatformFailure { appOps.stopWatchingMode(permissionChanged) }
                    if (failure != null) {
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

    companion object {
        private const val ACTION_STOP = "com.freedom.floating.STOP"
        private const val CHANNEL = "freedom-floating"
        private const val NOTIFICATION_ID = 7401
        private const val IDLE_MS = 3_000L
        private const val SNAP_MS = 240L
        private const val TUCKED_BACKGROUND_ALPHA = 0.08f
        private const val EXPANDED_BACKGROUND_ALPHA = 0.30f
        @Volatile private var active: FloatingWindowService? = null

        internal var stateChanged: (() -> Unit)? = null

        internal fun refreshRunControl(startFeedback: Boolean) {
            active?.image?.renderHostRunControl(startFeedback)
        }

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

/** Only expanded-button clicks participate in the original 600 ms pair. */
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
