package com.freedom.ui.components

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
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
