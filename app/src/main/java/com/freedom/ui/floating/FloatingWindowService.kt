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
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.runtimelog.RuntimeLog
import android.widget.TextView
import com.freedom.ui.components.dp
import com.freedom.ui.components.runButtonBackground
import kotlin.math.hypot
import kotlin.math.roundToInt

/** User-enabled floating presentation and explicit return to the home screen. */
class FloatingWindowService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    private lateinit var appOps: AppOpsManager
    private var launcher: FrameLayout? = null
    private var image: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private var capsule: View? = null
    private val clicks = FloatingClickPair()
    private var animation: ValueAnimator? = null
    private var screen = Point()
    private var right = true
    private var tucked = false
    private var comparisonHidden = false
    private var comparisonVisible = false
    private var pressed = false
    private var dragged = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private val width by lazy { dp(56) }
    private val rowHeight by lazy { dp(32) }
    private val height by lazy { rowHeight * 2 }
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
            .setContentText("T08自主遍历：长按遍历测隐藏窗；长按存树保留窗")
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
            contentDescription = "长按启动原有业务遍历测试，双击返回桌面；下方存树"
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
        holder.addView(icon, FrameLayout.LayoutParams(-1, rowHeight, Gravity.TOP))
        holder.addView(TextView(this).apply {
            text = "遍历测"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(-1, rowHeight, Gravity.TOP))
        val save = TextView(this).apply {
            text = "存树"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            contentDescription = "单击保存节点树，长按启动保留悬浮窗的业务遍历测试"
            setOnClickListener { saveCurrentNodes() }
            setOnLongClickListener {
                startInputComparison(keepVisible = true)
                true
            }
        }
        holder.addView(save, FrameLayout.LayoutParams(-1, rowHeight, Gravity.BOTTOM))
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
        holder.setOnLongClickListener {
            startInputComparison()
            true
        }
        holder.setOnTouchListener { view, event -> handleTouch(view, event) }
        windows.addView(holder, layout)
        launcher = holder
        capsule = surface
        image = icon
        params = layout
    }

    private fun onEffectiveClick(now: Long) {
        if (!clicks.click(now)) return
        // Explicit user action only; do not inject a gesture or use the business navigation path.
        val failure = floatingPlatformFailure {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (failure != null) {
            Toast.makeText(this, "无法返回桌面", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveCurrentNodes() {
        FreedomAccessibilityService.requestNodeSnapshot { saved ->
            main.post {
                if (active === this)
                    Toast.makeText(this, if (saved) "节点树已保存，可随日志导出" else "节点树保存失败，请查看日志",
                        Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** The original hidden-window test remains available; capture mode keeps this window available. */
    private fun startInputComparison(keepVisible: Boolean = false) {
        if (comparisonHidden || comparisonVisible) return
        if (!FreedomAccessibilityService.isConnected ||
            FreedomAccessibilityService.targetPackage != FreedomAccessibilityService.DEFAULT_TARGET) {
            Toast.makeText(this, "请连接无障碍服务并选择陌陌", Toast.LENGTH_SHORT).show()
            return
        }
        val view = launcher ?: return
        val layout = params ?: return
        clicks.reset()
        main.removeCallbacks(idle)
        animation?.cancel()
        animation = null
        if (keepVisible) {
            comparisonVisible = true
            tucked = false
            capsule?.alpha = EXPANDED_BACKGROUND_ALPHA
            applyPosition(floatingEdgeX(screen.x, width, 0, right), layout.y, width)
        } else {
            val failure = floatingPlatformFailure { windows.removeViewImmediate(view) }
            if (failure != null) {
                Toast.makeText(this, "悬浮窗移除失败，未启动测试", Toast.LENGTH_SHORT).show()
                return
            }
            comparisonHidden = true
        }
        RuntimeLog.normal("输入对照测试", "启动方式", if (keepVisible) "OVERLAY_VISIBLE" else "OVERLAY_HIDDEN")
        val accepted = FreedomAccessibilityService.requestInputComparison { admitted ->
            main.post {
                if (active === this && launcher === view) {
                    if (comparisonHidden) restoreComparisonWindow(view, layout)
                    comparisonVisible = false
                    scheduleIdle()
                    if (!admitted)
                        Toast.makeText(this, "未识别到有效私聊或招呼列表", Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (!accepted) {
            if (comparisonHidden) restoreComparisonWindow(view, layout)
            comparisonVisible = false
            scheduleIdle()
            Toast.makeText(this, "测试未启动：服务未就绪或已有测试", Toast.LENGTH_SHORT).show()
        }
    }

    private fun restoreComparisonWindow(view: View, layout: WindowManager.LayoutParams) {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val failure = floatingPlatformFailure { windows.addView(view, layout) }
        if (failure != null) {
            stopSelf()
            Toast.makeText(this, "悬浮窗恢复失败，请重新开启", Toast.LENGTH_SHORT).show()
            return
        }
        comparisonHidden = false
        scheduleIdle()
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
                    if (event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout())
                        view.performLongClick()
                    else view.performClick()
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
        if (comparisonHidden) return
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
        if (!comparisonHidden && !comparisonVisible && !pressed && !tucked && launcher != null) main.postDelayed(idle, IDLE_MS)
    }

    private fun removeWindow(view: View) {
        // Relinquish local interaction even when the system cannot confirm removal.
        view.setOnClickListener(null)
        view.setOnLongClickListener(null)
        view.setOnTouchListener(null)
        view.isClickable = false
        view.isFocusable = false
        view.visibility = View.GONE
        val failure = if (comparisonHidden) null else floatingPlatformFailure { windows.removeViewImmediate(view) }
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
