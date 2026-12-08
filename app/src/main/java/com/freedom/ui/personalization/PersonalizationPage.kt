package com.freedom.ui.personalization

import com.freedom.ai.api.AiConfiguration
import com.freedom.ai.api.AiSettings
import com.freedom.ai.api.Personalization
import com.freedom.conversation.api.ConversationData
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import com.freedom.ui.components.dp
import com.freedom.ui.components.gradientBackground
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

class PersonalizationPage(
    context: android.content.Context,
    private val ai: AiConfiguration,
    private val onBack: () -> Unit
) : LinearLayout(context) {
    private val selected = PersonalizationCatalog.groups.map { it.defaultIndex }.toMutableList()
    private var customText = ""
    private var busy = false
    private val main = Handler(Looper.getMainLooper())

    private fun replaceContent(view: View) {
        if (childCount > 1) removeViewAt(1)
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun loadOrSave(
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
                        .onSuccess { settings ->
                            val value = settings.personalization
                            PersonalizationCatalog.groups.forEachIndexed { index, group ->
                                selected[index] = group.ids.indexOf(value.ids[index])
                            }
                            customText = value.custom
                            replaceContent(content())
                            if (saved) Toast.makeText(context, "个性化设置已保存", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            replaceContent(
                                label(context, "配置读取或保存失败，点击重试", 13f, UiColors.secondary).apply {
                                    setOnClickListener { loadOrSave(ai::settings) }
                                }
                            )
                        }
                }
            }
        }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        loadOrSave(ai::settings)
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(context.color(UiColors.background))
        addView(header(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(54)))
        replaceContent(label(context, "正在读取配置…", 13f, UiColors.secondary))
    }

    private fun header(): View =
        FrameLayout(context).apply {
            val back = label(context, "‹", 34f, UiColors.forest, gravity = Gravity.CENTER)
            addView(back, FrameLayout.LayoutParams(context.dp(48), context.dp(54), Gravity.START or Gravity.TOP))
            back.setOnClickListener { onBack() }
            addView(
                label(context, "个性化", 19f, UiColors.forest, true, Gravity.CENTER),
                FrameLayout.LayoutParams(-1, context.dp(54))
            )
        }

    private fun content(): View =
        ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            val column = vertical(context).apply {
                setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(28))
            }
            PersonalizationCatalog.groups.forEachIndexed { index, group -> column.addView(choiceGroup(group, index)) }
            column.addView(
                label(context, "高级自定义", 14f, UiColors.secondary, true),
                LinearLayout.LayoutParams(-1, context.dp(32)).apply { topMargin = context.dp(8) }
            )
            column.addView(
                label(context, "还有什么特别的聊天习惯需要告诉 AI？", 13f, UiColors.secondary),
                LinearLayout.LayoutParams(-1, context.dp(30))
            )
            val custom = EditText(context).apply {
                setText(customText)
                textSize = 14f
                setTextColor(context.color(UiColors.forest))
                setHintTextColor(context.color(UiColors.muted))
                hint = "例如：不要频繁使用表情符号。\n不要每次回答都反问我。\n不要刻意讨好我。\n可以偶尔开玩笑。\n不要使用太官方的语气。"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                gravity = Gravity.TOP or Gravity.START
                minLines = 4
                maxLines = 7
                filters = arrayOf(InputFilter.LengthFilter(500))
                setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
                background = context.roundedBackground(
                    context.color(UiColors.surface), 10f,
                    context.color(UiColors.divider)
                )
            }
            column.addView(custom, LinearLayout.LayoutParams(-1, context.dp(132)))
            val status = label(context, "", 11f, UiColors.muted)
            column.addView(
                status,
                LinearLayout.LayoutParams(-1, context.dp(26)).apply {
                    topMargin = context.dp(2)
                }
            )
            val save = label(context, "保存个性化设置", 14f, android.R.color.white, true, Gravity.CENTER)
            save.background = gradientBackground(context, UiColors.limeDark, UiColors.forest, 12f)
            column.addView(save, LinearLayout.LayoutParams(-1, context.dp(46)).apply { topMargin = context.dp(6) })
            save.setOnClickListener {
                val value = Personalization(
                    PersonalizationCatalog.groups.mapIndexed { index, group ->
                        group.ids[selected[index]]
                    },
                    custom.text.toString()
                )
                loadOrSave({ ai.savePersonalization(value) }, saved = true)
            }
            column.addView(
                label(context, "本地记录说明", 13f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(32)).apply { topMargin = context.dp(18) }
            )
            column.addView(
                label(context, "本地聊天历史保留", 14f, UiColors.forest, true),
                LinearLayout.LayoutParams(-1, context.dp(30))
            )
            column.addView(
                label(
                    context,
                    "本地会话记录加密保存，自首次记录起保留 ${ConversationData.HISTORY_RETENTION_DAYS} 天，到期后在下次访问存储时自动清理；不影响陌陌内的原始聊天记录。",
                    11f, UiColors.muted
                ),
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            addView(column, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        }

    private fun choiceGroup(
        group: ChoiceGroup,
        index: Int
    ): View =
        vertical(context).apply {
            setPadding(context.dp(2), context.dp(6), context.dp(2), context.dp(8))
            addView(
                label(context, group.label, 13f, UiColors.secondary),
                LinearLayout.LayoutParams(-1, context.dp(28))
            )
            val wrapper = FrameLayout(context).apply {
                background = context.roundedBackground(
                    context.color(UiColors.surface), 10f,
                    context.color(UiColors.divider)
                )
            }
            val spinner = Spinner(context).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, group.choices).also {
                    it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                setSelection(selected[index], false)
                background = ColorDrawable(Color.TRANSPARENT)
                setPadding(context.dp(8), context.dp(2), context.dp(36), context.dp(2))
                dropDownVerticalOffset = context.dp(4)
                setPopupBackgroundDrawable(
                    context.roundedBackground(
                        context.color(UiColors.surface), 10f,
                        context.color(UiColors.divider)
                    )
                )
                onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: android.widget.AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        selected[index] = position
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
            }
            wrapper.addView(spinner, FrameLayout.LayoutParams(-1, context.dp(48)))
            val arrow = label(context, "⌄", 20f, UiColors.secondary, gravity = Gravity.CENTER)
            wrapper.addView(arrow, FrameLayout.LayoutParams(context.dp(36), context.dp(48), Gravity.END))
            arrow.setOnClickListener { spinner.performClick() }
            addView(wrapper, LinearLayout.LayoutParams(-1, context.dp(48)))
            addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)).apply { topMargin = context.dp(8) })
        }
}
