package com.freedom.adapters.social.momo.shared.page

import com.freedom.adapters.social.momo.MomoAlternativeFingerprintPolicy
import com.freedom.adapters.social.momo.MomoFingerprintPath
import com.freedom.adapters.social.momo.MomoAppDescriptor
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath

internal object MomoReceivedGreetingsSurfaceFingerprint {
    /** A physical third-party surface remains recognizable even when its business is not registered. */
    fun isCurrentList(rootAccess: AndroidActiveWindowRootAccess, gateway: AccessibilityGateway, targetPackage: String): Boolean =
        rootAccess.withActiveTargetRoot { root, window ->
            window.packageName == targetPackage && window.windowId >= 0 &&
                gateway.isWindowCurrent(window) &&
                hasReceivedGreetingsListFingerprint(root, targetPackage) &&
                gateway.isWindowCurrent(window)
        } == true

    /**
     * Received-greetings list page fingerprint shared with the live AccessibilityNodeInfo path.
     * The unique, non-empty content/list shell is mandatory; only the section title or greeting-
     * row schema may identify the page on top of that shell. Toolbar-only evidence is rejected.
     */
    fun hasReceivedGreetingsListFingerprint(tree: AccessibilityTreeSnapshot): Boolean {
        if (tree.truncated || tree.window.packageName != MomoAppDescriptor.PACKAGE_NAME) return false
        return MomoReceivedGreetingsFingerprintPolicy.matches(toReceivedGreetingsFingerprintFacts(tree))
    }

    /**
     * Validates a targeted list subtree after the adapter has retained a confirmed list target.
     * This method deliberately does not accept Activity identity alone: the root must be the
     * listview RecyclerView and visible greeting-row structure must still be present.
     */
    fun hasReceivedGreetingsListSubtreeFingerprint(tree: AccessibilityTreeSnapshot): Boolean {
        // Activity names are supplied by the service's event tracker, not by the accessibility
        // window root. After BACK, Android can expose the restored list hierarchy while that
        // tracker still reports the previous ChatActivity. This method is only consulted after
        // the adapter has already confirmed the full list and reacquired its exact listview
        // NodeTarget in the same package/window generation; the subtree must still prove the
        // RecyclerView root and greeting-row schema below.
        if (tree.truncated || tree.window.packageName != MomoAppDescriptor.PACKAGE_NAME) return false
        return MomoReceivedGreetingsFingerprintPolicy.matchesConfirmedListSubtree(
            toReceivedGreetingsFingerprintFacts(tree)
        )
    }

    private fun toReceivedGreetingsFingerprintFacts(
        tree: AccessibilityTreeSnapshot
    ): List<MomoReceivedGreetingsFingerprintFact> {
        val nodes = tree.nodes.filter { it.visible && it.packageName == MomoAppDescriptor.PACKAGE_NAME }
        fun localId(node: AccessibilityNodeSnapshot): String =
            node.viewId.substringAfterLast(':').substringAfterLast('/')
        fun isDescendant(node: AccessibilityNodeSnapshot, ancestor: AccessibilityNodeSnapshot): Boolean =
            node.path.childIndices.size > ancestor.path.childIndices.size &&
                node.path.childIndices.take(ancestor.path.childIndices.size) == ancestor.path.childIndices
        return nodes.map { node ->
            val ancestors = tree.nodes.asSequence()
                .filter { candidate -> isDescendant(node, candidate) }
                .sortedBy { it.path.childIndices.size }
                .map(::localId)
                .filter(String::isNotBlank)
                .toList()
            MomoReceivedGreetingsFingerprintFact(
                id = localId(node), className = node.className,
                text = node.text?.trim().orEmpty(), visible = true,
                enabled = node.enabled, scrollable = node.scrollable,
                boundsEmpty = node.bounds.isEmpty, childCount = node.childCount,
                ancestors = ancestors
            )
        }
    }

    /**
     * Raw-root variant for gesture readiness before a tree snapshot is requested. It traverses
     * the bounded tree completely before evaluating uniqueness, so a provisional title/row
     * match cannot stop traversal before later list nodes have been collected.
     * Incomplete walks fail closed rather than making a page decision from a partial tree.
     */
    fun hasReceivedGreetingsListFingerprint(
        root: android.view.accessibility.AccessibilityNodeInfo,
        targetPackage: String
    ): Boolean {
        if (runCatching { root.packageName?.toString() }.getOrNull() != targetPackage ||
            targetPackage != MomoAppDescriptor.PACKAGE_NAME
        ) return false

        val queue = java.util.ArrayDeque<Pair<android.view.accessibility.AccessibilityNodeInfo, List<String>>>()
        queue.add(android.view.accessibility.AccessibilityNodeInfo.obtain(root) to emptyList())
        val facts = ArrayList<MomoReceivedGreetingsFingerprintFact>()
        var visited = 0
        val deadline = System.nanoTime() + 350_000_000L
        var truncated = false
        try {
            while (queue.isNotEmpty() && visited < 1_200 && System.nanoTime() < deadline) {
                val (node, ancestors) = queue.removeFirst()
                visited++
                try {
                    val id = runCatching {
                        node.viewIdResourceName.orEmpty().substringAfterLast(':').substringAfterLast('/')
                    }.getOrDefault("")
                    val bounds = android.graphics.Rect()
                    runCatching { node.getBoundsInScreen(bounds) }
                    val packageName = runCatching { node.packageName?.toString().orEmpty() }.getOrDefault("")
                    facts += MomoReceivedGreetingsFingerprintFact(
                        id = id,
                        className = runCatching { node.className?.toString().orEmpty() }.getOrDefault(""),
                        text = runCatching { node.text?.toString()?.trim().orEmpty() }.getOrDefault(""),
                        visible = packageName == targetPackage &&
                            runCatching { node.isVisibleToUser }.getOrDefault(false),
                        enabled = runCatching { node.isEnabled }.getOrDefault(false),
                        scrollable = runCatching { node.isScrollable }.getOrDefault(false),
                        boundsEmpty = bounds.isEmpty,
                        childCount = runCatching { node.childCount }.getOrDefault(0),
                        ancestors = ancestors
                    )
                    val childCount = runCatching { node.childCount }.getOrDefault(0)
                    // Traverse the carousel too so uniqueness is based on the complete tree.
                    // The shared policy excludes card_list descendants from A/B page evidence.
                    for (i in 0 until childCount) {
                        if (visited + queue.size >= 1_200 || System.nanoTime() >= deadline) {
                            truncated = true
                            break
                        }
                        val child = runCatching { node.getChild(i) }.getOrNull()
                        if (child == null) {
                            truncated = true
                            break
                        }
                        queue.add(child to (ancestors + listOf(id).filter(String::isNotBlank)))
                    }
                } finally {
                    runCatching { node.recycle() }
                }
            }
        } finally {
            if (queue.isNotEmpty()) truncated = true
            while (queue.isNotEmpty()) runCatching { queue.removeFirst().first.recycle() }
        }

        if (truncated) return false
        return MomoReceivedGreetingsFingerprintPolicy.matches(facts)
    }
}

/**
 * One visible node's structural facts used by both snapshot and live-root fingerprint checks.
 * Ancestors are ordered from the root toward the direct parent and contain normalized local IDs.
 */
internal data class MomoReceivedGreetingsFingerprintFact(
    val id: String,
    val className: String = "",
    val text: String = "",
    val visible: Boolean = true,
    val enabled: Boolean = true,
    val scrollable: Boolean = false,
    val boundsEmpty: Boolean = false,
    val childCount: Int = 0,
    val ancestors: List<String> = emptyList()
)

/**
 * Shared received-greetings page identity policy. The unique, non-empty, vertically scrollable
 * content/list shell is mandatory. Only A (section title) and B (greeting-row schema) are valid
 * page-specific routes; toolbar controls are not sufficient to identify the work area.
 */

internal object MomoReceivedGreetingsFingerprintPolicy {
    fun matches(facts: List<MomoReceivedGreetingsFingerprintFact>): Boolean {
        val visible = facts.filter { it.visible }
        val content = visible.filter { it.id == "layout_content" }.singleOrNull() ?: return false
        if (content.boundsEmpty) return false

        // Count every visible listview below the unique content root before checking usability.
        // A valid candidate must not be accepted when another listview makes the structure ambiguous.
        val list = visible.filter {
            it.id == "listview" && "layout_content" in it.ancestors
        }.singleOrNull() ?: return false
        val listUsable = list.className.endsWith("RecyclerView") && list.scrollable &&
            list.enabled && !list.boundsEmpty && list.childCount > 0
        if (!listUsable) return false

        // The nested card_list is a horizontal recommendation carousel, not the vertical
        // greeting rows. It remains part of the tree for completeness/uniqueness checks, but
        // its descendants cannot satisfy the title or row fingerprint.
        fun isGreetingListContent(fact: MomoReceivedGreetingsFingerprintFact): Boolean =
            "listview" in fact.ancestors && "card_list" !in fact.ancestors
        fun hasDescendant(id: String): Boolean = visible.any {
            it.id == id && isGreetingListContent(it)
        }
        val allGreetingsTitle = visible.any {
            it.id == "title" && it.text.trim() == "全部招呼" && isGreetingListContent(it)
        }
        val greetingRows = hasDescendant("userlist_item_iv_face") &&
            hasDescendant("userlist_item_tv_name") &&
            (hasDescendant("hi_message_timestamp") || hasDescendant("hilist_tv_msgcontent"))

        return MomoAlternativeFingerprintPolicy.matchesAny(
            listOf(
                MomoFingerprintPath("GREETING_LIST_AND_ALL_TITLE", listOf(listUsable, allGreetingsTitle)),
                MomoFingerprintPath("GREETING_LIST_AND_ROW_SCHEMA", listOf(listUsable, greetingRows))
            )
        )
    }

    /**
     * A subtree snapshot is admissible only after the owning full window was confirmed and
     * reacquired through its exact listview NodeTarget. Its root must therefore be the unique
     * listview itself; the full-page layout_content ancestor is intentionally absent.
     * Unlike the full-page A/B alternatives, a subtree must retain the greeting-row schema so
     * an empty or unrelated RecyclerView cannot inherit the prior page identity.
     */
    fun matchesConfirmedListSubtree(facts: List<MomoReceivedGreetingsFingerprintFact>): Boolean {
        val visible = facts.filter { it.visible }
        val listCandidates = visible.filter { it.id == "listview" }
        val list = listCandidates.singleOrNull()?.takeIf { it.ancestors.isEmpty() } ?: return false
        val listUsable = list.className.endsWith("RecyclerView") && list.scrollable &&
            list.enabled && !list.boundsEmpty && list.childCount > 0
        if (!listUsable) return false

        fun isGreetingListContent(fact: MomoReceivedGreetingsFingerprintFact): Boolean =
            "listview" in fact.ancestors && "card_list" !in fact.ancestors
        fun hasDescendant(id: String): Boolean = visible.any {
            it.id == id && isGreetingListContent(it)
        }
        val greetingRows = hasDescendant("userlist_item_iv_face") &&
            hasDescendant("userlist_item_tv_name") &&
            (hasDescendant("hi_message_timestamp") || hasDescendant("hilist_tv_msgcontent"))
        return listUsable && greetingRows
    }
}
