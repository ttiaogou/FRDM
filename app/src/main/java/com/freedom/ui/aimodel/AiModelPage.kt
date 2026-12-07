package com.freedom.ui.aimodel

import android.content.Context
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

/** AI configuration presentation only. No key value or network request is retained by this page. */
class AiModelPage(context: Context, private val onBack: () -> Unit) : LinearLayout(context) {
    private val services = listOf("OpenAI", "DeepSeek", "自定义兼容接口（高级）")
    private val models = mapOf(
        "OpenAI" to listOf("gpt-6.1-sol"),
        "DeepSeek" to listOf("DeepSeek Flash · 日常推荐", "DeepSeek Chat"),
        "自定义兼容接口（高级）" to emptyList()
    )
    private var selectedService = "DeepSeek"
    private var address = "https://api.deepseek.com"
    private var modelName = "deepseek-flash"
    private var selectedModel = "DeepSeek Flash · 日常推荐"
    private lateinit var modelSelector: LinearLayout
    private lateinit var modelListNotice: TextView
    private lateinit var addressValue: android.widget.TextView
    private lateinit var modelNameValue: android.widget.TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(context.color(UiColors.background))
        addView(header(), LayoutParams(-1, context.dp(58)))
        addView(fields(), LayoutParams(-1, 0, 1f))
    }

    private fun header(): View = FrameLayout(context).apply {
        val back = label(context, "‹", 34f, UiColors.forest, gravity = Gravity.CENTER)
        addView(back, FrameLayout.LayoutParams(context.dp(48), context.dp(54), Gravity.START or Gravity.CENTER_VERTICAL))
        back.setOnClickListener { onBack() }
        addView(label(context, "AI 模型配置", 19f, UiColors.forest, true, Gravity.CENTER),
            FrameLayout.LayoutParams(-1, context.dp(58)))
    }

    private fun fields(): View = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        val column = vertical(context).apply { setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(20)) }
        column.addView(label(context, "模型服务", 14f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(30)))
        column.addView(label(context, "选择模型服务商", 12f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, context.dp(28)))
        modelSelector = vertical(context)
        val service = spinner(services, services.indexOf(selectedService))
        (service.getChildAt(0) as Spinner).onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectedService = services[position]
                    when (selectedService) {
                        "OpenAI" -> { address = "https://api.openai.com/v1"; modelName = "gpt-6.1-sol" }
                        "DeepSeek" -> { address = "https://api.deepseek.com"; modelName = "deepseek-flash" }
                        else -> { address = ""; modelName = "" }
                    }
                    addressValue.text = address
                    modelNameValue.text = modelName
                    refreshModelSelector()
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        column.addView(service, LinearLayout.LayoutParams(-1, context.dp(48)))
        column.addView(modelSelector, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        modelListNotice = label(context, "模型列表仅为界面示例，未连接服务端。", 11f, UiColors.muted)
        column.addView(modelListNotice, LinearLayout.LayoutParams(-1, context.dp(24)))
        refreshModelSelector()
        column.addView(label(context, "API 地址", 12f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(4) })
        addressValue = valueBox(address)
        column.addView(addressValue, LinearLayout.LayoutParams(-1, context.dp(52)))
        addressValue.setOnClickListener { editText("API 地址", address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) {
            address = it; addressValue.text = it
        } }
        column.addView(label(context, "模型名称", 12f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(4) })
        modelNameValue = valueBox(modelName)
        column.addView(modelNameValue, LinearLayout.LayoutParams(-1, context.dp(52)))
        modelNameValue.setOnClickListener { editText("模型名称", modelName, InputType.TYPE_CLASS_TEXT) {
            modelName = it; modelNameValue.text = it
        } }
        column.addView(label(context, "API Key", 14f, UiColors.forest, true),
            LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(12) })
        column.addView(label(context, "当前状态：未设置 · 本阶段不会保存 API Key。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(28)))
        val key = valueBox("未设置 · 点击编辑")
        column.addView(key, LinearLayout.LayoutParams(-1, context.dp(52)))
        key.setOnClickListener { editApiKey() }
        column.addView(label(context, "点击编辑 API Key；输入内容不会保存或发送。", 11f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(28)))
        column.addView(label(context, "模型配置为界面预览，不会发起网络请求。", 11f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(26)))
        addView(column, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun refreshModelSelector() {
        modelSelector.removeAllViews()
        val options = models[selectedService].orEmpty()
        if (options.isEmpty()) {
            modelSelector.visibility = View.GONE
            modelListNotice.visibility = View.GONE
            selectedModel = ""
            return
        }
        modelSelector.visibility = View.VISIBLE
        modelListNotice.visibility = View.VISIBLE
        selectedModel = options.first()
        modelSelector.addView(label(context, "选择模型", 12f, UiColors.secondary),
            LinearLayout.LayoutParams(-1, context.dp(28)))
        val chooser = spinner(options, 0)
        val widget = chooser.getChildAt(0) as Spinner
        widget.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedModel = options[position]
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        modelSelector.addView(chooser, LinearLayout.LayoutParams(-1, context.dp(48)))
    }

    private fun spinner(items: List<String>, selected: Int) = FrameLayout(context).apply {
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
        addView(label(context, "⌄", 20f, UiColors.secondary, gravity = Gravity.CENTER),
            FrameLayout.LayoutParams(context.dp(36), -1, Gravity.END).apply {
                setMargins(0, 0, context.dp(6), 0)
            })
        getChildAt(1).setOnClickListener { spinner.performClick() }
    }

    private fun valueBox(value: String) = label(context, value, 14f, UiColors.forest).apply {
        setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
        background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        isClickable = true
    }

    private fun editText(title: String, initial: String, type: Int, onPreview: (String) -> Unit) {
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        content.addView(label(context, title, 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        val input = EditText(context).apply {
            setText(initial)
            inputType = type
            textSize = 16f
            setTextColor(context.color(UiColors.forest))
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        }
        content.addView(input, LinearLayout.LayoutParams(-1, context.dp(52)))
        val actions = horizontal(context).apply {
            gravity = Gravity.END
            addView(label(context, "取消", 14f, UiColors.muted, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(68); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
            addView(label(context, "保存", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
                minWidth = context.dp(72); minHeight = context.dp(44)
                setOnClickListener {
                    onPreview(input.text.toString().trim())
                    dialog?.dismiss()
                    Toast.makeText(context, "仅更新本页预览，没有保存配置", Toast.LENGTH_SHORT).show()
                }
            })
        }
        content.addView(actions, LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(8) })
        dialog = showUiDialog(context, content)
        input.post {
            input.requestFocus()
            dialog?.window?.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
    }

    private var dialog: android.app.Dialog? = null

    private fun editApiKey() {
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        content.addView(label(context, "API Key", 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        content.addView(label(context, "留空并保存将清除界面中的 Key 状态；本阶段不保存密钥。", 12f, UiColors.muted),
            LinearLayout.LayoutParams(-1, context.dp(34)))
        val input = EditText(context).apply {
            hint = "输入 API Key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            textSize = 16f
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        }
        content.addView(input, LinearLayout.LayoutParams(-1, context.dp(52)))
        content.addView(horizontal(context).apply {
            gravity = Gravity.END
            addView(label(context, "取消", 14f, UiColors.muted, gravity = Gravity.CENTER).apply {
                minWidth = context.dp(68); minHeight = context.dp(44); setOnClickListener { dialog?.dismiss() }
            })
            addView(label(context, "保存", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
                minWidth = context.dp(72); minHeight = context.dp(44)
                setOnClickListener {
                    input.text.clear()
                    dialog?.dismiss()
                    Toast.makeText(context, "本阶段不会保存或发送 API Key", Toast.LENGTH_SHORT).show()
                }
            })
        }, LinearLayout.LayoutParams(-1, context.dp(48)).apply { topMargin = context.dp(8) })
        dialog = showUiDialog(context, content)
        input.post {
            input.requestFocus()
            dialog?.window?.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
    }
}
