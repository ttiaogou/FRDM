package com.freedom.core.accessibility.overlay

import com.freedom.core.accessibility.overlay.FloatingButtonPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.core.accessibility.api.AccessibilityNodeCaptureEvidence
import com.freedom.core.accessibility.api.AccessibilityNodeField
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert
import org.junit.Assert.assertNull

class FloatingButtonPlacementTest {
    @Test
    fun initialPositionKeepsAQuarterOfTheButtonOutsideTheSelectedEdge() {
        val screen = FloatingButtonPlacement.Size(1080, 2400)
        val right = FloatingButtonPlacement.initial(
            screen, 200, FloatingButtonPosition(rightEdge = true, yFraction = 0.5f), 80, 100
        )
        val left = FloatingButtonPlacement.initial(
            screen, 200, FloatingButtonPosition(rightEdge = false, yFraction = 0.5f), 80, 100
        )

        assertEquals(1080 - 200 + 50, right.x)
        assertEquals(-50, left.x)
        assertEquals(right.y, left.y)
    }

    @Test
    fun snapSelectsTheNearestEdgeAndClampsVerticalPosition() {
        val screen = FloatingButtonPlacement.Size(1000, 2000)
        val right = FloatingButtonPlacement.snap(screen, 160, 800, -50, 70, 90)
        val left = FloatingButtonPlacement.snap(screen, 160, 50, 5000, 70, 90)

        assertEquals(1000 - 160 + 40, right.x)
        assertEquals(70, right.y)
        assertEquals(-40, left.x)
        assertEquals(2000 - 160 - 90, left.y)
    }

    @Test
    fun persistedYFractionIsIndependentOfScreenHeight() {
        val position = FloatingButtonPlacement.persistedPosition(
            screen = FloatingButtonPlacement.Size(1000, 2000),
            buttonSize = 160,
            point = FloatingButtonPlacement.Point(800, 900),
            topInset = 70,
            bottomInset = 90
        )
        val restored = FloatingButtonPlacement.initial(
            screen = FloatingButtonPlacement.Size(1200, 2400),
            buttonSize = 180,
            position = position,
            topInset = 80,
            bottomInset = 100
        )

        assertTrue(position.rightEdge)
        assertEquals(0.5f, position.normalizedYFraction, 0.01f)
        assertTrue(restored.y in 1050..1150)
    }

    @Test
    fun menuAlwaysOpensTowardTheScreenInteriorAndRemainsOnScreen() {
        val screen = FloatingButtonPlacement.Size(1080, 2400)
        val menu = FloatingButtonPlacement.Size(344, 344)
        val fromRight = FloatingButtonPlacement.menuOrigin(
            screen, FloatingButtonPlacement.Point(900, 900), 100, menu, 80, 90
        )
        val fromLeft = FloatingButtonPlacement.menuOrigin(
            screen, FloatingButtonPlacement.Point(-25, 900), 100, menu, 80, 90
        )

        assertTrue(fromRight.x < 900)
        assertEquals(25, fromLeft.x)
        assertTrue(fromRight.x >= 0 && fromRight.x + menu.width <= screen.width)
        assertTrue(fromRight.y >= 80 && fromRight.y + menu.height <= screen.height - 90)
    }
}

class FloatingButtonPositionTest {
    @Test
    fun yFractionIsClampedAndNonFiniteValuesUseTheDefault() {
        assertEquals(0f, FloatingButtonPosition(yFraction = -2f).normalizedYFraction, 0f)
        assertEquals(1f, FloatingButtonPosition(yFraction = 3f).normalizedYFraction, 0f)
        assertEquals(
            FloatingButtonPosition.DEFAULT_Y_FRACTION,
            FloatingButtonPosition(yFraction = Float.NaN).normalizedYFraction,
            0f
        )
    }
}

class NodeBoundsHighlightPlannerTest {
    @Test
    fun createsPlanFromCapturedBoundsAndAncestorChain() {
        val snapshot = snapshot(
            listOf(
                node(emptyList(), "android.widget.FrameLayout", ScreenRect(0, 0, 400, 800)),
                node(listOf(0), "android.widget.LinearLayout", ScreenRect(10, 20, 390, 700)),
                node(listOf(0, 0), "android.widget.Button", ScreenRect(30, 60, 160, 110))
            )
        )

        val plan = NodeBoundsHighlightPlanner.create(snapshot, NodePath(listOf(0, 0)))

        Assert.assertNotNull(plan)
        Assert.assertEquals(ScreenRect(30, 60, 160, 110), plan!!.selectedBounds)
        Assert.assertEquals(
            listOf(ScreenRect(0, 0, 400, 800), ScreenRect(10, 20, 390, 700)),
            plan.ancestorBounds
        )
        Assert.assertTrue(plan.label.contains("Button"))
        Assert.assertTrue(plan.label.contains("path=0/0"))
    }

    @Test
    fun rejectsEmptyOrFailedBoundsInsteadOfGuessing() {
        val emptyBounds = snapshot(listOf(node(emptyList(), "android.widget.Button", ScreenRect(0, 0, 0, 0))))
        val failedBoundsNode = node(
            emptyList(),
            "android.widget.Button",
            ScreenRect(0, 0, 20, 20),
            evidence = AccessibilityNodeCaptureEvidence(failedFields = setOf(AccessibilityNodeField.BOUNDS))
        )
        val failedBounds = snapshot(listOf(failedBoundsNode))

        Assert.assertNull(NodeBoundsHighlightPlanner.create(emptyBounds, NodePath(emptyList())))
        Assert.assertNull(NodeBoundsHighlightPlanner.create(failedBounds, NodePath(emptyList())))
    }

    @Test
    fun capsAncestorCountAndDoesNotIncludeNodeTextInLabel() {
        val snapshot = snapshot(
            listOf(
                node(emptyList(), "Root", ScreenRect(0, 0, 500, 900)),
                node(listOf(0), "Parent", ScreenRect(5, 5, 495, 895)),
                node(listOf(0, 0), "Target", ScreenRect(20, 20, 120, 80), text = "private text")
            ),
            textCapture = NodeTextCapture.EPHEMERAL
        )

        val plan = NodeBoundsHighlightPlanner.create(snapshot, NodePath(listOf(0, 0)), maxAncestors = 1)

        Assert.assertNotNull(plan)
        Assert.assertEquals(listOf(ScreenRect(5, 5, 495, 895)), plan!!.ancestorBounds)
        Assert.assertFalse(plan.label.contains("private text"))
    }

    private fun snapshot(
        nodes: List<AccessibilityNodeSnapshot>,
        textCapture: NodeTextCapture = NodeTextCapture.NONE
    ) = AccessibilityTreeSnapshot(
        window = WindowRef("target.pkg", "TargetActivity", 7L),
        nodes = nodes,
        visitedNodeCount = nodes.size,
        truncated = false,
        textCapture = textCapture
    )

    private fun node(
        path: List<Int>,
        className: String,
        bounds: ScreenRect,
        text: String? = null,
        evidence: AccessibilityNodeCaptureEvidence = AccessibilityNodeCaptureEvidence()
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = "",
        text = text,
        contentDescription = null,
        bounds = bounds,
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
        childCount = if (path.size < 2) 1 else 0,
        packageName = "target.pkg",
        windowId = 11,
        captureEvidence = evidence
    )
}

class NodeBoundsHitTesterTest {
    @Test
    fun choosesSmallestContainingRectangleForNestedNodes() {
        val parent = candidate(1, listOf(0), ScreenRect(0, 0, 200, 200))
        val child = candidate(1, listOf(0, 2), ScreenRect(40, 40, 120, 120))
        val grandchild = candidate(1, listOf(0, 2, 1), ScreenRect(60, 60, 90, 90))

        assertEquals(grandchild, NodeBoundsHitTester.find(listOf(parent, child, grandchild), 70, 70))
    }

    @Test
    fun prefersDeeperNodeWhenBoundsAreIdentical() {
        val parent = candidate(4, listOf(1), ScreenRect(10, 10, 90, 90))
        val child = candidate(4, listOf(1, 0), ScreenRect(10, 10, 90, 90))

        assertEquals(child, NodeBoundsHitTester.find(listOf(parent, child), 10, 10))
    }

    @Test
    fun prefersLaterWindowForIdenticalOverlappingWindowBounds() {
        val earlier = NodeBoundsHitCandidate(5, NodePath(listOf(0)), ScreenRect(0, 0, 100, 100), windowOrder = 0)
        val later = NodeBoundsHitCandidate(6, NodePath(listOf(0)), ScreenRect(0, 0, 100, 100), windowOrder = 1)

        assertEquals(later, NodeBoundsHitTester.find(listOf(earlier, later), 50, 50))
    }

    @Test
    fun rightAndBottomEdgesAreExclusiveAndOutsidePointsDoNotHit() {
        val node = candidate(1, listOf(0), ScreenRect(10, 20, 30, 40))

        assertEquals(node, NodeBoundsHitTester.find(listOf(node), 10, 20))
        assertNull(NodeBoundsHitTester.find(listOf(node), 30, 30))
        assertNull(NodeBoundsHitTester.find(listOf(node), 20, 40))
        assertNull(NodeBoundsHitTester.find(listOf(node), 9, 20))
    }

    private fun candidate(windowId: Int, path: List<Int>, bounds: ScreenRect) =
        NodeBoundsHitCandidate(windowId, NodePath(path), bounds)
}

class RadialMenuGeometryTest {
    private val threeAngles = listOf(-90f, 0f, 90f)

    @Test
    fun rightEdgeLauncherPlacesThreeActionsOnTheLeftFacingSemicircle() {
        val positions = RadialMenuGeometry.fanPositions(
            menuWidth = 260, menuHeight = 260, itemSize = 60, radius = 92,
            anchorOnRight = true, anchorCenterY = 130f, anglesDegrees = threeAngles
        )

        assertEquals(3, positions.size)
        assertTrue(positions.all { it.left in 0..200 && it.top in 0..200 })
        assertEquals(positions[0].left, positions[2].left)
        assertEquals(positions[0].top + positions[2].top, 260 - 60)
        assertTrue(positions[0].top < positions[1].top)
        assertTrue(positions[1].top < positions[2].top)
        assertTrue(positions[1].left < positions[0].left)
    }

    @Test
    fun leftEdgeLauncherMirrorsTheSemicircleToItsRight() {
        val rightFan = RadialMenuGeometry.fanPositions(
            menuWidth = 260, menuHeight = 260, itemSize = 60, radius = 92,
            anchorOnRight = true, anchorCenterY = 130f, anglesDegrees = threeAngles
        )
        val leftFan = RadialMenuGeometry.fanPositions(
            menuWidth = 260, menuHeight = 260, itemSize = 60, radius = 92,
            anchorOnRight = false, anchorCenterY = 130f, anglesDegrees = threeAngles
        )

        assertEquals(3, leftFan.size)
        for (index in leftFan.indices) {
            assertEquals(260 - 60 - rightFan[index].left, leftFan[index].left)
            assertEquals(rightFan[index].top, leftFan[index].top)
        }
    }

    @Test
    fun anchorNearDisplayEdgeKeepsEveryActionInsideMenuWindow() {
        val positions = RadialMenuGeometry.fanPositions(
            menuWidth = 260, menuHeight = 260, itemSize = 60, radius = 92,
            anchorOnRight = true, anchorCenterY = 9f, anglesDegrees = threeAngles
        )
        assertEquals(3, positions.size)
        assertTrue(positions.all { it.left >= 0 && it.top >= 0 })
        assertTrue(positions.all { it.left + 60 <= 260 && it.top + 60 <= 260 })
    }
}
