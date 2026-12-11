package com.freedom.ui.personalization

import com.freedom.ai.api.AiConfiguration
import com.freedom.ai.api.AiSettings
import com.freedom.ai.api.Personalization
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import com.freedom.ui.components.dp
import com.freedom.ui.components.backControl
import com.freedom.ui.components.choiceBox
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color

class PersonalizationPage(
    context: android.content.Context,
    private val ai: AiConfiguration,
    private val onPresented: () -> Unit,
    private val onBack: () -> Unit
) : LinearLayout(context) {
    private val selected = PersonalizationCatalog.groups.map { it.defaultIndex }.toMutableList()
    private val spinners = mutableListOf<Spinner>()
    private var busy = false
    private var readThread: Thread? = null
    private val main = Handler(Looper.getMainLooper())
    private val failure = label(context, "", 13f, UiColors.secondary).apply {
        visibility = View.GONE
        setPadding(context.dp(18), context.dp(8), context.dp(18), context.dp(8))
        setOnClickListener { loadOrSave(ai::settings) }
    }

    private fun loadOrSave(
        operation: () -> AiSettings,
        saved: Boolean = false
    ) {
        if (busy) return
        busy = true
        spinners.forEach { it.isEnabled = false }
        val worker = Thread {
            val result = runCatching(operation)
            val completed = Thread.currentThread()
            main.post {
                if (!saved) {
                    if (readThread !== completed) return@post
                    readThread = null
                }
                if (isAttachedToWindow) {
                    val firstPresentation = childCount == 0
                    if (firstPresentation) {
                        addView(header(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(54)))
                        addView(failure, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                    }
                    result.onSuccess { settings ->
                        val value = settings.personalization
                        PersonalizationCatalog.groups.forEachIndexed { index, group ->
                            selected[index] = group.ids.indexOf(value.ids[index])
                        }
                        failure.visibility = View.GONE
                        if (spinners.isEmpty()) {
                            addView(content(), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
                        } else {
                            restoreSelections()
                        }
                        spinners.forEach { it.isEnabled = true }
                        if (saved) Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        failure.text = if (saved) "配置保存失败，点击重新读取" else "配置读取失败，点击重试"
                        failure.visibility = View.VISIBLE
                        restoreSelections()
                    }
                    if (firstPresentation) {
                        setBackgroundColor(context.color(UiColors.background))
                        onPresented()
                    }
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

    private fun restoreSelections() {
        spinners.forEachIndexed { index, spinner ->
            if (spinner.selectedItemPosition != selected[index]) {
                spinner.setSelection(selected[index], false)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        loadOrSave(ai::settings)
    }

    override fun onDetachedFromWindow() {
        cancelRead()
        super.onDetachedFromWindow()
    }

    fun requestBack() {
        if (busy && readThread == null) {
            Toast.makeText(context, "正在保存配置，请稍候", Toast.LENGTH_SHORT).show()
            return
        }
        onBack()
    }

    init {
        orientation = VERTICAL
        // Until the first read completes, keep the home visible behind this touch-blocking page.
        isClickable = true
    }

    private fun header(): View =
        FrameLayout(context).apply {
            addView(
                label(context, "个性化", 19f, UiColors.forest, true, Gravity.CENTER),
                FrameLayout.LayoutParams(-1, context.dp(54)).apply {
                    marginStart = context.dp(48)
                    marginEnd = context.dp(48)
                }
            )
            addView(
                backControl(context, UiColors.forest, "返回首页", ::requestBack),
                FrameLayout.LayoutParams(context.dp(48), context.dp(54), Gravity.START or Gravity.TOP)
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
            addView(column, FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT))
        }

    private fun choiceGroup(
        group: ChoiceGroup,
        index: Int
    ): View =
        vertical(context).apply {
            setPadding(context.dp(2), context.dp(6), context.dp(2), context.dp(8))
            addView(
                label(context, group.label, 13f, UiColors.secondary).apply { minHeight = context.dp(28) },
                LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
            val wrapper = choiceBox(context, group.choices, selected[index], group.label) {
                !busy && failure.visibility != View.VISIBLE
            }
            val spinner = (wrapper.getChildAt(0) as Spinner).apply {
                onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: android.widget.AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        if (busy || failure.visibility == View.VISIBLE || parent?.isAttachedToWindow != true || position == selected[index]) return
                        val value = Personalization(
                            PersonalizationCatalog.groups.mapIndexed { i, choice ->
                                choice.ids[if (i == index) position else selected[i]]
                            }
                        )
                        loadOrSave({ ai.savePersonalization(value) }, saved = true)
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
            }
            spinners.add(spinner)
            addView(wrapper, LinearLayout.LayoutParams(-1, context.dp(48)))
            addView(line(context), LinearLayout.LayoutParams(-1, context.dp(1)).apply { topMargin = context.dp(8) })
        }
}
