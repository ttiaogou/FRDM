package com.freedom.transactions.message

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** Only composer control selection; chat/message recognition remains in MessageParser.
 * The input owner checks the selected native editor's actual text. */
@Suppress("DEPRECATION")
internal object MomoComposer {
    private const val MOMO = "com.immomo.momo"
    private const val EDITOR = "$MOMO:id/message_ed_msgeditor"
    private const val SEND = "$MOMO:id/message_btn_sendtext"

    /** The caller owns the returned native editor. */
    fun resolveEditor(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val editors = root.findAccessibilityNodeInfosByViewId(EDITOR)
        var retained: AccessibilityNodeInfo? = null
        try {
            val editor = editors.singleOrNull() ?: return null
            if (!editor.isVisibleToUser || !editor.isEnabled || !editor.isEditable || editor.isPassword) return null
            retained = editor
            return editor
        } finally { editors.forEach { if (it !== retained) it.recycle() } }
    }

    fun resolveSend(root: AccessibilityNodeInfo): Rect? {
        val buttons = root.findAccessibilityNodeInfosByViewId(SEND)
        try {
            val button = buttons.singleOrNull() ?: return null
            if (!button.isVisibleToUser || !button.isEnabled || !button.isClickable ||
                button.isEditable || button.isPassword) return null
            return Rect().also { button.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
        } finally { buttons.forEach { it.recycle() } }
    }
}
