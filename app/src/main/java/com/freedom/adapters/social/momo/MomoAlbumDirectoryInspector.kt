package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef

internal data class MomoFreedomDirectoryTarget(
    val window: WindowRef,
    val namePath: NodePath,
    val nameBounds: ScreenRect,
    val imageCount: Int?
)

/** Read-only structural evidence for the separate album directory window. */
internal object MomoAlbumDirectoryInspector {
    /** The new root can arrive before the unified window-change event advances its generation. */
    fun isNewDirectoryWindow(album: WindowRef, directory: WindowRef, targetPackage: String): Boolean =
        album.packageName == targetPackage && directory.packageName == targetPackage &&
            album.windowId >= 0 && directory.windowId >= 0 &&
            directory.windowId != album.windowId && directory.generation > album.generation

    fun isConfirmed(snapshot: AccessibilityTreeSnapshot, targetPackage: String): Boolean {
        if (snapshot.truncated || snapshot.timeBudgetExceeded ||
            snapshot.window.packageName != targetPackage || snapshot.window.windowId < 0 ||
            snapshot.textCapture != NodeTextCapture.EPHEMERAL
        ) return false

        val windowNodes = snapshot.nodes.filter {
            it.windowId == snapshot.window.windowId && it.packageName == targetPackage
        }
        val byPath = windowNodes.associateBy { it.path }
        val list = windowNodes.singleOrNull {
            it.viewId == "$targetPackage:id/recycler_view" &&
                it.className.endsWith(".RecyclerView") && it.usable() && it.scrollable
        } ?: return false
        val container = byPath[list.path.parent()] ?: return false
        if (container.viewId != "$targetPackage:id/recycler_layout" || !container.usable()) return false

        return windowNodes.any { name ->
            if (name.viewId != "$targetPackage:id/diretory_name" || !name.usable() ||
                name.className != "android.widget.TextView" || name.text.isNullOrBlank()
            ) return@any false
            val labels = byPath[name.path.parent()] ?: return@any false
            val row = byPath[labels.path.parent()] ?: return@any false
            row.path.parent() == list.path &&
                row.className == "android.widget.RelativeLayout" && row.clickable && row.usable() &&
                windowNodes.any { count ->
                    count.path.parent() == labels.path && count.usable() &&
                        count.viewId == "$targetPackage:id/image_count" &&
                        count.className == "android.widget.TextView" && !count.text.isNullOrBlank()
                }
        }
    }

    /**
     * Transaction-local lookup, not a page fingerprint. The caller already opened the
     * album selector and checks the fresh child window against the source album.
     * The count is advisory here; selection still verifies the actual single-photo grid.
     */
    fun resolveFreedomName(snapshot: AccessibilityTreeSnapshot, targetPackage: String): MomoFreedomDirectoryTarget? {
        if (snapshot.truncated || snapshot.timeBudgetExceeded ||
            snapshot.window.packageName != targetPackage || snapshot.window.windowId < 0 ||
            snapshot.textCapture != NodeTextCapture.EPHEMERAL
        ) return null
        val nodes = snapshot.nodes.filter {
            it.packageName == targetPackage && it.windowId == snapshot.window.windowId
        }
        val name = nodes.singleOrNull {
            it.usable() && it.text?.trim()?.equals("Freedom", ignoreCase = true) == true
        } ?: return null
        val count = nodes.singleOrNull {
            it.path.parent() == name.path.parent() && it.usable() &&
                it.viewId == "$targetPackage:id/image_count"
        }?.text?.trim()?.removeSuffix("张")?.trim()?.toIntOrNull()?.takeIf { it >= 0 }
        return MomoFreedomDirectoryTarget(snapshot.window, name.path, name.bounds, count)
    }

    private fun NodePath.parent(): NodePath? =
        childIndices.takeIf { it.isNotEmpty() }?.dropLast(1)?.let(::NodePath)

    private fun AccessibilityNodeSnapshot.usable(): Boolean = visible && enabled && !bounds.isEmpty
}
