package com.freedom.ui.components

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.StateListDrawable
import android.widget.ImageView
import com.freedom.runtime.api.RunIndicator
import com.freedom.ui.theme.roundedBackground
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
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

fun gradientBackground(
    context: Context,
    startColor: Int,
    endColor: Int,
    radiusDp: Float
) = android.graphics.drawable
    .GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(context.color(startColor), context.color(endColor))
    ).apply { cornerRadius = context.dp(radiusDp).toFloat() }


/** One shared visual contract for both user run controls. */
internal fun runButtonBackground(context: Context, radius: Float) = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed),
        context.roundedBackground(context.color(UiColors.runPressed), radius))
    addState(intArrayOf(), context.roundedBackground(context.color(UiColors.darkPanel), radius))
}

internal fun ImageView.renderRunIndicator(
    indicator: RunIndicator,
    stoppedColor: Int = UiColors.lime
) {
    setImageResource(if (indicator == RunIndicator.STOPPED) R.drawable.ic_run_start else R.drawable.ic_run_stop)
    imageTintList = ColorStateList.valueOf(context.color(when (indicator) {
        RunIndicator.STOPPED -> stoppedColor
        RunIndicator.WAITING -> UiColors.runWaiting
        RunIndicator.READY -> UiColors.lime
    }))
    contentDescription = when (indicator) {
        RunIndicator.STOPPED -> "全局运行已停止"
        RunIndicator.WAITING -> "已开启，等待运行条件"
        RunIndicator.READY -> "已开启，目标应用在前台"
    }
}
