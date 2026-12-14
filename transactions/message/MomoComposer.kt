package com.freedom.transactions.message

import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.PageSnapshot

/** Only composer control selection; chat/message recognition remains in MessageParser. */
internal object MomoComposer {
    private const val EDITOR = "com.immomo.momo:id/message_ed_msgeditor"
    private const val LAYOUT = "com.immomo.momo:id/editor_layout"
    private const val SEND = "com.immomo.momo:id/message_btn_sendtext"

    internal class Controls(
        val editor: EditorTarget,
        val send: ScreenBounds?
    )

    fun resolve(page: PageSnapshot): Controls? {
        if (page.window.packageName != "com.immomo.momo" || !page.window.isActive) return null
        val partial = page.partialReason != null
        if (partial && (page.partialReason != ReadRejection.BUDGET_FIELD ||
                page.sampledRevisionsUnchanged != true)
        ) return null
        val nodes = ArrayList<Pair<NodeSnapshot, NodeSnapshot?>>()
        var invalid = false
        var fieldOmitted = false

        fun scan(
            node: NodeSnapshot,
            parent: NodeSnapshot?,
            sensitive: Boolean
        ) {
            if (!partial && node.truncated) {
                invalid = true
                return
            }
            if (partial) {
                // All IDs and child slots must be known to establish uniqueness.
                // Class is needed only on the actual editor and send candidates.
                if (node.directChildrenComplete != true || node.childGaps.isNotEmpty() ||
                    node.viewIdRead != FieldRead.COMPLETE
                ) invalid = true
                if (node.classNameRead == FieldRead.TRUNCATED ||
                    node.textRead == FieldRead.TRUNCATED ||
                    node.contentDescriptionRead == FieldRead.TRUNCATED
                ) fieldOmitted = true
            }
            val excluded = sensitive || node.password
            if (!excluded) nodes += node to parent
            if (!partial && excluded) return
            node.children.forEach { scan(it, node, excluded || node.editable) }
        }
        scan(page.nodes, null, false)
        if (invalid || partial && !fieldOmitted) return null

        fun inside(
            a: ScreenBounds,
            b: ScreenBounds
        ) = a.left <= b.left &&
            a.top <= b.top &&
            a.right >= b.right &&
            a.bottom >= b.bottom &&
            b.left < b.right &&
            b.top < b.bottom

        fun usable(n: NodeSnapshot) = n.visibleToUser && n.enabled && inside(page.window.bounds, n.bounds)
        val editor = nodes.filter { it.first.viewId == EDITOR }.singleOrNull() ?: return null
        val n = editor.first
        val parent = editor.second ?: return null
        if (!usable(n) ||
            !n.editable ||
            n.password ||
            n.className != "android.widget.EditText" ||
            partial && n.classNameRead != FieldRead.COMPLETE ||
            parent.viewId != LAYOUT ||
            !parent.visibleToUser ||
            !inside(parent.bounds, n.bounds)
        ) return null
        val candidates = nodes.filter { it.first.viewId == SEND }
        val send = candidates
            .singleOrNull()
            ?.takeIf { (button, owner) ->
                val label = listOfNotNull(button.text, button.contentDescription).joinToString(" ").trim()
                owner === parent &&
                    usable(button) &&
                    button.clickable &&
                    button.className == "android.widget.Button" &&
                    (!partial || button.classNameRead == FieldRead.COMPLETE) &&
                    !button.editable &&
                    inside(parent.bounds, button.bounds) &&
                    (!partial || button.textRead == FieldRead.COMPLETE &&
                        button.contentDescriptionRead == FieldRead.COMPLETE) &&
                    (label.isBlank() || label.contains("发送") || label.contains("send", ignoreCase = true)) &&
                    (
                        n.bounds.right <= button.bounds.left ||
                            button.bounds.right <= n.bounds.left ||
                            n.bounds.bottom <= button.bounds.top ||
                            button.bounds.bottom <= n.bounds.top
                    )
            }?.first
            ?.bounds
        return Controls(EditorTarget(EDITOR, "android.widget.EditText", n.bounds), send)
    }
}
