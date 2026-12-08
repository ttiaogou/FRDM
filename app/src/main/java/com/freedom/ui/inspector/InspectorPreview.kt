package com.freedom.ui.inspector

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.PopupMenu
import android.widget.LinearLayout
import android.widget.PopupWindow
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

/** Synthetic, in-app illustration. It never reads or acts on another app's accessibility tree. */
class InspectorPreview(
    context: Context,
    private val onExit: () -> Unit
) : FrameLayout(context) {
    private data class PreviewNode(
        val name: String,
        val rect: RectF,
        val attributes: String,
        val parent: Int?
    )

    private val nodes = listOf(
        PreviewNode("FrameLayout", RectF(.03f, .04f, .97f, .96f), "窗口根节点 · 可见 · 已启用", null),
        PreviewNode("Toolbar", RectF(.06f, .09f, .94f, .17f), "资源 ID: toolbar · 有文本", 0),
        PreviewNode("TextView", RectF(.11f, .11f, .62f, .15f), "文本: 页面标题 · 可见", 1),
        PreviewNode("ImageButton", RectF(.82f, .10f, .92f, .16f), "资源 ID: menu · 可点击", 1),
        PreviewNode("MaterialCardView", RectF(.07f, .23f, .93f, .53f), "可点击 · 已启用 · 可见", 0),
        PreviewNode("TextView", RectF(.12f, .27f, .74f, .32f), "文本: 示例卡片 · 可见", 4),
        PreviewNode("EditText", RectF(.12f, .36f, .88f, .44f), "资源 ID: sample_input · 可编辑", 4),
        PreviewNode("Button", RectF(.12f, .46f, .48f, .51f), "文本: 确认 · 可点击", 4),
        PreviewNode("RecyclerView", RectF(.08f, .59f, .92f, .91f), "资源 ID: sample_list · 可滚动", 0),
        PreviewNode("TextView", RectF(.13f, .64f, .86f, .69f), "文本: 合成内容条目 · 可见", 8),
        PreviewNode("TextView", RectF(.13f, .73f, .86f, .78f), "文本: 合成内容条目 · 可见", 8)
    )
    private val selected = mutableSetOf<String>()
    private val hidden = mutableSetOf<Int>()
    private var selectedNode = -1
    private var regionMode = false
    private var region: RectF? = null
    private var startX = 0f
    private var startY = 0f
    private var infoVisible = true
    private var contextMenuOpened = false
    private val drawing = NodeDrawing(context)
    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onLongPress(event: MotionEvent) {
                if (regionMode) return
                val x = event.x / drawing.width.coerceAtLeast(1)
                val y = event.y / drawing.height.coerceAtLeast(1)
                nodes.indices
                    .reversed()
                    .firstOrNull { nodes[it].rect.contains(x, y) && matches(it) }
                    ?.let {
                        contextMenuOpened = true;
                        showContextMenu(it)
                    }
            }
        }
    )
    private val filterLabel = label(context, "筛选", 12f, UiColors.forest, true, Gravity.CENTER)
    private val countLabel = label(context, "全部", 12f, UiColors.forest, true, Gravity.CENTER)
    private val regionLabel = label(context, "框选区域", 11f, UiColors.accentDark, true, Gravity.CENTER)
    private val info = label(
        context, "合成页面示意，不读取其他应用节点\n点击示意边框查看合成属性；长按打开菜单。", 11f,
        android.R.color.white
    ).apply {
        maxLines = 12
        setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
        background = context.roundedBackground(context.color(UiColors.inspectorPanel), 10f, context.color(UiColors.lime), 1f)
        setOnClickListener {
            infoVisible = !infoVisible;
            visibility = if (infoVisible) VISIBLE else GONE
        }
    }

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        addView(drawing, LayoutParams(-1, -1))
        val top = horizontal(context).apply {
            setPadding(context.dp(10), 0, context.dp(10), 0)
            background = context.roundedBackground(
                context.color(UiColors.inspectorMenu), 11f,
                context.color(UiColors.divider), 1f
            )
            addView(filterLabel, LinearLayout.LayoutParams(context.dp(48), context.dp(34)))
            addView(countLabel, LinearLayout.LayoutParams(context.dp(48), context.dp(34)).apply { marginStart = context.dp(5) })
            addView(
                regionLabel,
                LinearLayout.LayoutParams(-2, context.dp(26)).apply {
                    marginStart = context.dp(7);
                    marginEnd = context.dp(5)
                }
            )
        }
        addView(
            top,
            LayoutParams(-2, context.dp(38), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = context.dp(18)
            }
        )
        filterLabel.setOnClickListener { showFilters() }
        regionLabel.setOnClickListener {
            if (region != null) {
                region = null
                regionMode = false
            } else {
                regionMode = !regionMode
            }
            updateLabels();
            drawing.invalidate()
        }
        addView(
            info,
            LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                leftMargin = context.dp(12);
                rightMargin = context.dp(12);
                bottomMargin = context.dp(18)
            }
        )
        val exit = label(context, "× 退出检查", 12f, android.R.color.white, true, Gravity.CENTER).apply {
            setPadding(context.dp(12), context.dp(3), context.dp(12), context.dp(3))
            background = context.roundedBackground(context.color(UiColors.forestDark), 18f)
            setOnClickListener { onExit() }
        }
        addView(
            exit,
            LayoutParams(-2, context.dp(34), Gravity.END or Gravity.TOP).apply {
                topMargin = context.dp(66);
                rightMargin = context.dp(12)
            }
        )
        drawing.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event);
            onCanvasTouch(event)
        }
        updateLabels()
    }

    private fun onCanvasTouch(event: MotionEvent): Boolean {
        val x = event.x / drawing.width.coerceAtLeast(1)
        val y = event.y / drawing.height.coerceAtLeast(1)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = x;
                startY = y;
                contextMenuOpened = false;
                return true
            }
            MotionEvent.ACTION_MOVE -> if (regionMode) {
                region = RectF(startX, startY, x, y).normalized();
                drawing.invalidate();
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (contextMenuOpened) {
                    contextMenuOpened = false;
                    return true
                }
                if (regionMode) {
                    val next = RectF(startX, startY, x, y).normalized()
                    region = if (next.width() >= context.dp(12) / drawing.width.coerceAtLeast(1).toFloat() &&
                        next.height() >= context.dp(12) / drawing.height.coerceAtLeast(1).toFloat()
                    ) next else null
                    regionMode = false
                } else {
                    val index = nodes.indices.reversed().firstOrNull { nodes[it].rect.contains(x, y) && matches(it) } ?: -1
                    selectedNode = if (selectedNode == index) -1 else index
                    updateInfo()
                }
                drawing.performClick()
                drawing.invalidate();
                updateLabels();
                return true
            }
        }
        return true
    }

    private fun showFilters(onChanged: () -> Unit = {}) {
        var filterDialog: Dialog? = null
        val body = vertical(context).apply { setPadding(context.dp(18), context.dp(12), context.dp(18), context.dp(12)) }
        body.addView(label(context, "属性筛选", 18f, UiColors.forest, true), LinearLayout.LayoutParams(-1, context.dp(42)))
        body.addView(label(context, "合成示意数据 · 选择一项或多项", 12f, UiColors.muted), LinearLayout.LayoutParams(-1, context.dp(32)))
        val scroll = ScrollView(context)
        val list = vertical(context)
        InspectorUiContract.filters.forEach { item ->
            val row = horizontal(context)
            val check = android.widget.CheckBox(context).apply {
                text = item;
                textSize = 14f;
                setTextColor(context.color(UiColors.forest));
                isChecked = item in selected
                buttonTintList = android.content.res.ColorStateList
                    .valueOf(context.color(UiColors.limeDark))
                setOnCheckedChangeListener {
                    _,
                    checked
                    ->
                    if (checked) selected.add(item) else selected.remove(item);
                    updateLabels();
                    drawing.invalidate();
                    onChanged()
                }
            }
            row.addView(check, LinearLayout.LayoutParams(-1, context.dp(42)))
            list.addView(row);
            list.addView(line(context))
        }
        scroll.addView(list);
        body.addView(scroll, LinearLayout.LayoutParams(-1, context.dp(340)))
        val clear = label(context, "清除全部属性筛选", 14f, UiColors.accentDark, true, Gravity.CENTER).apply {
            minHeight = context.dp(44);
            setOnClickListener {
                selected.clear()
                filterDialog?.dismiss()
                updateLabels();
                drawing.invalidate()
                onChanged()
                showFilters(onChanged)
            }
        }
        body.addView(clear)
        filterDialog = showUiDialog(context, body, .9f)
    }

    private fun showContextMenu(index: Int) {
        selectedNode = index;
        updateInfo();
        drawing.invalidate()
        val panel = vertical(context, 6).apply {
            background = context.roundedBackground(context.color(UiColors.inspectorMenu), 12f, context.color(UiColors.inspectorBorder))
            elevation = context.dp(14).toFloat()
        }
        val popup = PopupWindow(panel, context.dp(216), -2, true).apply { elevation = context.dp(14).toFloat() }
        InspectorUiContract.contextActions.forEachIndexed { actionIndex, action ->
            val item = label(context, action, 13f, if (action == "退出") UiColors.muted else UiColors.forest)
            item.setPadding(context.dp(12), context.dp(6), context.dp(8), context.dp(6));
            item.minHeight = context.dp(40)
            item.setOnClickListener {
                popup.dismiss()
                when (actionIndex) {
                    0 -> {
                        infoVisible = true;
                        info.visibility = VISIBLE;
                        updateInfo()
                    }
                    1 -> showTree()
                    2 -> {
                        selectedNode = nodes[index].parent ?: index;
                        updateInfo();
                        drawing.invalidate()
                    }
                    3 -> {
                        hidden.add(index);
                        selectedNode = -1;
                        updateInfo();
                        drawing.invalidate();
                        updateLabels()
                    }
                    4 -> {
                        val rect = nodes[index].rect;
                        hidden.addAll(nodes.indices.filter { nodes[it].rect == rect });
                        selectedNode = -1;
                        updateInfo();
                        updateLabels();
                        drawing.invalidate()
                    }
                    5 -> Toast.makeText(context, "本阶段不保存布局文件", Toast.LENGTH_SHORT).show()
                    6 -> onExit()
                }
            }
            panel.addView(item)
        }
        val bounds = nodes[index].rect
        val x = (drawing.x + drawing.width * bounds.left).toInt().coerceIn(0, (width - context.dp(216)).coerceAtLeast(0))
        val y = (drawing.y + drawing.height * bounds.bottom)
            .toInt()
            .coerceIn(context.dp(44), (height - context.dp(300)).coerceAtLeast(context.dp(44)))
        popup.showAtLocation(this, Gravity.TOP or Gravity.START, x, y)
    }

    private fun showTree() {
        var dialog: Dialog? = null
        val expanded = nodes.indices.filter { index -> nodes.any { it.parent == index } }.toMutableSet()
        val body = vertical(context).apply {
            setPadding(context.dp(9), context.dp(7), context.dp(9), context.dp(8))
            background = context.roundedBackground(context.color(UiColors.inspectorMenu), 14f, context.color(UiColors.limeDark))
            elevation = context.dp(14).toFloat()
        }
        body.addView(
            horizontal(context).apply {
                addView(label(context, "布局层级 · 合成示意", 14f, UiColors.forest, true), LinearLayout.LayoutParams(0, context.dp(40), 1f))
                addView(
                    label(context, "×", 24f, UiColors.muted, gravity = Gravity.CENTER).apply {
                        setOnClickListener { dialog?.dismiss() }
                    },
                    LinearLayout.LayoutParams(context.dp(32), context.dp(38))
                )
            }
        )
        val filter = label(context, "筛选", 12f, UiColors.forest, true, Gravity.CENTER)
        val count = label(context, "全部", 12f, UiColors.secondary, gravity = Gravity.CENTER)
        body.addView(
            horizontal(context).apply {
                addView(filter, LinearLayout.LayoutParams(context.dp(64), context.dp(34)))
                addView(count, LinearLayout.LayoutParams(context.dp(48), context.dp(34)))
            }
        )
        body.addView(label(context, "点击节点查看属性；点击 ▸/▾ 展开或折叠；长按打开菜单。", 10.5f, UiColors.muted))
        val rows = vertical(context)
        val treeScroll = ScrollView(context).apply {
            isFillViewport = true
            addView(rows, FrameLayout.LayoutParams(-2, -2))
        }
        body.addView(
            HorizontalScrollView(context).apply {
                isFillViewport = true
                addView(treeScroll, FrameLayout.LayoutParams(-2, -1))
            },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )
        val details = label(context, "选择一个节点查看完整属性。", 10f, UiColors.secondary).apply {
            setTextIsSelectable(true)
        }
        body.addView(
            vertical(context).apply {
                setPadding(context.dp(6), context.dp(5), context.dp(6), context.dp(2))
                background = context.roundedBackground(context.color(UiColors.inspectorInfo), 8f)
                addView(label(context, "节点信息", 11f, UiColors.secondary, true))
                addView(
                    ScrollView(context).apply { addView(details, FrameLayout.LayoutParams(-1, -2)) },
                    LinearLayout.LayoutParams(-1, context.dp(112))
                )
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(7) }
        )

        fun render() {
            rows.removeAllViews()
            val matching = nodes.indices.filter { matches(it) }
            val filtering = selected.isNotEmpty() || region != null
            count.text = if (filtering) "${matching.size}/${nodes.size}" else "全部"
            filter.text = if (selected.isEmpty()) "筛选" else "筛选·${selected.size}"

            fun choose(index: Int) {
                if (index in hidden) return
                selectedNode = index
                expanded.addAll(generateSequence(nodes[index].parent) { nodes[it].parent }.toList())
                updateInfo()
                drawing.invalidate()
                render()
            }
            nodes.forEachIndexed { index, node ->
                if (index in hidden || (filtering && index !in matching && matching.none { isAncestor(index, it) })) return@forEachIndexed
                val ancestors = generateSequence(node.parent) { nodes[it].parent }.toList()
                if (ancestors.any { it !in expanded && it !in hidden }) return@forEachIndexed
                val children = nodes.indices.filter { nodes[it].parent == index && it !in hidden }
                val row = horizontal(context).apply {
                    setPadding(context.dp(ancestors.size * 18), 0, 0, 0)
                    if (index == selectedNode) setBackgroundColor(context.color(UiColors.limeWash))
                }
                val toggle = label(
                    context, if (children.isEmpty()) "·" else if (index in expanded) "▾" else "▸",
                    14f, UiColors.secondary, gravity = Gravity.CENTER
                )
                if (children.isNotEmpty()) toggle.setOnClickListener {
                    if (!expanded.remove(index)) expanded.add(index)
                    render()
                }
                row.addView(toggle, LinearLayout.LayoutParams(context.dp(26), context.dp(34)))
                val title = label(
                    context, "${node.name}  (${node.attributes.substringBefore(" ·")})", 12f,
                    if (index == selectedNode) UiColors.accentDark else UiColors.forest
                ).apply {
                    minHeight = context.dp(34)
                    setOnClickListener { choose(index) }
                }
                title.setOnLongClickListener {
                    PopupMenu(context, title).apply {
                        fun action(
                            name: String,
                            enabled: Boolean = true,
                            invoke: () -> Unit
                        ) {
                            menu.add(name).apply {
                                isEnabled = enabled
                                setOnMenuItemClickListener {
                                    invoke();
                                    true
                                }
                            }
                        }
                        action("显示节点信息") { choose(index) }
                        action("选择父节点", node.parent?.let { it !in hidden } == true) { node.parent?.let { choose(it) } }
                        if (children.isNotEmpty()) {
                            action("展开此节点及全部子节点") {
                                expanded.addAll(nodes.indices.filter { it == index || isAncestor(index, it) })
                                render()
                            }
                            action("折叠此节点的子节点") {
                                expanded.removeAll(nodes.indices.filter { it == index || isAncestor(index, it) }.toSet())
                                render()
                            }
                        }
                        show()
                    }
                    true
                }
                row.addView(title, LinearLayout.LayoutParams(context.dp(285), -2))
                rows.addView(row, LinearLayout.LayoutParams(-2, -2))
                rows.addView(line(context))
            }
            details.text = if (selectedNode in nodes.indices && selectedNode !in hidden) info.text else "选择一个节点查看完整属性。"
        }
        filter.setOnClickListener {
            showFilters {
                nodes.indices.filter { matches(it) }.forEach { index ->
                    expanded.addAll(generateSequence(nodes[index].parent) { nodes[it].parent }.toList())
                }
                render()
            }
        }
        render()
        dialog = showUiDialog(context, body, .92f, 0f)
        val metrics = context.resources.displayMetrics
        val available = (metrics.heightPixels - context.dp(112)).coerceAtLeast(context.dp(300))
        val panelHeight = (metrics.heightPixels * .72f).toInt().coerceAtMost(available)
        dialog?.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            attributes = attributes.apply { y = context.dp(72) }
            setLayout((metrics.widthPixels - context.dp(24)).coerceAtLeast(context.dp(260)), panelHeight)
        }
    }

    private fun updateLabels() {
        if (selectedNode in nodes.indices && !matches(selectedNode)) {
            selectedNode = -1
            updateInfo()
        }
        val count = nodes.indices.count { matches(it) }
        countLabel.text = if (selected.isEmpty() && region == null) "全部" else "$count/${nodes.size}"
        regionLabel.text = if (region != null) "清除区域 ×" else "框选区域"
        regionLabel.setTextColor(context.color(if (regionMode) UiColors.forestDark else UiColors.accentDark))
        regionLabel.setBackgroundColor(context.color(if (regionMode) UiColors.lime else UiColors.limeWash))
    }

    private fun matches(index: Int): Boolean {
        val node = nodes[index]
        val byFilter = selected.isEmpty() || selected.all { node.attributes.contains(it) || node.name.contains(it) }
        val byRegion = region?.contains(node.rect) ?: true
        return byFilter && byRegion && index !in hidden
    }

    private fun updateInfo() {
        if (selectedNode < 0 || selectedNode !in nodes.indices) {
            info.text = "合成页面示意，不读取其他应用节点\n点击示意边框查看合成属性；长按打开菜单。"
        } else {
            val node = nodes[selectedNode]
            val childCount = nodes.count { it.parent == selectedNode }
            info.text =
                "合成节点信息 · ${selectedNode + 1}/${nodes.size}\n类型: ${node.name} · 窗口 ID: -1 · 节点 ID: $selectedNode\n资源 ID: sample/${node.name.lowercase()} · 路径: /${node.parent ?: "root"}/$selectedNode\n边界: ${node.rect.left}, ${node.rect.top}, ${node.rect.right}, ${node.rect.bottom}\n可见: 是 · 启用: 是 · 可点击: ${node.attributes.contains("可点击")} · 长按: 是 · 可聚焦: 否\n已选中: ${indexSelected(selectedNode)} · 可滚动: ${node.attributes.contains("可滚动")} · 可编辑: ${node.attributes.contains("可编辑")} · 子节点: $childCount\n父索引: ${node.parent ?: "无"} · 窗口包名: synthetic.preview\n${node.attributes}\n全部为合成示意，不代表采集结果"
            infoVisible = true;
            info.visibility = VISIBLE
        }
    }

    private inner class NodeDrawing(
        context: Context
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            isClickable = true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val sx = width.toFloat();
            val sy = height.toFloat()
            nodes.forEachIndexed { index, node ->
                val ancestor = selectedNode >= 0 && isAncestor(index, selectedNode)
                if (index in hidden || (!matches(index) && index != selectedNode && !ancestor)) return@forEachIndexed
                val rect = RectF(node.rect.left * sx, node.rect.top * sy, node.rect.right * sx, node.rect.bottom * sy)
                if (index == selectedNode) {
                    paint.style = Paint.Style.FILL
                    paint.color = context.color(UiColors.inspectorSelectedFill)
                    canvas.drawRoundRect(rect, context.dp(4).toFloat(), context.dp(4).toFloat(), paint)
                }
                paint.style = Paint.Style.STROKE
                val filtered = selected.isNotEmpty() || region != null
                paint.strokeWidth = (
                    when {
                        index == selectedNode -> 3.2f
                        ancestor -> 1.8f
                        filtered -> 2.4f
                        else -> 1.15f
                    }
                ) * resources.displayMetrics.density
                val outline = when {
                    index == selectedNode -> UiColors.inspectorSelected
                    ancestor -> UiColors.inspectorParent
                    filtered -> UiColors.inspectorMatch
                    else -> UiColors.inspectorNode
                }
                paint.color = context.color(outline)
                if (index == selectedNode) canvas.drawRoundRect(rect, context.dp(4).toFloat(), context.dp(4).toFloat(), paint)
                else canvas.drawRect(rect, paint)
                if (index == selectedNode) {
                    paint.style = Paint.Style.FILL
                    paint.textSize = context.dp(12).toFloat()
                    val tag = "${node.name} · 合成"
                    val tagWidth = paint.measureText(tag) + context.dp(14)
                    val tagTop = (rect.top - context.dp(24)).coerceAtLeast(0f)
                    paint.color = context.color(UiColors.inspectorPanel)
                    canvas.drawRoundRect(
                        rect.left, tagTop, rect.left + tagWidth, tagTop + context.dp(22),
                        context.dp(4).toFloat(), context.dp(4).toFloat(), paint
                    )
                    paint.color = android.graphics.Color.WHITE
                    canvas.drawText(tag, rect.left + context.dp(7), tagTop + context.dp(15), paint)
                }
            }
            region?.let { normalized ->
                val rect = RectF(normalized.left * sx, normalized.top * sy, normalized.right * sx, normalized.bottom * sy)
                paint.style = Paint.Style.FILL;
                paint.color = context.color(UiColors.inspectorRegion);
                canvas.drawRect(rect, paint)
                paint.style = Paint.Style.STROKE;
                paint.strokeWidth = context.dp(2).toFloat();
                paint.color =
                    context.color(UiColors.limeDark);
                canvas.drawRect(rect, paint)
            }
        }
    }

    private fun RectF.normalized() = RectF(minOf(left, right), minOf(top, bottom), maxOf(left, right), maxOf(top, bottom))

    private fun isAncestor(
        candidate: Int,
        child: Int
    ): Boolean {
        var parent = nodes[child].parent
        while (parent != null) {
            if (parent == candidate) return true
            parent = nodes[parent].parent
        }
        return false
    }

    private fun indexSelected(index: Int) = selectedNode == index
}
