package com.freedom.accessibility.capture

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.query.ReadBudget
import com.freedom.accessibility.query.matchesTargetNode

internal fun nodeTextAllowed(
    requested: Boolean,
    password: Boolean,
    editable: Boolean,
    className: String? = null,
    hasSetTextAction: Boolean = false
): Boolean = requested && !password && !editable &&
    className != "android.widget.EditText" && !hasSetTextAction

/** Single whole-tree reader. The window owner releases the root; this reader releases
 * each acquired child. No filtering by visibility or importance. */
internal fun captureNodeTree(
    root: AccessibilityNodeInfo,
    targetPackage: String,
    windowId: Int,
    includeText: Boolean,
    budget: ReadBudget,
    isCurrent: () -> Boolean
): NodeSnapshot {
    fun bounds(rect: Rect) = ScreenBounds(rect.left, rect.top, rect.right, rect.bottom)

    fun read(node: AccessibilityNodeInfo, textRequested: Boolean, depth: Int, index: Int): NodeSnapshot {
        val issuesBefore = budget.issueCount
        val password = node.isPassword
        val editable = node.isEditable
        val (name, nameRead) = budget.field { node.className }
        val actionIds = node.actionList.map { it.id }
        val textAllowed = nodeTextAllowed(textRequested, password, editable, name,
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id in actionIds)
        val textOmission = when {
            !includeText -> FieldRead.NOT_REQUESTED
            !textAllowed -> FieldRead.SUPPRESSED
            else -> null
        }
        val (viewId, viewIdRead) = budget.field { node.viewIdResourceName }
        val (text, textRead) = budget.field(textOmission) { node.text }
        val (description, descriptionRead) = budget.field(textOmission) { node.contentDescription }
        val screenBounds = bounds(Rect().also { node.getBoundsInScreen(it) })
        val parentBounds = bounds(Rect().also { node.getBoundsInParent(it) })
        val visible = node.isVisibleToUser
        val clickable = node.isClickable
        val enabled = node.isEnabled
        val longClickable = node.isLongClickable
        val scrollable = node.isScrollable
        val selected = node.isSelected
        val focusable = node.isFocusable
        val focused = node.isFocused
        val accessibilityFocused = node.isAccessibilityFocused
        val checkable = node.isCheckable
        val checked = node.isChecked
        val contextClickable = node.isContextClickable
        val dismissable = node.isDismissable
        val drawingOrder = if (Build.VERSION.SDK_INT >= 24) node.drawingOrder else null
        val important = if (Build.VERSION.SDK_INT >= 24) node.isImportantForAccessibility else null
        val collection = node.collectionInfo
        val item = node.collectionItemInfo
        val childCount = node.childCount
        val children = ArrayList<NodeSnapshot>()
        var childGaps: MutableList<NodeSnapshot.ChildGap>? = null
        fun omit(first: Int, end: Int, reason: ReadRejection) {
            val gaps = childGaps ?: ArrayList<NodeSnapshot.ChildGap>().also { childGaps = it }
            gaps += NodeSnapshot.ChildGap(first, end, reason)
        }
        for (childIndex in 0 until childCount) {
            if (!isCurrent()) {
                budget.mark(ReadRejection.STALE)
                omit(childIndex, childCount, ReadRejection.STALE)
                break
            }
            val blocked = budget.visit(depth + 1)
            if (blocked != null) {
                omit(childIndex, childCount, blocked)
                break
            }
            val child = node.getChild(childIndex)
            if (child == null) {
                budget.mark(ReadRejection.NODE_UNAVAILABLE)
                omit(childIndex, childIndex + 1, ReadRejection.NODE_UNAVAILABLE)
                continue
            }
            try {
                if (!matchesTargetNode(child.packageName?.toString(), child.windowId, targetPackage, windowId)) {
                    budget.mark(ReadRejection.NOT_TARGET)
                    omit(childIndex, childIndex + 1, ReadRejection.NOT_TARGET)
                } else if (isCurrent()) {
                    children += read(child, textAllowed, depth + 1, childIndex)
                } else {
                    budget.mark(ReadRejection.STALE)
                    omit(childIndex, childIndex + 1, ReadRejection.STALE)
                }
            } finally {
                child.recycle()
            }
        }
        budget.timeAvailable()
        return NodeSnapshot(
            className = name,
            viewId = viewId,
            text = text,
            contentDescription = description,
            bounds = screenBounds,
            visibleToUser = visible,
            clickable = clickable,
            children = children,
            truncated = budget.issueCount != issuesBefore || children.size != childCount,
            editable = editable,
            enabled = enabled,
            password = password,
            longClickable = longClickable,
            scrollable = scrollable,
            selected = selected,
            canScrollForward = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.id in actionIds,
            canScrollBackward = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.id in actionIds,
            focusable = focusable,
            hasClickAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id in actionIds,
            originalChildCount = childCount,
            indexInParent = index,
            depth = depth,
            boundsInParent = parentBounds,
            focused = focused,
            accessibilityFocused = accessibilityFocused,
            checkable = checkable,
            checked = checked,
            contextClickable = contextClickable,
            dismissable = dismissable,
            drawingOrder = drawingOrder,
            importantForAccessibility = important,
            rowCount = collection?.rowCount,
            columnCount = collection?.columnCount,
            rowIndex = item?.rowIndex,
            columnIndex = item?.columnIndex,
            rowSpan = item?.rowSpan,
            columnSpan = item?.columnSpan,
            actionIds = actionIds,
            classNameRead = nameRead,
            viewIdRead = viewIdRead,
            textRead = textRead,
            contentDescriptionRead = descriptionRead,
            childGaps = childGaps.orEmpty()
        )
    }
    return read(root, includeText, 0, -1)
}
