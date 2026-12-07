package com.freedom.ui.ocr

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.freedom.ui.components.dp
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

/** UI-only OCR examples; no image selection, plugin discovery, installation, OCR, or file changes. */
class OcrPreviewScreens(private val context: Context) {
    private var managerDialog: android.app.Dialog? = null
    private var reviewDialog: android.app.Dialog? = null
    private var detailDialog: android.app.Dialog? = null

    fun showManager() {
        val root = vertical(context).apply {
            setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14))
            minimumHeight = context.dp(420)
        }
        root.addView(header("OCR 插件管理") { managerDialog?.dismiss() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(line(context))
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val body = vertical(context).apply {
            val card = vertical(context).apply {
                setPadding(context.dp(14), context.dp(11), context.dp(14), context.dp(11))
                background = context.roundedBackground(context.color(UiColors.surface), 12f)
                addView(label(context, "OCR 原图与识别结果人工核验", 14f, UiColors.forest, true),
                    LinearLayout.LayoutParams(-1, context.dp(26)))
                addView(label(context, "样本数量未接入；本阶段只预览列表页面。", 11f, UiColors.muted),
                    LinearLayout.LayoutParams(-1, context.dp(28)))
                addView(label(context, "可查看原图、标注图和识别文本，也可删除样本。", 11f, UiColors.muted),
                    LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
                setOnClickListener { managerDialog?.dismiss(); showReview() }
                isClickable = true
            }
            addView(card, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)).apply { topMargin = context.dp(10) })
            val plugin = horizontal(context).apply {
                setPadding(context.dp(2), context.dp(10), context.dp(2), context.dp(10))
                val text = vertical(context)
                text.addView(label(context, "Paddle OCR (PP-OCRv6 Small)", 14f, UiColors.forest, true),
                    LinearLayout.LayoutParams(-1, context.dp(26)))
                text.addView(label(context, "状态未接入 · 版本未读取", 11f, UiColors.muted),
                    LinearLayout.LayoutParams(-1, context.dp(22)))
                text.addView(label(context, "插件操作仅展示界面，不会安装或启动组件。", 11f, UiColors.muted),
                    LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(label(context, "›", 25f, UiColors.secondary, gravity = Gravity.CENTER),
                    LinearLayout.LayoutParams(context.dp(28), context.dp(42)))
                setOnClickListener { managerDialog?.dismiss(); showPluginActions() }
                isClickable = true
            }
            addView(plugin, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        scroll.addView(body, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(horizontal(context).apply {
            val test = actionButton("测试 OCR", pale = true) {
                managerDialog?.dismiss(); showTest()
            }
            val refresh = actionButton("刷新", pale = true) {
                Toast.makeText(context, "本阶段未执行插件扫描", Toast.LENGTH_SHORT).show()
            }
            val close = actionButton("关闭", pale = false) { managerDialog?.dismiss() }
            addView(test, LinearLayout.LayoutParams(0, context.dp(44), 1f))
            addView(refresh, LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
            addView(close, LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(10) })
        managerDialog = showUiDialog(context, root, 0.92f)
    }

    private fun showReview() {
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        root.addView(header("OCR 人工核验") { reviewDialog?.dismiss(); showManager() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(line(context))
        root.addView(label(context, "样本列表", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(42)))
        root.addView(label(context, "数量未接入；下方合成示例仅用于预览详情布局。", 11f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(30)))
        val sample = vertical(context).apply {
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
            addView(label(context, "合成示例 · 不代表实际 OCR 数据", 13f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(28)))
            addView(label(context, "识别文本：界面预览示例", 11f, UiColors.secondary),
                LinearLayout.LayoutParams(-1, context.dp(24)))
            addView(label(context, "状态：待核验（示意）", 11f, UiColors.muted),
                LinearLayout.LayoutParams(-1, context.dp(22)))
            setOnClickListener { reviewDialog?.dismiss(); showDetail() }
            isClickable = true
        }
        root.addView(sample)
        root.addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(horizontal(context).apply {
            addView(actionButton("全部删除", pale = false) { showDeletePreview() },
                LinearLayout.LayoutParams(0, context.dp(44), 1f))
            addView(actionButton("关闭", pale = false) { reviewDialog?.dismiss(); showManager() },
                LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(10) })
        reviewDialog = showUiDialog(context, root, 0.92f)
    }

    private fun showDetail() {
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(14)) }
        root.addView(header("OCR 样本详情") { detailDialog?.dismiss(); showReview() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(line(context))
        root.addView(label(context, "合成示例数据 · 仅展示详情布局", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(36)))
        root.addView(label(context, "OCR 识别文本", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(30)))
        root.addView(label(context, "这是一段用于界面预览的合成识别文本。", 14f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, context.dp(42)))
        root.addView(label(context, "置信度：示意值\n检测行数：示意值\n原图、裁剪图和标注图未接入。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(72)))
        val correction = android.widget.EditText(context).apply {
            hint = "纠错文本（仅页面预览）"
            textSize = 14f
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        }
        root.addView(correction, LinearLayout.LayoutParams(-1, context.dp(72)))
        root.addView(horizontal(context).apply {
            addView(actionButton("保存更正", pale = true) {
                Toast.makeText(context, "本阶段不会保存 OCR 更正", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, context.dp(44), 1f))
            addView(actionButton("删除样本", pale = false) { showDeletePreview() },
                LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
            addView(actionButton("关闭", pale = false) { detailDialog?.dismiss(); showReview() },
                LinearLayout.LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(8) })
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(10) })
        detailDialog = showUiDialog(context, root, 0.92f)
    }

    private fun showTest() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 独立测试") { dialog?.dismiss() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(label(context, "图片选择、连接验证和 OCR 测试均未接入。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(actionButton("选择图片（仅预览）", pale = true) {
            Toast.makeText(context, "本阶段不会打开系统图片选择器", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(actionButton("连接验证", pale = true) {
            Toast.makeText(context, "本阶段没有发起网络请求", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) })
        root.addView(actionButton("测试 OCR", pale = true) {
            Toast.makeText(context, "本阶段没有执行 OCR", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) })
        root.addView(actionButton("关闭", pale = false) { dialog?.dismiss(); showManager() },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { topMargin = context.dp(8) })
        dialog = showUiDialog(context, root, 0.92f)
    }

    private fun showPluginActions() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(12)) }
        root.addView(header("OCR 插件操作") { dialog?.dismiss(); showManager() }, LinearLayout.LayoutParams(-1, context.dp(48)))
        root.addView(label(context, "Paddle OCR (PP-OCRv6 Small)", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(32)))
        root.addView(label(context, "安装、更新和卸载均为界面预览，不会更改设备。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(46)))
        root.addView(actionButton("安装 / 重新安装", pale = true) { confirmPluginAction("安装 / 重新安装") },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) })
        root.addView(actionButton("重新扫描", pale = true) {
            Toast.makeText(context, "本阶段没有执行插件扫描", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) })
        root.addView(actionButton("卸载", pale = true) { confirmPluginAction("卸载") },
            LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) })
        root.addView(actionButton("下载失败状态预览", pale = false) {
            showPluginFailurePreview()
        }, LinearLayout.LayoutParams(-1, context.dp(44)).apply { bottomMargin = context.dp(8) })
        root.addView(actionButton("关闭", pale = false) { dialog?.dismiss(); showManager() }, LinearLayout.LayoutParams(-1, context.dp(44)))
        dialog = showUiDialog(context, root, 0.92f)
    }

    private fun confirmPluginAction(action: String) {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, action, 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(label(context, "本阶段只展示确认界面，不会执行插件操作。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(42)))
        root.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(actionButton("取消", pale = false) { dialog?.dismiss() })
            addView(actionButton("确认", pale = true) {
                dialog?.dismiss()
                Toast.makeText(context, "没有执行插件操作", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(-2, context.dp(44)).apply { marginStart = context.dp(8) })
        }, LinearLayout.LayoutParams(-1, context.dp(48)))
        dialog = showUiDialog(context, root)
    }

    private fun showPluginFailurePreview() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, "下载失败（界面示意）", 19f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(label(context, "此状态为预览，没有发起下载请求。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(42)))
        root.addView(actionButton("关闭", pale = false) { dialog?.dismiss() }, LinearLayout.LayoutParams(-1, context.dp(44)))
        dialog = showUiDialog(context, root)
    }

    private fun showDeletePreview() {
        var dialog: android.app.Dialog? = null
        val root = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        root.addView(label(context, "删除 OCR 样本", 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        root.addView(label(context, "合成样本仅用于界面预览，不会删除文件或数据。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(42)))
        root.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(actionButton("取消", pale = false) { dialog?.dismiss() })
            addView(actionButton("确认", pale = true) {
                dialog?.dismiss()
                Toast.makeText(context, "没有执行删除操作", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(-2, context.dp(44)).apply { marginStart = context.dp(8) })
        }, LinearLayout.LayoutParams(-1, context.dp(48)))
        dialog = showUiDialog(context, root)
    }

    private fun header(title: String, onBack: () -> Unit) = horizontal(context).apply {
        addView(label(context, "‹", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
            minWidth = context.dp(42); setOnClickListener { onBack() }
        })
        addView(label(context, title, 19f, UiColors.forest, true), LinearLayout.LayoutParams(0, -1, 1f))
        addView(label(context, "×", 28f, UiColors.forest, gravity = Gravity.CENTER).apply {
            minWidth = context.dp(36); setOnClickListener { onBack() }
        })
    }

    private fun actionButton(title: String, pale: Boolean, onClick: () -> Unit) =
        label(context, title, 13f, if (pale) UiColors.limeDark else UiColors.forest, pale, Gravity.CENTER).apply {
            minHeight = context.dp(44)
            background = if (pale) context.roundedBackground(context.color(UiColors.limeWash), 12f)
                else context.roundedBackground(context.color(UiColors.surface), 12f, context.color(UiColors.divider))
            setOnClickListener { onClick() }
        }
}
