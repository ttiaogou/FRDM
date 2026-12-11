package com.freedom.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.freedom.accessibility.api.AccessibilityAccess
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.ui.components.dp
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color

enum class MenuDestination(val title: String) {
    AI_MODEL("AI 模型配置"),
    CALIBRATION("自动采样路径偏移频率"),
    OCR("OCR 插件管理")
}

class SettingsMenu(
    context: Context,
    floatingEnabled: Boolean,
    private val panelWidth: Int,
    private val onUiEvent: (String, Boolean, String) -> Unit,
    private val onHomeOffset: (Float) -> Unit,
    private val onClosed: (SettingsMenu) -> Unit,
    private val onFloatingChanged: (Boolean) -> Unit,
    private val onDestination: (MenuDestination) -> View,
    private val onLeaveDestination: () -> Unit,
    private val readAiKeyLength: () -> Int,
) : FrameLayout(context) {
    private val cornerRadius = minOf(context.dp(32), panelWidth / 4)
    private val contentWidth = panelWidth - cornerRadius
    private val travel = panelWidth.toFloat()
    private var revealAnimator: ValueAnimator? = null
    private val root = FrameLayout(context)
    private val panelShape = object : View(context) {
        private val outline = Path()
        private val seam = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.color(UiColors.background)
        }
        private val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.color(UiColors.divider)
            style = Paint.Style.STROKE
            strokeWidth = context.dp(1).toFloat()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val radius = minOf(cornerRadius.toFloat(), h / 2f)
            val edge = w - radius
            val bottom = h.toFloat()
            // The two mirrored arcs remain inside the panel's width budget.
            seam.reset()
            seam.moveTo(w.toFloat(), 0f)
            seam.arcTo(RectF(edge, 0f, edge + 2f * radius, 2f * radius), -90f, -90f, false)
            seam.lineTo(edge, bottom - radius)
            seam.arcTo(RectF(edge, bottom - 2f * radius, edge + 2f * radius, bottom), 180f, -90f, false)
            outline.set(seam)
            outline.lineTo(0f, bottom)
            outline.lineTo(0f, 0f)
            outline.close()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawPath(outline, fill)
            canvas.drawPath(seam, divider)
        }
    }
    private val primary = vertical(context)
    private var secondary: View? = null
    var destination: MenuDestination? = null
        private set
    private var switching = false
    private val closeArea = View(context)
    var isClosing = false
        private set
    private val accessibility = AccessibilityAccess.controls(context)
    private val accessibilityToggle = menuSwitch(context, false)
    private val aiStatus = label(context, "", 11f, UiColors.muted)
    private val main = Handler(Looper.getMainLooper())
    private var aiRead: Thread? = null
    private var aiRefreshPending = false
    private val floatingToggle = menuSwitch(context, floatingEnabled).apply {
        isEnabled = true
        isClickable = true
        isFocusable = true
        setOnClickListener { onFloatingChanged(isChecked) }
    }

    init {
        isClickable = true
        // Keep tap-to-close without painting a dimming layer over the home page.
        closeArea.contentDescription = "关闭配置菜单"
        closeArea.setOnClickListener { close() }
        addView(closeArea, LayoutParams(-1, -1))
        panelShape.translationX = -travel
        addView(panelShape, LayoutParams(panelWidth, -1, Gravity.LEFT or Gravity.TOP))
        root.isClickable = true
        root.translationX = -travel
        root.clipChildren = true
        root.addView(primary, LayoutParams(-1, -1))
        primary.addView(header(context), LinearLayout.LayoutParams(-1, context.dp(72)))
        primary.addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)))
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = vertical(context).apply {
            setPadding(context.dp(22), context.dp(14), context.dp(22), context.dp(28))
        }
        body.addView(groupTitle(context, "配置"))
        val toggleRow = horizontal(context).apply {
            minimumHeight = context.dp(60)
            addView(label(context, "悬浮按钮", 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
            addView(floatingToggle)
        }
        body.addView(toggleRow, LinearLayout.LayoutParams(-1, context.dp(60)))
        body.addView(line(context))
        body.addView(
            actionRow(context, "AI 模型配置", aiStatus, "管理  ›") {
                openDestination(MenuDestination.AI_MODEL)
            }
        )
        body.addView(line(context))
        body.addView(
            actionRow(context, "自动采样路径偏移频率", label(context, "未采样说明使用保守估算", 11f, UiColors.muted), "采样  ›") {
                openDestination(MenuDestination.CALIBRATION)
            }
        )
        body.addView(line(context))
        body.addView(
            actionRow(context, "OCR插件", label(context, "管理已安装及可获取的 OCR 插件", 11f, UiColors.muted), "管理  ›") {
                openDestination(MenuDestination.OCR)
            }
        )
        body.addView(groupTitle(context, "权限", context.dp(24)))
        body.addView(statusRow(context, "Root授权", "暂未接入"))
        body.addView(line(context))
        body.addView(accessibilityPermissionRow(context))
        body.addView(line(context))
        body.addView(permissionRow(context, "忽略电池优化"))
        body.addView(line(context))
        body.addView(permissionRow(context, "通知发布"))
        scroll.addView(body, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        primary.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        addView(root, LayoutParams(contentWidth, -1, Gravity.LEFT or Gravity.TOP))
    }

    fun open(animate: Boolean) {
        refreshAuthorization()
        refreshAiStatus()
        if (animate) {
            animateReveal(0f)
        } else {
            applyReveal(0f)
        }
    }

    /** One horizontal translation keeps the menu's right edge at the home's left edge. */
    private fun applyReveal(panelX: Float) {
        root.translationX = panelX
        panelShape.translationX = panelX
        onHomeOffset(panelX + travel)
    }

    private fun cancelReveal() {
        revealAnimator?.removeAllListeners()
        revealAnimator?.cancel()
        revealAnimator = null
    }

    private fun animateReveal(targetX: Float, onFinished: (() -> Unit)? = null) {
        cancelReveal()
        revealAnimator = ValueAnimator.ofFloat(root.translationX, targetX).apply {
            duration = 280L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { applyReveal(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    revealAnimator = null
                    applyReveal(targetX)
                    onFinished?.invoke()
                }
            })
        }
        revealAnimator?.start()
    }

    fun refreshFloatingState(enabled: Boolean) {
        floatingToggle.isChecked = enabled
    }

    fun onHostResumed() {
        if (!isClosing) {
            refreshAuthorization()
            refreshAiStatus()
        }
    }

    /** Only the content moves; the outer panel and home stay in place. */
    fun openDestination(next: MenuDestination, animate: Boolean = true) {
        if (isClosing || switching || secondary != null) return
        val page = vertical(context).apply {
            addView(header(context, next), LinearLayout.LayoutParams(-1, context.dp(72)))
            addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)))
            addView(onDestination(next), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        destination = next
        secondary = page
        switching = animate
        page.translationX = if (animate) contentWidth.toFloat() else 0f
        root.addView(page, LayoutParams(-1, -1))
        if (animate) {
            primary.animate().translationX(-contentWidth.toFloat()).setDuration(220L)
                .setInterpolator(DecelerateInterpolator()).start()
            page.animate().translationX(0f).setDuration(220L)
                .setInterpolator(DecelerateInterpolator()).withEndAction {
                    primary.visibility = View.INVISIBLE
                    switching = false
                }.start()
        } else {
            primary.translationX = -contentWidth.toFloat()
            primary.visibility = View.INVISIBLE
        }
    }

    fun back() {
        if (isClosing || switching) return
        val page = secondary
        if (page == null) {
            close()
            return
        }
        switching = true
        destination = null
        onLeaveDestination()
        primary.visibility = View.VISIBLE
        primary.animate().translationX(0f).setDuration(220L)
            .setInterpolator(DecelerateInterpolator()).start()
        page.animate().translationX(contentWidth.toFloat()).setDuration(220L)
            .setInterpolator(DecelerateInterpolator()).withEndAction {
                root.removeView(page)
                secondary = null
                switching = false
                refreshAuthorization()
                refreshAiStatus()
            }.start()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        switching || isClosing || super.onInterceptTouchEvent(event)

    fun close() {
        if (isClosing) return
        isClosing = true
        if (destination != null) onLeaveDestination()
        destination = null
        primary.animate().cancel()
        secondary?.animate()?.cancel()
        animateReveal(-travel) { onClosed(this) }
    }

    override fun onDetachedFromWindow() {
        aiRefreshPending = false
        aiRead?.interrupt()
        aiRead = null
        primary.animate().cancel()
        secondary?.animate()?.cancel()
        cancelReveal()
        onHomeOffset(0f)
        super.onDetachedFromWindow()
    }

    fun refreshAiStatus() {
        if (isClosing || !isAttachedToWindow) return
        aiStatus.text = ""
        if (aiRead != null) {
            aiRefreshPending = true
            return
        }
        val worker = Thread {
            val result = runCatching(readAiKeyLength)
            val completed = Thread.currentThread()
            main.post {
                if (aiRead !== completed) return@post
                aiRead = null
                if (isClosing || !isAttachedToWindow) return@post
                if (aiRefreshPending) {
                    aiRefreshPending = false
                    refreshAiStatus()
                    return@post
                }
                result.onSuccess { length ->
                    aiStatus.text = if (length > 0) "已配置" else "未配置"
                    aiStatus.setTextColor(context.color(if (length > 0) UiColors.accentDark else UiColors.muted))
                }.onFailure {
                    aiStatus.text = "读取失败"
                    aiStatus.setTextColor(context.color(UiColors.error))
                }
            }
        }
        aiRead = worker
        worker.start()
    }

    private fun refreshAuthorization() {
        val authorization = accessibility.status().authorization
        val state = when (authorization) {
            AccessibilityAuthorization.GRANTED -> "已授权"
            AccessibilityAuthorization.NOT_GRANTED -> "未授权"
            AccessibilityAuthorization.UNKNOWN -> "状态未知"
        }
        accessibilityToggle.isChecked = authorization == AccessibilityAuthorization.GRANTED
        accessibilityToggle.contentDescription = "无障碍服务：$state，打开系统设置"
        onUiEvent(
            "settings.accessibility.status", authorization != AccessibilityAuthorization.UNKNOWN,
            "Accessibility state ${authorization.name}"
        )
    }

    private fun header(context: Context, destination: MenuDestination? = null): View =
        FrameLayout(context).apply {
            val title = horizontal(context).apply {
                if (destination == null) {
                    addView(
                        View(context).apply { setBackgroundColor(context.color(UiColors.limeDark)) },
                        LinearLayout.LayoutParams(context.dp(3), context.dp(30))
                    )
                } else {
                    addView(
                        label(context, "‹", 30f, UiColors.forest, gravity = Gravity.CENTER).apply {
                            contentDescription = "返回配置菜单"
                            setOnClickListener { back() }
                        },
                        LinearLayout.LayoutParams(context.dp(36), context.dp(48))
                    )
                }
                addView(
                    label(context, destination?.title ?: "配置菜单", if (destination == null) 21f else 18f, UiColors.forest, true),
                    LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = context.dp(if (destination == null) 12 else 8) }
                )
            }
            addView(title, FrameLayout.LayoutParams(-1, -1).apply { marginEnd = context.dp(44) })
            val close = label(context, "×", 30f, UiColors.forest, gravity = Gravity.CENTER)
            addView(close, FrameLayout.LayoutParams(context.dp(42), context.dp(42), Gravity.END or Gravity.CENTER_VERTICAL))
            close.contentDescription = "关闭配置菜单"
            close.setOnClickListener { this@SettingsMenu.close() }
            setPadding(context.dp(22), 0, context.dp(18), 0)
        }

    private fun groupTitle(
        context: Context,
        text: String,
        top: Int = 0
    ) = horizontal(context)
        .apply {
            if (top > 0) setPadding(0, top, 0, 0)
            addView(
                View(context).apply { setBackgroundColor(context.color(UiColors.limeDark)) },
                LinearLayout.LayoutParams(context.dp(3), context.dp(21))
            )
            addView(
                label(context, text, 15f, UiColors.accentDark, true),
                LinearLayout.LayoutParams(-1, context.dp(34)).apply { marginStart = context.dp(10) }
            )
        }.also { it.minimumHeight = context.dp(34) }

    private fun actionRow(
        context: Context,
        title: String,
        subtitle: TextView,
        trailing: String,
        onClick: () -> Unit
    ) = vertical(context)
        .apply {
            setPadding(0, context.dp(8), 0, context.dp(8))
            addView(
                horizontal(context).apply {
                    addView(label(context, title, 14f, UiColors.forest, true), LinearLayout.LayoutParams(0, -1, 1f))
                    addView(label(context, trailing, 13f, UiColors.accentDark), LinearLayout.LayoutParams(-2, -1))
                },
                LinearLayout.LayoutParams(-1, context.dp(30))
            )
            addView(subtitle, LinearLayout.LayoutParams(-1, context.dp(24)))
            minimumHeight = context.dp(66)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun menuSwitch(
        context: Context,
        checked: Boolean,
        onChanged: ((Boolean) -> Unit)? = null
    ) = Switch(context).apply {
        isChecked = checked
        minWidth = context.dp(52)
        showText = false
        thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(context.color(UiColors.forest), Color.WHITE)
        )
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(context.color(UiColors.lime), context.color(UiColors.switchTrackOff))
        )
        if (onChanged != null) setOnCheckedChangeListener { _, value -> onChanged(value) }
        else {
            isEnabled = false
            isClickable = false
            isFocusable = false
            isLongClickable = false
        }
    }

    private fun accessibilityPermissionRow(context: Context) =
        horizontal(context).apply {
            minimumHeight = context.dp(58)
            addView(label(context, "无障碍服务", 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))

            fun openSettings() {
                // A switch click must display the actual authorization, not its tentative checked state.
                refreshAuthorization()
                try {
                    context.startActivity(accessibility.accessibilitySettingsIntent())
                } catch (_: android.content.ActivityNotFoundException) {
                    onUiEvent("settings.accessibility.open", false, "System accessibility settings unavailable")
                    Toast.makeText(context, "无法打开系统无障碍设置", Toast.LENGTH_SHORT).show()
                }
            }
            addView(
                accessibilityToggle.apply {
                    isEnabled = true
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { openSettings() }
                }
            )
            contentDescription = "无障碍服务，打开系统设置"
            setOnClickListener { openSettings() }
        }

    private fun permissionRow(
        context: Context,
        title: String
    ) = horizontal(context).apply {
        minimumHeight = context.dp(58)
        addView(label(context, title, 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
        addView(
            menuSwitch(context, false).apply {
                contentDescription = "$title：状态未接入，开关仅为界面示意"
            }
        )
        contentDescription = "$title：系统状态未接入"
        setOnClickListener {
            Toast.makeText(context, "权限开关仅为界面示意，未读取或申请系统权限", Toast.LENGTH_SHORT).show()
        }
    }

    private fun statusRow(
        context: Context,
        title: String,
        state: String
    ) = horizontal(context).apply {
        minimumHeight = context.dp(56)
        addView(label(context, title, 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
        addView(label(context, state, 12f, UiColors.muted, gravity = Gravity.END), LinearLayout.LayoutParams(-2, -1))
    }

}
