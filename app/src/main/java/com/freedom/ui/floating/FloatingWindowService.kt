package com.freedom.ui.floating

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import com.freedom.MainActivity
import com.freedom.R
import com.freedom.ui.components.dp
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Owns only user-enabled floating shortcuts, not page observation or business operation rights. */
class FloatingWindowService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    private lateinit var appOps: AppOpsManager
    private var launcher: FrameLayout? = null
    private var image: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private val actions = mutableListOf<View>()
    private var animation: ValueAnimator? = null
    private var screen = Point()
    private var right = true
    private var tucked = false
    private var pressed = false
    private var dragged = false
    private var wasTucked = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private val size by lazy { dp(54) }
    private val actionSize by lazy { dp(60) }
    private val radius by lazy { dp(92) }
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private val idle = Runnable {
        if (!pressed && actions.isEmpty() && launcher != null) dock(true)
    }
    private val permissionChanged = AppOpsManager.OnOpChangedListener { op, pkg ->
        if (op == AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW && pkg == packageName) {
            main.post {
                if (!Settings.canDrawOverlays(this)) {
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
            appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionChanged)
            active = this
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
            .setContentText("悬浮快捷按钮正在运行")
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

    private fun circle(
        icon: Int,
        description: String,
        start: Int,
        end: Int,
        diameter: Int,
        padding: Int
    ) = ImageView(this).apply {
        setImageResource(icon)
        contentDescription = description
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(padding, padding, padding, padding)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color(start), color(end))).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1), color(UiColors.floatingOutline))
        }
    }

    private fun attachLauncher() {
        screen = readScreen()
        val holder = FrameLayout(this).apply {
            clipChildren = true
            contentDescription = "Freedom 悬浮快捷按钮"
            isClickable = true
        }
        val icon = circle(
            R.drawable.ic_floating_launcher, "Freedom 悬浮快捷按钮",
            UiColors.background, UiColors.floatingSurfaceEnd, size, dp(4)
        )
        icon.alpha = RESTING_ALPHA
        holder.addView(icon, FrameLayout.LayoutParams(size, size, Gravity.LEFT or Gravity.TOP))
        val layout = windowParams(
            size, size, floatingEdgeX(screen.x, size, 0, true),
            clampY((screen.y * 0.42f).roundToInt())
        )
        holder.setOnClickListener {
            if (tucked) {
                tucked = false
                animation?.cancel()
                applyPosition(floatingEdgeX(screen.x, size, 0, right), layout.y, size)
                report("button.revealed", true, "USER_TOUCH")
                scheduleIdle()
            } else if (wasTucked) {
                wasTucked = false
                scheduleIdle()
            } else if (actions.isNotEmpty()) closeMenu()
            else openMenu()
        }
        holder.setOnTouchListener { view, event -> handleTouch(view, event) }
        windows.addView(holder, layout)
        launcher = holder
        image = icon
        params = layout
    }

    private fun clampY(y: Int): Int = floatingClampY(y, screen.y, size, dp(28), dp(36))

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
                wasTucked = tucked
                if (tucked) {
                    tucked = false
                    applyPosition(floatingEdgeX(screen.x, size, 0, right), p.y, size)
                    report("button.revealed", true, "USER_TOUCH")
                }
                image?.alpha = 1f
                downX = event.rawX
                downY = event.rawY
                originX = p.x
                originY = p.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pressed) return false
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragged && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragged = true
                    closeMenu(false)
                }
                if (dragged) {
                    applyPosition(
                        (originX + dx).roundToInt().coerceIn(0, (screen.x - size).coerceAtLeast(0)),
                        clampY((originY + dy).roundToInt()), size
                    )
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pressed = false
                if (dragged) {
                    right = p.x + size / 2 >= screen.x / 2
                    dock(false)
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    view.performClick()
                }
                dragged = false
                image?.alpha = if (actions.isEmpty()) RESTING_ALPHA else 1f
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
        image?.translationX = if (right) 0f else (width - size).toFloat()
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
        val endWidth = if (hide) size - floatingHiddenWidth(size) else size
        val endX = floatingEdgeX(screen.x, size, size - endWidth, right)
        animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_MS
            addUpdateListener { frame ->
                val f = frame.animatedValue as Float
                applyPosition(
                    (startX + (endX - startX) * f).roundToInt(), p.y,
                    (startWidth + (endWidth - startWidth) * f).roundToInt()
                )
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled) return
                    report(
                        if (hide) "button.tucked" else "button.docked", true,
                        if (hide) "IDLE_TIMEOUT" else if (right) "RIGHT_EDGE" else "LEFT_EDGE"
                    )
                }
            })
            start()
        }
    }

    private fun scheduleIdle() {
        main.removeCallbacks(idle)
        if (!pressed && !tucked && actions.isEmpty() && launcher != null) main.postDelayed(idle, IDLE_MS)
    }

    private fun openMenu() {
        val p = params ?: return
        main.removeCallbacks(idle)
        animation?.cancel()
        tucked = false
        right = p.x + size / 2 >= screen.x / 2
        applyPosition(floatingEdgeX(screen.x, size, 0, right), p.y, size)
        try {
            addAction(
                R.drawable.ic_floating_visualizer, "节点检查预览", UiColors.floatingGreenStart,
                UiColors.floatingGreenEnd, -1, ACTION_INSPECT
            )
            addAction(
                R.drawable.ic_floating_export, "采集与导出", UiColors.floatingExportStart,
                UiColors.floatingExportEnd, 1, ACTION_EXPORT
            )
            image?.alpha = 1f
            report("menu.opened", true, "USER_TOUCH")
        } catch (e: RuntimeException) {
            closeMenu()
            report("menu.failed", false, e.javaClass.simpleName)
        }
    }

    private fun addAction(
        icon: Int,
        title: String,
        start: Int,
        end: Int,
        direction: Int,
        action: String
    ) {
        val p = requireNotNull(params)
        val offset = (radius * 0.7071068f).roundToInt()
        val x = (p.x + size / 2 + if (right) -offset else offset) - actionSize / 2
        val y = p.y + size / 2 + direction * offset - actionSize / 2
        val item = circle(icon, title, start, end, actionSize, dp(16))
        item.setOnClickListener {
            closeMenu()
            try {
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .setAction(action)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                report("menu.action", true, if (action == ACTION_EXPORT) "EXPORT" else "INSPECT_PREVIEW")
            } catch (e: RuntimeException) {
                report("menu.failed", false, e.javaClass.simpleName)
                Toast.makeText(this, "无法打开 Freedom 功能界面", Toast.LENGTH_SHORT).show()
            }
        }
        windows.addView(
            item,
            windowParams(
                actionSize, actionSize,
                x.coerceIn(0, (screen.x - actionSize).coerceAtLeast(0)),
                floatingClampY(y, screen.y, actionSize, dp(28), dp(36))
            )
        )
        actions.add(item)
    }

    private fun closeMenu(restartIdle: Boolean = true) {
        val wasOpen = actions.isNotEmpty()
        actions.forEach(::removeWindow)
        actions.clear()
        image?.alpha = RESTING_ALPHA
        if (wasOpen) report("menu.closed", true, "MENU_COLLAPSED")
        if (restartIdle) scheduleIdle()
    }

    private fun removeWindow(view: View) {
        try {
            windows.removeViewImmediate(view)
        } catch (e: RuntimeException) {
            report("window.remove_failed", false, e.javaClass.simpleName)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val p = params ?: return
        animation?.cancel()
        closeMenu(false)
        val fraction = p.y.toFloat() / screen.y.coerceAtLeast(1)
        screen = readScreen()
        val width = if (tucked) size - floatingHiddenWidth(size) else size
        applyPosition(floatingEdgeX(screen.x, size, size - width, right), clampY((fraction * screen.y).roundToInt()), width)
        scheduleIdle()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        animation?.cancel()
        closeMenu(false)
        launcher?.let(::removeWindow)
        launcher = null
        image = null
        params = null
        runCatching { appOps.stopWatchingMode(permissionChanged) }
        if (active === this) active = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stateChanged?.invoke()
        report("window.detached", true, "SERVICE_DESTROYED")
        super.onDestroy()
    }

    private fun report(
        event: String,
        success: Boolean,
        reason: String
    ) {
        (application as FreedomApplication).reportFloating(event, success, reason)
    }

    companion object {
        const val ACTION_EXPORT = "com.freedom.floating.EXPORT"
        const val ACTION_INSPECT = "com.freedom.floating.INSPECT"
        private const val ACTION_STOP = "com.freedom.floating.STOP"
        private const val CHANNEL = "freedom-floating"
        private const val NOTIFICATION_ID = 7401
        private const val IDLE_MS = 3_000L
        private const val SNAP_MS = 240L
        private const val RESTING_ALPHA = 0.34f
        private var active: FloatingWindowService? = null
        internal var stateChanged: (() -> Unit)? = null

        fun isShowing(context: Context): Boolean = active?.launcher != null && Settings.canDrawOverlays(context)
    }
}

/** Only the visible part of the button owns touchable window area. */
internal fun floatingHiddenWidth(size: Int): Int = (size * 0.25f).toInt()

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
