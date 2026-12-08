package com.freedom.ui.aimodel

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.freedom.ai.api.AiCatalog
import com.freedom.ai.api.AiModelSystem
import com.freedom.ai.api.AiSettings
import com.freedom.ai.api.AiProvider
import com.freedom.ai.api.ModelSettings
import com.freedom.ai.api.KeyChange
import android.os.Build
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.freedom.ui.components.dp
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

/** Existing model page, backed by the single process AI configuration boundary. */
class AiModelPage(
    context: Context,
    private val ai: AiModelSystem,
    private val onBack: () -> Unit
) : LinearLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var dialog: android.app.Dialog? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(context.color(UiColors.background))
        addView(header(), LayoutParams(-1, context.dp(58)))
        replaceContent(label(context, "正在读取配置…", 13f, UiColors.secondary))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        change(ai::settings)
    }

    override fun onDetachedFromWindow() {
        dialog?.dismiss()
        dialog = null
        super.onDetachedFromWindow()
    }

    private fun replaceContent(view: View) {
        if (childCount > 1) removeViewAt(1)
        addView(view, LayoutParams(-1, 0, 1f))
    }

    private fun change(
        operation: () -> AiSettings,
        saved: Boolean = false
    ) {
        if (busy) return
        busy = true
        replaceContent(label(context, if (saved) "正在保存…" else "正在读取配置…", 13f, UiColors.secondary))
        Thread {
            val result = runCatching(operation)
            main.post {
                busy = false
                if (isAttachedToWindow) {
                    result
                        .onSuccess { value ->
                            replaceContent(fields(value))
                            if (saved) Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            replaceContent(
                                label(context, "配置读取或保存失败，点击重新读取", 13f, UiColors.secondary).apply {
                                    setOnClickListener { change(ai::settings) }
                                }
                            )
                            if (saved) Toast.makeText(context, "未确认保存成功，请重新读取配置", Toast.LENGTH_SHORT).show()
                        }
                }
            }
        }.start()
    }

    private fun header(): View =
        FrameLayout(context).apply {
            val back = label(context, "‹", 34f, UiColors.forest, gravity = Gravity.CENTER)
            addView(back, FrameLayout.LayoutParams(context.dp(48), context.dp(54), Gravity.START or Gravity.CENTER_VERTICAL))
            back.setOnClickListener { onBack() }
            addView(
                label(context, "AI 模型配置", 19f, UiColors.forest, true, Gravity.CENTER),
                FrameLayout.LayoutParams(-1, context.dp(58))
            )
        }

    private fun fields(settings: AiSettings): View =
        ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            val model = settings.model
            val column = vertical(context).apply { setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(20)) }

            fun caption(value: String) {
                column.addView(label(context, value, 12f, UiColors.secondary), LinearLayout.LayoutParams(-1, context.dp(34)))
            }

            fun field(
                value: String,
                action: () -> Unit
            ) {
                column.addView(
                    valueBox(value).apply { setOnClickListener { if (!busy) action() } },
                    LinearLayout.LayoutParams(-1, context.dp(52))
                )
            }

            fun save(
                address: String = model.address,
                name: String = model.model,
                key: KeyChange = KeyChange.Keep
            ) {
                change({ ai.saveModel(ModelSettings(model.provider, address, name, model.timeoutMillis), key) }, true)
            }

            column.addView(label(context, "模型服务", 14f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(30)))
            caption("选择模型服务商")
            val providers = AiProvider.entries
            val service = spinner(providers.map { it.label }, providers.indexOf(model.provider))
            (service.getChildAt(0) as Spinner).onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    val provider = providers[position]
                    if (provider != model.provider && !busy && service.isAttachedToWindow)
                        change({ ai.saveModel(ModelSettings(provider)) }, true)
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
            column.addView(service, LinearLayout.LayoutParams(-1, context.dp(48)))
            val presets = AiCatalog.models(model.provider)
            if (presets.isNotEmpty()) {
                caption("选择模型")
                val options = presets.map { it.label } + "手动配置模型"
                val selected = presets.indexOfFirst { it.id == model.model }.let { if (it < 0) presets.size else it }
                val chooser = spinner(options, selected)
                (chooser.getChildAt(0) as Spinner).onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: android.widget.AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        val preset = presets.getOrNull(position) ?: return
                        if (preset.id != model.model && !busy && chooser.isAttachedToWindow) save(name = preset.id)
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
                column.addView(chooser, LinearLayout.LayoutParams(-1, context.dp(48)))
                caption("本地模型预设，实际可用性以服务商接口为准。")
            }
            caption("API 地址")
            field(model.address.ifBlank { "点击填写 HTTPS 地址" }) {
                editText("API 地址", model.address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, 2048) {
                    save(address = it)
                }
            }
            caption("模型名称")
            field(model.model.ifBlank { "点击填写模型 ID" }) {
                editText("模型名称", model.model, InputType.TYPE_CLASS_TEXT, 256) { save(name = it) }
            }
            column.addView(
                label(context, "API Key", 14f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(12) }
            )
            caption(if (settings.hasKey) "当前状态：已加密保存" else "当前状态：未设置")
            field(if (settings.hasKey) "•••••••• · 点击编辑" else "未设置 · 点击编辑") {
                editText("API Key（留空保存将清除）", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 8192, true) {
                    save(key = if (it.isBlank()) KeyChange.Clear else KeyChange.Replace(it))
                }
            }
            caption("密钥不回显；更换服务商或地址会清除旧密钥及授权。")
            caption("云端对话处理授权")
            column.addView(
                label(
                    context,
                    "启用后，合格聊天文字和提示词将经脱敏发送至上述 HTTPS 服务商生成草稿。默认关闭，可随时撤回。保存配置本身不会发起模型请求。",
                    12f, UiColors.secondary
                ),
                LinearLayout.LayoutParams(-1, -2)
            )
            field(if (settings.cloudGranted) "已授权 · 点击撤回" else "未授权 · 点击授权") {
                if (settings.cloudGranted) change({ ai.setCloudConsent(false) }, true)
                else android.app.AlertDialog
                    .Builder(context)
                    .setTitle("授权云端模型处理")
                    .setMessage("同意将合格聊天文字及提示词发送给当前配置的模型服务商？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("同意") { _, _ -> change({ ai.setCloudConsent(true) }, true) }
                    .show()
                    .also { dialog = it }
            }
            addView(column, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        }

    private fun spinner(
        items: List<String>,
        selected: Int
    ) = FrameLayout(context).apply {
        background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        val spinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, items).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(selected.coerceAtLeast(0), false)
            background = ColorDrawable(Color.TRANSPARENT)
            setPadding(context.dp(8), context.dp(2), context.dp(36), context.dp(2))
        }
        addView(spinner, FrameLayout.LayoutParams(-1, -1))
        addView(
            label(context, "⌄", 20f, UiColors.secondary, gravity = Gravity.CENTER),
            FrameLayout.LayoutParams(context.dp(36), -1, Gravity.END).apply {
                setMargins(0, 0, context.dp(6), 0)
            }
        )
        getChildAt(1).setOnClickListener { spinner.performClick() }
    }

    private fun valueBox(value: String) =
        label(context, value, 14f, UiColors.forest).apply {
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
            isClickable = true
        }

    private fun editText(
        title: String,
        initial: String,
        type: Int,
        limit: Int,
        secret: Boolean = false,
        onSave: (String) -> Unit
    ) {
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        content.addView(label(context, title, 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        val input = EditText(context).apply {
            inputType = type
            setText(initial)
            filters = arrayOf(android.text.InputFilter.LengthFilter(limit))
            isSaveEnabled = false
            if (secret) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            textSize = 16f
            setTextColor(context.color(UiColors.forest))
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        }
        content.addView(input, LinearLayout.LayoutParams(-1, context.dp(52)))
        content.addView(
            horizontal(context).apply {
                gravity = Gravity.END
                addView(
                    label(context, "取消", 14f, UiColors.muted, gravity = Gravity.CENTER).apply {
                        minWidth = context.dp(68);
                        minHeight = context.dp(44)
                        setOnClickListener {
                            input.text.clear();
                            dialog?.dismiss()
                        }
                    }
                )
                addView(
                    label(context, "保存", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
                        minWidth = context.dp(72);
                        minHeight = context.dp(44)
                        setOnClickListener {
                            val value = input.text.toString()
                            input.text.clear()
                            dialog?.dismiss()
                            onSave(value.trim())
                        }
                    }
                )
            },
            LinearLayout.LayoutParams(-1, context.dp(48))
        )
        dialog = showUiDialog(context, content)
        if (secret) dialog?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        dialog?.setOnDismissListener { input.text.clear() }
        input.post {
            input.requestFocus()
            dialog?.window?.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
    }
}
