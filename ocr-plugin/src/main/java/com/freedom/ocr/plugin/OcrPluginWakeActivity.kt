package com.freedom.ocr.plugin

import android.app.Activity
import android.os.Bundle

/** System-managed startup activation; no recognition or process lifecycle control. */
class OcrPluginWakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
