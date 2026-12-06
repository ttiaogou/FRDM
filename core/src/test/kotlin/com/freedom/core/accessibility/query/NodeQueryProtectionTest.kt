package com.freedom.core.accessibility.query

import com.freedom.core.accessibility.api.AccessibilityFieldCaptureState
import com.freedom.core.accessibility.api.AccessibilityNodeCaptureEvidence
import com.freedom.core.accessibility.api.AccessibilityNodeField
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import com.freedom.core.accessibility.api.TreeInspectionRequest
import org.junit.Assert.assertNotEquals
import org.junit.Assert.*
import com.freedom.core.accessibility.api.NodeTargetRelocationPolicy

class AccessibilityCapabilityProfileTest {
    private val window = WindowRef("com.example", "MainActivity", 4)

    @Test
    fun distinguishesNotRequestedTextFromAnEmptyCapturedValue() {
        val node = node(emptyList(), "TextView", text = null)
        val structureOnly = snapshot(listOf(node), textCapture = NodeTextCapture.NONE)
        val ephemeral = snapshot(listOf(node), textCapture = NodeTextCapture.EPHEMERAL)

        assertEquals(
            AccessibilityFieldCaptureState.NOT_REQUESTED,
            node.captureState(AccessibilityNodeField.TEXT, structureOnly.textCapture)
        )
        assertEquals(
            AccessibilityFieldCaptureState.EMPTY,
            node.captureState(AccessibilityNodeField.TEXT, ephemeral.textCapture)
        )
        assertEquals(
            AccessibilityFieldCoverageState.NOT_CAPTURED,
            AccessibilityCapabilityProfile.from(structureOnly).coverage(AccessibilityNodeField.TEXT)?.state
        )
        assertEquals(
            AccessibilityFieldCoverageState.AVAILABLE,
            AccessibilityCapabilityProfile.from(ephemeral).coverage(AccessibilityNodeField.TEXT)?.state
        )
    }

    @Test
    fun reportsGetterFailuresSeparatelyFromObservedFalseValues() {
        val readableFalse = node(listOf(0), "Button", clickable = false)
        val failedFalse = node(
            listOf(1), "Button", clickable = false,
            evidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.CLICKABLE)
            )
        )
        val profile = AccessibilityCapabilityProfile.from(snapshot(listOf(readableFalse, failedFalse)))
        val coverage = profile.coverage(AccessibilityNodeField.CLICKABLE)!!

        assertEquals(1, coverage.valuePresentCount)
        assertEquals(1, coverage.readFailedCount)
        assertEquals(AccessibilityFieldCoverageState.PARTIAL, coverage.state)
        assertEquals(
            AccessibilityFieldCaptureState.VALUE_PRESENT,
            readableFalse.captureState(AccessibilityNodeField.CLICKABLE, NodeTextCapture.NONE)
        )
        assertEquals(
            AccessibilityFieldCaptureState.READ_FAILED,
            failedFalse.captureState(AccessibilityNodeField.CLICKABLE, NodeTextCapture.NONE)
        )
    }

    @Test
    fun includesUnsupportedAndIntentionallyUnvisitedFieldsInCoverage() {
        val node = node(
            emptyList(), "Root",
            evidence = AccessibilityNodeCaptureEvidence(
                unsupportedFields = setOf(AccessibilityNodeField.HEADING),
                notCapturedFields = setOf(AccessibilityNodeField.CHILD_NODES)
            )
        )
        val profile = AccessibilityCapabilityProfile.from(snapshot(listOf(node)))

        assertEquals(
            AccessibilityFieldCoverageState.UNSUPPORTED,
            profile.coverage(AccessibilityNodeField.HEADING)?.state
        )
        assertEquals(
            AccessibilityFieldCoverageState.NOT_CAPTURED,
            profile.coverage(AccessibilityNodeField.CHILD_NODES)?.state
        )
        assertTrue(profile.snapshotComplete)
        assertFalse(profile.textCapture == NodeTextCapture.EPHEMERAL)
    }

    @Test
    fun legacySnapshotsDoNotClaimNewPlatformAttributesWereCaptured() {
        val legacyNode = node(emptyList(), "Button")
        val profile = AccessibilityCapabilityProfile.from(snapshot(listOf(legacyNode)))

        assertEquals(
            AccessibilityFieldCaptureState.NOT_REQUESTED,
            legacyNode.captureState(AccessibilityNodeField.DISMISSABLE, NodeTextCapture.NONE)
        )
        assertEquals(
            AccessibilityFieldCoverageState.NOT_CAPTURED,
            profile.coverage(AccessibilityNodeField.DISMISSABLE)?.state
        )
    }

    @Test
    fun actionLabelReadFailureIsNotReportedAsAnEmptyLabelList() {
        val node = node(
            emptyList(), "Button",
            evidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.ACTIONS)
            )
        )

        assertEquals(
            AccessibilityFieldCaptureState.READ_FAILED,
            node.captureState(AccessibilityNodeField.ACTION_LABELS, NodeTextCapture.EPHEMERAL)
        )
    }

    private fun snapshot(
        nodes: List<AccessibilityNodeSnapshot>,
        textCapture: NodeTextCapture = NodeTextCapture.NONE
    ) = AccessibilityTreeSnapshot(
        window = window,
        nodes = nodes,
        visitedNodeCount = nodes.size,
        truncated = false,
        textCapture = textCapture
    )

    private fun node(
        path: List<Int>,
        className: String,
        text: String? = null,
        clickable: Boolean = false,
        evidence: AccessibilityNodeCaptureEvidence? = null
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = "",
        text = text,
        contentDescription = null,
        bounds = ScreenRect(0, 0, 40, 40),
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = clickable,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = 0
    ).let { snapshot ->
        if (evidence == null) snapshot else snapshot.copy(captureEvidence = evidence)
    }
}

class AccessibilityNodeInspectionIndexTest {
    @Test
    fun hitTestChoosesSmallestDeepestVisibleNode() {
        val root = node(path = emptyList(), bounds = ScreenRect(0, 0, 500, 800))
        val container = node(path = listOf(0), bounds = ScreenRect(20, 20, 400, 500))
        val child = node(path = listOf(0, 1), bounds = ScreenRect(100, 100, 220, 180))
        val index = index(root, container, child)

        assertSame(child, index.nodeAt(120, 130))
        assertSame(container, index.nodeAt(30, 30))
        assertSame(root, index.nodeAt(450, 700))
    }

    @Test
    fun hiddenAndEmptyBoundsAreNotSpatialTargets() {
        val visible = node(path = emptyList(), bounds = ScreenRect(0, 0, 100, 100))
        val hidden = node(path = listOf(0), bounds = ScreenRect(10, 10, 90, 90), visible = false)
        val empty = node(path = listOf(1), bounds = ScreenRect(20, 20, 20, 40))
        val index = index(visible, hidden, empty)

        assertEquals(listOf(visible), index.visibleBoundedNodes)
        assertSame(visible, index.nodeAt(30, 30))
    }

    @Test
    fun exposesDirectParentAndChildrenWithoutGuessingMissingNodes() {
        val root = node(path = emptyList(), bounds = ScreenRect(0, 0, 500, 800))
        val parent = node(path = listOf(2), bounds = ScreenRect(0, 0, 300, 500))
        val firstChild = node(path = listOf(2, 0), bounds = ScreenRect(10, 10, 100, 100))
        val grandchild = node(path = listOf(2, 0, 1), bounds = ScreenRect(20, 20, 60, 60))
        val secondChild = node(path = listOf(2, 1), bounds = ScreenRect(120, 10, 200, 100))
        val index = index(root, parent, firstChild, grandchild, secondChild)

        assertSame(parent, index.parentOf(firstChild.path.childIndices))
        assertEquals(listOf(firstChild, secondChild), index.childrenOf(parent.path.childIndices))
        assertEquals(emptyList<AccessibilityNodeSnapshot>(), index.childrenOf(secondChild.path.childIndices))
        assertNull(index.parentOf(emptyList()))
        assertNull(index.parentOf(listOf(9, 1)))
    }

    @Test
    fun ancestorsAreReturnedFromRootToDirectParent() {
        val root = node(path = emptyList(), bounds = ScreenRect(0, 0, 500, 800))
        val parent = node(path = listOf(2), bounds = ScreenRect(0, 0, 300, 500))
        val selected = node(path = listOf(2, 4, 1), bounds = ScreenRect(20, 20, 80, 80))
        val index = index(root, parent, selected)

        assertEquals(listOf(root, parent), index.ancestorsOf(selected.path.childIndices))
        assertNull(index.find(listOf(9)))
    }

    private fun index(vararg nodes: AccessibilityNodeSnapshot): AccessibilityNodeInspectionIndex =
        AccessibilityNodeInspectionIndex(
            AccessibilityTreeSnapshot(
                window = WindowRef("com.example", "ExampleActivity", 1L),
                nodes = nodes.toList(),
                visitedNodeCount = nodes.size,
                truncated = false
            )
        )

    private fun node(
        path: List<Int>,
        bounds: ScreenRect,
        visible: Boolean = true,
        drawingOrder: Int = path.lastOrNull() ?: 0
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = "android.view.View",
        viewId = "",
        text = null,
        contentDescription = null,
        bounds = bounds,
        visible = visible,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = false,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = 0,
        drawingOrder = drawingOrder
    )
}

class NodeLocatorCandidateBuilderTest {

    private fun avatarResourceIdSnapshot() = snapshot(
        node(emptyList(), "Root", childCount = 1),
        node(listOf(0), "ImageView", viewId = "com.example:id/avatar")
    )

    private val window = WindowRef("com.example", "MainActivity", 8)

    @Test
    fun buildsAndVerifiesResourceIdCandidatesAgainstTheWholeSnapshot() {
        val snapshot = avatarResourceIdSnapshot()

        val analysis = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(0))
        )

        assertEquals(2, analysis.candidates.size)
        assertEquals(
            listOf(NodeLocatorCandidateState.UNIQUE_IN_SNAPSHOT, NodeLocatorCandidateState.UNIQUE_IN_SNAPSHOT),
            analysis.candidates.map { it.state }
        )
        assertEquals(NodeLocatorCandidateKind.VIEW_ID_AND_CLASS, analysis.candidates.first().kind)
        assertTrue(analysis.hasUniqueCandidate)
    }

    @Test
    fun reportsDuplicateIdsAsAmbiguousInsteadOfChoosingTheFirstNode() {
        val snapshot = snapshot(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "ImageView", viewId = "com.example:id/avatar"),
            node(listOf(1), "ImageView", viewId = "com.example:id/avatar")
        )

        val analysis = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(0))
        )

        assertTrue(analysis.candidates.isNotEmpty())
        assertTrue(analysis.candidates.all { it.state == NodeLocatorCandidateState.AMBIGUOUS })
        assertFalse(analysis.hasUniqueCandidate)
    }

    @Test
    fun doesNotGenerateTextCandidatesWhenTextWasNotRequested() {
        val snapshot = snapshot(
            node(emptyList(), "Root", childCount = 1),
            node(listOf(0), "TextView", text = "Profile", viewId = "")
        ).copy(textCapture = NodeTextCapture.NONE)

        val analysis = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(0))
        )

        assertTrue(analysis.candidates.isEmpty())
        assertEquals("NO_CAPTURED_IDENTITY_OR_INTERACTION_EVIDENCE", analysis.reason)
    }

    @Test
    fun usesEphemeralTextOnlyWhenTheSnapshotActuallyContainsIt() {
        val snapshot = snapshot(
            node(emptyList(), "Root", childCount = 1),
            node(listOf(0), "TextView", text = "Profile", viewId = "")
        ).copy(textCapture = NodeTextCapture.EPHEMERAL)

        val candidate = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(0))
        ).candidates.single()

        assertEquals(NodeLocatorCandidateKind.TEXT_AND_CLASS, candidate.kind)
        assertEquals(NodeLocatorCandidateState.UNIQUE_IN_SNAPSHOT, candidate.state)
    }

    @Test
    fun incompleteSnapshotsCannotClaimAUniqueLocator() {
        val snapshot = avatarResourceIdSnapshot().copy(truncated = true, walkTruncated = true, stopReason = "NODE_BUDGET")

        val analysis = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(0))
        )

        assertTrue(analysis.candidates.isNotEmpty())
        assertTrue(analysis.candidates.all { it.state == NodeLocatorCandidateState.INDETERMINATE })
        assertFalse(analysis.hasUniqueCandidate)
    }

    @Test
    fun omitsFailedInteractionPropertiesFromStructuralCandidates() {
        val selectedNode = node(
            listOf(0), "CustomActionView", viewId = "", longClickable = true,
            evidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.CLICKABLE)
            )
        )
        val snapshot = snapshot(node(emptyList(), "Root", childCount = 1), selectedNode)

        val candidate = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(0))
        ).candidates.single()

        assertEquals(NodeLocatorCandidateKind.STRUCTURAL_ATTRIBUTES, candidate.kind)
        assertNull(candidate.selector.clickable)
        assertEquals(true, candidate.selector.longClickable)
    }


    @Test
    fun selectorDoesNotTreatAGetterFallbackAsAnObservedFalseValue() {
        val unreadable = node(
            emptyList(), "Button", clickable = false,
            evidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.CLICKABLE)
            )
        )

        assertFalse(NodeSelector(clickable = false).matches(unreadable))
        assertEquals(
            0,
            NodeTreeIndex(snapshot(unreadable)).findAll(NodeSelector(clickable = false)).matchCount
        )
    }

    @Test
    fun reportsMissingSelectedNodeWithoutAttemptingAQuery() {
        val snapshot = snapshot(node(emptyList(), "Root"))
        val analysis = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot), NodePath(listOf(9))
        )

        assertTrue(analysis.candidates.isEmpty())
        assertEquals("SELECTED_NODE_NOT_IN_SNAPSHOT", analysis.reason)
    }

    @Test
    fun expandedPlatformAttributesRequireCaptureEvidence() {
        val legacyNode = node(emptyList(), "Button")
        assertFalse(NodeSelector(dismissable = false).matches(legacyNode))

        val observedNode = legacyNode.copy(
            dismissable = false,
            captureEvidence = AccessibilityNodeCaptureEvidence()
        )
        val selector = NodeSelector(dismissable = false)
        assertTrue(selector.matches(observedNode))
        assertTrue(selector.criteria().all { it.matches(observedNode) })
    }

    @Test
    fun selectorsIgnoreTextPropertiesThatWereNotCaptured() {
        val nodeWithUncapturedText = node(
            emptyList(), "TextView", text = "Hidden value",
            evidence = AccessibilityNodeCaptureEvidence(
                notCapturedFields = setOf(
                    AccessibilityNodeField.TEXT,
                    AccessibilityNodeField.CONTENT_DESCRIPTION
                )
            )
        )
        val selector = NodeSelector(textEquals = "Hidden value")

        assertFalse(selector.matches(nodeWithUncapturedText))
        assertFalse(selector.criteria().all { it.matches(nodeWithUncapturedText) })
    }

    @Test
    fun locatorCandidatesShareTheConfiguredScanBudget() {
        val snapshot = avatarResourceIdSnapshot()

        val analysis = NodeLocatorCandidateBuilder.build(
            NodeTreeIndex(snapshot),
            NodePath(listOf(0)),
            NodeQueryBudget(maxVisitedNodes = 1, timeoutMs = Long.MAX_VALUE)
        )

        assertTrue(analysis.candidates.isNotEmpty())
        assertTrue(analysis.candidates.all { it.state == NodeLocatorCandidateState.INDETERMINATE })
        assertTrue(analysis.candidates.all { it.visitedNodeCount == 1 })
        assertTrue(analysis.candidates.all { it.stopReason == "QUERY_NODE_BUDGET" })
    }

    private fun snapshot(vararg nodes: AccessibilityNodeSnapshot) = AccessibilityTreeSnapshot(
        window = window,
        nodes = nodes.toList(),
        visitedNodeCount = nodes.size,
        truncated = false,
        textCapture = NodeTextCapture.EPHEMERAL
    )

    private fun node(
        path: List<Int>,
        className: String,
        viewId: String = "",
        text: String? = null,
        childCount: Int = 0,
        clickable: Boolean = false,
        longClickable: Boolean = false,
        enabled: Boolean = true,
        evidence: AccessibilityNodeCaptureEvidence? = null
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = viewId,
        text = text,
        contentDescription = null,
        bounds = ScreenRect(0, 0, 30, 30),
        visible = true,
        enabled = enabled,
        checkable = false,
        checked = false,
        clickable = clickable,
        longClickable = longClickable,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = childCount
    ).let { snapshot ->
        if (evidence == null) snapshot else snapshot.copy(captureEvidence = evidence)
    }
}

class NodeQueryBudgetTest {
    @Test
    fun defaultQueryBudgetIsBoundedByNodeCountAndTime() {
        assertEquals(5_000, NodeQueryBudget.DEFAULT.maxVisitedNodes)
        assertEquals(250L, NodeQueryBudget.DEFAULT.timeoutMs)
        assertNotEquals(Long.MAX_VALUE, NodeQueryBudget.DEFAULT.timeoutMs)
    }

    @Test
    fun unboundedBudgetIsAnExplicitOptInOnly() {
        assertEquals(Int.MAX_VALUE, NodeQueryBudget.UNBOUNDED.maxVisitedNodes)
        assertEquals(Long.MAX_VALUE, NodeQueryBudget.UNBOUNDED.timeoutMs)
    }

    @Test
    fun treeInspectionRequestDefaultsToFiniteDepthAndDuration() {
        val request = TreeInspectionRequest(maxNodes = 5_000)
        assertEquals(48, request.maxDepth)
        assertEquals(750L, request.maxDurationMs)
    }

    @Test
    fun treeInspectionRequestRejectsUnboundedOrInvalidDurations() {
        assertTrue(rejects { TreeInspectionRequest(maxNodes = 100, maxDurationMs = 0L) })
        assertTrue(rejects { TreeInspectionRequest(maxNodes = 100, maxDurationMs = 5_001L) })
        assertTrue(rejects { TreeInspectionRequest(maxNodes = 100, maxDepth = 129) })
    }

    private fun rejects(block: () -> Unit): Boolean = try {
        block()
        false
    } catch (_: IllegalArgumentException) {
        true
    }
}

class NodeSelectorExplainerTest {
    @Test
    fun everyFieldPredicateIsSharedByShortCircuitMatchingAndExplanation() {
        val node = AccessibilityNodeSnapshot(
            path = NodePath(listOf(0)),
            className = "android.widget.Button",
            viewId = "com.example:id/action",
            text = "hello world",
            contentDescription = "primary action",
            bounds = ScreenRect(10, 20, 90, 60),
            visible = true,
            enabled = true,
            checkable = false,
            checked = false,
            clickable = true,
            longClickable = false,
            scrollable = true,
            editable = false,
            selected = true,
            focused = false,
            childCount = 2,
            focusable = true,
            contextClickable = false,
            dismissable = true,
            accessibilityFocused = true,
            multiLine = false,
            contentInvalid = false,
            importantForAccessibility = true,
            screenReaderFocusable = false,
            heading = true,
            showingHintText = false,
            captureEvidence = AccessibilityNodeCaptureEvidence()
        )
        val selectors = listOf(
            NodeSelector(viewId = node.viewId),
            NodeSelector(className = node.className),
            NodeSelector(textEquals = "hello world"),
            NodeSelector(textContains = "hello"),
            NodeSelector(textStartsWith = "hello"),
            NodeSelector(textEndsWith = "world"),
            NodeSelector(textRegex = "hello\\s+world"),
            NodeSelector(contentDescriptionEquals = node.contentDescription),
            NodeSelector(contentDescriptionContains = "primary"),
            NodeSelector(visible = true),
            NodeSelector(enabled = true),
            NodeSelector(clickable = true),
            NodeSelector(longClickable = false),
            NodeSelector(scrollable = true),
            NodeSelector(editable = false),
            NodeSelector(checkable = false),
            NodeSelector(checked = false),
            NodeSelector(selected = true),
            NodeSelector(focused = false),
            NodeSelector(focusable = true),
            NodeSelector(contextClickable = false),
            NodeSelector(dismissable = true),
            NodeSelector(accessibilityFocused = true),
            NodeSelector(multiLine = false),
            NodeSelector(contentInvalid = false),
            NodeSelector(importantForAccessibility = true),
            NodeSelector(screenReaderFocusable = false),
            NodeSelector(heading = true),
            NodeSelector(showingHintText = false),
            NodeSelector(boundsIntersects = ScreenRect(40, 30, 100, 70)),
            NodeSelector(minDepth = 1),
            NodeSelector(maxDepth = 1),
            NodeSelector(childCount = 2),
            NodeSelector(anyOf = listOf(NodeSelector(textContains = "hello"), NodeSelector(viewId = "missing"))),
            NodeSelector(noneOf = listOf(NodeSelector(textEquals = "different")))
        )

        selectors.forEach { selector ->
            assertTrue("short-circuit: ${selector.describe()}", selector.matches(node))
            assertTrue("explanation: ${selector.describe()}", selector.criteria().all { it.matches(node) })
        }
    }

    @Test
    fun explainsTheFirstFailingFilterAndRetainsTotalMatchesBeyondKeepLimit() {
        val snapshot = snapshot(
            node(emptyList(), "Root", childCount = 3),
            node(listOf(0), "TextView", viewId = "title", text = "Alice"),
            node(listOf(1), "TextView", viewId = "title", text = "Bob"),
            node(listOf(2), "Button", viewId = "action", text = "Open")
        )
        val explanation = NodeSelectorExplainer.explain(
            NodeTreeIndex(snapshot),
            NodeSelector(className = "TextView", viewId = "title"),
            keep = 1
        )
        assertEquals(2, explanation.matchCount)
        assertEquals(1, explanation.matches.size)
        assertTrue(explanation.matchCountExact)
        assertEquals(2, explanation.steps.last().cumulative)
        assertNull(explanation.failingFilter)
    }

    @Test
    fun selectorWithoutConditionsCountsAllVisitedNodesEvenWhenKeepIsZero() {
        val snapshot = snapshot(node(emptyList(), "Root", childCount = 1), node(listOf(0), "TextView"))
        val explanation = NodeSelectorExplainer.explain(NodeTreeIndex(snapshot), NodeSelector(), keep = 0)
        assertEquals(2, explanation.matchCount)
        assertTrue(explanation.matches.isEmpty())
        assertTrue(explanation.matchCountExact)
    }

    @Test
    fun incompleteSnapshotCannotClaimExactExplanationCount() {
        val snapshot = snapshot(node(emptyList(), "Root"), truncated = true)
        val explanation = NodeSelectorExplainer.explain(NodeTreeIndex(snapshot), NodeSelector())
        assertFalse(explanation.matchCountExact)
    }

    @Test
    fun queryBudgetMarksSelectorExplanationAsPartial() {
        val snapshot = snapshot(
            node(emptyList(), "Root", childCount = 3),
            node(listOf(0), "TextView", viewId = "title", text = "Alice"),
            node(listOf(1), "TextView", viewId = "title", text = "Bob"),
            node(listOf(2), "Button", viewId = "action", text = "Open")
        )
        val explanation = NodeSelectorExplainer.explain(
            NodeTreeIndex(snapshot),
            NodeSelector(className = "TextView"),
            budget = NodeQueryBudget(maxVisitedNodes = 2)
        )
        assertEquals(2, explanation.visitedNodeCount)
        assertTrue(explanation.queryTruncated)
        assertFalse(explanation.matchCountExact)
        assertEquals("QUERY_NODE_BUDGET", explanation.stopReason)
    }

    private fun snapshot(vararg nodes: AccessibilityNodeSnapshot, truncated: Boolean = false) =
        AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "MainActivity", 1),
            nodes = nodes.toList(),
            visitedNodeCount = nodes.size,
            truncated = truncated,
            walkTruncated = truncated
        )

    private fun node(
        path: List<Int>,
        className: String,
        viewId: String = "",
        text: String? = null,
        childCount: Int = 0
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = className, viewId = viewId,
        text = text, contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
        visible = true, enabled = true, checkable = false, checked = false,
        clickable = false, longClickable = false, scrollable = false, editable = false,
        selected = false, focused = false, childCount = childCount
    )
}

class NodeSelectorSnippetFormatterTest {
    @Test
    fun formatsObservedLocatorConditionsAsReusableKotlin() {
        val snippet = NodeSelectorSnippetFormatter.format(
            NodeSelector(
                viewId = "com.example:id/avatar",
                className = "android.widget.ImageView",
                clickable = true,
                enabled = true
            )
        )

        assertEquals(
            "NodeSelector(\n" +
                "    viewId = \"com.example:id/avatar\",\n" +
                "    className = \"android.widget.ImageView\",\n" +
                "    enabled = true,\n" +
                "    clickable = true\n" +
                ")",
            snippet
        )
    }

    @Test
    fun escapesKotlinStringLiteralsIncludingDollarAndControlCharacters() {
        val snippet = NodeSelectorSnippetFormatter.format(
            NodeSelector(viewId = "a\"b\$\nline\tend")
        )

        val expected = """NodeSelector(
    viewId = "a\"b\$\nline\tend"
)"""
        assertEquals(expected, snippet)
    }

    @Test
    fun formatsNestedConditionsAndBounds() {
        val snippet = NodeSelectorSnippetFormatter.format(
            NodeSelector(
                boundsIntersects = ScreenRect(1, 2, 30, 40),
                anyOf = listOf(NodeSelector(clickable = true), NodeSelector(longClickable = true))
            )
        )

        assertEquals(
            "NodeSelector(\n" +
                "    boundsIntersects = ScreenRect(left = 1, top = 2, right = 30, bottom = 40),\n" +
                "    anyOf = listOf(NodeSelector(\n    clickable = true\n), NodeSelector(\n    longClickable = true\n))\n" +
                ")",
            snippet
        )
    }
}

class NodeTargetResolverTest {

    private fun originalDismissButtonTree() = tree(
        node(emptyList(), "Root", "root", childCount = 1),
        node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0)
    )

    private val window = WindowRef("com.example", "MainActivity", 12)

    @Test
    fun keepsTheOriginalPathWhenItsFingerprintStillMatches() {
        val original = originalDismissButtonTree()
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
        val result = NodeTargetResolver.resolve(target, original)
        assertEquals(NodeTargetResolutionStatus.EXACT_PATH, result.status)
        assertEquals(NodePath(listOf(0)), result.resolvedPath)
    }

    @Test
    fun relocatesOnlyWhenOneFingerprintMatchExistsInTheSameWindow() {
        val original = originalDismissButtonTree()
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
        val refreshed = tree(
            node(emptyList(), "Root", "root", childCount = 2),
            node(listOf(0), "Button", "other", text = "Open", childCount = 0),
            node(listOf(1), "Button", "dismiss", text = "Close", childCount = 0)
        )

        val result = NodeTargetResolver.resolve(target, refreshed)
        assertEquals(NodeTargetResolutionStatus.RELOCATED, result.status)
        assertEquals(NodePath(listOf(1)), result.resolvedPath)
    }




    @Test
    fun pathOnlyTargetsRetainLegacyFailClosedBehavior() {
        val targetTree = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0)
        )
        val target = NodeTreeIndex(targetTree).targetFor(
            NodePath(listOf(0)), NodeTargetRelocationPolicy.PATH_ONLY
        )!!
        val changedTree = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "Button", "other", text = "Open", childCount = 0)
        )
        assertEquals(
            NodeTargetResolutionStatus.PATH_MISMATCH,
            NodeTargetResolver.resolve(target, changedTree).status
        )
    }


    @Test
    fun refusesEvenAnExactFingerprintWhenTheSnapshotCannotProveUniqueness() {
        val complete = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0)
        )
        val target = NodeTreeIndex(complete).targetFor(NodePath(listOf(0)))!!
        val truncated = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0),
            truncated = true
        )
        assertEquals(
            NodeTargetResolutionStatus.SNAPSHOT_TRUNCATED,
            NodeTargetResolver.resolve(target, truncated).status
        )
    }

    @Test
    fun refusesRelocationWhenIdentityHasOnlyAClassName() {
        val fingerprint = com.freedom.core.accessibility.api.NodeIdentityFingerprint.create(
            className = "Button", viewId = null, text = null, contentDescription = null,
            childCount = 0, parentClassName = null, parentViewId = null
        )
        val target = com.freedom.core.accessibility.api.NodeTarget(
            window = window, path = NodePath(listOf(4)), identityFingerprint = fingerprint,
            relocationPolicy = NodeTargetRelocationPolicy.UNIQUE_MATCH_IN_SAME_WINDOW
        )
        val current = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "Button", "", childCount = 0)
        )
        assertEquals(
            NodeTargetResolutionStatus.INSUFFICIENT_IDENTITY,
            NodeTargetResolver.resolve(target, current).status
        )
    }


    @Test
    fun parentAnchorPreventsRelocationIntoAnotherContainer() {
        val original = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "ActionBar", "top_actions", childCount = 1),
            node(listOf(0, 0), "Button", "dismiss", text = "Close", childCount = 0)
        )
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0, 0)))!!
        val refreshed = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "ContentPanel", "content", childCount = 1),
            node(listOf(0, 0), "Button", "dismiss", text = "Close", childCount = 0)
        )
        assertEquals(
            NodeTargetResolutionStatus.NOT_FOUND,
            NodeTargetResolver.resolve(target, refreshed).status
        )
    }

    @Test
    fun refusesDifferentWindowIdsEvenWithinTheSameGeneration() {
        val original = originalDismissButtonTree()
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
        val changedWindowId = AccessibilityTreeSnapshot(
            window = window,
            nodes = listOf(
                node(emptyList(), "Root", "root", childCount = 1).copy(windowId = 9),
                node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0).copy(windowId = 9)
            ),
            visitedNodeCount = 2,
            truncated = false,
            windowId = 9
        )
        assertEquals(
            NodeTargetResolutionStatus.WINDOW_ID_MISMATCH,
            NodeTargetResolver.resolve(target, changedWindowId).status
        )
    }

    @Test
    fun refusesTargetsFromAnotherPackageOrActivity() {
        val current = tree(node(emptyList(), "Root", "root", childCount = 0))
        val target = com.freedom.core.accessibility.api.NodeTarget(
            window = window.copy(packageName = "com.other"),
            path = NodePath(emptyList())
        )
        assertEquals(
            NodeTargetResolutionStatus.WINDOW_MISMATCH,
            NodeTargetResolver.resolve(target, current).status
        )
    }

    @Test
    fun reportsBudgetExhaustionAsIndeterminateInsteadOfResolving() {
        val original = originalDismissButtonTree()
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!

        val result = NodeTargetResolver.resolve(
            target,
            original,
            NodeTargetResolutionBudget(maxVisitedNodes = 1, timeoutMs = Long.MAX_VALUE)
        )

        assertEquals(NodeTargetResolutionStatus.QUERY_BUDGET_EXCEEDED, result.status)
        assertEquals("QUERY_NODE_BUDGET", result.stopReason)
        assertFalse(result.isResolved)
        assertEquals(0, result.scannedNodeCount)
    }

    @Test
    fun doesNotMatchAFieldWhoseFreshReadFailed() {
        val original = originalDismissButtonTree()
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
        val unreadable = node(listOf(0), "Button", "dismiss", text = "Close", childCount = 0).copy(
            captureEvidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.VIEW_ID)
            )
        )
        val refreshed = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            unreadable
        )

        val result = NodeTargetResolver.resolve(target, refreshed)

        assertEquals(NodeTargetResolutionStatus.NOT_FOUND, result.status)
        assertNull(result.resolvedPath)
    }

    @Test
    fun doesNotTreatAnUnreadableCandidateWindowIdAsAMatch() {
        val original = originalDismissButtonTree()
        val target = NodeTreeIndex(original).targetFor(NodePath(listOf(0)))!!
        val unreadableWindowId = node(
            listOf(0), "Button", "dismiss", text = "Close", childCount = 0
        ).copy(
            captureEvidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.WINDOW_ID)
            )
        )
        val refreshed = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            unreadableWindowId
        )

        val result = NodeTargetResolver.resolve(target, refreshed)

        assertEquals(NodeTargetResolutionStatus.NOT_FOUND, result.status)
        assertNull(result.resolvedPath)
    }

    @Test
    fun doesNotExposeOriginalTextInFingerprint() {
        val snapshot = tree(
            node(emptyList(), "Root", "root", childCount = 1),
            node(listOf(0), "TextView", "title", text = "private-contact-name", childCount = 0)
        ).copy(textCapture = NodeTextCapture.EPHEMERAL)
        val fingerprint = NodeTreeIndex(snapshot).identityFingerprint(NodePath(listOf(0)))!!
        assertFalse(fingerprint.toString().contains("private-contact-name"))
        assertNotNull(fingerprint.textDigest)
    }

    private fun tree(vararg nodes: AccessibilityNodeSnapshot, truncated: Boolean = false) =
        AccessibilityTreeSnapshot(
            window = window,
            nodes = nodes.toList(),
            visitedNodeCount = nodes.size,
            truncated = truncated,
            walkTruncated = truncated
        )

    private fun node(
        path: List<Int>,
        className: String,
        viewId: String,
        text: String? = null,
        childCount: Int
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path),
        className = className,
        viewId = viewId,
        text = text,
        contentDescription = null,
        bounds = ScreenRect(0, 0, 20, 20),
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = true,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = childCount,
        windowId = 4
    )
}

class NodeTreeFilterIndexTest {
    @Test
    fun filtersClassAndViewIdCaseInsensitivelyInOriginalOrder() {
        val first = node(0, "android.widget.Button", "com.example:id/Save")
        val second = node(1, "android.widget.TextView", "com.example:id/title")
        val index = NodeTreeFilterIndex(listOf(first, second))

        val result = index.search("BUTTON", 10)

        assertEquals(listOf(first), result.nodes)
        assertEquals(1, result.matchedCount)
        assertTrue(result.matchCountExact)
        assertEquals(2, result.scannedNodeCount)
        assertFalse(result.truncated)
    }

    @Test
    fun capsRetainedRowsButReportsExactTotalMatches() {
        val nodes = (0 until 8).map { node(it, "Button$it", "button_$it") }
        val result = NodeTreeFilterIndex(nodes).search("button", 3)

        assertEquals(nodes.take(3), result.nodes)
        assertEquals(8, result.matchedCount)
        assertTrue(result.matchCountExact)
        assertTrue(result.truncated)
    }

    @Test
    fun blankKeywordReturnsFirstPageAndNeverUsesTextOrDescription() {
        val privateText = node(0, "TextView", "").copy(
            text = "private searchable phrase",
            contentDescription = "private description"
        )
        val index = NodeTreeFilterIndex(listOf(privateText, node(1, "Button", "go")))

        assertEquals(2, index.search("", 10).matchedCount)
        assertTrue(index.search("private", 10).nodes.isEmpty())
    }

    @Test
    fun rejectsZeroResultLimit() {
        val failure = runCatching { NodeTreeFilterIndex(emptyList()).search("", 0) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    private fun node(index: Int, className: String, viewId: String) = AccessibilityNodeSnapshot(
        path = NodePath(listOf(index)), className = className, viewId = viewId,
        text = null, contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
        visible = true, enabled = true, checkable = false, checked = false,
        clickable = false, longClickable = false, scrollable = false, editable = false,
        selected = false, focused = false, childCount = 0
    )
}

class NodeTreeIndexTest {
    private val window = WindowRef("com.example", "MainActivity", 7)

    @Test
    fun indexesRelationshipsAndRespectsRowScope() {
        val index = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Row", clickable = true, childCount = 2),
            node(listOf(0, 0), "Text", viewId = "title", text = "Alice"),
            node(listOf(0, 1), "Avatar"),
            node(listOf(1), "Row", clickable = true, childCount = 1),
            node(listOf(1, 0), "Text", viewId = "title", text = "Bob")
        ))
        val alice = NodePath(listOf(0, 0))
        val avatar = NodePath(listOf(0, 1))
        val bob = NodePath(listOf(1, 0))
        assertEquals("Row", index.parentOf(alice)?.className)
        assertEquals(2, index.childrenOf(NodePath(listOf(0))).size)
        assertEquals(NodePath(listOf(0)), index.commonAncestor(alice, avatar)?.path)
        assertEquals(NodePath(emptyList()), index.commonAncestor(alice, bob)?.path)
        assertEquals(NodePath(listOf(0)), index.nearestClickableAncestor(alice)?.path)
        assertTrue(index.sameRow(alice, avatar, NodePath(emptyList())))
        assertFalse(index.sameRow(alice, bob, NodePath(emptyList())))
        assertTrue(index.isWithin(alice, NodePath(listOf(0))))
        assertFalse(index.isWithin(bob, NodePath(listOf(0))))
    }

    @Test
    fun uniqueQueryReportsAmbiguityInsteadOfSilentlyChoosingFirst() {
        val index = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "TextView", viewId = "same", text = "A"),
            node(listOf(1), "TextView", viewId = "same", text = "B")
        ))
        val result = index.findUnique(NodeSelector(viewId = "same"))
        assertTrue(result.ambiguous)
        assertEquals(2, result.matchCount)
        assertEquals(2, result.matchedPaths.size)
        assertEquals("MULTIPLE_MATCHES", result.stopReason)
        assertFalse(result.matchCountExact)
    }

    @Test
    fun scopedQueryDoesNotCrossIntoSiblingContainers() {
        val index = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Container", childCount = 1),
            node(listOf(0, 0), "Button", viewId = "go"),
            node(listOf(1), "Container", childCount = 1),
            node(listOf(1, 0), "Button", viewId = "go")
        ))
        val result = index.queryWithin(NodePath(listOf(0)), NodeSelector(viewId = "go"))
        assertEquals(listOf(NodePath(listOf(0, 0))), result.matchedPaths)
        assertEquals(2, result.visitedNodeCount)
    }

    @Test
    fun generationIsCarriedByTheIndexAndIncompleteSnapshotIsNotClaimedUnique() {
        val snapshot = tree(node(emptyList(), "Root"), truncated = true)
        val result = NodeTreeIndex(snapshot).findUnique(NodeSelector(className = "Root"))
        assertEquals(7L, NodeTreeIndex(snapshot).windowGeneration)
        assertFalse(result.matchCountExact)
        assertTrue(result.truncated)
    }

    @Test
    fun queryStopsAtNodeBudgetAndReportsIncompleteMatchCount() {
        val index = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 3),
            node(listOf(0), "Button", viewId = "target"),
            node(listOf(1), "Button", viewId = "target"),
            node(listOf(2), "Button", viewId = "other")
        ))

        val result = index.findAll(
            NodeSelector(viewId = "target"),
            budget = NodeQueryBudget(maxVisitedNodes = 2)
        )

        assertEquals(2, result.visitedNodeCount)
        assertEquals(1, result.matchCount)
        assertFalse(result.matchCountExact)
        assertTrue(result.truncated)
        assertEquals("QUERY_NODE_BUDGET", result.stopReason)
    }

    @Test
    fun descendantSequenceIsLazyAndKeepsTraversalOrder() {
        val index = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Row", childCount = 1),
            node(listOf(0, 0), "Text"),
            node(listOf(1), "Footer")
        ))
        val sequence = index.descendantSequenceOf(NodePath(listOf(0)))

        assertEquals(listOf(NodePath(listOf(0, 0))), sequence.map { it.path }.toList())
    }

    @Test
    fun identityFingerprintAndTargetIgnoreFieldsThatWereNotCapturedSuccessfully() {
        val targetNode = node(listOf(0), "Button", viewId = "stale-id", text = "stale text").copy(
            captureEvidence = AccessibilityNodeCaptureEvidence(
                failedFields = setOf(AccessibilityNodeField.CLASS_NAME, AccessibilityNodeField.VIEW_ID),
                notCapturedFields = setOf(AccessibilityNodeField.TEXT)
            )
        )
        val snapshot = tree(
            node(emptyList(), "Root", childCount = 1),
            targetNode
        ).copy(textCapture = NodeTextCapture.EPHEMERAL)
        val index = NodeTreeIndex(snapshot)

        val fingerprint = index.identityFingerprint(targetNode.path)!!
        val target = index.targetFor(targetNode.path)!!

        assertNull(fingerprint.className)
        assertNull(fingerprint.viewId)
        assertNull(fingerprint.textDigest)
        assertNull(target.expectedClassName)
        assertNull(target.expectedViewId)
    }

    @Test
    fun diffReportsChangedNodesOnlyForCompleteSameWindowSnapshots() {
        val previous = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Row", viewId = "old"),
            node(listOf(1), "Footer")
        ))
        val current = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Row", viewId = "old"),
            node(listOf(1), "Button")
        ))

        val delta = current.diffFrom(previous)
        assertTrue(delta.comparable)
        assertEquals(listOf(NodePath(listOf(1))), delta.changedPaths)
        assertEquals(2, delta.unchangedNodeCount)
        assertTrue(delta.addedPaths.isEmpty())
        assertTrue(delta.removedPaths.isEmpty())

        val otherWindow = NodeTreeIndex(current.snapshot.copy(
            window = WindowRef("com.example", "OtherActivity", 8)
        ))
        assertFalse(otherWindow.diffFrom(previous).comparable)
    }

    @Test
    fun diffReportsAddedAndRemovedPaths() {
        val previous = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 2),
            node(listOf(0), "Row"),
            node(listOf(1), "Footer")
        ))
        val current = NodeTreeIndex(tree(
            node(emptyList(), "Root", childCount = 3),
            node(listOf(0), "Row"),
            node(listOf(2), "Footer")
        ))

        val delta = current.diffFrom(previous)
        assertTrue(delta.comparable)
        assertEquals(listOf(NodePath(listOf(2))), delta.addedPaths)
        assertEquals(listOf(NodePath(listOf(1))), delta.removedPaths)
        assertEquals(listOf(NodePath(emptyList())), delta.changedPaths)
    }

    private fun tree(
        vararg nodes: AccessibilityNodeSnapshot,
        truncated: Boolean = false
    ) = AccessibilityTreeSnapshot(
        window = window,
        nodes = nodes.toList(),
        visitedNodeCount = nodes.size,
        truncated = truncated,
        walkTruncated = truncated
    )

    private fun node(
        path: List<Int>,
        className: String,
        viewId: String = "",
        text: String? = null,
        childCount: Int = 0,
        clickable: Boolean = false
    ) = AccessibilityNodeSnapshot(
        path = NodePath(path), className = className, viewId = viewId,
        text = text, contentDescription = null,
        bounds = ScreenRect(0, 0, 10, 10), visible = true, enabled = true,
        checkable = false, checked = false, clickable = clickable, longClickable = false,
        scrollable = false, editable = false, selected = false, focused = false,
        childCount = childCount
    )
}
