"""A04: page recognition, observation and fresh evidence boundaries.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tools.architecture import verify_boundaries as guard  # noqa: E402
from tools.architecture.verify_boundaries import kotlin_sources, mask_kotlin_non_code

ROOT = Path(__file__).resolve().parents[2]

MEMORY = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryPositionMemory.kt"
SEARCH = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntrySearchController.kt"
ADAPTER = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
WORKFLOW = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
AI = "business/src/main/kotlin/com/freedom/features/aireply/"
RUNTIME = AI + "AiReplyObservationRuntime.kt"
OWNER = AI + "shared/read/MomoPageObservationCoordinator.kt"
RETIRED = re.compile(r"\b(?:regionRefreshTask|cancelLegacyRegionRefreshHandle|clearLegacyRegionRefreshHandle)\b")
MODULES = ("app", "business", "core", "gesture/gesture-api", "gesture/gesture-core",
           "gesture/gesture-runtime", "gesture/gesture-android", "ocr-plugin-api", "ocr-plugin")


class EntryPositionEvidenceTest(unittest.TestCase):
    def test_directional_hint_is_not_current_visibility_or_tap_authority(self):
        memory = (ROOT / MEMORY).read_text(encoding="utf-8")
        adapter = (ROOT / WORKFLOW).read_text(encoding="utf-8")
        search = (ROOT / SEARCH).read_text(encoding="utf-8")
        self.assertIn("if (position != MomoReceivedGreetingsEntryPosition.UNKNOWN) position else lastSearchSide", memory)
        self.assertIn("MomoReceivedGreetingsEntryPosition.UNKNOWN -> Unit", memory)
        self.assertIn("lastSearchSide = position", memory)
        self.assertIn("receivedGreetingsEntryPositionMemory.searchPosition()", adapter)
        self.assertIn("initialPosition == MomoReceivedGreetingsEntryPosition.UNKNOWN) {", search)
        self.assertIn("if (!receivedGreetingsEntrySearchController.start(entryPosition))", adapter)
        self.assertIn("if (!reversed)", search)
        self.assertIn("edgeConfirmation.observe(currentFingerprint, nowMs)", search)

class RegionRefreshObservationTest(unittest.TestCase):
    def test_no_retired_symbol_in_production_tests_or_resource_references(self):
        issues = []
        for module in MODULES:
            directory = ROOT / module
            candidates = list((directory / "src").rglob("*"))
            candidates += list(directory.glob("*.pro"))
            candidates += list(directory.glob("*.gradle.kts"))
            for path in candidates:
                if path.is_file() and path.suffix in {".kt", ".java", ".xml", ".aidl", ".pro", ".kts", ".json", ".properties"}:
                    if RETIRED.search(path.read_text(encoding="utf-8")):
                        issues.append(str(path.relative_to(ROOT)))
        self.assertEqual([], issues)

    def test_live_region_refresh_channel_guards(self):
        runtime = (ROOT / RUNTIME).read_text(encoding="utf-8")
        owner = (ROOT / OWNER).read_text(encoding="utf-8")
        self.assertNotRegex(runtime, RETIRED)
        self.assertNotRegex(owner, RETIRED)
        self.assertIn("regionRefreshChannel.requestSnapshot()", owner)
        self.assertIn("regionRefreshChannel.cancel()", owner)
        self.assertIn("token != fullInspectionCallbackToken || pageInspectionTask == null", owner)

class PageObservationVerifierTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Share only immutable checkout content, never a detector verdict.
        cls.recovery_code = dict(guard.kotlin_test_baseline())

    def test_p2_observation_ownership_accepts_injected_production_paths(self):
        self.assertEqual(guard.unified_page_observation_violations(self.recovery_code), [])
        runtime = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        flow = "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt"
        for path, old, new in (
            (runtime, "observeTaskPageArrival(watch = true)", "observeTaskPageArrival(watch = false)"),
            (runtime, "arrivalStatus.confirmed ->", "true ->"),
            (flow, "confirmed = status == ReceivedGreetingsPageArrivalStatus.LIST_CONFIRMED", "confirmed = true"),
            (flow, "if (watch) onReceivedGreetingsPageSnapshot(observed) else observed", "observed"),
        ):
            with self.subTest(path=path, old=old):
                changed = dict(self.recovery_code)
                self.assertIn(old, changed[path])
                changed[path] = changed[path].replace(old, new)
                self.assertTrue(any("missing required wiring" in item
                                    for item in guard.unified_page_observation_violations(changed)))

    def test_p2_observation_guard_rejects_local_fallback_construction(self):
        changed = dict(self.recovery_code)
        momo = "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt"
        changed[momo] += "\nval local = PageObservationCoordinator(scheduler)\n"
        self.assertTrue(any("bypasses common scheduler" in item
                            for item in guard.unified_page_observation_violations(changed)))
        self.assertTrue(any("construction drift" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_p2_observation_guard_rejects_direct_greetings_task_start(self):
        changed = dict(self.recovery_code)
        momo = "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt"
        changed[momo] += "\nonReceivedGreetingsConfirmed = ::startReceivedGreetingsTaskFromConfirmedPage\n"
        self.assertTrue(any("bypasses common scheduler" in item
                            for item in guard.unified_page_observation_violations(changed)))

    def test_p2_observation_guard_rejects_legacy_timers_and_missing_runtime_wiring(self):
        changed = dict(self.recovery_code)
        runtime = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        momo = "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt"
        changed[momo] = changed[momo].replace(
            "pageInspectionTask = observationCoordinator.scheduleReadOnlyObservation",
            "pageInspectionTask = scheduler.schedule"
        )
        self.assertTrue(any("bypasses common scheduler" in item
                            for item in guard.unified_page_observation_violations(changed)))

        changed = dict(self.recovery_code)
        browse = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        changed[browse] = changed[browse].replace(
            "accountBrowseRuntime.onCoalescedPageObservation(",
            "accountBrowseRuntime.scheduleStep("
        )
        self.assertTrue(any("missing required wiring" in item or "directly schedules a business step" in item
                            for item in guard.unified_page_observation_violations(changed)))

    def test_p2_observation_guard_rejects_disabled_mode_isolation(self):
        changed = dict(self.recovery_code)
        momo = "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt"
        changed[momo] = changed[momo].replace(
            "isEnabled = isObservationActive",
            "isEnabled = { true }"
        )
        self.assertTrue(any("missing required wiring" in item
                            for item in guard.unified_page_observation_violations(changed)))


class InspectorSnapshotBoundaryTest(unittest.TestCase):
    """Historical inspector contracts, migrated from the fixed 19ab986 source."""
    # AccessibilityInspectorPipelineBoundaryTest#inspectorRemainsSnapshotOnlyAndDoesNotExecuteTargetActions
    def test_inspectorRemainsSnapshotOnlyAndDoesNotExecuteTargetActions(self):
        bounds = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        hierarchy = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeHierarchyOverlay.kt").read_text(encoding="utf-8")
        owner = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        self.assertTrue(("showInteractiveNodeLayoutBounds(snapshots, label)" in owner), "The capture owner passes detached snapshots to the overlay")
        self.assertTrue(("fun snapshots(): List<AccessibilityTreeSnapshot> = latestSnapshots" in owner), "The capture owner exposes the same detached snapshots")
        self.assertTrue(("NodeHierarchyOverlay.show(this.context, capturedSnapshots)" in bounds), "The bounds view reuses captured windows for hierarchy")
        for inspector in [bounds, hierarchy]:
            self.assertTrue(("AccessibilityNodeSnapshot" in inspector), "Inspector must render immutable node snapshots")
            self.assertTrue(("AccessibilityTreeSnapshot" in inspector), "Inspector must consume detached trees")
            self.assertFalse(("requestManualCapture()" in inspector), "Manual capture entry belongs to the floating-button menu, not the inspector")
            self.assertFalse(("ACTION_MANUAL_NODE_CAPTURE" in inspector), "UI must not send Android capture broadcasts directly")
            self.assertFalse(("import android.view.accessibility.AccessibilityNodeInfo" in inspector), "UI must not import live Android node handles")
            self.assertFalse(("performAction(" in inspector), "Inspector must not perform node actions")
            self.assertFalse(("dispatchGesture(" in inspector), "Inspector must not dispatch screen gestures")

    # AccessibilityInspectorPipelineBoundaryTest#liveInspectorSearchUsesCurrentDetachedSnapshotsAndClearsItsPresentation
    def test_liveInspectorSearchUsesCurrentDetachedSnapshotsAndClearsItsPresentation(self):
        bounds = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        hierarchy = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeHierarchyOverlay.kt").read_text(encoding="utf-8")
        search = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/InspectorSearchBarView.kt").read_text(encoding="utf-8")
        self.assertTrue(("private fun notifyChanged() = onChanged(currentQuery(), regularExpression, enabledAttributes.toSet())" in search))
        self.assertTrue(("searchCriteria = searchCriteria.copy(query = query, regularExpression = regex, attributes = attributes)" in bounds))
        self.assertTrue(("searchResults = capturedSnapshots.associate" in bounds))
        self.assertTrue(("NodeInspectorVisibilitySession.hiddenPaths(snapshot.window)" in bounds))
        self.assertTrue(("fun dispose()" in bounds))
        self.assertTrue(("removeCallbacks(longPressRunnable)" in bounds))
        self.assertTrue(("searchBar?.hideKeyboard()" in bounds))
        self.assertTrue(("searchBar = null" in bounds))
        self.assertTrue(("searchCriteria = searchCriteria.copy(query = query, regularExpression = regex, attributes = attributes)" in hierarchy))
        self.assertTrue(("val snapshot = currentSnapshot() ?: return" in hierarchy))
        self.assertTrue(("val rows = treeRows ?: return" in hierarchy))
        self.assertTrue(("InspectorSearchEngine.evaluate(snapshot, searchCriteria, hiddenPaths)" in hierarchy))
        self.assertTrue(("removeVisibilityObserver?.invoke()" in hierarchy))
        self.assertTrue(("treeRows = null" in hierarchy))
        self.assertTrue(("capturedSnapshots = emptyList()" in hierarchy))
        self.assertTrue(("searchCriteria = InspectorSearchCriteria()" in hierarchy))

    # AccessibilityInspectorPipelineBoundaryTest#retiredHighlightBroadcastsAreAbsentAndFreshGlobalCapturePrecedesDrawing
    def test_retiredHighlightBroadcastsAreAbsentAndFreshGlobalCapturePrecedesDrawing(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        useCase = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        self.assertFalse(("handleNodeBoundsHighlightRequest(" in service))
        self.assertFalse(("handleNodeLayoutBoundsRequest(" in service))
        self.assertFalse(("LatestAccessibilityNodeDump" in service))
        capture = useCase.find("gateway.inspectTargetWindows(")
        filter = useCase.find("snapshot.window.packageName == expectedPackage")
        draw = useCase.find("overlay.showInteractiveNodeLayoutBounds(snapshots, label)")
        self.assertTrue((((capture >= 0) and (filter > capture)) and (draw > filter)))
        self.assertTrue(("overlay.clearNodeBoundsHighlight()" in useCase))

    # AccessibilityInspectorPipelineBoundaryTest#transientNodeHighlightsRemainPassThroughAndHaveBoundedLifetime
    def test_transientNodeHighlightsRemainPassThroughAndHaveBoundedLifetime(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY" in overlay), "Highlight must use the accessibility overlay window type")
        self.assertTrue(("WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE" in overlay), "Highlight must not intercept touch input")
        self.assertTrue(("MIN_DURATION_MS = 500L" in overlay), "Highlight lifetime must have a minimum bound")
        self.assertTrue(("MAX_DURATION_MS = 15_000L" in overlay), "Highlight lifetime must have a maximum bound")
        self.assertTrue(("durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)" in overlay), "Scheduled removal must clamp the requested lifetime")
        self.assertTrue(("MAX_LAYOUT_BOUNDS = 600" in overlay), "Interactive inspection must cap captured nodes")
        self.assertFalse(("fun showAll(" in overlay), "Legacy non-interactive full layout preview is retired")
        self.assertTrue(("fun showInteractiveAll(" in overlay), "Persistent full layout inspection is touch-interactive")
        self.assertTrue(("if (interactive) {\n            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL" in overlay), "Interactive mode receives touches rather than setting FLAG_NOT_TOUCHABLE")
        self.assertTrue(("退出节点检查器，恢复原页面" in overlay), "Interactive inspector has an explicit restore/exit control")
        self.assertTrue(("manager.removeViewImmediate(view)" in overlay), "Highlight cleanup must remove the attached view")

    # AccessibilityInspectorPipelineBoundaryTest#manualCaptureIsPackageFilteredAndHasABoundedCrossWindowBudget
    def test_manualCaptureIsPackageFilteredAndHasABoundedCrossWindowBudget(self):
        gateway = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt").read_text(encoding="utf-8")
        self.assertTrue(("rootPackage != expectedPackage" in gateway), "Window roots must be checked against the selected target package")
        self.assertTrue(("MAX_TARGET_WINDOWS_PER_CAPTURE = 8" in gateway), "The number of same-package windows must be capped")
        self.assertTrue(("request.copy(maxNodes = (request.maxNodes / selectedRoots.size)" in gateway), "The node budget must be shared across windows")
        self.assertTrue(("window.recycle()" in gateway), "Accessibility window handles must be recycled")
        self.assertTrue(("priority = if (isActiveOrFocused) -1 else index" in gateway), "Active and focused target windows must be prioritized")
        self.assertTrue(("prioritized.drop(MAX_TARGET_WINDOWS_PER_CAPTURE).forEach { recycle(it.root) }" in gateway), "Excess same-package roots must be released")
        self.assertTrue(("windowBudgetTruncated -> \"WINDOW_BUDGET\"" in gateway), "Exceeding the window cap must mark results incomplete")

    # AccessibilityInspectorPipelineBoundaryTest#globalHierarchyUsesTheSameFreshWindowSnapshotsAndClearsOnTargetChange
    def test_globalHierarchyUsesTheSameFreshWindowSnapshotsAndClearsOnTargetChange(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        owner = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        handler = service.split("private fun handleGlobalNodeHierarchyRequest()", 1)[-1].split("override fun onServiceConnected()", 1)[0]
        self.assertTrue(("globalNodeLayoutVisualizationUseCase.snapshots()" in handler))
        self.assertTrue(("NodeHierarchyOverlay.show(this, snapshots)" in handler))
        self.assertFalse(("inspectTargetWindows(" in handler))
        self.assertTrue(("snapshot.window.packageName == expectedPackage" in owner))
        self.assertTrue(("fun snapshots(): List<AccessibilityTreeSnapshot> = latestSnapshots" in owner))
        target = service.split("private val targetChangedReceiver", 1)[-1].split("private val refreshReceiver", 1)[0]
        self.assertTrue(("globalNodeLayoutVisualizationUseCase.clear()" in target))
        self.assertTrue(("NodeHierarchyOverlay.clear()" in target))

    # AccessibilityInspectorPipelineBoundaryTest#floatingGlobalVisualizationCapturesAllFreshSamePackageWindowsInPlace
    def test_floatingGlobalVisualizationCapturesAllFreshSamePackageWindowsInPlace(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        useCase = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        start = service.find("private fun handleGlobalNodeLayoutBoundsRequest()")
        self.assertTrue((start >= 0), "Floating global visualization handler must exist")
        end = service.find("private fun handleGlobalNodeHierarchyRequest()", start)
        self.assertTrue((end > start), "Floating global visualization handler must be bounded")
        handler = service[start:end]
        self.assertTrue(("globalNodeLayoutVisualizationUseCase.show()" in handler), "Service receiver must delegate the complete scan to the use case")
        capture = useCase.find("inspectTargetWindows(")
        packageFilter = useCase.find("snapshot.window.packageName == expectedPackage")
        bounds = useCase.find("flatMap { snapshot -> snapshot.nodes.asSequence() }")
        draw = useCase.find("showInteractiveNodeLayoutBounds(snapshots, label)")
        self.assertTrue((capture >= 0), "The launcher action must collect a fresh detached tree")
        self.assertTrue((packageFilter > capture), "Only the selected target package may be drawn")
        self.assertTrue((bounds > packageFilter), "All same-package windows must contribute nodes")
        self.assertTrue((draw >= 0), "Interactive drawing must receive the detached node snapshots")
        self.assertTrue(("textCapture = NodeTextCapture.EPHEMERAL" in useCase), "The user-invoked inspector may capture transient text for search")
        exporter = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeLayoutSnapshotExporter.kt").read_text(encoding="utf-8")
        self.assertTrue(("put(\"textCapture\", \"NONE\")" in exporter), "Saved layout snapshots must continue to omit captured text")
        self.assertTrue(("put(\"text\", \"\")" in exporter), "Saved node text must remain blank")
        self.assertTrue(("overlay.clearNodeBoundsHighlight()" in useCase), "Failure must clear an old visualization")
        self.assertTrue(("fun snapshots(): List<AccessibilityTreeSnapshot> = latestSnapshots" in useCase), "The same detached snapshots are reused for hierarchy view")

    # AccessibilityInspectorPipelineBoundaryTest#legacyPersistentBoundsOverlayIsRetired
    def test_legacyPersistentBoundsOverlayIsRetired(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidOverlayPort.kt").read_text(encoding="utf-8")
        port = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/overlay/OverlayPort.kt").read_text(encoding="utf-8")
        self.assertFalse(("fun showAllPersistent(" in overlay))
        self.assertFalse(("showAllInternal(" in overlay))
        self.assertFalse(("NodeBoundsHighlightOverlay.showAllPersistent(" in adapter))
        self.assertFalse(("fun showPersistentNodeLayoutBounds(" in port))
        self.assertTrue(("overlay.showInteractiveNodeLayoutBounds(snapshots, label)" in (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")))
        self.assertTrue(("fun showInteractiveNodeLayoutBounds(" in port))

    # NodeBoundsContextMenuBoundaryTest#allNineAutoJs6ContextActionsArePresentAndConnected
    def test_allNineAutoJs6ContextActionsArePresentAndConnected(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        for title in ["显示节点信息", "查看布局层级", "生成代码", "选择父节点", "隐藏节点", "隐藏相同边界节点", "切换窗口", "保存布局到文件", "退出"]:
            self.assertTrue(("action(\"" + str(title) + "\"" in overlay), "Missing context action: " + str(title))
        for call in ["selectNode(captured)", "NodeHierarchyOverlay.show(", "generateCode(captured)", "NodeInspectorOperations.parentOf(", "hideNode(captured)", "hideSameBounds(captured)", "showWindowPicker(", "saveLayoutSnapshot()", "exitInspector()"]:
            self.assertTrue((call in overlay), "Missing action handler: " + str(call))

    # NodeBoundsContextMenuBoundaryTest#parentHideAndWindowSelectionAreScopedToCapturedWindowIdentity
    def test_parentHideAndWindowSelectionAreScopedToCapturedWindowIdentity(self):
        operations = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/inspector/NodeInspectorOperations.kt").read_text(encoding="utf-8")
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("entry.identity.window == selected.window" in operations))
        self.assertTrue(("entry.identity.path.childIndices == parentPath" in operations))
        self.assertTrue(("it.bounds == bounds" in operations))
        self.assertTrue(("activeWindow = snapshot.window" in overlay))
        self.assertTrue(("refreshVisibleBounds()" in overlay))

    # NodeBoundsContextMenuBoundaryTest#hiddenNodesAreExcludedFromBoundsHitsHierarchyRowsAndSearchResults
    def test_hiddenNodesAreExcludedFromBoundsHitsHierarchyRowsAndSearchResults(self):
        bounds = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        hierarchy = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeHierarchyOverlay.kt").read_text(encoding="utf-8")
        search = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/inspector/InspectorSearch.kt").read_text(encoding="utf-8")
        tree = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/inspector/AccessibilityHierarchyTree.kt").read_text(encoding="utf-8")
        self.assertTrue(("NodeInspectorVisibilitySession.hiddenIdentities()" in bounds))
        self.assertTrue(("NodeInspectorVisibilitySession.hide(captured.identity)" in bounds))
        self.assertTrue(("NodeInspectorVisibilitySession.hiddenPaths(snapshot.window)" in hierarchy))
        self.assertTrue(("NodeInspectorVisibilitySession.observe" in hierarchy))
        self.assertTrue(("excludedPaths: Set<List<Int>>" in search))
        self.assertTrue(("hiddenPaths: Set<List<Int>> = emptySet()" in tree))

    # NodeBoundsContextMenuBoundaryTest#codeGenerationUsesCapturedSelectorsAndDoesNotReadText
    def test_codeGenerationUsesCapturedSelectorsAndDoesNotReadText(self):
        generator = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/inspector/NodeCodeSnippetGenerator.kt").read_text(encoding="utf-8")
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("NodeLocatorCandidateBuilder.build(NodeTreeIndex(snapshot), node.path)" in generator))
        self.assertTrue(("UNIQUE_IN_SNAPSHOT" in generator))
        self.assertTrue(("文本和描述字段" in generator))
        self.assertFalse(("node.text" in generator))
        self.assertTrue(("NodeCodeSnippetGenerator.generate(captured.node, captured.snapshot)" in overlay))
        self.assertTrue(("copy(\"节点定位代码\", code)" in overlay))

    # InspectorSearchBoundaryTest#pureSearchEngineCoversQueryAttributesRegexAndRegion
    def test_pureSearchEngineCoversQueryAttributesRegexAndRegion(self):
        engine = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/inspector/InspectorSearch.kt").read_text(encoding="utf-8")
        for it in ["regularExpression", "Pattern.compile", "CLICKABLE", "EDITABLE", "SCROLLABLE", "containsBounds", "retainedPaths"]:
            self.assertTrue((it in engine), "Missing search contract: " + str(it))

    # InspectorSearchBoundaryTest#bothInspectorSurfacesExposeSearchAndHighlightMatches
    def test_bothInspectorSurfacesExposeSearchAndHighlightMatches(self):
        bounds = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        hierarchy = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeHierarchyOverlay.kt").read_text(encoding="utf-8")
        bar = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/InspectorSearchBarView.kt").read_text(encoding="utf-8")
        self.assertTrue(("InspectorSearchBarView(context" in bounds))
        self.assertTrue(("regionPreview = ScreenRect(" in bounds))
        self.assertTrue(("regionSelectionMode = enabled" in bounds))
        self.assertTrue(("框选区域" in bar))
        self.assertTrue(("matchedBoundsPaint" in bounds))
        self.assertTrue(("InspectorSearchEngine.evaluate" in bounds))
        self.assertTrue(("InspectorSearchBarView(context" in hierarchy))
        self.assertTrue(("highlightedRowLabel(" in hierarchy))
        self.assertTrue(("BackgroundColorSpan" in hierarchy))
        self.assertTrue(("搜索文本 / ID / 类名" in bar))
        self.assertTrue(("InspectorNodeAttribute.values()" in bar))


class BrowsePageEvidenceBoundaryTest(unittest.TestCase):
    """Browse protection preserved from 19ab986."""
    # AccountBrowseManualHandoffBoundaryTest#pictureContentSharesDetailLifecycleAndExistingWindowSafetyChecks
    def test_pictureContentSharesDetailLifecycleAndExistingWindowSafetyChecks(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        load = workflow.split("private fun checkDetailPageLoaded() {", 1)[-1].split("private fun returnFromDetailPage()", 1)[0]
        self.assertTrue(("page.pageKind.isDynamicContent" in load))
        self.assertTrue(("REQUIRED_STABLE_PAGE_SAMPLES" in load))
        self.assertNotIn("scrollExecutor.randomBrowseDelayMs()", workflow)
        self.assertIn("initializeImagePaging(page)", load)
        self.assertIn("readImageContent(request), request", load)
        self.assertIn("scheduleAccountBrowseStep(accountBrowseRuntime.imageReadingDelayMs(fingerprint))", load)
        verified = load.split("ImagePagingProgress.Decision.VERIFIED -> {", 1)[1].split("ImagePagingProgress.Decision.READY", 1)[0]
        self.assertLess(verified.index("markImagePagingVerified("), verified.index("imageReadingDelayMs("))
        self.assertTrue(("AccountBrowsePhase.DETAIL_DWELL" in load))
        back = workflow.split("private fun returnFromDetailPage() {", 1)[-1].split("private fun beginDynamicNavigationRecovery(", 1)[0]
        self.assertLess(back.index("imageReadingDelayMs("), back.index("hasUnobstructedImageReading("))
        self.assertLess(back.index("imagePagingProgress?.finished == false"), back.index("hasUnobstructedImageReading("))
        self.assertLess(back.index("hasUnobstructedImageReading("), back.index("advanceImagePaging("))
        self.assertEqual(back.count("hasUnobstructedImageReading("), 1)
        recovery = workflow.split("private fun observeAccountBrowseRecoveryReadOnly()", 1)[1].split("private fun onCoalescedPageObservationRequested(", 1)[0]
        self.assertNotIn("hasUnobstructedImageReading(", recovery)
        obstruction = workflow.split("private fun hasUnobstructedImageReading(", 1)[1].split("private fun freshOwnedImageComment(", 1)[0]
        self.assertIn("socialBrowsePort.hasImageNavigationObstruction(page)", obstruction)
        self.assertIn("socialBrowsePort.inspectPopup() == null", obstruction)
        paging = workflow.split("private fun advanceImagePaging(", 1)[1].split("private fun returnFromDetailPage(", 1)[0]
        self.assertIn("accessibilityGateway.isWindowCurrent(context.targetWindow)", paging)
        self.assertNotIn("readImageContent(", obstruction)
        self.assertNotIn("readBrowseContent(", obstruction)
        self.assertNotIn("imageReadingRequest(", obstruction)
        self.assertNotIn("endImagePagingOnBudget(", back)
        self.assertNotIn("canDispatchImageWithinReadingBudget(", workflow)
        self.assertLess(back.index("advanceImagePaging("), back.index("dispatchBrowseReturn(preBackPage"))
        self.assertLess(back.index("currentObservedContentWindow("), back.index("advanceImageCommentVisit("))
        self.assertLess(back.index("advanceImagePaging("), back.index("maybeOpenImageComments("))
        self.assertLess(back.index("maybeOpenImageComments("), back.index("dispatchBrowseReturn(preBackPage"))
        comment = workflow.split("private fun advanceImageCommentVisit(", 1)[1].split("private fun readImagePosition(", 1)[0]
        self.assertLess(comment.index("freshOwnedImageComment("), comment.index("advanceDetailReading("))
        self.assertIn("if (accountBrowseRuntime.finishImageCommentReading()) return false", comment)
        self.assertNotIn("accessibilityGateway.performGlobalAction(", comment)
        self.assertNotIn("NavigationTransactionPolicy.submitBack", comment)
        self.assertNotIn("NavigationTransactionPolicy.submitBack", back)
        self.assertEqual(back.count("submitPageReturn(target, commandId"), 1)
        self.assertIn("accountBrowseRuntime.reserveImageCommentReturnCommand(comment)", back)
        finish = back.split("private fun finishDetailReturn(", 1)[1].split("private fun dispatchBrowseReturn(", 1)[0]
        self.assertNotIn("clearDetailReading()", finish)
        retry = workflow.split("private fun retryUnconfirmedDetailReturn(", 1)[1].split("private fun checkFeedListReturned(", 1)[0]
        self.assertLess(retry.index("currentObservedContentWindow(page)"), retry.index("dispatchBrowseReturn(page, window)"))
        self.assertLess(retry.index("REQUIRED_STABLE_PAGE_SAMPLES"), retry.index("dispatchBrowseReturn(page, window)"))
        self.assertIn("freshOwnedImageComment(page, comment)", retry)
        self.assertNotIn("performGlobalAction(", retry)
        location_finish = workflow.split("private fun finishLocationReturn()", 1)[1].split("private fun currentObservedContentWindow(", 1)[0]
        self.assertNotIn("clearCardEntryEvidence()", location_finish)
        verify_return = workflow.split("private fun checkFeedListReturned()", 1)[1]
        self.assertLess(verify_return.index("page.locationWindow?.let(accountBrowseRuntime::isLocationRecoveryWindow)"), verify_return.index("else recoverUnexpectedLocation(page)"))
        restored = verify_return.split("FeedReturnVerificationPolicy.Decision.RESTORED ->", 1)[1].split("FeedReturnVerificationPolicy.Decision.PAUSE_ROOT_UNAVAILABLE", 1)[0]
        self.assertLess(restored.index("accountBrowseRuntime.clearDetailReading()"), restored.index("AccountBrowsePhase.WAIT_FOR_LIST_SCROLL"))
        self.assertLess(restored.index("accountBrowseRuntime.clearCardEntryEvidence()"), restored.index("AccountBrowsePhase.WAIT_FOR_LIST_SCROLL"))
        self.assertIn("it.request.window == window && it.request.fingerprint == page.fingerprint", back)
        self.assertNotIn("commentSheetRoundTripVerified", workflow)
        self.assertNotIn("isImageCommentCandidate()", workflow)
        self.assertIn("observeImageCommentClosed(image)", comment)
        self.assertIn("fact == ActionDispatchFact.NOT_DISPATCHED", back)
        entry = workflow.split("private fun maybeOpenImageComments(", 1)[1].split("private fun advanceImageCommentVisit(", 1)[0]
        self.assertLess(entry.index("readImageContent(request)"), entry.index("accountBrowseRuntime::isImageCommentHeatEligible"))
        self.assertIn("accountBrowseRuntime.imageCommentProgress() == null && maybeOpenImageComments(preBackPage)", back)
        self.assertEqual(back.split("private fun dispatchBrowseReturn(", 1)[0].count("socialBrowsePort.inspectPage()"), 1)
        dispatch = back.split("private fun dispatchBrowseReturn(", 1)[1]
        self.assertEqual(dispatch.count("socialBrowsePort.inspectPage()"), 1)
        self.assertNotIn("inspectDetail(", back)
        self.assertIn("resumeFeedReturnIfConfirmed(preBackPage)", back)
        self.assertIn("preBackPage.fingerprint != accountBrowseSession.detailFingerprint", back)
        self.assertIn("accessibilityGateway.isWindowCurrent(currentWindow)", back)
        self.assertNotIn("performGlobalAction(", back)
        self.assertIn("findReturnTarget(source, window)", back)
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt").read_text(encoding="utf-8")
        image = adapter.split("private fun confirmedImageBrowserIdentity(", 1)[-1].split("override fun inspectPage()", 1)[0]
        self.assertIn("gestureReadinessInspector.hasVisibleContent(root)", image)
        self.assertNotIn("inspectGesturePageReadiness(", image)
        self.assertTrue(("observedDialogWindowIdFor(window)" in image))
        self.assertTrue(("MomoWindowPageFingerprint.windowIdentity(" in image))
        self.assertNotIn("inspectObservedBrowseCommentReadiness(", image)
        page = adapter.split("override fun inspectPage()", 1)[1].split("override fun ", 1)[0]
        self.assertIn("projectObservedBrowsePage(", page)
        scoped = adapter.split("private fun inspectBrowseCommentReadiness(", 1)[1].split("override fun isDetailActivity(", 1)[0]
        self.assertIn("if (childCommand && scope == null) return blocked(", scoped)
        self.assertIn("if (scope == null || scope.comment.request.window != window", scoped)
        self.assertIn("scope.accepts(evidence)", scoped)
        self.assertIn("if (!visible && !childCommand) return null", scoped)
        self.assertIn("scope.comment.ownsReturn && (observation || returnCommand)", scoped)
        self.assertIn("observedDialogWindowIdFor(window) == null", scoped)
        self.assertIn("browseCommentScope(commandId, observation) == scope", scoped)
        self.assertIn("ownedBrowseCommentSheet = true", scoped)
        readiness = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoGesturePageReadinessInspector.kt").read_text(encoding="utf-8")
        self.assertLess(readiness.index("if (!safetyInspection.complete)"), readiness.index("if (ownedBrowseCommentSheet"))
        self.assertLess(readiness.index("if (!blockingOverlay.isNullOrBlank())"), readiness.index("if (ownedBrowseCommentSheet"))
        self.assertLess(readiness.index("rootAccess.isTargetWindowPresent(observedDialogWindowId)"), readiness.index("if (ownedBrowseCommentSheet"))
        gateway = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt").read_text(encoding="utf-8")
        self.assertNotIn("performGlobalActionInternal(action, expectedWindow, commandId)", gateway)
        self.assertNotIn("GLOBAL_ACTION_BACK", gateway)
        controller = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/navigation/MomoNavigationController.kt").read_text(encoding="utf-8")
        physical_return = controller.split("fun submitPageReturn(", 1)[1].split("companion object", 1)[0]
        self.assertIn("matchesLiveReturnWindow(target.window, liveWindow)", physical_return)
        self.assertIn("accessibilityGateway.isWindowCurrent(target.window)", physical_return)
        self.assertIn("receipt.isPending(commandId) && sourceCurrent()", physical_return)
        self.assertIn("findPageReturnTarget(target.source, target.window) == target", physical_return)
        self.assertIn("gesturePolicy.execute(request", physical_return)
        self.assertIn("inspectAutonomousDispatchReadiness(commandId)", gateway)
        self.assertIn("uiWriteAuthorization.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION, submit)", gateway)
        self.assertFalse(("viewIdResourceName" in image))
        self.assertTrue(("fingerprint = imageIdentity" in adapter))
        observed = workflow.split("private fun currentObservedContentWindow(", 1)[1].split("private fun advanceDetailReading(", 1)[0]
        self.assertIn("page.fingerprint.isNotBlank()", observed)
        self.assertIn("page.pageKind.isDynamicContent", observed)
        self.assertIn("accessibilityGateway.isWindowCurrent(it)", observed)

    # AccountBrowseManualHandoffBoundaryTest#imageIndexRemainsOptionalReadOnlyBusinessEvidence
    def test_imageIndexRemainsOptionalReadOnlyBusinessEvidence(self):
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt").read_text(encoding="utf-8")
        read = adapter.split("override fun readImageIndex(", 1)[-1].split("override fun inspectDetail(", 1)[0]
        self.assertIn("MomoWindowPageFingerprint.windowIdentity(", read)
        self.assertNotIn("confirmedImageBrowserIdentity(", read)
        self.assertIn("Rect.intersects(bounds, labelBounds)", read)
        self.assertTrue(("fingerprint != expectedFingerprint" in read))
        self.assertTrue(("root.findAccessibilityNodeInfosByViewId(viewId)" in read))
        self.assertTrue(("it.isVisibleToUser" in read))
        self.assertTrue(("accessibilityGateway.isWindowCurrent(window)" in read))
        self.assertTrue(("ImageIndexReadResult.fromVisibleLabels(" in read))
        self.assertTrue(("node.recycle()" in read))
        self.assertFalse(("gesturePolicy.execute(" in read))
        self.assertFalse(("performGlobalAction(" in read))
        content = adapter.split("override fun readBrowseContent(", 1)[1].split("override fun inspectDetail(", 1)[0]
        self.assertIn("window != request.window", content)
        self.assertIn("root.windowId != window.windowId", content)
        self.assertIn("fingerprint != request.fingerprint", content)
        self.assertIn("inspector.readBrowseContent(root, request)", content)
        self.assertNotIn("inspectCurrentDynamicDetailIdentity(", content)
        self.assertNotIn("inspectGesturePageReadiness(", content)
        identity = adapter.split("private fun confirmedImageBrowserIdentity(", 1)[-1].split("override fun inspectPage()", 1)[0]
        self.assertFalse(("include_feed_tv_index" in identity))
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        for helper in ("advanceDetailReading", "imageReadingRequest"):
            body = workflow.split(f"private fun {helper}(", 1)[1].split("\n    private fun ", 1)[0]
            self.assertIn("page.observedWindow", body)
            self.assertIn("accessibilityGateway.isWindowCurrent(it)", body)
            self.assertNotIn("currentGestureWindow()", body)
        readStart = "private fun readImagePosition("
        initStart = "private fun initializeImagePaging("
        advanceStart = "private fun advanceImagePaging("
        returnStart = "private fun returnFromDetailPage()"
        self.assertTrue((readStart in workflow))
        self.assertTrue((initStart in workflow))
        self.assertTrue((advanceStart in workflow))
        self.assertTrue((returnStart in workflow))
        evidence = workflow.split(readStart, 1)[-1].split(initStart, 1)[0]
        initializeDelegate = workflow.split(initStart, 1)[-1].split(advanceStart, 1)[0]
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt").read_text(encoding="utf-8")
        initialize = runtime.split("fun initializeImagePaging(", 1)[-1].split("fun observeFeedReturn(", 1)[0]
        self.assertTrue(("accountBrowseRuntime.initializeImagePaging(page, ::readImagePosition, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS, ::addLog)" in initializeDelegate))
        self.assertFalse(("gesturePolicy.execute(" in initializeDelegate))
        self.assertFalse(("performGlobalAction(" in initializeDelegate))
        self.assertFalse(("scheduleAccountBrowseStep(" in initializeDelegate))
        self.assertFalse(("pauseAccountBrowse(" in initializeDelegate))
        self.assertFalse(("accountBrowsePhase =" in initializeDelegate))
        self.assertTrue(("socialBrowsePort.readImageIndex(page.fingerprint)" in evidence))
        self.assertTrue(("ImageIndexReadResult.Unavailable(ImageIndexUnavailableReason.NODE_READ_FAILED)" in evidence))
        self.assertTrue(("page.pageKind != BrowsePageKind.IMAGE_VIEWER" in initialize))
        for readOnly in [evidence, initialize]:
            self.assertFalse(("gesturePolicy.execute(" in readOnly))
            self.assertFalse(("performGlobalAction(" in readOnly))
            self.assertFalse(("scheduleAccountBrowseStep(" in readOnly))
            self.assertFalse(("pauseAccountBrowse(" in readOnly))
            self.assertFalse(("accountBrowsePhase =" in readOnly))
        back = workflow.split(returnStart, 1)[-1].split("private fun beginDynamicNavigationRecovery(", 1)[0]
        self.assertFalse(("readImageIndex(" in back))
        self.assertFalse(("readImagePosition(" in back))
        self.assertTrue(("if (accountBrowseSession.imagePagingProgress?.finished == false)" in back))
        self.assertTrue(("if (advanceImagePaging(preBackPage)) return" in back))
        self.assertIn("preBackPage.fingerprint != accountBrowseSession.detailFingerprint", back)
        safeBack = back.split("if (!accessibilityGateway.isWindowCurrent(currentWindow))", 1)[1]
        self.assertIn("dispatchBrowseReturn(preBackPage, currentWindow)", safeBack)
        self.assertNotIn("performGlobalAction(", safeBack)
        self.assertFalse(("ImageIndex" in safeBack))
        self.assertFalse(("imagePagingProgress" in safeBack))


class FloatingObservationBoundaryTest(unittest.TestCase):
    """Floating entry protection preserved from 19ab986."""
    # FloatingActionEntryPointBoundaryTest#nodeHierarchyUsesTheLastDetachedSnapshotWithoutStartingAnotherCollection
    def test_nodeHierarchyUsesTheLastDetachedSnapshotWithoutStartingAnotherCollection(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        useCase = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        hierarchy = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeHierarchyOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("ACTION_SHOW_GLOBAL_NODE_HIERARCHY" in overlay))
        self.assertTrue(("fun snapshots(): List<AccessibilityTreeSnapshot> = latestSnapshots" in useCase))
        self.assertTrue(("NodeHierarchyOverlay.show(this, snapshots)" in service))
        self.assertTrue(("TYPE_ACCESSIBILITY_OVERLAY" in hierarchy))
        self.assertTrue(("PopupMenu(context, anchor)" in hierarchy))
        self.assertTrue(("复制节点路径" in hierarchy))
        self.assertFalse(("startActivity(" in hierarchy))

    # FloatingActionEntryPointBoundaryTest#tappingVisualizationKeepsTheCurrentAppInPlaceAndCanClearTheOverlay
    def test_tappingVisualizationKeepsTheCurrentAppInPlaceAndCanClearTheOverlay(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        menuFactory = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlayMenuViewFactory.kt").read_text(encoding="utf-8")
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        useCase = (ROOT / "app/src/main/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt").read_text(encoding="utf-8")
        visualization = overlay.split("private fun requestGlobalNodeLayoutBounds(context: Context)", 1)[-1].split("private fun clearGlobalNodeLayoutBounds", 1)[0]
        self.assertTrue(("sendBroadcast(" in visualization))
        self.assertFalse(("startActivity(" in visualization))
        self.assertTrue(("handleGlobalNodeLayoutBoundsRequest()" in service))
        self.assertTrue(("showInteractiveNodeLayoutBounds(snapshots, label)" in useCase))
        self.assertTrue(("ACTION_CLEAR_GLOBAL_NODE_LAYOUT_BOUNDS -> {" in service))
        self.assertTrue(("NodeHierarchyOverlay.clear()" in service))
        self.assertFalse(("ACTION_MANUAL_NODE_CAPTURE" in overlay))
        self.assertTrue(("openCollectionExport(context)" in menuFactory), "The green floating action must open the existing collection/export flow")
        self.assertTrue(("openCollectionExport = ::openCollectionExport" in overlay), "Window owner must inject the existing export callback")
        self.assertTrue(("ACTION_OPEN_CAPTURE_EXPORT" in overlay))
        self.assertTrue(("采集与 ZIP 导出" in overlay))
        self.assertTrue(("menu.add(\"查看节点层级\")" in overlay), "Node hierarchy remains available from the more menu")


class InspectorSelectionBoundaryTest(unittest.TestCase):
    # FloatingActionEntryPointBoundaryTest#globalBoundsOverlaySupportsNodeSelectionAndContextActions
    def test_globalBoundsOverlaySupportsNodeSelectionAndContextActions(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt").read_text(encoding="utf-8")
        hitTester = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/overlay/NodeBoundsHitTester.kt").read_text(encoding="utf-8")
        port = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/overlay/OverlayPort.kt").read_text(encoding="utf-8")
        self.assertTrue("fun showInteractiveAll(" in overlay)
        self.assertTrue("WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL" in overlay)
        self.assertTrue("MotionEvent.ACTION_DOWN" in overlay)
        self.assertTrue("MotionEvent.ACTION_UP" in overlay)
        self.assertTrue("NodeBoundsHitTester.find(" in overlay)
        self.assertTrue("private fun selectNode(" in overlay)
        self.assertTrue("showNodeContextMenu(" in overlay)
        self.assertTrue("显示节点信息" in overlay)
        self.assertTrue("复制节点路径" in overlay)
        self.assertTrue("复制资源 ID" in overlay)
        self.assertTrue("复制边界坐标" in overlay)
        self.assertTrue("selectedStrokePaint" in overlay)
        self.assertTrue("ACTION_CLEAR_GLOBAL_NODE_LAYOUT_BOUNDS" in overlay)
        self.assertTrue("点击选择 / 长按菜单" in overlay)
        self.assertTrue("thenByDescending { it.path.childIndices.size }" in hitTester)
        self.assertTrue("showInteractiveNodeLayoutBounds(" in port)


class BrowseImagePlanBoundaryTest(unittest.TestCase):
    # AccountBrowseManualHandoffBoundaryTest#imageBrowsePlanIsCreatedFromConfirmedIndexEvidenceAndExecutedSeparately
    def test_imageBrowsePlanIsCreatedFromConfirmedIndexEvidenceAndExecutedSeparately(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        initStart = "private fun initializeImagePaging("
        advanceStart = "private fun advanceImagePaging("
        returnStart = "private fun returnFromDetailPage()"
        self.assertTrue(initStart in workflow)
        self.assertTrue(advanceStart in workflow)
        self.assertTrue(returnStart in workflow)
        initializeDelegate = workflow.split(initStart, 1)[-1].split(advanceStart, 1)[0]
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt").read_text(encoding="utf-8")
        initialize = runtime.split("fun initializeImagePaging(", 1)[-1].split("fun observeFeedReturn(", 1)[0]
        self.assertTrue("accountBrowseRuntime.initializeImagePaging(page, ::readImagePosition, NAVIGATION_ACTION_VERIFY_TIMEOUT_MS, ::addLog)" in initializeDelegate)
        self.assertFalse("gesturePolicy.execute(" in initializeDelegate)
        self.assertFalse("performGlobalAction(" in initializeDelegate)
        self.assertFalse("scheduleAccountBrowseStep(" in initializeDelegate)
        self.assertFalse("pauseAccountBrowse(" in initializeDelegate)
        self.assertFalse("accountBrowsePhase =" in initializeDelegate)
        self.assertTrue("readImagePosition(page) as? ImageIndexReadResult.Confirmed" in initialize)
        self.assertTrue("evidence?.let { ImageBrowsePlanningPolicy.plan(it.position) }" in initialize)
        self.assertTrue("finished = evidence?.position?.total == 1" in initialize)
        self.assertFalse("gesturePolicy.execute(" in initialize)
        self.assertFalse("performGlobalAction(" in initialize)
        self.assertFalse("scheduleAccountBrowseStep(" in initialize)
        advance = workflow.split(advanceStart, 1)[-1].split(returnStart, 1)[0]
        self.assertTrue("page.pageKind != BrowsePageKind.IMAGE_VIEWER" in advance)
        self.assertTrue("page.fingerprint != progress.fingerprint" in advance)
        self.assertTrue("readImagePosition(page) as? ImageIndexReadResult.Confirmed" in advance)
        self.assertTrue("when (progress.observe(evidence?.position, now))" in advance)
        self.assertTrue("val current = evidence ?: return true" in advance)
        self.assertTrue("if (progress.plan == null)" in advance)
        unplanned = advance.split("if (progress.plan == null)", 1)[1].split("val viewport", 1)[0]
        self.assertIn("accountBrowseRuntime.initializeImagePaging(", unplanned)
        self.assertIn("page, { current },", unplanned)
        self.assertIn("readImageContent(request), request", unplanned)
        self.assertIn("ImageBrowsePlanningPolicy.plan(it.position, readingRandom, tier)", initialize)
        self.assertTrue("accountBrowseRuntime.markImagePagingVerified(progress, now + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS)" in advance)
        verified_owner = runtime.split("fun markImagePagingVerified(", 1)[-1].split("\n    }", 1)[0]
        self.assertTrue("val verified = progress.markVerified(nextDeadlineAt)" in verified_owner)
        self.assertTrue("session.imagePagingProgress = verified" in verified_owner)
        self.assertTrue("return verified" in verified_owner)
        self.assertTrue(advance.find("ImagePagingProgress.Decision.VERIFIED -> {") >= 0 and advance.find("ImagePagingProgress.Decision.VERIFIED -> {") < advance.find("accountBrowseRuntime.markImagePagingVerified(progress, now + NAVIGATION_ACTION_VERIFY_TIMEOUT_MS)") < advance.find("ImagePagingProgress.Decision.READY -> Unit"))
        self.assertTrue("fresh.position == current.position" in advance)
        self.assertTrue("fresh.targetWindow == current.targetWindow" in advance)
        self.assertTrue("gesturePolicy.captureContext(fresh.targetWindow, metrics.toGestureCoordinateContext())" in advance)
        beforeDispatch = advance.split("gesturePolicy.execute(request)", 1)[0]
        self.assertTrue("!accountBrowseRuntime.canExecuteAutomaticStep()" in beforeDispatch)
        self.assertTrue("accountBrowseSession.touchActive" in beforeDispatch)
        self.assertTrue("activeBrowseGestureRequestId = request.id" in beforeDispatch)
        self.assertTrue("progress.copy(awaitingVerification = true)" in beforeDispatch)
        settle = advance.split("fun settle(deferred: Boolean, completed: Boolean)", 1)[-1].split("val submission = runCatching", 1)[0]
        self.assertTrue(settle.lstrip().startswith("{"))
        self.assertTrue("if (!isCurrentBrowseCallback(generation, epoch) || activeBrowseGestureRequestId != request.id) return" in settle)
        self.assertTrue("pending.copy(awaitingVerification = false)" in settle)
        self.assertFalse("markVerified(" in settle)
        self.assertTrue(len(re.findall("gesturePolicy\\.execute\\(", advance)) == 1)
        self.assertFalse("performGlobalAction(" in advance)
        policy = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/ImageBrowsePlanningPolicy.kt").read_text(encoding="utf-8")
        self.assertFalse("import android." in policy)
        self.assertFalse("HorizontalSwipePolicy" in policy)
        self.assertFalse("GestureIntent" in policy)
        self.assertFalse("markImagePagingVerified(" in settle)


class HistoricalArchitectureA04BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#momoProfileBackRebuildsRowTargetAndRebindsCurrentWindowGenerationOnlyAfterRevalidation
    def test_momoProfileBackRebuildsRowTargetAndRebindsCurrentWindowGenerationOnlyAfterRevalidation(self):
        adapter = (ROOT / WORKFLOW)
        source = adapter.read_text(encoding="utf-8")
        profileBackBranch = source.split("if (sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_BACK_PENDING) {", 1)[-1].split("if (sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE) return true", 1)[0]
        pageProof = profileBackBranch.find("inspection.kind != MomoSayHiPageKind.RECEIVED_GREETINGS_LIST")
        rowIdentityProof = profileBackBranch.find("MomoReceivedGreetingsIdentityFingerprintPolicy.resolveProfileReturnRow(")
        relocationGate = profileBackBranch.find("if (candidate == null || resolution.requiresIdentityRecheck)")
        exactRow = profileBackBranch.find("val row = candidate")
        platformIdentityProof = profileBackBranch.find("val resolvedContactId = sayHiSelectedContactIdentity")
        targetRebuild = profileBackBranch.find("MomoReceivedGreetingsAvatarTargetPolicy.resolveRowTarget(")
        # A nickname candidate gets a separate profile-only selection. The actual
        # row-tap rebind must still come after rebuilding the exact row's target.
        generationRebind = profileBackBranch.find("sourceWindow = tree.window", targetRebuild)
        rowDispatch = profileBackBranch.find("dispatchSayHiReadOnlyRowTap(tree, row, target)")
        self.assertTrue((pageProof >= 0), "Profile return must reconfirm the received-greetings page")
        self.assertTrue((rowIdentityProof > pageProof), "Original row identity must be uniquely reacquired")
        self.assertTrue(rowIdentityProof < relocationGate < exactRow < platformIdentityProof,
                        "Only an exact row may reach the existing platform identity and chat-tap gates")
        relocation = profileBackBranch[relocationGate:exactRow]
        self.assertIn("inspection.listRows, selected.rowKey, selected.displayName", profileBackBranch)
        self.assertIn("dispatchSayHiReadOnlyAvatarTap(tree, retrySelection, avatar)", relocation)
        self.assertIn("expectedRecoveryContactId = selected.expectedRecoveryContactId ?: verifiedId", relocation)
        self.assertIn("sayHiStableCandidateWindow == tree.window", relocation)
        self.assertTrue(relocation.rstrip().endswith("return false\n            }"))
        self.assertNotIn("dispatchSayHiReadOnlyRowTap(", mask_kotlin_non_code(relocation))
        policy = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsIdentityFingerprintPolicy.kt").read_text(encoding="utf-8")
        resolve = policy.split("fun resolveProfileReturnRow(", 1)[1].split("fun classifyRecoveredContact(", 1)[0]
        self.assertIn("val exact = rows.filter { rowKey(it) == originalRowKey }", resolve)
        self.assertIn("if (exact.size == 1) return ProfileReturnRowResolution(exact.single(), false,", resolve)
        self.assertIn("if (exact.size > 1) return ProfileReturnRowResolution(null, false,", resolve)
        self.assertIn("1 -> ProfileReturnRowResolution(candidates.single(), true,", resolve)
        self.assertIn("else -> ProfileReturnRowResolution(null, false,", resolve)
        classify = policy.split("fun classifyRecoveredContact(", 1)[1].split("fun contactIdHash(", 1)[0]
        self.assertIn("expectedContactId != observedContactId", classify)
        self.assertIn("MomoIdentityVerificationResult.IDENTITY_CONFLICT", classify)
        self.assertIn("selected.expectedRecoveryContactId, resolved?.contactId,", source)
        self.assertIn("sayHiSelectedContactIdentity = resolved.takeIf { verification == MomoIdentityVerificationResult.IDENTITY_VERIFIED }", source)
        identityGate = profileBackBranch[platformIdentityProof:targetRebuild]
        self.assertIn("ContactIdentityConfidence.PLATFORM_ID_VERIFIED", identityGate)
        self.assertIn("if (resolvedContactId == null)", identityGate)
        self.assertTrue((platformIdentityProof > rowIdentityProof), "Platform identity must be confirmed before rebinding")
        self.assertTrue((targetRebuild > platformIdentityProof), "The row click target must be rebuilt from the current snapshot")
        self.assertTrue((generationRebind > targetRebuild), "Only the current snapshot may supply the rebound window generation")
        self.assertTrue((rowDispatch > generationRebind), "Dispatch must follow all revalidation and rebinding")
        self.assertIn("val reboundSelection = selected.copy(", profileBackBranch[targetRebuild:generationRebind])
        self.assertIn("sayHiSelectedGreeting = reboundSelection", profileBackBranch[generationRebind:rowDispatch])
        self.assertFalse(("row.rowTapTarget" in profileBackBranch), "Profile return must not reuse the row's retained tap target")
        validation = source.split("private fun revalidateSayHiRowTarget(", 1)[-1].split("private fun containsBounds(", 1)[0]
        self.assertTrue(("selected.sourceStructureFingerprint != MomoReceivedGreetingsIdentityFingerprintPolicy.treeStructureFingerprint(tree)" in validation), "The final safety validation must bind the structure fingerprint to the same snapshot")

    # ArchitectureBoundaryTest#modeRuntimeContractUsesOnlyNormalizedPlatformNeutralEvents
    def test_modeRuntimeContractUsesOnlyNormalizedPlatformNeutralEvents(self):
        port = (ROOT / "core/src/main/kotlin/com/freedom/core/runtime/ModeRuntimePort.kt").read_text(encoding="utf-8")
        self.assertTrue(("AccessibilityEventEnvelope" in port))
        self.assertFalse(("android.view.accessibility.AccessibilityEvent" in port))
        self.assertFalse(("android.view.accessibility.AccessibilityNodeInfo" in port))

class NormalizedPlatformEventBoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#androidEventPipelineKeepsRawPlatformEventsOutOfCoreAndFeatureLayers
    def test_androidEventPipelineKeepsRawPlatformEventsOutOfCoreAndFeatureLayers(self):
        pipeline = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt").read_text(encoding="utf-8")
        paths = [
            "core/src/main/kotlin/com/freedom/core/accessibility/events/AccessibilityEventEnvelope.kt",
            "core/src/main/kotlin/com/freedom/core/runtime/ModeRuntimePort.kt",
            "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt",
        ]
        forbidden = [p for p in paths if "android.view.accessibility.AccessibilityEvent" in (ROOT / p).read_text(encoding="utf-8")]
        self.assertFalse(forbidden, "Platform AccessibilityEvent must stop at the Android adapter boundary")
        self.assertIn("AccessibilityEventEnvelope", pipeline)
        self.assertIn("processNormalized(", pipeline)

class ProfileIdentityScrollSettlementBoundaryTest(unittest.TestCase):
    def sources(self):
        base = ROOT / "app/src/main/java/com/freedom/adapters/social/momo"
        adapter = (base / "MomoSocialAdapter.kt").read_text(encoding="utf-8")
        workflow = (base / "receivedgreetings/MomoReceivedGreetingsWorkflow.kt").read_text(encoding="utf-8")
        transaction = (base / "shared/profile/MomoIdentityProfileTransaction.kt").read_text(encoding="utf-8")
        return (adapter, workflow, transaction,
                (base / "shared/profile/MomoProfileDeferredRetryGate.kt").read_text(encoding="utf-8"))

    def section(self, source, start, end):
        self.assertIn(start, source)
        remainder = source.split(start, 1)[1]
        self.assertIn(end, remainder)
        return remainder.split(end, 1)[0]

    def ordered(self, source, tokens):
        positions = [source.find(token) for token in tokens]
        self.assertTrue(all(i >= 0 for i in positions), tokens)
        self.assertTrue(all(a < b for a, b in zip(positions, positions[1:])), positions)

    def assert_scroll_settlement(self, adapter, gate, scroll, owner):
        components = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileCapture.kt").read_text(encoding="utf-8")
        capture = components.split("internal open class MomoProfileCapture(", 1)[1]
        self.assertIn("val profileScrollAttempted: Boolean get() = scrollOutcome == ProfileScrollOutcome.COMPLETED", capture)
        self.assertIn("val profileScrollOutcomeUnknown: Boolean get() = scrollOutcome == ProfileScrollOutcome.UNKNOWN", capture)
        self.assertIn("val profileScrollInFlight: Boolean get() = activeScroll != null", capture)
        self.assertIn("capture.profileScrollInFlight", scroll)
        self.assertIn("capture.mayAttemptProfileScroll(tree.window, SystemClock.uptimeMillis())", scroll)
        self.ordered(scroll, ("capture.reserveProfileScroll(request.id, tree.window", "executeIdentityProfileScroll(taskId, request, capture"))
        self.assertEqual(1, adapter.count("fun advanceIdentityProfileCapture("))
        decision = self.section(capture, "fun decideRead(", "fun mayAttemptProfileScroll(")
        self.ordered(decision, ("readout.status == MomoPlatformIdentityStatus.CONFIRMED && !readout.value.isNullOrBlank()",
                                "ReadDecision.UNIQUE_ID", "profileScrollAttempted || profileScrollOutcomeUnknown",
                                "ReadDecision.FINAL_UNVERIFIED", "ReadDecision.NEED_SCROLL"))
        admission = self.section(capture, "fun mayAttemptProfileScroll(", "fun settleProfileScroll(")
        self.assertIn("!profileReadCompleted && !profileBackInFlight && !profileScrollInFlight && !profileScrollAttempted", admission)
        self.assertIn("!profileScrollOutcomeUnknown && profileDeferredRetryGate.mayAttempt(window, nowUptimeMs)", admission)
        self.ordered(admission, ("if (requestId.isBlank() || !mayAttemptProfileScroll(window, nowUptimeMs)) return false", "activeScroll = ScrollToken(requestId, window)"))
        settlement = self.section(capture, "fun settleProfileScroll(", "fun retireProfileScroll(")
        self.ordered(settlement, ("activeScroll?.takeIf { it.requestId == requestId } ?: return false",
                                  "scrollOutcome = profileDeferredRetryGate.settle(outcome, requestId, token.window, nowUptimeMs)",
                                  "activeScroll = null", "return true"))
        retired = self.section(capture, "fun retireProfileScroll(", "fun isProfileScrollSettling(")
        self.ordered(retired, ("val token = activeScroll ?: return null", "scrollOutcome = ProfileScrollOutcome.UNKNOWN", "activeScroll = null", "return token"))
        settled = self.section(adapter, "fun executeIdentityProfileScroll(", "fun executeIdentityGesture(")
        self.ordered(settled, ("executeIdentityGesture(request, isCurrent = {", "isVisitCurrent() && capture.profileScrollRequestId == request.id",
                               "if (!isVisitCurrent() || !capture.settleProfileScroll(", "if (isVisitCurrent()) onSettled()"))
        callback = self.section(adapter, "fun executeIdentityGesture(", "fun recordIdentityAvatarResult(")
        self.assertIn("!isCurrent() || !terminal.compareAndSet(false, true) || !isCurrent()", callback)
        self.assertIn("if (result.commandId != request.id) return", callback)
        self.assertIn("finish(MomoProfileDeferredRetryGate.classifyResult(result.status)", callback)
        classify = self.section(gate, "fun classifyResult(status:", "fun classifySubmission(")
        self.assertIn("classifyFact(status.dispatchFact)", classify)
        facts = self.section(gate, "private fun classifyFact(", "fun classifyResult(")
        self.assertIn("ActionDispatchFact.COMPLETED -> ProfileScrollOutcome.COMPLETED", facts)
        self.assertIn("ActionDispatchFact.NOT_DISPATCHED -> ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED", facts)
        self.assertIn("else -> ProfileScrollOutcome.UNKNOWN", facts)
        self.assertNotIn("ActionDispatchFact.UNKNOWN -> ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED", facts)
        submission = self.section(gate, "fun classifySubmission(", "fun mayAttempt(")
        self.assertIn("submission.reconcilePlatformAttempt(dispatchObserved).dispatchFact", submission)
        self.assertIn("if (fact == ActionDispatchFact.ADMITTED) null else classifyFact(fact)", submission)
        types = (ROOT / "gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTypes.kt").read_text(encoding="utf-8")
        status = self.section(types, "enum class GestureExecutionStatus(", "data class GestureExecutionResult(")
        for token in ("COMPLETED(ActionDispatchFact.COMPLETED)", "DEFERRED(ActionDispatchFact.NOT_DISPATCHED)",
                      "REJECTED(ActionDispatchFact.UNKNOWN)", "CANCELLED(ActionDispatchFact.UNKNOWN)",
                      "FAILED(ActionDispatchFact.UNKNOWN)"):
            self.assertIn(token, status)
        gate_settlement = self.section(gate, "fun settle(", "companion object")
        self.assertIn("ProfileScrollOutcome.COMPLETED -> reset()", gate_settlement)
        self.assertIn("ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED -> onDeferred(requestId, window, nowUptimeMs)", gate_settlement)
        self.assertIn("ProfileScrollOutcome.UNKNOWN -> Unit", gate_settlement)
        self.assertIn("return outcome", gate_settlement)

    # ArchitectureBoundaryTest#momoGreetingProfileReadsIdBeforeRequiringScrollSafetyAndCountsOnlyCompletedSwipe
    def test_momoGreetingProfileReadsIdBeforeRequiringScrollSafetyAndCountsOnlyCompletedSwipe(self):
        adapter, workflow, transaction, gate = self.sources()
        scan = self.section(workflow, "internal fun inspectPendingSayHiAvatarProfile(", "internal fun returnFromSayHiIdentityProfile(")
        scroll = self.section(transaction, "fun advanceIdentityProfileCapture(", "fun isIdentityProfileActionWindow(")
        self.ordered(scan, ("host.advanceIdentityProfileCapture(", "capture = greetingProfile",
                            "val readout = when (step)", "readout.status == MomoPlatformIdentityStatus.CONFIRMED",
                            "resolveCapturedProfileIdentity("))
        self.ordered(scroll, ("!accessibilityGateway.isWindowCurrent(tree.window)", "val source = currentSourceEvidence()",
                              "!hasCurrentPersonalProfileStructure(tree)", "capture.readVerifiedProfile(tree.nodes)",
                              "ReadDecision.UNIQUE_ID", "ReadDecision.NEED_SCROLL",
                              "MomoProfileScrollPolicy.resolveIdentityViewport(", "executeIdentityProfileScroll("))
        self.assertNotIn("isSayHiProfileTree", scan)
        self.assertIn("!isIdentityProfileActionWindow(tree)", scroll)
        unavailable = self.section(scroll, "if (viewport == null) {", "val executionContext =")
        self.assertIn("pageTimeoutMs", unavailable)
        self.assertIn("return waiting", unavailable)
        self.assert_scroll_settlement(transaction, gate, scroll, "capture")
        capture = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileCapture.kt").read_text(encoding="utf-8")
        reader = self.section(capture, "fun readVerifiedProfile(", "fun decideRead(")
        self.ordered(reader, ("MomoPlatformIdentityParser.parse(nodes)", "VerifiedProfileRead(readout, decideRead(readout))"))

    # ArchitectureBoundaryTest#momoPrivateProfileUsesSameIdAndWindowSafetyBeforeOriginalChatTitleBinding
    def test_momoPrivateProfileUsesSameIdAndWindowSafetyBeforeOriginalChatTitleBinding(self):
        adapter, workflow, transaction, gate = self.sources()
        scan = self.section(adapter, "private fun inspectPendingInboxIdentityCapture(", "private fun submitInboxIdentityProfileBack(")
        scroll = self.section(transaction, "fun advanceIdentityProfileCapture(", "fun isIdentityProfileActionWindow(")
        self.ordered(scan, ("profileTransaction.advanceIdentityProfileCapture(", "capture = pending", "val readout = when (step)",
                            "pending.platformUserId = readout.value.takeIf", "pending.profileReadCompleted = true",
                            "submitInboxIdentityProfileBack(pending)\n                return true\n            }"))
        self.assertNotIn("isInboxProfileTree", scan)
        self.assertIn("if (profileTransaction.isProfileSurfacePresent()) {", scan)
        self.assertNotIn("if (currentActivity == MomoSayHiPageContract.PROFILE_ACTIVITY) {", scan)
        self.assertIn("!isIdentityProfileActionWindow(tree)", scroll)
        self.ordered(scan, ("restoredTitle == anchorTitle", "completePendingInboxIdentityBinding("))
        self.assertIn("MomoProfileScrollPolicy.resolveIdentityViewport(", scroll)
        self.assert_scroll_settlement(transaction, gate, scroll, "capture")
        self.assertNotIn("private fun dispatchInboxProfileIdentityScroll(", adapter)
        self.assertNotIn("private fun dispatchSayHiProfileIdentityScroll(", adapter)
        source = self.section(transaction, "fun inspectProfileReturnSource(", "fun submitVerifiedProfileBackNavigation(")
        for token in ("!isIdentityProfileActionWindow(profileTree)", "!safety.complete || !safety.blockingReason.isNullOrBlank()",
                      "!accessibilityGateway.isWindowCurrent(inspection.window)"):
            self.assertIn(token, source)
        back = self.section(transaction, "fun submitVerifiedProfileBackNavigation(", "\n}")
        # The obstruction must return before reservation or any physical gesture.
        self.ordered(back, ("fun mayWrite(): Boolean = ownerCurrent() && ownsAi()",
                            "ownsBound(lease)", "if (!mayWrite()) return false",
                            "val inspection = inspectProfileReturnSource()", "if (inspection.dialogHPresent) {",
                            "PROFILE_DIALOG_CLOSE_TARGET_UNVERIFIED",
                            "retryGate.maySubmitProfileBack(", "findPageReturnTarget(",
                            "if (target == null)", "capture.reserveProfileBack(id)",
                            "fun settle(receipt: GlobalActionEvidence)", "capture.finishProfileBack(id)",
                            "if (!ownerCurrent()) return", "if (awaitingDestination != true)",
                            "capture.recordProfileBackSubmission(", "onResult(inspection)",
                            "pageNavigation.submitPageReturn(target, id", "capture.isProfileBackCurrent(id)",
                            "mayWrite() && inspectProfileReturnSource() == inspection",
                            "settle(GlobalActionEvidence(fact,"))
        dialog = back.split("if (inspection.dialogHPresent) {", 1)[1].split("}", 1)[0]
        self.assertIn("retryGate.invalidateSamples()", dialog)
        self.assertIn("return false", back.split("if (inspection.dialogHPresent) {", 1)[1].split("// A positively disappeared", 1)[0])
        self.assertEqual(1, back.count("submitPageReturn("))
        self.assertNotIn("performVerifiedNavigationBack(", back)
        self.assertNotIn("GLOBAL_ACTION_BACK", back)
