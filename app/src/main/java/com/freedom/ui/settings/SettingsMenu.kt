package com.freedom.ui.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.runtimelog.RuntimeLog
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
import com.freedom.ui.components.dp
import com.freedom.ui.components.backControl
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
    panelWidth: Int,
    private val onHomeOffset: (Float, Float) -> Unit,
    private val onClosed: (SettingsMenu) -> Unit,
    private val onFloatingChanged: (Boolean) -> Unit,
    private val onDestination: (MenuDestination, () -> Unit) -> View,
    private val onLeaveDestination: () -> Boolean,
    private val readAiKeyLength: () -> Int,
) : FrameLayout(context) {
    private var panelWidth = panelWidth
    private val cornerRadius get() = minOf(context.dp(32), panelWidth / 4)
    private val contentWidth get() = panelWidth - cornerRadius
    private val travel get() = panelWidth.toFloat()
    private var revealProgress = 0f
    private var revealAnimator: ValueAnimator? = null
    private var destinationProgress = 0f
    private var destinationAnimator: ValueAnimator? = null
    private val root = FrameLayout(context)
    private val panelShape = object : View(context) {
        private val outline = Path()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = context.color(UiColors.darkPanel)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val radius = minOf(cornerRadius.toFloat(), h / 2f)
            val edge = w - radius
            val bottom = h.toFloat()
            // The two mirrored arcs remain inside the panel's width budget.
            outline.reset()
            outline.moveTo(w.toFloat(), 0f)
            outline.arcTo(RectF(edge, 0f, edge + 2f * radius, 2f * radius), -90f, -90f, false)
            outline.lineTo(edge, bottom - radius)
            outline.arcTo(RectF(edge, bottom - 2f * radius, edge + 2f * radius, bottom), 180f, -90f, false)
            outline.lineTo(0f, bottom)
            outline.lineTo(0f, 0f)
            outline.close()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawPath(outline, fill)
        }
    }
    private val primary = vertical(context)
    private var secondary: View? = null
    var destination: MenuDestination? = null
        private set
    private val switching get() = destinationAnimator != null
    private val closeArea = View(context)
    var isClosing = false
        private set
    private val accessibilityToggle = menuSwitch(context, false)
    private val aiStatus = label(context, "", 11f, UiColors.panelMuted)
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
        primary.addView(line(context, UiColors.panelDivider), LinearLayout.LayoutParams(-1, context.dp(1)))
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = vertical(context).apply {
            setPadding(context.dp(22), context.dp(14), context.dp(22), context.dp(28))
        }
        body.addView(groupTitle(context, "配置"))
        val toggleRow = horizontal(context).apply {
            minimumHeight = context.dp(60)
            addView(label(context, "悬浮按钮", 14f, UiColors.background), LinearLayout.LayoutParams(0, -1, 1f))
            addView(floatingToggle)
        }
        body.addView(toggleRow, LinearLayout.LayoutParams(-1, context.dp(60)))
        body.addView(line(context, UiColors.panelDivider))
        body.addView(
            actionRow(context, "AI 模型配置", aiStatus, "管理  ›") {
                openDestination(MenuDestination.AI_MODEL)
            }
        )
        body.addView(line(context, UiColors.panelDivider))
        body.addView(
            actionRow(context, "自动采样路径偏移频率", label(context, "自动采样暂未接入", 11f, UiColors.panelMuted), "预览  ›") {
                openDestination(MenuDestination.CALIBRATION)
            }
        )
        body.addView(line(context, UiColors.panelDivider))
        body.addView(
            actionRow(context, "OCR插件", label(context, "管理已安装及可获取的 OCR 插件", 11f, UiColors.panelMuted), "管理  ›") {
                openDestination(MenuDestination.OCR)
            }
        )
        body.addView(groupTitle(context, "权限", context.dp(24)))
        body.addView(statusRow(context, "Root授权", "暂未接入"))
        body.addView(line(context, UiColors.panelDivider))
        body.addView(accessibilityPermissionRow(context))
        body.addView(line(context, UiColors.panelDivider))
        body.addView(statusRow(context, "忽略电池优化", "暂未接入"))
        body.addView(line(context, UiColors.panelDivider))
        body.addView(statusRow(context, "通知发布", "暂未接入"))
        scroll.addView(body, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        primary.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        addView(root, LayoutParams(contentWidth, -1, Gravity.LEFT or Gravity.TOP))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = View.MeasureSpec.getSize(widthMeasureSpec)
        val nextWidth = (available * 0.86f).toInt().coerceAtLeast(1)
        val resized = available > 0 && nextWidth != panelWidth
        if (resized) {
            panelWidth = nextWidth
            panelShape.layoutParams.width = panelWidth
            root.layoutParams.width = contentWidth
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (resized) {
            applyReveal(revealProgress)
            applyDestination(destinationProgress)
        }
    }

    fun open(animate: Boolean) {
        refreshAuthorization()
        refreshAiStatus()
        if (animate) {
            animateReveal(1f)
        } else {
            applyReveal(1f)
        }
    }

    /** One horizontal translation keeps the menu's right edge at the home's left edge. */
    private fun applyReveal(progress: Float) {
        revealProgress = progress
        val panelX = (progress - 1f) * travel
        root.translationX = panelX
        panelShape.translationX = panelX
        onHomeOffset(progress * travel, progress)
    }

    private fun cancelReveal() {
        revealAnimator?.removeAllListeners()
        revealAnimator?.cancel()
        revealAnimator = null
    }

    private fun animateReveal(target: Float, onFinished: (() -> Unit)? = null) {
        cancelReveal()
        revealAnimator = ValueAnimator.ofFloat(revealProgress, target).apply {
            duration = 280L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { applyReveal(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    revealAnimator = null
                    applyReveal(target)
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

    private fun applyDestination(progress: Float) {
        destinationProgress = progress
        primary.translationX = -contentWidth * progress
        secondary?.translationX = contentWidth * (1f - progress)
    }

    private fun cancelDestination() {
        destinationAnimator?.removeAllListeners()
        destinationAnimator?.cancel()
        destinationAnimator = null
    }

    private fun animateDestination(target: Float, onFinished: () -> Unit) {
        cancelDestination()
        destinationAnimator = ValueAnimator.ofFloat(destinationProgress, target).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyDestination(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    destinationAnimator = null
                    applyDestination(target)
                    onFinished()
                }
            })
        }
        destinationAnimator?.start()
    }

    /** Only the content moves; the outer panel and home stay in place. */
    fun openDestination(next: MenuDestination, animate: Boolean = true) {
        if (isClosing || switching || secondary != null || revealAnimator != null) return
        val page = vertical(context).apply {
            visibility = View.INVISIBLE
            addView(header(context, next), LinearLayout.LayoutParams(-1, context.dp(72)))
            addView(line(context, UiColors.panelDivider), LinearLayout.LayoutParams(-1, context.dp(1)))
        }
        fun present() {
            if (isClosing || secondary !== page || page.visibility != View.INVISIBLE) return
            page.visibility = View.VISIBLE
            if (animate) {
                animateDestination(1f) { primary.visibility = View.INVISIBLE }
            } else {
                applyDestination(1f)
                primary.visibility = View.INVISIBLE
            }
        }
        page.addView(onDestination(next, ::present), LinearLayout.LayoutParams(-1, 0, 1f))
        destination = next
        secondary = page
        applyDestination(0f)
        root.addView(page, LayoutParams(-1, -1))
        // Local AI configuration is presented only after its initial read has returned.
        // OCR management may perform external scans, so its static controls remain accessible.
        if (next != MenuDestination.AI_MODEL) present()
    }

    fun back() {
        if (isClosing || switching) return
        val page = secondary
        if (page == null) {
            close()
            return
        }
        if (!onLeaveDestination()) return
        destination = null
        primary.visibility = View.VISIBLE
        if (page.visibility == View.INVISIBLE) {
            root.removeView(page)
            secondary = null
            return
        }
        animateDestination(0f) {
            root.removeView(page)
            secondary = null
            refreshAuthorization()
            refreshAiStatus()
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        switching || isClosing || revealAnimator != null || super.onInterceptTouchEvent(event)

    fun close() {
        if (isClosing) return
        if (destination != null && !onLeaveDestination()) return
        isClosing = true
        destination = null
        cancelDestination()
        animateReveal(0f) { onClosed(this) }
    }

    override fun onDetachedFromWindow() {
        aiRefreshPending = false
        aiRead?.interrupt()
        aiRead = null
        cancelDestination()
        cancelReveal()
        onHomeOffset(0f, 0f)
        super.onDetachedFromWindow()
    }

    fun refreshAiStatus() {
        if (isClosing || !isAttachedToWindow) return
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
                val status = result.fold(
                    onSuccess = { length -> if (length > 0) "已配置" else "未配置" },
                    onFailure = { "读取失败" }
                )
                val color = result.fold(
                    onSuccess = { length -> if (length > 0) UiColors.lime else UiColors.panelMuted },
                    onFailure = { UiColors.panelError }
                )
                if (aiStatus.text.toString() != status) aiStatus.text = status
                val textColor = context.color(color)
                if (aiStatus.currentTextColor != textColor) aiStatus.setTextColor(textColor)
            }
        }
        aiRead = worker
        worker.start()
    }

    private fun refreshAuthorization() {
        val component = ComponentName(context, FreedomAccessibilityService::class.java)
        val deviceFacts = "component=${component.flattenToString()}; sdk=${android.os.Build.VERSION.SDK_INT}; uid=${android.os.Process.myUid()}; build=${android.os.Build.FINGERPRINT}"
        val authorization = runCatching {
            val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).let { services ->
                val matched = services.any {
                    val info = it.resolveInfo.serviceInfo
                    ComponentName(info.packageName, info.name) == component
                }
                RuntimeLog.normal("无障碍", "原生服务列表", "$deviceFacts; count=${services.size}; matched=$matched")
                matched
            }
        }.onFailure { failure ->
            RuntimeLog.fault("无障碍", "原生服务列表", "$deviceFacts; exception=${failure.javaClass.name}; message=${failure.message}")
        }.getOrNull()
        // Read only our own authorization bit for comparison; never use it to drive this switch.
        val secureAuthorization = runCatching {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            enabled?.split(':')?.any { ComponentName.unflattenFromString(it) == component }
        }.onFailure { failure ->
            RuntimeLog.fault("无障碍", "原生授权记录", "$deviceFacts; exception=${failure.javaClass.name}; message=${failure.message}")
        }.getOrNull()
        val connected = FreedomAccessibilityService.isConnected
        val facts = "$deviceFacts; secureMatched=$secureAuthorization; listMatched=$authorization; connected=$connected"
        if (secureAuthorization != null && authorization != null && secureAuthorization != authorization)
            RuntimeLog.fault("无障碍", "原生状态对照", facts)
        else RuntimeLog.normal("无障碍", "原生状态对照", facts)
        val state = when (authorization) {
            true -> "已授权"
            false -> "未授权"
            null -> "状态未知"
        }
        accessibilityToggle.isChecked = authorization == true
        accessibilityToggle.contentDescription = "无障碍服务：$state，打开系统设置"
    }

    private fun header(context: Context, destination: MenuDestination? = null): View =
        horizontal(context).apply {
            if (destination == null) {
                addView(
                    View(context).apply { setBackgroundColor(context.color(UiColors.lime)) },
                    LinearLayout.LayoutParams(context.dp(3), context.dp(30))
                )
            } else {
                addView(
                    backControl(context, UiColors.background, "返回配置菜单", ::back),
                    LinearLayout.LayoutParams(context.dp(48), context.dp(48))
                )
            }
            addView(
                label(context, destination?.title ?: "配置菜单", if (destination == null) 21f else 18f, UiColors.background, true),
                LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = context.dp(if (destination == null) 12 else 8) }
            )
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
                View(context).apply { setBackgroundColor(context.color(UiColors.lime)) },
                LinearLayout.LayoutParams(context.dp(3), context.dp(21))
            )
            addView(
                label(context, text, 15f, UiColors.lime, true),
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
                    minimumHeight = context.dp(30)
                    addView(label(context, title, 14f, UiColors.background, true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(label(context, trailing, 13f, UiColors.lime), LinearLayout.LayoutParams(-2, -2))
                },
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            subtitle.minHeight = context.dp(24)
            addView(subtitle, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            minimumHeight = context.dp(66)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun menuSwitch(
        context: Context,
        checked: Boolean
    ) = Switch(context).apply {
        isChecked = checked
        minWidth = context.dp(52)
        showText = false
        thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(context.color(UiColors.lime), Color.WHITE)
        )
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(context.color(UiColors.panelSwitchTrackOn), context.color(UiColors.ageStroke))
        )
        isEnabled = false
        isClickable = false
        isFocusable = false
        isLongClickable = false
    }

    private fun accessibilityPermissionRow(context: Context) =
        horizontal(context).apply {
            minimumHeight = context.dp(58)
            addView(label(context, "无障碍服务", 14f, UiColors.background), LinearLayout.LayoutParams(0, -1, 1f))

            fun openSettings() {
                // A switch click must display the actual authorization, not its tentative checked state.
                refreshAuthorization()
                try {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: android.content.ActivityNotFoundException) {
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

    private fun statusRow(
        context: Context,
        title: String,
        state: String
    ) = horizontal(context).apply {
        minimumHeight = context.dp(56)
        addView(label(context, title, 14f, UiColors.background), LinearLayout.LayoutParams(0, -1, 1f))
        addView(label(context, state, 12f, UiColors.panelMuted, gravity = Gravity.END), LinearLayout.LayoutParams(-2, -1))
    }

}
