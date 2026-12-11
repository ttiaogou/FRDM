package com.freedom.ui.calibration

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.freedom.ui.components.dp
import com.freedom.ui.components.label
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

object CalibrationPreview {
    fun content(context: Context): LinearLayout {
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val content = vertical(context).apply {
            setPadding(0, context.dp(10), 0, context.dp(8))
            addView(
                label(
                    context,
                    "自动采样暂未接入。以下仅为界面预览，不会执行采样或读取系统权限。",
                    12f, UiColors.panelMuted
                ),
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            addView(
                label(context, "校准区域", 13f, UiColors.background, true),
                LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(10) }
            )
            addView(
                label(context, "自动校准区域\n界面预览", 14f, UiColors.forest, gravity = Gravity.CENTER).apply {
                    background = context.roundedBackground(context.color(UiColors.limeWash), 12f)
                },
                LinearLayout.LayoutParams(-1, context.dp(190))
            )
            addView(
                label(context, "当前状态：暂未接入", 12f, UiColors.panelMuted),
                LinearLayout.LayoutParams(-1, context.dp(38)).apply { topMargin = context.dp(8) }
            )

        }
        scroll.addView(content, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }
}
