package com.freedom.ui

import android.content.Context
import android.widget.FrameLayout
import com.freedom.ui.home.HomePage

/** Minimal UI mount point; page composition and navigation live here, not in the Activity. */
class UiHost(context: Context) : FrameLayout(context) {
    init {
        addView(HomePage(context), LayoutParams(-1, -1))
    }
}
