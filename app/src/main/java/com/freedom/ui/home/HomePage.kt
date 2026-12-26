package com.freedom.ui.home

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Toast
import android.widget.TextView
import com.freedom.accessibility.service.FreedomAccessibilityService
import com.freedom.business.privatemessages.PrivateReplyConfiguration
import com.freedom.business.receivedgreetings.GreetingConfiguration
import com.freedom.business.receivedgreetings.GreetingSetting
import com.freedom.FreedomApplication
import com.freedom.R
import com.freedom.ui.components.dp
import com.freedom.ui.components.dialogActions
import com.freedom.ui.components.fitNumericText
import com.freedom.ui.components.filledAction
import com.freedom.ui.components.horizontal
import com.freedom.ui.components.label
import com.freedom.ui.components.line
import com.freedom.ui.components.showUiDialog
import com.freedom.ui.components.runButtonBackground
import com.freedom.ui.components.renderHostRunControl
import com.freedom.ui.components.toggleRunControl
import com.freedom.ui.components.vertical
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import com.freedom.ui.theme.roundedBackground

/** Configuration home and its local, temporary editors. This page performs no business work. */
class HomePage(
    private val context: android.content.Context,
    private val onOpenMenu: (() -> Unit)? = null,
    private val onOpenPersonalization: (() -> Unit)? = null,
    private val onImageImport: (() -> Unit)? = null,
    private val onImageClear: (() -> Unit)? = null,
    private val onOpenExport: (() -> Unit)? = null
) : LinearLayout(context) {
    private enum class Field(
        val title: String,
        val helper: String,
        val age: Boolean = false,
        val greeting: GreetingSetting? = null
    ) {
        ACTIVE("活跃时间", "输入分钟；输入 0 表示不限；留空按 0 保存", greeting = GreetingSetting.ACTIVE),
        DISTANCE("最大距离", "输入km；输入 0 表示不限；留空按 0 保存", greeting = GreetingSetting.DISTANCE),
        MIN_AGE("最低年龄", "输入岁；输入 0 表示不限；留空按 0 保存", true, GreetingSetting.MIN_AGE),
        MAX_AGE("最高年龄", "输入岁；输入 0 表示不限；留空按 0 保存", true, GreetingSetting.MAX_AGE),
        PRIVATE_USERS("私聊回复人数", "输入人数；0 表示不限；留空按 0 保存"),
        ROUND_LIMIT("单轮招呼回复人数", "输入人数；0 表示处理全部符合条件的未读；留空按 0 保存", greeting = GreetingSetting.ROUND_LIMIT)
    }

    private val privateReplyConfiguration = PrivateReplyConfiguration(context)
    private val followUpLabels = mutableMapOf<Boolean, TextView>()
    private val greetingConfiguration = GreetingConfiguration(context)
    private var greetingSettings = greetingConfiguration.read()
    private var cardPage = 0
    private val valueLabels = mutableMapOf<Field, TextView>()
    private lateinit var targetLabel: TextView
    private val pageInset = context.dp(20)
    private val trailingWidth = context.dp(64)
    private val metricInset = context.dp(6)

    private fun valueText(field: Field): String =
        (if (field == Field.PRIVATE_USERS) privateReplyConfiguration.read()?.replyUsers
        else field.greeting?.let { greetingSettings?.get(it) })?.toString() ?: "—"
    private val selectedPackage get() = FreedomAccessibilityService.targetPackage
    private val targetName get() = if (selectedPackage == FreedomAccessibilityService.DEFAULT_TARGET) "陌陌" else selectedPackage
    private var runControl: ImageView? = null

    fun refreshConnectionState(startFeedback: Boolean = false) {
        runControl?.renderHostRunControl(startFeedback)
    }
    private var edgeTracking = false
    private var edgeDownX = 0f
    private var edgeDownY = 0f

    init {
        orientation = VERTICAL
        setBackgroundColor(context.color(UiColors.background))
        buildContent()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                edgeDownX = event.x
                edgeDownY = event.y
                edgeTracking = edgeDownX <= context.dp(26) && onOpenMenu != null
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> edgeTracking = false
            MotionEvent.ACTION_UP -> {
                val open = edgeTracking &&
                    event.x - edgeDownX >= context.dp(72) &&
                    kotlin.math.abs(event.y - edgeDownY) < context.dp(72)
                edgeTracking = false
                if (open) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    try {
                        super.dispatchTouchEvent(cancel)
                    } finally {
                        cancel.recycle()
                    }
                    onOpenMenu?.invoke()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event) || edgeTracking
    }

    private fun refreshValues() {
        valueLabels.forEach { (field, label) ->
            val value = valueText(field)
            if (label.text.toString() != value) {
                label.text = value
                label.contentDescription = "${field.title} $value${if (field.age) " 岁" else ""}"
            }
        }
    }

    private fun buildContent() {
        addView(header(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(68)))

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val body = vertical(context).apply {
            setPadding(pageInset, context.dp(10), pageInset, context.dp(8))
        }
        scroll.addView(body, FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        body.addView(targetSection())
        body.addView(personalizationRow(), marginParams(context.dp(2), context.dp(18), 0, 0))
        body.addView(followUpRow("消息拦截", false), marginParams(0, context.dp(4), 0, 0))
        body.addView(line(context), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))
        body.addView(followUpRow("图片预回复", true))
        body.addView(line(context), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(1)))
        body.addView(Space(context), LayoutParams(1, 0, 1f))
        body.addView(filterCard(), marginParams(0, context.dp(12), 0, 0))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(footer(), LayoutParams(LayoutParams.MATCH_PARENT, context.dp(88)))
    }

    private fun header(): View =
        horizontal(context).apply {
            setPadding(context.dp(26), 0, pageInset, 0)
            val title = horizontal(context).apply {
                addView(
                    View(context).apply { setBackgroundColor(context.color(UiColors.limeDark)) },
                    LayoutParams(context.dp(3), context.dp(26))
                )
                addView(label(context, "配置", 15f, UiColors.forest, true), marginParams(context.dp(7), 0, 0, 0))
                minimumHeight = context.dp(48)
                isClickable = onOpenMenu != null
                onOpenMenu?.let { setOnClickListener { it() } }
            }
            addView(title, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            val export = ImageView(context).apply {
                setImageResource(R.drawable.ic_floating_export)
                imageTintList = ColorStateList.valueOf(context.color(UiColors.forest))
                contentDescription = "日志导出 ZIP，选择保存路径"
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val horizontalPadding = (trailingWidth - context.dp(24)) / 2
                setPadding(horizontalPadding, context.dp(12), horizontalPadding, context.dp(12))
                isClickable = onOpenExport != null
                onOpenExport?.let { setOnClickListener { it() } }
            }
            addView(export, LayoutParams(trailingWidth, context.dp(48)))
        }

    private fun targetSection(): View =
        vertical(context).apply {
            addView(label(context, "选择目标应用", 11f, UiColors.muted), LayoutParams(-1, context.dp(22)))
            val row = horizontal(context).apply {
                targetLabel = label(context, targetName, 26f, UiColors.forest, true)
                targetLabel.minHeight = context.dp(54)
                addView(targetLabel, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(
                    homeChevron(down = true),
                    LayoutParams(trailingWidth, context.dp(54))
                )
                setOnClickListener { chooseTarget() }
                isClickable = true
            }
            addView(row)
            addView(line(context), LayoutParams(-1, context.dp(1)))
        }

    private fun personalizationRow(): View =
        horizontal(context).apply {
            setPadding(context.dp(2), context.dp(10), 0, context.dp(10))
            addView(
                View(context).apply { setBackgroundColor(context.color(UiColors.limeDark)) },
                LayoutParams(context.dp(3), context.dp(34))
            )
            addView(
                label(context, "个性化", 16f, UiColors.forest, true),
                LayoutParams(0, context.dp(34), 1f).apply { marginStart = context.dp(12) }
            )
            addView(
                homeChevron(down = false),
                LayoutParams(trailingWidth, context.dp(34))
            )
            isClickable = onOpenPersonalization != null
            onOpenPersonalization?.let { setOnClickListener { it() } }
        }

    private fun homeChevron(down: Boolean): View =
        FrameLayout(context).apply {
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_home_chevron)
                imageTintList = ColorStateList.valueOf(context.color(UiColors.secondary))
                rotation = if (down) 90f else 0f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(context.dp(24), context.dp(24), Gravity.CENTER))
        }

    private fun followUpValue(image: Boolean): String {
        val settings = privateReplyConfiguration.read() ?: return "读取失败"
        return (if (image) settings.image else settings.interception).toString()
    }

    fun refreshFollowUpSettings() {
        followUpLabels.forEach { (image, view) ->
            view.text = followUpValue(image)
            view.contentDescription = (if (image) "图片预回复 " else "消息拦截 ") + view.text
        }
    }

    private fun followUpRow(title: String, image: Boolean): View =
        horizontal(context).apply {
            minimumHeight = context.dp(54)
            addView(label(context, title, 14f, UiColors.forest, true), LayoutParams(0, -2, 1f))
            val value = label(context, followUpValue(image), 20f, UiColors.forest, true, Gravity.END)
            value.contentDescription = "$title ${value.text}"
            followUpLabels[image] = value
            addView(value, LayoutParams(-2, -2))
            setOnClickListener { editFollowUp(image, title) }
        }

    private fun editFollowUp(image: Boolean, title: String) {
        val settings = privateReplyConfiguration.read()
        if (settings == null) {
            Toast.makeText(context, "配置不可读取", Toast.LENGTH_SHORT).show()
            return
        }
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        content.addView(label(context, title, 19f, UiColors.forest, true), LayoutParams(-1, context.dp(44)))
        val input = editField(title, 18f, true).apply {
            setText((if (image) settings.image else settings.interception).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        content.addView(input, LayoutParams(-1, context.dp(52)))
        content.addView(label(context, "累计回复达到阈值后执行；0 表示关闭", 12f, UiColors.muted),
            marginParams(0, context.dp(8), 0, context.dp(6)))
        if (image) {
            content.addView(android.widget.Button(context).apply {
                text = "导入图片（已导入 ${settings.resources.size} 张）"
                setOnClickListener { windowDialog?.dismiss(); onImageImport?.invoke() }
            }, LayoutParams(-1, -2))
            if (settings.resources.isNotEmpty()) content.addView(android.widget.Button(context).apply {
                text = "清空图片池"
                setOnClickListener {
                    android.app.AlertDialog.Builder(context).setTitle("清空图片池")
                        .setMessage("只删除 Freedom 相册中的已导入副本，不删除原始图片。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空") { _, _ -> windowDialog?.dismiss(); onImageClear?.invoke() }.show()
                }
            }, LayoutParams(-1, -2))
        }
        val error = label(context, "", 12f, UiColors.error).apply { minHeight = context.dp(28) }
        content.addView(error, LayoutParams(-1, -2))
        content.addView(dialogActions(context, "取消", "保存", onLeft = { windowDialog?.dismiss() }, onRight = {
            val value = parseIntegerInput(input.text.toString())
            val failure = if (value == null) "请输入有效数字" else privateReplyConfiguration.saveThreshold(image, value)
            if (failure != null) error.text = failure
            else { windowDialog?.dismiss(); refreshFollowUpSettings() }
        }), LayoutParams(-1, context.dp(48)))
        windowDialog = showUiDialog(context, content)
    }

    private fun filterCard(): View =
        object : LinearLayout(context) {
            private val viewport = FrameLayout(context).apply {
                setMeasureAllChildren(true)
                clipChildren = true
            }
            private val filterPage = vertical(context).apply {
                addView(label(context, "筛选条件", 15f, android.R.color.white, true), marginParams(0, context.dp(4), 0, context.dp(4)))
                addMetric(Field.ACTIVE, "分钟（0为不限）")
                addMetric(Field.DISTANCE, "km（0为不限）")
                addAgeRange()
            }
            private val keywordPage = filterKeywordsPage()
            private val greetingPage = vertical(context).apply {
                addView(label(context, "消息回复人数", 15f, android.R.color.white, true), marginParams(0, context.dp(4), 0, context.dp(4)))
                addMetric(Field.PRIVATE_USERS, "人（0为不限）")
                addReadingCheck("私聊个人动态阅读", { privateReplyConfiguration.read()?.readPersonalDynamics }, privateReplyConfiguration::saveReadPersonalDynamics)
                addMetric(Field.ROUND_LIMIT, "人（0为全部合格未读）")
                addReadingCheck("招呼个人动态阅读", { greetingConfiguration.read()?.readPersonalDynamics }, greetingConfiguration::saveReadPersonalDynamics)
            }
            private val pages = listOf(filterPage, keywordPage, greetingPage)
            private val pageTitles = listOf("筛选条件", "聊天内容过滤", "消息回复人数")
            private val dots = pages.map { View(context) }
            private var offset = cardPage.toFloat()
            private var animation: ValueAnimator? = null
            private var downX = 0f
            private var downY = 0f
            private var horizontalDrag = false

            init {
                orientation = VERTICAL
                isClickable = true
                setPadding(context.dp(18), context.dp(10), context.dp(18), context.dp(16))
                background = context.roundedBackground(context.color(UiColors.darkPanel), 14f)
                clipToOutline = true
                addView(horizontal(context).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    setPadding(0, 0, metricInset, 0)
                    dots.forEachIndexed { index, dot ->
                        addView(dotControl(dot, index), LayoutParams(context.dp(20), context.dp(44)))
                    }
                }, LayoutParams(-1, context.dp(44)))
                pages.forEach { viewport.addView(it, FrameLayout.LayoutParams(-1, -2)) }
                addView(viewport, LayoutParams(-1, -2))
                viewport.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> render(offset) }
                updateIndicator()
                render(offset)
            }

            private fun dotControl(dot: View, page: Int): View =
                FrameLayout(context).apply {
                    contentDescription = pageTitles[page]
                    addView(dot, FrameLayout.LayoutParams(context.dp(8), context.dp(8), Gravity.END or Gravity.CENTER_VERTICAL))
                    setOnClickListener { settle(page) }
                }

            private fun updateIndicator() {
                dots.forEachIndexed { index, dot ->
                    dot.background = context.roundedBackground(
                        context.color(if (index == cardPage) UiColors.lime else UiColors.panelMuted), 4f
                    )
                    (dot.parent as View).isSelected = index == cardPage
                }
            }

            private fun render(position: Float) {
                offset = position.coerceIn(0f, pages.lastIndex.toFloat())
                val width = viewport.width.toFloat()
                pages.forEachIndexed { index, page ->
                    page.translationX = (index - offset) * width
                    page.visibility = if (kotlin.math.abs(index - offset) < 1f) View.VISIBLE else View.INVISIBLE
                    page.importantForAccessibility = if (index == cardPage) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                        else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            }

            private fun settle(page: Int) {
                if (cardPage == 1 && page != 1) {
                    keywordPage.findFocus()?.let { focused ->
                        val ime = context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                        ime?.hideSoftInputFromWindow(focused.windowToken, 0)
                        focused.clearFocus()
                    }
                }
                cardPage = page
                updateIndicator()
                animation?.cancel()
                val target = page.toFloat()
                if (offset == target) {
                    render(target)
                    return
                }
                animation = ValueAnimator.ofFloat(offset, target).apply {
                    duration = 220L
                    interpolator = android.view.animation.DecelerateInterpolator()
                    addUpdateListener { render(it.animatedValue as Float) }
                    start()
                }
            }

            private fun beginDrag(event: MotionEvent): Boolean {
                val dx = event.x - downX
                val dy = event.y - downY
                if (kotlin.math.abs(dx) <= context.dp(18) || kotlin.math.abs(dx) <= kotlin.math.abs(dy)) return false
                horizontalDrag = true
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }

            override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        horizontalDrag = false
                    }
                    MotionEvent.ACTION_MOVE -> if (beginDrag(event)) return true
                }
                return animation?.isRunning == true || super.onInterceptTouchEvent(event)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        horizontalDrag = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!horizontalDrag && !beginDrag(event)) return true
                        if (animation?.isRunning == true) return true
                        val origin = cardPage.toFloat()
                        if (viewport.width > 0) render(origin - (event.x - downX) / viewport.width)
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (horizontalDrag) {
                            val page = if (event.actionMasked == MotionEvent.ACTION_UP)
                                homeCardPage(cardPage, event.x - downX, event.y - downY, context.dp(48).toFloat())
                            else cardPage
                            horizontalDrag = false
                            parent.requestDisallowInterceptTouchEvent(false)
                            settle(page)
                            return true
                        }
                    }
                }
                return super.onTouchEvent(event)
            }

            override fun onDetachedFromWindow() {
                animation?.cancel()
                render(cardPage.toFloat())
                horizontalDrag = false
                super.onDetachedFromWindow()
            }
        }

    private fun LinearLayout.addReadingCheck(title: String, read: () -> Boolean?, save: (Boolean) -> Boolean) {
        val initial = read()
        addView(horizontal(context).apply {
            setPadding(metricInset, 0, metricInset, 0)
            addView(label(context, title, 13f, UiColors.panelMuted), LayoutParams(0, context.dp(44), 1f))
            addView(android.widget.CheckBox(context).apply {
                contentDescription = title
                buttonTintList = ColorStateList.valueOf(context.color(UiColors.lime))
                isChecked = initial == true
                isEnabled = initial != null
                setOnClickListener {
                    val saved = try { save(isChecked) } catch (_: RuntimeException) { false }
                    val current = read()
                    isChecked = current == true
                    isEnabled = current != null
                    if (!saved) Toast.makeText(context, "配置保存失败", Toast.LENGTH_SHORT).show()
                }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, context.dp(44)))
        }, LayoutParams(-1, context.dp(44)))
    }

    private fun LinearLayout.addMetric(
        field: Field,
        note: String
    ) {
        val row = horizontal(context).apply {
            setPadding(metricInset, context.dp(7), metricInset, context.dp(2))
            addView(label(context, field.title, 13f, UiColors.panelMuted), LayoutParams(0, context.dp(40), 1f))
            val number = label(context, valueText(field), 34f, UiColors.lime, false, Gravity.END).apply { fitNumericText(34) }
            number.contentDescription = "${field.title} ${valueText(field)}"
            valueLabels[field] = number
            addView(number, LayoutParams(context.dp(54), context.dp(40)))
            setOnClickListener { editValue(field) }
            isClickable = true
        }
        addView(row, LayoutParams(-1, context.dp(44)))
        addView(
            label(context, note, 10f, UiColors.panelMuted, gravity = Gravity.END),
            marginParams(0, 0, metricInset, context.dp(7))
        )
        addView(line(context, UiColors.panelDivider), LayoutParams(-1, context.dp(1)))
    }

    private fun LinearLayout.addAgeRange() {
        addView(
            horizontal(context).apply {
                setPadding(context.dp(6), context.dp(12), context.dp(6), context.dp(2))
                addView(label(context, "年龄限制", 13f, UiColors.panelMuted), LayoutParams(0, context.dp(34), 1f))
                addAgeValue(Field.MIN_AGE)
                addView(
                    label(context, "—", 15f, UiColors.panelMuted, gravity = Gravity.CENTER),
                    LayoutParams(context.dp(30), context.dp(34))
                )
                addAgeValue(Field.MAX_AGE)
                addView(label(context, "岁", 13f, UiColors.panelMuted), marginParams(context.dp(8), 0, 0, 0))
            },
            LayoutParams(-1, context.dp(48))
        )
        addView(
            label(context, "0为不限 · 点击数值编辑", 10f, UiColors.panelMuted),
            marginParams(context.dp(6), context.dp(5), 0, 0)
        )
    }

    private fun LinearLayout.addAgeValue(field: Field) {
        val value = label(context, valueText(field), 15f, android.R.color.white, true, Gravity.CENTER).apply { fitNumericText(15) }
        value.background = context.roundedBackground(context.color(UiColors.ageInput), 8f, context.color(UiColors.ageStroke))
        value.contentDescription = "${field.title} ${valueText(field)} 岁"
        valueLabels[field] = value
        addView(value, LayoutParams(context.dp(52), context.dp(34)))
        value.setOnClickListener { editValue(field) }
    }

    private fun footer(): View =
        horizontal(context).apply {
            setPadding(pageInset, context.dp(8), pageInset, context.dp(8))
            val control = ImageView(context).apply {
                background = runButtonBackground(context, 28f)
                scaleType = ImageView.ScaleType.CENTER
                setOnClickListener {
                    toggleRunControl(context)
                }
            }
            runControl = control
            refreshConnectionState()
            addView(control, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(56)))
        }

    private fun chooseTarget() {
        val content = vertical(context).apply {
            setPadding(context.dp(18), context.dp(15), context.dp(18), context.dp(10))
            addView(label(context, "选择目标应用", 19f, UiColors.forest, true), LayoutParams(-1, context.dp(48)))
            listOf("陌陌", "自定义应用包名").forEach { item ->
                val row = label(context, item, 15f, UiColors.forest)
                row.minimumHeight = context.dp(52)
                row.setPadding(context.dp(4), 0, 0, 0)
                addView(row, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
                row.setOnClickListener {
                    if (item == "陌陌") {
                        FreedomAccessibilityService.setTargetPackage(FreedomAccessibilityService.DEFAULT_TARGET)
                        targetLabel.text = targetName
                        windowDialog?.dismiss()
                    } else {
                        windowDialog?.dismiss()
                        editTargetPackage()
                    }
                }
            }
        }
        windowDialog = showUiDialog(context, content, 0.9f)
    }

    private var windowDialog: android.app.Dialog? = null

    override fun onDetachedFromWindow() {
        windowDialog?.dismiss()
        windowDialog = null
        super.onDetachedFromWindow()
    }

    private fun editTargetPackage() {
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(10)) }
        content.addView(label(context, "监控目标", 19f, UiColors.forest, true), LayoutParams(-1, context.dp(42)))
        content.addView(
            label(context, "输入需要监控的 Android 应用包名", 13f, UiColors.secondary),
            LayoutParams(-1, context.dp(34))
        )
        val input = editField("例如 com.immomo.momo", 16f, false).apply {
            setText(selectedPackage)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        content.addView(input, LayoutParams(-1, context.dp(52)))
        val error = label(context, "", 12f, UiColors.error).apply { minHeight = context.dp(28) }
        content.addView(error, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        val actions = dialogActions(context, "取消", "保存目标", onLeft = { windowDialog?.dismiss() }, onRight = {
            val candidate = input.text.toString().trim()
            if (!isAndroidPackageName(candidate)) {
                error.text = "请输入有效的 Android 应用包名"
            } else {
                FreedomAccessibilityService.setTargetPackage(candidate)
                windowDialog?.dismiss()
                targetLabel.text = targetName
                Toast.makeText(context, "已设置本次进程的监控目标，没有启动应用", Toast.LENGTH_SHORT).show()
            }
        })
        content.addView(actions, LayoutParams(-1, context.dp(48)))
        windowDialog = showUiDialog(context, content)
        input.post {
            input.requestFocus()
            windowDialog?.window?.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
    }

    private fun filterKeywordsPage(): View = vertical(context).apply {
        val ai = (context.applicationContext as FreedomApplication).aiModel
        val current = runCatching { ai.settings().filterKeywords }.getOrNull()
        addView(label(context, "聊天内容过滤", 15f, android.R.color.white, true),
            marginParams(0, context.dp(4), 0, context.dp(4)))
        addView(label(context, "每行一个关键词，留空不进行过滤", 11f, UiColors.panelMuted),
            marginParams(0, 0, 0, context.dp(6)))
        val input = editField("输入关键词", 14f, false).apply {
            setSingleLine(false)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION
            gravity = Gravity.TOP or Gravity.START
            setTextColor(context.color(android.R.color.white))
            setHintTextColor(context.color(UiColors.panelMuted))
            background = context.roundedBackground(context.color(UiColors.ageInput), 8f, context.color(UiColors.ageStroke))
            isVerticalScrollBarEnabled = true
            isEnabled = current != null
            setText(current.orEmpty())
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> view.parent.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.parent.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
        addView(input, LayoutParams(-1, context.dp(144)))
        val save = filledAction(context, "保存关键词", true) {
            if (runCatching { ai.saveFilterKeywords(input.text.toString()) }.isSuccess) {
                Toast.makeText(context, "配置已更新", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "配置保存失败", Toast.LENGTH_SHORT).show()
            }
        }.apply { isEnabled = current != null }
        addView(save, marginParams(0, context.dp(8), 0, 0))
        if (current == null) {
            addView(label(context, "配置不可读取", 12f, UiColors.panelError), LayoutParams(-1, -2))
        }
    }

    private fun editValue(field: Field) {
        val content = vertical(context).apply { setPadding(context.dp(18), context.dp(14), context.dp(18), context.dp(10)) }
        content.addView(label(context, field.title, 19f, UiColors.forest, true), LayoutParams(-1, context.dp(44)))
        val hint = if (field.age) "0–120" else field.title
        val input = editField(hint, 18f, true).apply {
            setText(valueText(field))
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        content.addView(input, LayoutParams(-1, context.dp(52)))
        content.addView(
            label(context, field.helper, 12f, UiColors.muted),
            marginParams(0, context.dp(8), 0, context.dp(6))
        )
        val error = label(context, "", 12f, UiColors.error).apply { minHeight = context.dp(28) }
        content.addView(error, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        content.addView(
            dialogActions(context, "取消", "保存", onLeft = { windowDialog?.dismiss() }, onRight = {
                val number = parseIntegerInput(input.text.toString())
                val message = when {
                    number == null -> "请输入有效数字"
                    number < 0 -> "请输入大于或等于 0 的数字"
                    field.age && number > 120 -> "年龄范围应为 0–120"
                    else -> null
                }
                if (message != null) {
                    error.text = message
                } else {
                    val saved = if (field == Field.PRIVATE_USERS) privateReplyConfiguration.saveReplyUsers(number ?: 0)
                        else greetingConfiguration.save(checkNotNull(field.greeting), number ?: 0)
                    if (!saved) {
                        error.text = "配置不可读取或保存失败"
                        return@dialogActions
                    }
                    greetingSettings = greetingConfiguration.read()
                    windowDialog?.dismiss()
                    refreshValues()
                    Toast.makeText(context, "配置已更新", Toast.LENGTH_SHORT).show()
                }
            }),
            LayoutParams(-1, context.dp(48))
        )
        windowDialog = showUiDialog(context, content)
        input.post {
            input.requestFocus()
            windowDialog?.window?.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
    }

    private fun editField(
        hintText: String,
        size: Float,
        numeric: Boolean
    ) = EditText(context).apply {
        hint = hintText
        textSize = size
        setTextColor(context.color(UiColors.forest))
        setHintTextColor(context.color(UiColors.muted))
        setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
        background = context.roundedBackground(
            context.color(UiColors.surface), 10f,
            context.color(UiColors.divider)
        )
        setSingleLine(true)
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
    }

    private fun marginParams(
        start: Int,
        top: Int,
        end: Int,
        bottom: Int
    ) = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = start
        topMargin = top
        marginEnd = end
        bottomMargin = bottom
    }
}

internal fun homeCardPage(current: Int, dx: Float, dy: Float, threshold: Float): Int {
    if (kotlin.math.abs(dx) < threshold || kotlin.math.abs(dx) <= kotlin.math.abs(dy)) return current
    return (current + if (dx < 0) 1 else -1).coerceIn(0, 2)
}
