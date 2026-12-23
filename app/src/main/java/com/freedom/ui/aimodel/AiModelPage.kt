package com.freedom.ui.aimodel

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.freedom.ai.api.AiCatalog
import com.freedom.ai.api.AiConfiguration
import com.freedom.ai.api.AiSettings
import com.freedom.ai.api.AiProvider
import com.freedom.ai.api.ModelSettings
import com.freedom.ai.api.KeyChange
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
import com.freedom.ui.components.choiceBox
import com.freedom.ui.components.dialogActions
import com.freedom.ui.components.label
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

/** Existing model page, backed by the single process AI configuration boundary. */
class AiModelPage(
    context: Context,
    private val ai: AiConfiguration,
    private val onSaveFinished: () -> Unit,
    private val onPresented: () -> Unit,
) : LinearLayout(context) {
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var readThread: Thread? = null
    private var dialog: android.app.Dialog? = null
    private var confirmed: AiSettings? = null
    private var renderFields: ((AiSettings) -> Unit)? = null
    private val selectors = mutableListOf<Spinner>()
    private val status = label(context, "", 13f, UiColors.panelError).apply {
        visibility = View.GONE
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
        setOnClickListener { change(ai::settings) }
    }

    init {
        orientation = VERTICAL
        addView(status, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        change(ai::settings)
    }

    override fun onDetachedFromWindow() {
        cancelRead()
        dialog?.dismiss()
        dialog = null
        super.onDetachedFromWindow()
    }

    fun requestLeave(): Boolean {
        if (busy && readThread == null) {
            Toast.makeText(context, "正在保存配置，请稍候", Toast.LENGTH_SHORT).show()
            return false
        }
        cancelRead()
        dialog?.dismiss()
        dialog = null
        return true
    }

    private fun canEdit() = !busy && status.visibility == View.GONE

    private fun change(
        operation: () -> AiSettings,
        saved: Boolean = false
    ) {
        if (busy) return
        busy = true
        selectors.forEach { it.isEnabled = false }
        val worker = Thread {
            val result = runCatching(operation)
            val completed = Thread.currentThread()
            main.post {
                if (!saved) {
                    if (readThread !== completed) return@post
                    readThread = null
                }
                if (isAttachedToWindow) {
                    if (saved) onSaveFinished()
                    result.onSuccess { value ->
                        confirmed = value
                        if (renderFields == null) {
                            addView(fields(value), LayoutParams(-1, 0, 1f))
                        } else {
                            renderFields?.invoke(value)
                        }
                        status.visibility = View.GONE
                        selectors.forEach { it.isEnabled = true }
                        if (saved) Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        confirmed?.let { renderFields?.invoke(it) }
                        status.text = "配置读取或保存失败，点击重新读取"
                        status.visibility = View.VISIBLE
                        if (saved) Toast.makeText(context, "未确认保存成功，请重新读取配置", Toast.LENGTH_SHORT).show()
                    }
                    onPresented()
                }
                busy = false
            }
        }
        if (!saved) readThread = worker
        worker.start()
    }

    private fun cancelRead() {
        val worker = readThread ?: return
        readThread = null
        worker.interrupt()
        busy = false
    }

    private fun fields(settings: AiSettings): View =
        ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            val column = vertical(context).apply { setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(20)) }

            fun caption(parent: LinearLayout, value: String) {
                parent.addView(label(context, value, 12f, UiColors.panelMuted).apply { minHeight = context.dp(34) }, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
            }

            fun field(value: String, action: () -> Unit): TextView =
                valueBox(value).apply {
                    setOnClickListener { if (canEdit()) action() }
                    minHeight = context.dp(52)
                    column.addView(this, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
                }

            fun save(address: String? = null, name: String? = null, key: KeyChange = KeyChange.Keep) {
                val model = checkNotNull(confirmed).model
                change({
                    ai.saveModel(ModelSettings(model.provider, address ?: model.address, name ?: model.model, model.timeoutMillis), key)
                }, true)
            }

            column.addView(label(context, "模型服务", 14f, UiColors.background, true), LinearLayout.LayoutParams(-1, context.dp(30)))
            caption(column, "选择模型服务商")
            val providers = AiProvider.entries
            val service = choiceBox(context, providers.map { it.label }, providers.indexOf(settings.model.provider), "选择模型服务商", ::canEdit)
            val serviceSelector = service.getChildAt(0) as Spinner
            selectors.add(serviceSelector)
            serviceSelector.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val provider = providers[position]
                    if (canEdit() && service.isAttachedToWindow && provider != confirmed?.model?.provider) {
                        change({ ai.saveModel(ModelSettings(provider)) }, true)
                    }
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
            column.addView(service, LinearLayout.LayoutParams(-1, context.dp(48)))

            val modelSection = vertical(context)
            caption(modelSection, "选择模型")
            val chooser = choiceBox(context, emptyList(), 0, "选择模型", ::canEdit)
            val modelSelector = chooser.getChildAt(0) as Spinner
            selectors.add(modelSelector)
            modelSection.addView(chooser, LinearLayout.LayoutParams(-1, context.dp(48)))
            caption(modelSection, "本地模型预设，实际可用性以服务商接口为准。")
            column.addView(modelSection, LinearLayout.LayoutParams(-1, LayoutParams.WRAP_CONTENT))
            modelSelector.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val model = confirmed?.model ?: return
                    val preset = AiCatalog.models(model.provider).getOrNull(position) ?: return
                    if (canEdit() && chooser.isAttachedToWindow && preset.id != model.model) save(name = preset.id)
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }

            caption(column, "API 地址")
            val address = field("") {
                val model = checkNotNull(confirmed).model
                editText("API 地址", model.address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, 2048) {
                    save(address = it)
                }
            }
            caption(column, "模型名称")
            val name = field("") {
                val model = checkNotNull(confirmed).model
                editText("模型名称", model.model, InputType.TYPE_CLASS_TEXT, 256) { save(name = it) }
            }
            column.addView(
                label(context, "API Key", 14f, UiColors.background, true),
                LinearLayout.LayoutParams(-1, context.dp(34)).apply { topMargin = context.dp(12) }
            )
            val key = field("") {
                editText("API Key", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 8192, true) {
                    save(key = if (it.isBlank()) KeyChange.Clear else KeyChange.Replace(it))
                }
            }

            caption(column, "本地兜底回复")
            val fallback = field("") {
                editText("本地兜底回复", checkNotNull(confirmed).fallbackReply,
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, null) {
                    change({ ai.saveFallbackReply(it) }, true)
                }
            }
            caption(column, "每行填写一条候选回复，触发兜底时随机发送其中一条，留空则不发送。")

            var displayedProvider: AiProvider? = null
            renderFields = { value ->
                val model = value.model
                val providerPosition = providers.indexOf(model.provider)
                if (serviceSelector.selectedItemPosition != providerPosition) serviceSelector.setSelection(providerPosition, false)
                val presets = AiCatalog.models(model.provider)
                if (displayedProvider != model.provider) {
                    displayedProvider = model.provider
                    modelSection.visibility = if (presets.isEmpty()) View.GONE else View.VISIBLE
                    modelSelector.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, presets.map { it.label } + "手动配置模型").also {
                        it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                    }
                }
                val modelPosition = presets.indexOfFirst { it.id == model.model }.let { if (it < 0) presets.size else it }
                if (modelSelector.selectedItemPosition != modelPosition) modelSelector.setSelection(modelPosition, false)
                val addressText = model.address.ifBlank { "点击填写 HTTPS 地址" }
                val nameText = model.model.ifBlank { "点击填写模型 ID" }
                val keyText = "*".repeat(value.keyLength.coerceAtMost(24)) + if (value.keyLength > 24) "…" else ""
                if (address.text.toString() != addressText) address.text = addressText
                if (name.text.toString() != nameText) name.text = nameText
                if (key.text.toString() != keyText) key.text = keyText
                fallback.text = value.fallbackReply.ifBlank { "点击编辑（留空不发送）" }
            }
            renderFields?.invoke(settings)
            addView(column, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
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
        limit: Int?,
        secret: Boolean = false,
        onSave: (String) -> Unit
    ) {
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        content.addView(label(context, title, 19f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(44)))
        val input = EditText(context).apply {
            inputType = type
            setText(initial)
            if (limit != null) filters = arrayOf(android.text.InputFilter.LengthFilter(limit))
            if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) {
                gravity = Gravity.TOP or Gravity.START
                minLines = 4
                maxLines = 8
            }
            isSaveEnabled = false
            if (secret) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            textSize = 16f
            setTextColor(context.color(UiColors.forest))
            setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
            background = context.roundedBackground(context.color(UiColors.surface), 10f, context.color(UiColors.divider))
        }
        content.addView(input, LinearLayout.LayoutParams(-1,
            if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) LayoutParams.WRAP_CONTENT else context.dp(52)))
        if (secret) {
            content.addView(
                label(context, "保存密钥即允许向当前服务商发送脱敏对话；留空关闭。", 12f, UiColors.secondary),
                LinearLayout.LayoutParams(-1, -2)
            )
        }
        content.addView(
            dialogActions(context, "取消", "保存", onLeft = {
                input.text.clear()
                dialog?.dismiss()
            }, onRight = {
                val value = input.text.toString()
                input.text.clear()
                dialog?.dismiss()
                onSave(if (type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) value else value.trim())
            }),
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
