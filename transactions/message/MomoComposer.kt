package com.freedom.transactions.message

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** Only composer control selection; chat/message recognition remains in MessageParser.
 * The input owner checks the selected native editor's actual text. */
@Suppress("DEPRECATION")
internal object MomoComposer {
    private const val MOMO = "com.immomo.momo"
    private const val EDITOR = "$MOMO:id/message_ed_msgeditor"
    private const val LAYOUT = "$MOMO:id/editor_layout"
    private const val SEND = "$MOMO:id/message_btn_sendtext"

    private fun windowBounds(root: AccessibilityNodeInfo): Rect? {
        if (root.packageName?.toString() != MOMO) return null
        val window = root.window ?: return null
        return try {
            if (!window.isActive || window.id != root.windowId) null
            else Rect().also { window.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
        } finally { window.recycle() }
    }

    private fun usable(node: AccessibilityNodeInfo, root: AccessibilityNodeInfo, bounds: Rect) =
        node.packageName?.toString() == MOMO && node.windowId == root.windowId &&
            node.isVisibleToUser && node.isEnabled && inside(bounds, node.bounds())

    /** The caller owns the returned native editor. */
    fun resolveEditor(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val bounds = windowBounds(root) ?: return null
        val editors = root.findAccessibilityNodeInfosByViewId(EDITOR)
        var retained: AccessibilityNodeInfo? = null
        try {
            val editor = editors.singleOrNull() ?: return null
            if (!usable(editor, root, bounds) || !editor.isEditable || editor.isPassword ||
                editor.className?.toString() != "android.widget.EditText") return null
            val parent = editor.parent ?: return null
            try {
                if (parent.viewIdResourceName != LAYOUT || !parent.isVisibleToUser ||
                    !inside(parent.bounds(), editor.bounds()) || !withinRoot(parent, root)) return null
                retained = editor
                return editor
            } finally { parent.recycle() }
        } finally { editors.forEach { if (it !== retained) it.recycle() } }
    }

    fun resolveSend(root: AccessibilityNodeInfo): Rect? {
        val bounds = windowBounds(root) ?: return null
        val buttons = root.findAccessibilityNodeInfosByViewId(SEND)
        try {
            val button = buttons.singleOrNull() ?: return null
            if (!usable(button, root, bounds) || !button.isClickable || button.isEditable ||
                button.isPassword || button.className?.toString() != "android.widget.Button") return null
            val parent = button.parent ?: return null
            try {
                val box = button.bounds()
                if (parent.viewIdResourceName != LAYOUT || !parent.isVisibleToUser ||
                    !inside(parent.bounds(), box) || !withinRoot(parent, root)) return null
                val label = listOfNotNull(button.text, button.contentDescription).joinToString(" ").trim()
                return box.takeIf { label.isBlank() || label.contains("发送") || label.contains("send", ignoreCase = true) }
            } finally { parent.recycle() }
        } finally { buttons.forEach { it.recycle() } }
    }

    private fun AccessibilityNodeInfo.bounds() = Rect().also { getBoundsInScreen(it) }

    private fun inside(outer: Rect, inner: Rect) =
        !inner.isEmpty && outer.contains(inner)

    /** Prove the actual ancestry, excluding protected/editor subtrees. The initial parent is borrowed. */
    private fun withinRoot(parent: AccessibilityNodeInfo, root: AccessibilityNodeInfo): Boolean {
        var node = parent
        var owned = false
        try {
            while (true) {
                if (node.packageName?.toString() != MOMO || node.windowId != root.windowId ||
                    node.isPassword || node.isEditable) return false
                if (node == root) return true
                val next = node.parent ?: return false
                if (owned) node.recycle()
                node = next
                owned = true
            }
        } finally { if (owned) node.recycle() }
    }
}
