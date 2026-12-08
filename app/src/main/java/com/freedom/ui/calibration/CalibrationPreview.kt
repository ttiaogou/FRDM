package com.freedom.ui.calibration

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.freedom.ui.components.dp
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

object CalibrationPreview {
    fun show(context: Context) {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        val header = horizontal(context)
        header.addView(
            label(context, "自动采样路径偏移频率", 19f, UiColors.forest, true),
            LinearLayout.LayoutParams(0, context.dp(48), 1f)
        )
        header.addView(
            label(context, "×", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(44);
                minHeight = context.dp(44);
                setOnClickListener { dialog?.dismiss() }
            }
        )
        root.addView(header)
        root.addView(
            com.freedom.ui.components
                .line(context)
        )
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val content = vertical(context).apply {
            setPadding(0, context.dp(10), 0, context.dp(8))
            addView(
                label(
                    context,
                    "用于展示自动采样校准界面。校准采样不会在本阶段执行，也不会读取系统权限。",
                    12f, UiColors.secondary
                ),
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            addView(
                label(context, "校准区域", 13f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(10) }
            )
            addView(
                label(context, "自动校准区域\n采样时请勿触摸", 14f, UiColors.secondary, gravity = Gravity.CENTER).apply {
                    background = context.roundedBackground(context.color(UiColors.limeWash), 12f)
                },
                LinearLayout.LayoutParams(-1, context.dp(190))
            )
            addView(
                label(context, "当前状态：尚未采样（界面预览）", 12f, UiColors.muted),
                LinearLayout.LayoutParams(-1, context.dp(38)).apply { topMargin = context.dp(8) }
            )
            addView(
                label(context, "保持本页面前台，不触摸校准区域或切换应用。", 12f, UiColors.muted),
                LinearLayout.LayoutParams(-1, context.dp(42))
            )
        }
        scroll.addView(content, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, context.dp(330)))
        val actions = horizontal(context).apply {
            val start = label(context, "开始自动采样", 13f, UiColors.accentDark, true, Gravity.CENTER).apply {
                background = context.roundedBackground(context.color(UiColors.limeWash), 12f)
                setOnClickListener {
                    Toast.makeText(context, "本阶段仅展示校准界面，没有执行采样", Toast.LENGTH_SHORT).show()
                }
            }
            addView(start, LinearLayout.LayoutParams(0, context.dp(46), 1f))
            addView(
                label(context, "关闭", 14f, UiColors.forest, gravity = Gravity.CENTER).apply {
                    setOnClickListener { dialog?.dismiss() }
                },
                LinearLayout.LayoutParams(context.dp(72), context.dp(46))
            )
        }
        root.addView(actions, LinearLayout.LayoutParams(-1, context.dp(46)).apply { topMargin = context.dp(8) })
        dialog = showUiDialog(context, root, 0.92f)
    }
}
