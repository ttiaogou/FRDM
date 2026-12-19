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

    /** The caller owns this selected native editor until close. No page snapshot is retained. */
    internal class Controls(
        val editor: AccessibilityNodeInfo,
        val send: Rect?
    ) : AutoCloseable {
        override fun close() { editor.recycle() }
    }

    fun resolve(root: AccessibilityNodeInfo, includeSend: Boolean = true): Controls? {
        if (root.packageName?.toString() != MOMO) return null
        val window = root.window ?: return null
        val bounds = try {
            if (!window.isActive || window.id != root.windowId) return null
            Rect().also { window.getBoundsInScreen(it) }
        } finally { window.recycle() }
        if (bounds.isEmpty) return null

        fun usable(node: AccessibilityNodeInfo) =
            node.packageName?.toString() == MOMO && node.windowId == root.windowId &&
                node.isVisibleToUser && node.isEnabled && inside(bounds, node.bounds())

        val editors = root.findAccessibilityNodeInfosByViewId(EDITOR)
        var retained: AccessibilityNodeInfo? = null
        try {
            val editor = editors.singleOrNull() ?: return null
            val editorBounds = editor.bounds()
            if (!usable(editor) || !editor.isEditable || editor.isPassword ||
                editor.className?.toString() != "android.widget.EditText") return null
            val parent = editor.parent ?: return null
            try {
                val parentBounds = parent.bounds()
                if (parent.viewIdResourceName != LAYOUT || !parent.isVisibleToUser ||
                    !inside(parentBounds, editorBounds) || !withinRoot(parent, root)) return null

                if (!includeSend) {
                    retained = editor
                    return Controls(editor, null)
                }
                val buttons = root.findAccessibilityNodeInfosByViewId(SEND)
                val send = try {
                    val button = buttons.singleOrNull()
                    button?.let {
                        val owner = it.parent
                        val sameParent = try { owner == parent } finally { owner?.recycle() }
                        val buttonBounds = it.bounds()
                        buttonBounds.takeIf { box ->
                            sameParent && usable(it) && it.isClickable && !it.isEditable && !it.isPassword &&
                                it.className?.toString() == "android.widget.Button" &&
                                inside(parentBounds, box) &&
                                (editorBounds.right <= box.left || box.right <= editorBounds.left ||
                                    editorBounds.bottom <= box.top || box.bottom <= editorBounds.top) &&
                                listOfNotNull(it.text, it.contentDescription).joinToString(" ").trim().let { label ->
                                    label.isBlank() || label.contains("发送") || label.contains("send", ignoreCase = true)
                                }
                        }
                    }
                } finally { buttons.forEach { it.recycle() } }

                retained = editor
                return Controls(editor, send)
            } finally { parent.recycle() }
        } finally {
            editors.forEach { if (it !== retained) it.recycle() }
        }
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
