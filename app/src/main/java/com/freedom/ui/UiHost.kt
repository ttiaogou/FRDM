package com.freedom.ui

import android.content.Context
import android.widget.FrameLayout
import com.freedom.ui.components.label
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color

/** Minimal UI mount point; page composition and navigation live here, not in the Activity. */
class UiHost(context: Context) : FrameLayout(context) {
    init {
        setBackgroundColor(context.color(UiColors.background))
        addView(label(context, "配置", 15f, UiColors.forest, true), LayoutParams(-1, -1))
    }
}
