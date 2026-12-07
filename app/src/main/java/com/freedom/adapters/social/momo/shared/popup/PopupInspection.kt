package com.freedom.adapters.social.momo.shared.popup

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** Android-side popup inspection; short-lived node handles never leave the social adapter. */
internal data class PopupInspection(
    val container: AccessibilityNodeInfo?,
    val closeTarget: AccessibilityNodeInfo?,
    /** Bounds of the original visible close label/icon, preferred for the tap point. */
    val closeTapBounds: Rect?,
    val dismissable: Boolean,
    val critical: Boolean,
    val signature: String,
    val description: String,
    val advertising: Boolean = false,
    /** True when the bounded scan could not establish a complete safe popup assessment. */
    val inspectionIncomplete: Boolean = false
)
