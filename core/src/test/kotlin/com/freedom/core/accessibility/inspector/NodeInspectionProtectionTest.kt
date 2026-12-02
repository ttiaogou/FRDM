package com.freedom.core.accessibility.inspector

import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.assertNotNull
import org.junit.After

class AccessibilityHierarchyTreeTest {
    @Test
    fun visibleRowsStartAtRootsAndExpandInDepthFirstOrder() {
        val tree = AccessibilityHierarchyTree(listOf(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "First", childCount = 1),
            node(listOf(1), "Second"),
            node(listOf(0, 0), "Nested")
        ))

        assertEquals(listOf("Root"), labels(tree.visibleRows(emptySet())))
        assertEquals(
            listOf("Root", "First", "Second"),
            labels(tree.visibleRows(setOf(emptyList())))
        )
        assertEquals(
            listOf("Root", "First", "Nested", "Second"),
            labels(tree.visibleRows(setOf(emptyList(), listOf(0))))
        )
    }

    @Test
    fun reportsParentChildrenAndExpandablePaths() {
        val root = node(emptyList(), "Root", childCount = 1)
        val child = node(listOf(0), "Child", childCount = 1)
        val grandchild = node(listOf(0, 0), "Grandchild")
        val tree = AccessibilityHierarchyTree(listOf(root, child, grandchild))

        assertEquals(child, tree.childrenOf(emptyList()).single())
        assertEquals(root, tree.parentOf(listOf(0)))
        assertNull(tree.parentOf(emptyList()))
        assertEquals(setOf(emptyList(), listOf(0)), tree.expandablePaths)
        assertEquals(setOf(emptyList(), listOf(0)), tree.descendantExpandablePaths(emptyList()))
    }

    @Test
    fun missingParentsArePromotedToRootsAndDoNotDisappear() {
        val orphan = node(listOf(4, 2), "Orphan")
        val tree = AccessibilityHierarchyTree(listOf(orphan))

        assertEquals(listOf(orphan), tree.rootNodes)
        assertEquals(listOf("Orphan"), labels(tree.visibleRows(emptySet())))
    }

    @Test
    fun descendantCollapseScopeDoesNotIncludeSelectedNode() {
        val tree = AccessibilityHierarchyTree(listOf(
            node(emptyList(), "Root", childCount = 1),
            node(listOf(0), "Child", childCount = 1),
            node(listOf(0, 0), "Grandchild")
        ))

        assertEquals(setOf(listOf(0), listOf(0, 0)), tree.descendantPaths(emptyList()))
        assertFalse(tree.descendantPaths(emptyList()).contains(emptyList<Int>()))
        assertTrue(tree.visibleRows(setOf(emptyList(), listOf(0))).size == 3)
    }


    @Test
    fun filteredRowsRetainOnlyMatchesAndTheirAncestors() {
        val tree = AccessibilityHierarchyTree(listOf(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Branch", childCount = 1),
            node(listOf(0, 0), "Match"),
            node(listOf(1), "Unrelated")
        ))
        val retained = setOf(emptyList(), listOf(0), listOf(0, 0))
        val rows = tree.visibleRows(setOf(emptyList(), listOf(0)), retained)
        assertEquals(listOf("Root", "Branch", "Match"), labels(rows))
    }


    @Test
    fun hiddenRowsAreNotSelectableButTheirCapturedDescendantsRemainReachable() {
        val tree = AccessibilityHierarchyTree(listOf(
            node(emptyList(), "Root", childCount = 1),
            node(listOf(0), "HiddenBranch", childCount = 1),
            node(listOf(0, 0), "VisibleChild")
        ))

        val rows = tree.visibleRows(
            expandedPaths = setOf(emptyList()),
            hiddenPaths = setOf(listOf(0))
        )
        assertEquals(listOf("Root", "VisibleChild"), labels(rows))
        assertEquals(1, rows.last().depth)
    }

    private fun labels(rows: List<AccessibilityHierarchyTree.Row>) = rows.map { it.node.className }

    private fun node(path: List<Int>, name: String, childCount: Int = 0) =
        AccessibilityNodeSnapshot(
            path = NodePath(path),
            className = name,
            viewId = "",
            text = null,
            contentDescription = null,
            bounds = ScreenRect(0, 0, 10, 10),
            visible = true,
            enabled = true,
            checkable = false,
            checked = false,
            clickable = false,
            longClickable = false,
            scrollable = false,
            editable = false,
            selected = false,
            focused = false,
            childCount = childCount
        )
}

class InspectorSearchEngineTest {
    private val nodes = listOf(
        node(emptyList(), "android.widget.LinearLayout", id = "root", bounds = ScreenRect(0, 0, 400, 800)),
        node(listOf(0), "android.widget.Button", id = "btn_confirm", text = "确认", clickable = true, bounds = ScreenRect(10, 10, 110, 60)),
        node(listOf(1), "android.widget.EditText", id = "input_name", text = "姓名", editable = true, bounds = ScreenRect(10, 100, 210, 160)),
        node(listOf(2), "android.widget.TextView", id = "label_cancel", text = "取消", bounds = ScreenRect(250, 300, 360, 350))
    )

    @Test fun keywordSearchIsCaseInsensitiveAndRetainsAncestors() {
        val result = InspectorSearchEngine.evaluate(snapshot(), InspectorSearchCriteria(query = "BTN_CONFIRM"))
        assertEquals(setOf(listOf(0)), result.matchingPaths)
        assertEquals(setOf(emptyList(), listOf(0)), result.retainedPaths)
    }

    @Test fun textSearchUsesOnlyEphemeralTextCapture() {
        assertTrue(InspectorSearchEngine.evaluate(snapshot(NodeTextCapture.NONE), InspectorSearchCriteria("确认")).matchingPaths.isEmpty())
        assertEquals(setOf(listOf(0)), InspectorSearchEngine.evaluate(snapshot(NodeTextCapture.EPHEMERAL), InspectorSearchCriteria("确认")).matchingPaths)
    }

    @Test fun propertyFiltersAreCombinedAndRequireEverySelectedAttribute() {
        val result = InspectorSearchEngine.evaluate(snapshot(), InspectorSearchCriteria(attributes = setOf(
            InspectorNodeAttribute.CLICKABLE, InspectorNodeAttribute.ENABLED
        )))
        assertEquals(setOf(listOf(0)), result.matchingPaths)
        assertTrue(InspectorSearchEngine.evaluate(snapshot(), InspectorSearchCriteria(attributes = setOf(
            InspectorNodeAttribute.CLICKABLE, InspectorNodeAttribute.EDITABLE
        ))).matchingPaths.isEmpty())
    }

    @Test fun regionFilterRetainsOnlyNodesFullyInsideDragRectangle() {
        val result = InspectorSearchEngine.evaluate(snapshot(), InspectorSearchCriteria(region = ScreenRect(0, 0, 220, 170)))
        assertEquals(setOf(listOf(0), listOf(1)), result.matchingPaths)
        assertNotNull(InspectorSearchEngine.firstMatchRange(snapshot(NodeTextCapture.EPHEMERAL), nodes[1], "确认"))
    }

    @Test fun regularExpressionMatchesAndInvalidPatternIsReported() {
        val result = InspectorSearchEngine.evaluate(snapshot(NodeTextCapture.EPHEMERAL), InspectorSearchCriteria("确|取", regularExpression = true))
        assertEquals(setOf(listOf(0), listOf(2)), result.matchingPaths)
        val invalid = InspectorSearchEngine.evaluate(snapshot(), InspectorSearchCriteria("[", regularExpression = true))
        assertNotNull(invalid.error)
        assertTrue(invalid.matchingPaths.isEmpty())
    }


    @Test fun hiddenPathsAreExcludedFromSearchResults() {
        val result = InspectorSearchEngine.evaluate(
            snapshot(),
            InspectorSearchCriteria(query = ""),
            excludedPaths = setOf(listOf(0))
        )
        assertEquals(setOf(emptyList(), listOf(1), listOf(2)), result.matchingPaths)
        assertTrue(listOf(0) !in result.matchingPaths)
        assertTrue(listOf(0) !in result.retainedPaths)
    }

    private fun snapshot(capture: NodeTextCapture = NodeTextCapture.EPHEMERAL) = AccessibilityTreeSnapshot(
        window = WindowRef("com.example", "com.example.Main", 1L, 1), nodes = nodes,
        visitedNodeCount = nodes.size, truncated = false, windowId = 1, textCapture = capture
    )

    private fun node(
        path: List<Int>, className: String, id: String, text: String? = null,
        clickable: Boolean = false, editable: Boolean = false, bounds: ScreenRect
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = className, viewId = id, text = text,
        contentDescription = null, bounds = bounds, visible = true, enabled = true,
        checkable = false, checked = false, clickable = clickable, longClickable = false,
        scrollable = false, editable = editable, selected = false, focused = false,
        childCount = 0, packageName = "com.example", windowId = 1
    )
}

class NodeCodeSnippetGeneratorTest {
    private fun node(
        path: List<Int>,
        id: String = "target.app:id/action",
        className: String = "android.widget.Button",
        clickable: Boolean = true,
        longClickable: Boolean = false,
        scrollable: Boolean = false,
        childCount: Int = 0
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = id,
        text = null,
        contentDescription = null,
        bounds = ScreenRect(1, 2, 30, 40),
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = clickable,
        longClickable = longClickable,
        scrollable = scrollable,
        editable = false,
        selected = false,
        focused = false,
        childCount = childCount,
        packageName = "target.app",
        windowId = 10
    )

    private fun snapshot(vararg nodes: AccessibilityNodeSnapshot) = AccessibilityTreeSnapshot(
        window = WindowRef("target.app", "target.app.Main", 1L, 10),
        nodes = nodes.toList(),
        visitedNodeCount = nodes.size,
        truncated = false,
        textCapture = NodeTextCapture.NONE
    )

    @Test
    fun generatesASelectorVerifiedUniqueInTheCapturedWindow() {
        val root = node(emptyList(), id = "", className = "android.widget.FrameLayout", clickable = false, childCount = 1)
        val selected = node(listOf(0))
        val captured = snapshot(root, selected)
        val code = NodeCodeSnippetGenerator.generate(selected, captured)
        assertTrue(code.contains("在本次捕获窗口内唯一"))
        assertTrue(code.contains("id(\"target.app:id/action\").className(\"android.widget.Button\")"))
        assertTrue(code.contains("target.click();"))
        assertTrue(code.contains(".findOne(10000)"))
        assertTrue(code.contains("文本和描述字段未请求采集"))
    }

    @Test
    fun warnsWhenASelectorMatchesMultipleCapturedNodes() {
        val root = node(emptyList(), id = "", className = "android.widget.FrameLayout", clickable = false, childCount = 2)
        val first = node(listOf(0))
        val duplicate = node(listOf(1))
        val code = NodeCodeSnippetGenerator.generate(first, snapshot(root, first, duplicate))
        assertTrue(code.contains("命中多个节点"))
    }

    @Test
    fun escapesJavaScriptStringLiterals() {
        val root = node(emptyList(), id = "", className = "android.widget.FrameLayout", clickable = false, childCount = 1)
        val selected = node(listOf(0), id = "pkg:id/a\\\"b\nnext")
        val code = NodeCodeSnippetGenerator.generate(selected, snapshot(root, selected))
        assertTrue(code.contains("a\\\\\\\"b\\nnext"))
    }

    @Test
    fun choosesTheAvailableInteractionAction() {
        val root = node(emptyList(), id = "", className = "android.widget.FrameLayout", clickable = false, childCount = 1)
        val longPress = node(listOf(0), clickable = false, longClickable = true)
        assertTrue(NodeCodeSnippetGenerator.generate(longPress, snapshot(root, longPress)).contains("target.longClick();"))
        val scroll = node(listOf(0), clickable = false, scrollable = true)
        assertTrue(NodeCodeSnippetGenerator.generate(scroll, snapshot(root, scroll)).contains("target.scrollForward();"))
    }

    @Test
    fun doesNotInventASelectorWhenNoCapturedIdentityEvidenceExists() {
        val root = node(emptyList(), id = "", className = "", clickable = false)
        val code = NodeCodeSnippetGenerator.generate(root, snapshot(root))
        assertTrue(code.contains("没有足够的已采集属性"))
        assertFalse(code.contains("findOne(10000)"))
    }
}

class NodeInspectorOperationsTest {
    private val windowA = WindowRef("target.app", "target.app.Main", 1L, 10)
    private val windowB = WindowRef("target.app", "target.app.Dialog", 1L, 11)
    private val bounds = ScreenRect(10, 20, 80, 90)

    private fun entry(window: WindowRef, path: List<Int>, rect: ScreenRect = bounds) =
        NodeInspectorEntry(NodeInspectorIdentity(window, NodePath(path)), rect)

    @Test
    fun selectsImmediateParentWithinTheSameWindow() {
        val parent = entry(windowA, listOf(0, 2))
        val ancestor = entry(windowA, listOf(0))
        val selected = entry(windowA, listOf(0, 2, 1))
        assertEquals(parent.identity, NodeInspectorOperations.parentOf(selected.identity, listOf(ancestor, parent, selected)))
    }

    @Test
    fun doesNotSelectParentAcrossWindowsOrForRoot() {
        val selected = entry(windowA, listOf(1))
        val otherWindowParent = entry(windowB, emptyList())
        assertNull(NodeInspectorOperations.parentOf(selected.identity, listOf(otherWindowParent, selected)))
        assertNull(NodeInspectorOperations.parentOf(entry(windowA, emptyList()).identity, listOf(otherWindowParent)))
    }

    @Test
    fun hidesOnlyEqualBoundsNodesInTheSelectedWindow() {
        val first = entry(windowA, listOf(0))
        val same = entry(windowA, listOf(0, 0))
        val different = entry(windowA, listOf(0, 1), ScreenRect(0, 0, 5, 5))
        val otherWindow = entry(windowB, listOf(0))
        assertEquals(setOf(first.identity, same.identity), NodeInspectorOperations.sameBounds(
            first.identity, first.bounds, listOf(first, same, different, otherWindow)
        ))
    }

    @Test
    fun appliesHiddenAndWindowFiltersWithoutChangingTheSourceEntries() {
        val first = entry(windowA, listOf(0))
        val second = entry(windowA, listOf(1))
        val third = entry(windowB, listOf(0))
        val hidden = setOf(second.identity)
        assertEquals(listOf(first, third), NodeInspectorOperations.visibleEntries(listOf(first, second, third), hidden))
        assertEquals(listOf(first), NodeInspectorOperations.visibleEntries(listOf(first, second, third), hidden, windowA))
        assertEquals(3, listOf(first, second, third).size)
    }
}

class NodeInspectorVisibilitySessionTest {
    private val windowA = WindowRef("target.app", "target.app.Main", 1L, 10)
    private val windowB = WindowRef("target.app", "target.app.Dialog", 1L, 11)
    private val nodeA = NodeInspectorIdentity(windowA, NodePath(listOf(0, 1)))
    private val nodeB = NodeInspectorIdentity(windowB, NodePath(listOf(0, 1)))

    @After fun cleanup() = NodeInspectorVisibilitySession.endSession()

    @Test fun hiddenStateIsScopedByWindowAndPath() {
        NodeInspectorVisibilitySession.beginSession()
        assertTrue(NodeInspectorVisibilitySession.hide(nodeA))
        assertTrue(NodeInspectorVisibilitySession.isHidden(nodeA))
        assertFalse(NodeInspectorVisibilitySession.isHidden(nodeB))
        assertEquals(setOf(listOf(0, 1)), NodeInspectorVisibilitySession.hiddenPaths(windowA))
        assertTrue(NodeInspectorVisibilitySession.hiddenPaths(windowB).isEmpty())
    }


    @Test fun hidesAllIdentitiesFromOneBoundsGroupWithoutCrossingWindows() {
        val secondNodeA = NodeInspectorIdentity(windowA, NodePath(listOf(0, 2)))
        NodeInspectorVisibilitySession.hideAll(listOf(nodeA, secondNodeA))
        assertTrue(NodeInspectorVisibilitySession.isHidden(nodeA))
        assertTrue(NodeInspectorVisibilitySession.isHidden(secondNodeA))
        assertFalse(NodeInspectorVisibilitySession.isHidden(nodeB))
        assertEquals(setOf(listOf(0, 1), listOf(0, 2)), NodeInspectorVisibilitySession.hiddenPaths(windowA))
    }

    @Test fun startingANewCaptureClearsPreviousHiddenNodes() {
        NodeInspectorVisibilitySession.hide(nodeA)
        NodeInspectorVisibilitySession.beginSession()
        assertFalse(NodeInspectorVisibilitySession.isHidden(nodeA))
    }

    @Test fun endingTheSessionNotifiesViewsAndClearsHiddenNodes() {
        var notifications = 0
        val unsubscribe = NodeInspectorVisibilitySession.observe { notifications++ }
        try {
            NodeInspectorVisibilitySession.hide(nodeA)
            assertEquals(1, notifications)
            NodeInspectorVisibilitySession.endSession()
            assertEquals(2, notifications)
            assertFalse(NodeInspectorVisibilitySession.isHidden(nodeA))
        } finally {
            unsubscribe()
        }
    }
}
