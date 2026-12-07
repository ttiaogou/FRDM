package com.freedom.ui.export

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import com.freedom.ui.components.dp
import com.freedom.ui.components.gradientBackground
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color

class ExportPreview(private val context: Context) {
    fun show() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply {
            setPadding(context.dp(18), context.dp(10), context.dp(18), context.dp(14))
        }
        root.addView(horizontal(context).apply {
            addView(label(context, "采集与导出", 19f, UiColors.forest, true), LinearLayout.LayoutParams(0, context.dp(46), 1f))
            addView(label(context, "×", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(42); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
        }, LinearLayout.LayoutParams(-1, context.dp(46)))
        root.addView(label(context,
            "导出可能包含个人信息。保存并回读校验成功后，符合保护条件的源数据及已导出的展示日志将被清理；取消或保存失败保留原始数据。",
            13f, UiColors.muted), LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8); bottomMargin = context.dp(12)
        })
        val export = label(context, "综合导出 ZIP", 12f, android.R.color.white, true, Gravity.CENTER)
        export.background = gradientBackground(context, UiColors.limeDark, UiColors.forest, 11f)
        root.addView(export, LinearLayout.LayoutParams(-1, context.dp(46)))
        export.setOnClickListener { dialog?.dismiss(); showConfirmation() }
        root.addView(label(context,
            "统一打包全部可用已封存采集归档（含会话样本、截图、OCR、节点树）、运行诊断、异常证据及最近展示日志",
            12f, UiColors.muted), LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8); bottomMargin = context.dp(6)
        })
        root.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(label(context, "关闭", 14f, UiColors.accentDark, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(64); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
        }, LinearLayout.LayoutParams(-1, context.dp(44)))
        dialog = showUiDialog(context, root, 0.92f)
    }

    private fun showConfirmation() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, "综合导出 ZIP", 19f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(label(context,
            "采集状态和已封存数据未接入。本阶段只展示确认界面，不会读取、打包或写入文件。",
            13f, UiColors.secondary), LinearLayout.LayoutParams(-1, context.dp(82)))
        root.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(label(context, "取消", 14f, UiColors.muted, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(72); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
            addView(label(context, "导出 ZIP", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
                minWidth = context.dp(82); minHeight = context.dp(44)
                setOnClickListener {
                    dialog?.dismiss()
                    Toast.makeText(context, "本阶段没有创建或导出文件", Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(-2, context.dp(44)).apply { marginStart = context.dp(6) })
        }, LinearLayout.LayoutParams(-1, context.dp(48)))
        dialog = showUiDialog(context, root, 0.92f)
    }
}
