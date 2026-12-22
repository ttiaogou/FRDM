package com.freedom.ui.components

import android.app.Dialog
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.ui.floating.FloatingWindowService
import android.graphics.Typeface
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.content.res.ColorStateList
import android.graphics.drawable.StateListDrawable
import android.widget.ImageView
import com.freedom.ui.theme.roundedBackground
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import android.view.WindowManager
import com.freedom.R
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color

fun Context.dp(value: Number): Int = (value.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

fun vertical(
    context: Context,
    paddingDp: Int = 0
) = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    if (paddingDp != 0) {
        val padding = context.dp(paddingDp)
        setPadding(padding, padding, padding, padding)
    }
}

fun horizontal(context: Context) =
    LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

fun label(
    context: Context,
    text: CharSequence,
    sizeSp: Float = 14f,
    color: Int = UiColors.forest,
    bold: Boolean = false,
    gravity: Int = Gravity.START
) = TextView(context).apply {
    this.text = text
    textSize = sizeSp
    setTextColor(context.color(color))
    if (bold) setTypeface(typeface, Typeface.BOLD)
    this.gravity = gravity or Gravity.CENTER_VERTICAL
    includeFontPadding = true
}

/** Shared return affordance; navigation ownership remains with the calling page. */
fun backControl(context: Context, color: Int, description: String, onBack: () -> Unit) =
    label(context, "‹", 30f, color, gravity = Gravity.CENTER).apply {
        minWidth = context.dp(48)
        minHeight = context.dp(48)
        contentDescription = description
        isFocusable = true
        setOnClickListener { onBack() }
    }

/** Shared light selector surface used in both light and dark forms. */
fun choiceBox(
    context: Context,
    items: List<String>,
    selected: Int,
    description: String,
    canOpen: () -> Boolean
) = FrameLayout(context).apply {
    background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
    val selector = Spinner(context).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, items).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        if (selected in items.indices) setSelection(selected, false)
        contentDescription = description
        background = ColorDrawable(Color.TRANSPARENT)
        setPadding(context.dp(8), context.dp(2), context.dp(36), context.dp(2))
        dropDownVerticalOffset = context.dp(4)
        setPopupBackgroundDrawable(
            context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        )
    }
    addView(selector, FrameLayout.LayoutParams(-1, -1))
    val arrow = label(context, "⌄", 20f, UiColors.secondary, gravity = Gravity.CENTER)
    arrow.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    arrow.setOnClickListener { if (selector.isEnabled && canOpen()) selector.performClick() }
    addView(arrow, FrameLayout.LayoutParams(context.dp(36), -1, Gravity.END))
}

fun dialogActions(
    context: Context,
    left: String,
    right: String,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    rightColor: Int = UiColors.accentDark
) = horizontal(context).apply {
    gravity = Gravity.END or Gravity.CENTER_VERTICAL
    addView(label(context, left, 14f, UiColors.secondary, gravity = Gravity.CENTER).apply {
        minWidth = context.dp(68)
        minHeight = context.dp(48)
        isFocusable = true
        setOnClickListener { onLeft() }
    })
    addView(label(context, right, 14f, rightColor, true, Gravity.CENTER).apply {
        minWidth = context.dp(74)
        minHeight = context.dp(48)
        isFocusable = true
        setOnClickListener { onRight() }
    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = context.dp(8) })
}

fun filledAction(context: Context, title: String, pale: Boolean, onClick: () -> Unit) =
    label(context, title, 13f, UiColors.forest, pale, Gravity.CENTER).apply {
        minHeight = context.dp(48)
        setPadding(context.dp(8), 0, context.dp(8), 0)
        background = if (pale) context.roundedBackground(context.color(UiColors.limeWash), 12f)
        else context.roundedBackground(context.color(UiColors.surface), 12f, context.color(UiColors.divider))
        isFocusable = true
        setOnClickListener { if (isEnabled) onClick() }
    }

fun TextView.fitNumericText(maxSp: Int) {
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    setAutoSizeTextTypeUniformWithConfiguration(8, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
}

fun line(
    context: Context,
    color: Int = UiColors.divider,
    heightDp: Int = 1
) = View(context).apply {
    setBackgroundColor(context.color(color))
    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(heightDp))
}

fun showUiDialog(
    context: Context,
    content: View,
    widthFraction: Float = 0.9f,
    dim: Float = 0.28f
): Dialog {
    val dialog = Dialog(context, R.style.FreedomDialogBackground)
    dialog.setContentView(content)
    dialog.setOnShowListener {
        dialog.window?.apply {
            setBackgroundDrawableResource(R.drawable.bg_freedom_dialog)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(dim)
            setLayout(
                (context.resources.displayMetrics.widthPixels * widthFraction).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }
    dialog.show()
    return dialog
}

/** One shared visual contract for both user run controls. */
internal fun runButtonBackground(context: Context, radius: Float) = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed),
        context.roundedBackground(context.color(UiColors.runPressed), radius))
    addState(intArrayOf(), context.roundedBackground(context.color(UiColors.darkPanel), radius))
}

internal fun ImageView.renderRunControl(connected: Boolean, running: Boolean, targetWindow: Boolean) {
    setImageResource(if (running) R.drawable.ic_run_stop else R.drawable.ic_run_start)
    imageTintList = ColorStateList.valueOf(context.color(when {
        !connected -> UiColors.panelMuted
        running && targetWindow -> UiColors.lime
        else -> UiColors.runWaiting
    }))
    contentDescription = when {
        running -> "停止业务"
        connected -> "启动业务"
        else -> "无障碍服务未连接"
    }
}

internal var homeRunRefresh: ((Boolean) -> Unit)? = null

internal fun refreshRunControls(startFeedback: Boolean = false) {
    homeRunRefresh?.invoke(startFeedback)
    FloatingWindowService.refreshRunControl(startFeedback)
}

internal fun ImageView.renderHostRunControl(startFeedback: Boolean = false) {
    renderRunControl(FreedomAccessibilityService.isConnected,
        FreedomAccessibilityService.isRunning,
        startFeedback || FreedomAccessibilityService.isTargetWindow)
}

internal fun toggleRunControl(context: Context) {
    if (FreedomAccessibilityService.isRunning) {
        FreedomAccessibilityService.stopBusiness()
        refreshRunControls()
        return
    }
    if (!FreedomAccessibilityService.isConnected) {
        Toast.makeText(context, "无障碍服务未连接", Toast.LENGTH_SHORT).show()
        return
    }
    val launch = context.packageManager.getLaunchIntentForPackage(FreedomAccessibilityService.targetPackage)
    if (launch == null) {
        Toast.makeText(context, "无法打开目标应用", Toast.LENGTH_SHORT).show()
        return
    }
    if (!FreedomAccessibilityService.startBusiness()) return
    refreshRunControls(true)
    try {
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        FreedomAccessibilityService.stopBusiness()
        refreshRunControls()
    } catch (_: SecurityException) {
        FreedomAccessibilityService.stopBusiness()
        refreshRunControls()
    }
}
