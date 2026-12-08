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

class ExportPreview(
    private val context: Context,
    private val previewState: PreviewState = PreviewState.IDLE,
    private val sealedCount: Int = 0,
    private val activeCount: Int = 0,
    private val onExport: (() -> Unit)? = null
) {
    // Constructor values are visual test fixtures only; never infer real capture state.
    enum class PreviewState { IDLE, RUNNING, SEALING }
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
            "仅导出本应用已持久化且通过隐私校验的观测记录。取消或保存失败时，观测数据保持不变。",
            13f, UiColors.muted), LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8); bottomMargin = context.dp(12)
        })
        val export = label(context, "综合导出 ZIP", 12f, android.R.color.white, true, Gravity.CENTER)
        export.background = gradientBackground(context, UiColors.limeDark, UiColors.forest, 11f)
        root.addView(export, LinearLayout.LayoutParams(-1, context.dp(44)))
        export.setOnClickListener {
            dialog?.dismiss()
            if (previewState == PreviewState.IDLE) showConfirmation() else showArchiveChoices()
        }
        root.addView(label(context,
            "导出有界留存范围内的结构化观测事件、异常证据、指标及已授权并校验的附件；未采集或不可用的证据标记缺失",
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

    private fun showArchiveChoices() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context, 18)
        root.addView(label(context, "综合导出 ZIP", 19f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(label(context, "界面示意 · 已有 $sealedCount 条已封存采集归档；另有 $activeCount 条采集尚未封存。",
            13f, UiColors.secondary))
        fun action(title: String, onClick: () -> Unit) {
            root.addView(label(context, title, 14f, UiColors.forest, true).apply {
                minHeight = context.dp(48)
                setOnClickListener { dialog?.dismiss(); onClick() }
            })
        }
        action("导出当前全部已封存数据") { showConfirmation() }
        action(if (previewState == PreviewState.RUNNING) "停止当前采集、封存后综合导出" else "等待当前采集封存后综合导出") {
            showSealConfirmation()
        }
        action("取消") {}
        dialog = showUiDialog(context, root)
    }

    private fun showSealConfirmation() {
        val running = previewState == PreviewState.RUNNING
        var dialog: android.app.Dialog? = null
        val root = vertical(context, 18)
        root.addView(label(context, if (running) "停止当前运行并封存采集" else "等待采集归档封存", 19f, UiColors.forest, true))
        root.addView(label(context,
            if (running) "这会停止当前运行，并让无障碍服务完成本轮采集清理与 ZIP 封存。\n\n只有检测到完整生成的 ZIP 后，才会进入综合导出确认。"
            else "运行请求已经停止，检测到采集目录仍处于封存流程。将等待 ZIP 完成，不会重新启动运行。\n\n只有检测到完整生成的 ZIP 后，才会进入综合导出确认。",
            13f, UiColors.secondary))
        root.addView(label(context, "界面示意 · 不会执行停止或封存。", 11f, UiColors.muted))
        root.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(label(context, "取消", 14f, UiColors.muted, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(72); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
            addView(label(context, if (running) "停止并等待封存" else "等待封存", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
                minHeight = context.dp(44)
                setOnClickListener {
                    dialog?.dismiss()
                    Toast.makeText(context, "本阶段未执行停止或封存", Toast.LENGTH_SHORT).show()
                }
            })
        })
        dialog = showUiDialog(context, root)
    }

    private fun showConfirmation() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, "综合导出 ZIP", 19f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(label(context,
            "仅导出本应用已持久化且通过隐私校验的结构化观测事件、异常证据、指标及已授权并校验的附件；未接入、未授权或损坏的证据会标记缺失。\n\n" +
                "系统将打开文件选择器供你指定 ZIP 保存位置。取消或保存失败时，观测数据保持不变。",
            14f, UiColors.secondary), LinearLayout.LayoutParams(-1, -2))
        root.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(label(context, "取消", 14f, UiColors.muted, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(72); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
            addView(label(context, "导出 ZIP", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
                minWidth = context.dp(82); minHeight = context.dp(44)
                setOnClickListener {
                    dialog?.dismiss()
                    val export = onExport
                    if (export != null) export() else Toast.makeText(context, "界面示意 · 未执行文件导出", Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(-2, context.dp(44)).apply { marginStart = context.dp(6) })
        }, LinearLayout.LayoutParams(-1, context.dp(48)))
        dialog = showUiDialog(context, root, 0.92f)
    }
}
