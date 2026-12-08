package com.freedom.ui.floating

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import com.freedom.R
import com.freedom.ui.components.dp
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color
import kotlin.math.hypot

/** In-window illustration only; this view never creates a system overlay window. */
class FloatingPreview(
    context: Context,
    private val onExport: () -> Unit,
    private val onInspect: () -> Unit
) : FrameLayout(context) {
    private val handleSize = context.dp(54)
    private val actionSize = context.dp(60)
    private val radius = context.dp(92).toFloat()
    private var expanded = false
    private var dismissTouch = false
    private var downX = 0f
    private var downY = 0f
    private var originX = 0f
    private var originY = 0f
    private var dragged = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handle = ImageView(context).apply {
        contentDescription = "展开悬浮菜单"
        setImageResource(R.drawable.ic_floating_launcher)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        alpha = .34f
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            context.color(UiColors.background), context.color(UiColors.floatingSurfaceEnd)
        )).apply {
            cornerRadius = context.dp(27).toFloat()
            setStroke(context.dp(1), context.color(UiColors.floatingOutline))
        }
        elevation = context.dp(9).toFloat()
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        clipToOutline = true
        setOnClickListener { if (!dragged) setExpanded(!expanded) }
    }
    private val visualizer = actionButton(R.drawable.ic_floating_visualizer, "节点检查预览",
        UiColors.floatingGreenStart, UiColors.floatingGreenEnd) { setExpanded(false); onInspect() }
    private val export = actionButton(R.drawable.ic_floating_export, "采集与导出预览",
        UiColors.floatingExportStart, UiColors.floatingExportEnd) { setExpanded(false); onExport() }

    init {
        clipChildren = false
        clipToPadding = false
        addView(visualizer, LayoutParams(actionSize, actionSize))
        addView(export, LayoutParams(actionSize, actionSize))
        addView(handle, LayoutParams(handleSize, handleSize))
        handle.setOnTouchListener { view, event ->
            val handled = onHandleTouch(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && !dragged) view.performClick()
            handled
        }
        post { placeAtRightCenter() }
    }

    fun setExpanded(value: Boolean) {
        expanded = value
        visualizer.visibility = if (value) VISIBLE else GONE
        export.visibility = if (value) VISIBLE else GONE
        handle.contentDescription = if (value) "收起悬浮菜单" else "展开悬浮菜单"
        if (value) {
            post {
                val side = if (handle.x + handle.width / 2f > width / 2f) -1f else 1f
                val offset = radius * .7071068f * side
                placeAction(visualizer, offset, -radius * .7071068f)
                placeAction(export, offset, radius * .7071068f)
            }
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            dismissTouch = false
            if (expanded && listOf(handle, visualizer, export).none { child ->
                    child.visibility == VISIBLE && event.x >= child.x && event.x < child.x + child.width &&
                        event.y >= child.y && event.y < child.y + child.height
                }) {
                dismissTouch = true
                setExpanded(false)
                return true
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dismissTouch) return false
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            dismissTouch = false
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (oldw == 0 && oldh == 0) post { placeAtRightCenter() }
    }

    private fun placeAtRightCenter() {
        if (width == 0 || height == 0) return
        handle.x = (width - context.dp(4) - handle.width).coerceAtLeast(0).toFloat()
        handle.y = ((height - handle.height) / 2f).coerceIn(0f, (height - handle.height).coerceAtLeast(0).toFloat())
        if (expanded) setExpanded(true)
    }

    private fun placeAction(view: View, dx: Float, dy: Float) {
        val cx = handle.x + handle.width / 2f + dx
        val cy = handle.y + handle.height / 2f + dy
        view.x = (cx - view.width / 2f).coerceIn(0f, (width - view.width).coerceAtLeast(0).toFloat())
        view.y = (cy - view.height / 2f).coerceIn(0f, (height - view.height).coerceAtLeast(0).toFloat())
        view.bringToFront()
    }

    private fun onHandleTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX; downY = event.rawY; originX = handle.x; originY = handle.y; dragged = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX; val dy = event.rawY - downY
                if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop) dragged = true
                if (dragged) {
                    handle.x = (originX + dx).coerceIn(0f, (width - handle.width).coerceAtLeast(0).toFloat())
                    handle.y = (originY + dy).coerceIn(0f, (height - handle.height).coerceAtLeast(0).toFloat())
                    if (expanded) setExpanded(true)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragged) {
                    handle.x = if (handle.x + handle.width / 2f < width / 2f) context.dp(12).toFloat()
                    else (width - handle.width - context.dp(12)).coerceAtLeast(0).toFloat()
                    if (expanded) setExpanded(true)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { dragged = false; return true }
        }
        return true
    }

    private fun actionButton(icon: Int, description: String, start: Int, end: Int, action: () -> Unit) =
        ImageView(context).apply {
            contentDescription = description
            setImageResource(icon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                context.color(start), context.color(end)
            )).apply {
                cornerRadius = context.dp(28).toFloat()
                setStroke(context.dp(1), Color.argb(120, 255, 255, 255))
            }
            elevation = context.dp(7).toFloat()
            visibility = GONE
            setOnClickListener { action() }
        }
}
