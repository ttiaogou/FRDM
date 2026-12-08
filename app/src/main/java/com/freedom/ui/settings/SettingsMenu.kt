package com.freedom.ui.settings

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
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

enum class MenuDestination { AI_MODEL, CALIBRATION, OCR }

class SettingsMenu(
    context: Context,
    floatingEnabled: Boolean,
    private val onFloatingChanged: (Boolean) -> Unit,
    private val onDestination: (MenuDestination) -> Unit
) {
    private val dialog = Dialog(context)
    private val accessibility = AccessibilityAccess.client(context)
    private val accessibilityToggle = menuSwitch(context, false)

    init {
        val root = vertical(context)
        root.background = panelBackground(context)
        root.elevation = context.dp(12).toFloat()
        root.clipToOutline = true
        root.addView(header(context), LinearLayout.LayoutParams(-1, context.dp(72)))
        root.addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)))
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = vertical(context).apply {
            setPadding(context.dp(22), context.dp(14), context.dp(22), context.dp(28))
        }
        body.addView(groupTitle(context, "配置"))
        val toggleRow = horizontal(context).apply {
            minimumHeight = context.dp(60)
            addView(label(context, "悬浮按钮", 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
            val toggle = menuSwitch(context, floatingEnabled, onFloatingChanged)
            addView(toggle)
        }
        body.addView(toggleRow, LinearLayout.LayoutParams(-1, context.dp(60)))
        body.addView(line(context))
        body.addView(actionRow(context, "AI 模型配置", "管理模型 API、密钥与云端处理授权", "管理  ›") {
            dialog.dismiss(); onDestination(MenuDestination.AI_MODEL)
        })
        body.addView(line(context))
        body.addView(actionRow(context, "自动采样路径偏移频率", "未采样说明使用保守估算", "采样  ›") {
            dialog.dismiss(); onDestination(MenuDestination.CALIBRATION)
        })
        body.addView(line(context))
        body.addView(actionRow(context, "OCR插件", "管理已安装及可获取的 OCR 插件", "管理  ›") {
            dialog.dismiss(); onDestination(MenuDestination.OCR)
        })
        body.addView(groupTitle(context, "权限", context.dp(24)))
        body.addView(statusRow(context, "Root授权", "暂未接入"))
        body.addView(line(context))
        body.addView(accessibilityPermissionRow(context))
        body.addView(line(context))
        body.addView(permissionRow(context, "忽略电池优化"))
        body.addView(line(context))
        body.addView(permissionRow(context, "通知发布"))
        scroll.addView(body, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val panelWidth = (context.resources.displayMetrics.widthPixels * 0.86f).toInt()
        root.translationX = -panelWidth.toFloat()
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.24f)
            setGravity(Gravity.START or Gravity.TOP)
            setLayout(panelWidth, WindowManager.LayoutParams.MATCH_PARENT)
            setWindowAnimations(0)
        }
        dialog.setOnShowListener {
            root.post {
                if (dialog.isShowing) root.animate().translationX(0f).setDuration(220L).start()
            }
        }
    }

    val isShowing: Boolean get() = dialog.isShowing

    fun show() {
        refreshAuthorization()
        dialog.show()
    }

    fun onHostResumed() {
        if (isShowing) refreshAuthorization()
    }

    fun dismiss() = dialog.dismiss()

    private fun refreshAuthorization() {
        val authorization = accessibility.status().authorization
        val state = when (authorization) {
            AccessibilityAuthorization.GRANTED -> "已授权"
            AccessibilityAuthorization.NOT_GRANTED -> "未授权"
            AccessibilityAuthorization.UNKNOWN -> "状态未知"
        }
        accessibilityToggle.isChecked = authorization == AccessibilityAuthorization.GRANTED
        accessibilityToggle.contentDescription = "无障碍服务：$state，打开系统设置"
    }

    private fun header(context: Context): View = FrameLayout(context).apply {
        val title = horizontal(context).apply {
            addView(View(context).apply { setBackgroundColor(context.color(UiColors.limeDark)) },
                LinearLayout.LayoutParams(context.dp(3), context.dp(30)))
            addView(label(context, "配置菜单", 21f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, -1).apply { marginStart = context.dp(12) })
        }
        addView(title, FrameLayout.LayoutParams(-1, -1))
        val close = label(context, "×", 30f, UiColors.forest, gravity = Gravity.CENTER)
        addView(close, FrameLayout.LayoutParams(context.dp(42), context.dp(42), Gravity.END or Gravity.CENTER_VERTICAL))
        close.setOnClickListener { dialog.dismiss() }
        setPadding(context.dp(22), 0, context.dp(18), 0)
    }

    private fun groupTitle(context: Context, text: String, top: Int = 0) = horizontal(context).apply {
        if (top > 0) setPadding(0, top, 0, 0)
        addView(View(context).apply { setBackgroundColor(context.color(UiColors.limeDark)) },
            LinearLayout.LayoutParams(context.dp(3), context.dp(21)))
        addView(label(context, text, 15f, UiColors.accentDark, true),
            LinearLayout.LayoutParams(-1, context.dp(34)).apply { marginStart = context.dp(10) })
    }.also { it.minimumHeight = context.dp(34) }

    private fun actionRow(context: Context, title: String, subtitle: String, trailing: String, onClick: () -> Unit) = vertical(context).apply {
        setPadding(0, context.dp(8), 0, context.dp(8))
        addView(horizontal(context).apply {
            addView(label(context, title, 14f, UiColors.forest, true), LinearLayout.LayoutParams(0, -1, 1f))
            addView(label(context, trailing, 13f, UiColors.accentDark), LinearLayout.LayoutParams(-2, -1))
        }, LinearLayout.LayoutParams(-1, context.dp(30)))
        addView(label(context, subtitle, 11f, UiColors.muted), LinearLayout.LayoutParams(-1, context.dp(24)))
        minimumHeight = context.dp(66)
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun menuSwitch(context: Context, checked: Boolean, onChanged: ((Boolean) -> Unit)? = null) = Switch(context).apply {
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

    private fun accessibilityPermissionRow(context: Context) = horizontal(context).apply {
        minimumHeight = context.dp(58)
        addView(label(context, "无障碍服务", 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
        fun openSettings() {
            // A switch click must display the actual authorization, not its tentative checked state.
            refreshAuthorization()
            try {
                context.startActivity(accessibility.accessibilitySettingsIntent())
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, "无法打开系统无障碍设置", Toast.LENGTH_SHORT).show()
            }
        }
        addView(accessibilityToggle.apply {
            isEnabled = true
            isClickable = true
            isFocusable = true
            setOnClickListener { openSettings() }
        })
        contentDescription = "无障碍服务，打开系统设置"
        setOnClickListener { openSettings() }
    }

    private fun permissionRow(context: Context, title: String) = horizontal(context).apply {
        minimumHeight = context.dp(58)
        addView(label(context, title, 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
        addView(menuSwitch(context, false).apply {
            contentDescription = "$title：状态未接入，开关仅为界面示意"
        })
        contentDescription = "$title：系统状态未接入"
        setOnClickListener {
            Toast.makeText(context, "权限开关仅为界面示意，未读取或申请系统权限", Toast.LENGTH_SHORT).show()
        }
    }

    private fun statusRow(context: Context, title: String, state: String) = horizontal(context).apply {
        minimumHeight = context.dp(56)
        addView(label(context, title, 14f, UiColors.forest), LinearLayout.LayoutParams(0, -1, 1f))
        addView(label(context, state, 12f, UiColors.muted, gravity = Gravity.END), LinearLayout.LayoutParams(-2, -1))
    }

    private fun panelBackground(context: Context) = GradientDrawable().apply {
        setColor(context.color(UiColors.background))
        val radius = context.dp(22).toFloat()
        setCornerRadii(floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f))
        setStroke(context.dp(1), context.color(UiColors.divider))
    }
}
