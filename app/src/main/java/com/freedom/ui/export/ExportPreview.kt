package com.freedom.ui.export

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import com.freedom.ui.components.dp
import com.freedom.ui.components.gradientBackground
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors

class ExportPreview(
    private val context: Context,
    private val onExport: () -> Unit
) {
    fun show() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply {
            setPadding(context.dp(18), context.dp(10), context.dp(18), context.dp(14))
        }
        root.addView(
            horizontal(context).apply {
                addView(label(context, "采集与导出", 19f, UiColors.forest, true), LinearLayout.LayoutParams(0, context.dp(46), 1f))
                addView(
                    label(context, "×", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
                        minWidth = context.dp(42);
                        minHeight = context.dp(44);
                        setOnClickListener { dialog?.dismiss() }
                    }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(46))
        )
        root.addView(
            label(
                context,
                "仅导出本应用已持久化的授权观测证据。故障截图及节点树可能包含目标应用内容，请核对后分享。取消或保存失败时，观测数据保持不变。",
                13f, UiColors.muted
            ),
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(8);
                bottomMargin = context.dp(12)
            }
        )
        val export = label(context, "综合导出 ZIP", 12f, android.R.color.white, true, Gravity.CENTER)
        export.background = gradientBackground(context, UiColors.limeDark, UiColors.forest, 11f)
        root.addView(export, LinearLayout.LayoutParams(-1, context.dp(44)))
        export.setOnClickListener {
            dialog?.dismiss()
            onExport()
        }
        root.addView(
            label(
                context,
                "导出有界留存范围内的结构化观测事件、异常证据、指标及已授权并校验的附件；未采集或不可用的证据标记缺失",
                12f, UiColors.muted
            ),
            LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(8);
                bottomMargin = context.dp(6)
            }
        )
        root.addView(
            horizontal(context).apply {
                gravity = Gravity.END
                addView(
                    label(context, "关闭", 14f, UiColors.accentDark, gravity = Gravity.CENTER).apply {
                        minWidth = context.dp(64);
                        minHeight = context.dp(44);
                        setOnClickListener { dialog?.dismiss() }
                    }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(44))
        )
        dialog = showUiDialog(context, root, 0.92f)
    }
}
