"""A03: unified entry, operation authorization and write authority.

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

ADAPTER = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
NAV = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNavigationFlowController.kt"
WORKFLOW = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
RUNTIME = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
COMPONENTS = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt"
MANAGER = "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentityManager.kt"
CONTROLLER = "app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionTransactionController.kt"
APP = "app/src/main/java/com/freedom/"
CORE = "core/src/main/kotlin/com/freedom/core/runtime/"
COMPOSITION = APP + "app/AppCompositionRoot.kt"
SERVICE = APP + "accessibility/FreedomAccessibilityService.kt"
SESSION = APP + "application/runtime/RunSessionCoordinator.kt"
FORWARDER = APP + "adapters/accessibility/android/AndroidAccessibilityEventForwarder.kt"
PIPELINE = APP + "adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt"
TASK = CORE + "TaskCoordinator.kt"
UI = CORE + "UiOperationOwnershipCoordinator.kt"
WRITE = CORE + "UiWriteAuthorization.kt"
ENTRY = "core/src/main/kotlin/com/freedom/core/accessibility/api/UnifiedAccessibilityEntry.kt"
# Count actual symbol occurrences, not comments/literal strings. The session's own
# declarations count once; only the composition gateway is allowed to call them.
COUNTS = {
    "target dispatch": ("dispatchTargetApplicationEvent", r"\bdispatchTargetApplicationEvent\s*\(", {SESSION: 1, COMPOSITION: 1}),
    "touch dispatch": ("dispatchGlobalTouchEvent", r"\bdispatchGlobalTouchEvent\s*\(", {SESSION: 1, COMPOSITION: 1}),
    "activity dispatch": ("dispatchActivityTransition", r"\bdispatchActivityTransition\s*\(", {SESSION: 1, COMPOSITION: 1}),
    "task capability construction": ("TaskLease", r"\bTaskLease\s*\(", {TASK: 1}),
    "UI capability construction": ("UiOperationLease", r"\bUiOperationLease\s*\(", {UI: 1}),
    "task slot": ("TaskLease", r"\bvar\s+activeLease\s*:\s*TaskLease\?", {TASK: 1}),
    "UI slot": ("UiOperationLease", r"\bvar\s+activeLease\s*:\s*UiOperationLease\?", {UI: 1}),
    "page runtime slot": ("PageRuntimeSessionState", r"\bvar\s+pageRuntime\s*:\s*PageRuntimeSessionState\?", {SESSION: 1}),
    "entry SAM construction/declaration": ("UnifiedAccessibilityEntry", r"\bUnifiedAccessibilityEntry\s*\{", {ENTRY: 1, COMPOSITION: 1}),
}
REQUIRED = {
    SERVICE: ("override fun onAccessibilityEvent(event: AccessibilityEvent?) {\n        accessibilityEventForwarder.accept(event)\n    }",
              "unifiedAccessibilityEntry.accept(",
              "UnifiedAccessibilityEvent.NavigationObservation("),
    FORWARDER: ("pipeline.processWithoutRuntime(event)", "pipeline.process(event, runMode)"),
    PIPELINE: ("private val unifiedAccessibilityEntry: UnifiedAccessibilityEntry",
               "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.GlobalTouch(routedTouchEvent))",
               "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.TargetApplication(normalizedEvent))",
               "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.TargetApplication(routedTargetEvent))",
               "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.ActivityTransition(className))"),
    COMPOSITION: ("TaskCoordinator(uiOperationOwnershipCoordinator)",
                  "generationClock = root.runGenerationClock",
                  "currentRunGeneration = root.runGenerationClock::current",
                  "activeRunMode = { runSessionCoordinator.currentWriteRoute()?.mode }",
                  "runSessionCoordinator.currentWriteRoute()?.takeUnless",
                  "aiReplyObservationRuntime.isReceivedGreetingsRecoveryPending()",
                  "aiReplyObservationRuntime.isObservedPrivateRecoveryPending()",
                  "aiReplyObservationRuntime.isPrivateFollowUpWriteBlocked()",
                  "runSessionCoordinator.admitBusinessPageTaskOwnership(lease, verifiedHandoff)",
                  "runSessionCoordinator.rollbackBusinessPageTaskOwnership(failedLease)",
                  "unifiedAccessibilityEntry = unifiedAccessibilityEntry"),
    SESSION: ("route.lifecycle != PageRuntimeLifecycle.READY",
              "route.runGeneration != generationClock.current()",
              "val lease = tasks.currentLease() ?: return null",
              "lease.taskId != route.taskId || lease.runGeneration != route.runGeneration",
              "withTaskBarrier { pageRuntime = route }",
              "tasks.withCurrentLease(lease)",
              "mode?.let { runtimes[it]?.onTargetApplicationEvent(event) }"),
    WRITE: ("val lease = expectedLease ?: return null",
            "return taskCoordinator.withCurrentLease(lease)",
            "currentRoute() != route) null else action()",
            "route.lifecycle == PageRuntimeLifecycle.READY",
            "route.taskId == lease.taskId",
            "route.runGeneration == lease.runGeneration"),
}
def authority_violations(sources):
    issues = []
    for label, (needle, pattern, expected) in COUNTS.items():
        found = {path: count for path, source in sources.items()
                 if needle in source and (count := guard.source_match_count(pattern, source))}
        if found != expected:
            issues.append(f"{label}: expected {expected}, found {found}")
    for path, tokens in REQUIRED.items():
        for token in tokens:
            if token not in sources.get(path, ""):
                issues.append(f"missing live boundary: {path}: {token}")
    for path, source in sources.items():
        if path != COMPOSITION and re.search(
            r"::\s*dispatch(?:TargetApplicationEvent|GlobalTouchEvent|ActivityTransition)\b", source
        ):
            issues.append("event dispatch callable-reference bypass: " + path)
    composition = sources.get(COMPOSITION, "")
    shared = r"\btaskCoordinator\s*=\s*root\.taskCoordinator\b"
    nearby = re.search(r"private val nearbyBrowseRuntimeAdapter[\s\S]*?(?=\n    val runSessionCoordinator)", composition)
    if nearby is None or len(re.findall(shared, nearby.group())) != 1:
        issues.append("nearby runtime must use shared root task coordinator")
    original = composition[:nearby.start()] + composition[nearby.end():] if nearby else composition
    if len(re.findall(shared, original)) != 5:
        issues.append("five consumers must use shared root task coordinator")
    session = sources.get(SESSION, "")
    if len(re.findall(r"\bpageRuntime\s*=(?!=)", session)) != 2:
        issues.append("page route publication must remain confined to barrier and READY transition")
    return issues


class RetiredMediaEntryTest(unittest.TestCase):
    def test_retired_manual_media_entry_is_absent(self):
        paths = [
            "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt",
            "app/src/main/java/com/freedom/application/TaskLaunchParameters.kt",
            "app/src/main/java/com/freedom/application/ports/TaskLaunchParametersRepository.kt",
            "app/src/main/java/com/freedom/data/TaskLaunchParametersStore.kt",
            "app/src/main/java/com/freedom/app/AppCompositionRoot.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt",
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt",
        ]
        for path in paths:
            source = (ROOT / path).read_text(encoding="utf-8")
            for marker in ("imageSendTestRequestId", "isImageSendTestRequestAvailable",
                           "claimImageSendTestRequest", "isImageSendTestRun",
                           "buildImageSendTestRow", "ChatImageSendTestPort",
                           "SEND_TAP_COMPLETED_DELIVERY_NOT_VERIFIED",
                           "SWITCH_TAPPED_ONCE_AND_CHAT_RETURNED_STATE_NOT_READ"):
                with self.subTest(path=path, marker=marker):
                    self.assertNotIn(marker, source)
        self.assertFalse((ROOT / "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatImageSendTestPort.kt").exists())

class GreetingsEntryNavigationTest(unittest.TestCase):
    def test_l10b_card_resume_keeps_original_navigation_and_write_gates(self):
        runtime = (ROOT / RUNTIME).read_text(encoding="utf-8")
        adapter = (ROOT / WORKFLOW).read_text(encoding="utf-8")
        flow = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt").read_text(encoding="utf-8")
        for token in (
            "recoveryContext.sourceTaskId == RECEIVED_GREETINGS_TASK_ID",
            "recoveryContext.runGeneration == currentRunGeneration()",
            "currentEntryCardEvidence() != entryCardEvidence",
            "ensureAndroidRecoveryReady(inspection, \"BEFORE_RESUME_ACK\")",
            "receivedGreetingsCheckpointVerifier?.completeResume()",
            "ENTRY_CARD_RESUMED",
        ):
            self.assertIn(token, runtime)
        for token in (
            "ensureAndroidRecoveryReady(inspection, \"GREETING_ENTRY_CARD\")",
            "verifiedEntryCardTransition && inspection.activityClass.isNotBlank()",
        ):
            self.assertIn(token, flow)
        self.assertIn("greetingFlow.handleActivePage(", runtime)
        self.assertIn("ensureAndroidRecoveryReady = ::ensureAndroidRecoveryReady", runtime)
        self.assertIn("greetingFlow.advanceUnknownPage(", runtime)
        self.assertNotIn("ReceivedGreetingsTaskFlowController.DecisionKind.", runtime)
        card = adapter[adapter.index("override fun receivedGreetingsEntryCardNavigationEvidence("):
                       adapter.index("override fun isReceivedGreetingsNavigationAwaitingPageEvidence(")]
        self.assertIn("greetingFlow?.currentEntryCardEvidence(", runtime)
        for token in ("context.observationStatus != ObservationStatus.CONFIRMED_PAGE",
                      "context.publishedRunGeneration != context.currentRunGeneration",
                      "ownership.owns(ReceivedGreetingsTaskController.TASK_ID)",
                      "context.recoveryRouteId == context.greetingsRouteId",
                      "pagePort?.receivedGreetingsEntryCardNavigationEvidence(snapshot)"):
            self.assertIn(token, flow)
        self.assertNotIn("receivedGreetingsEntryCardNavigationEvidence(inspection)", runtime)
        self.assertIn("inspectSayHiCardListTapTarget()", card)
        self.assertIn("card.tree.window.generation != snapshot.windowGeneration", card)
        self.assertIn("sayHiNavigationFlowController.isWaitingForCard()", card)
        self.assertNotIn("gesturePolicy.execute(", card)
        self.assertRegex(mask_kotlin_non_code(adapter),
                         r"\boverride\s+fun\s+receivedGreetingsRecoveryFingerprint\s*\(\s*\)\s*:\s*String\s*\?\s*=\s*receivedGreetingsListWindowIdentity\s*\(\s*\)")

    def test_greeting_card_target_and_two_sample_stability_have_single_owner(self):
        adapter = (ROOT / WORKFLOW).read_text(encoding="utf-8")
        host = (ROOT / ADAPTER).read_text(encoding="utf-8")
        inspect = adapter[adapter.index("    internal fun inspectSayHiCardListTapTarget("):
                          adapter.index("    internal fun logSayHiCardListTapSkip(")]
        dispatch = adapter[adapter.index("    internal fun dispatchSayHiCardListTap("):
                           adapter.index("    internal fun inspectSayHiCardListTapTarget(")]
        self.assertIn("MomoSayHiCardListTapPolicy.evaluate(", inspect)
        self.assertIn("accessibilityGateway.isWindowCurrent(tree.window)", inspect)
        self.assertNotIn("tree.truncated", inspect)
        self.assertNotIn("tree.window.activityClass", inspect)
        self.assertNotIn("expectedWindow", inspect)
        self.assertIn("MomoSayHiCardListTapPolicy.hasStableTargetPosition(", dispatch)
        self.assertIn("SAYHI_CARD_LIST_PRE_TAP_MAX_SNAPSHOT_AGE_MS", dispatch)
        self.assertIn("gesturePolicy.captureContext(", dispatch)
        self.assertIn("markCardListTapSubmitted(", dispatch)
        self.assertIn("sayHiCardTargetSignature(target)", dispatch)
        evidence = adapter[adapter.index("    override fun inspectCardEvidence("):
                           adapter.index("    override fun ownsObservedCardWindow(")]
        for token in (
            "it.tree.window.windowId == rootWindowId",
            "it.tree.window.activityClass == currentActivity",
            "host.accessibilityGateway.isWindowCurrent(it.tree.window)",
            "card.tree.window == window",
            'cardLease?.taskId == "AI_REPLY_RECEIVED_GREETINGS"',
            "host.isAiReplyUiOperationOwned()",
            "host.isBoundAiReplyUiOperationOwned(cardLease)",
            "sayHiNavigationFlowController.ownsCardListRequest(",
            "commandId, sayHiWindowStabilityKey(card.tree), sayHiCardTargetSignature(card.target)",
            "MomoTaskCardEvidence(card.tree.window, cardCommandConfirmed)",
        ):
            self.assertIn(token, evidence)
        self.assertIn("taskPlatformHooks()?.inspectCardEvidence(currentActivity, root.windowId, window, commandId)", host)
        self.assertIn("val cardCommandConfirmed = card?.commandConfirmed == true", host)
        self.assertIn("&& !cardCommandConfirmed", host)
        self.assertIn("!accessibilityGateway.isWindowCurrent(card.window)", host)
        self.assertNotIn("snapshot.activityClass != MomoSayHiPageContract.CARD_ACTIVITY", host)

    def test_l10c_quota_receipt_and_handoff_preserve_original_authorities(self):
        runtime = (ROOT / RUNTIME).read_text(encoding="utf-8")
        owner = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/integration/paired/AiReplyTaskOwnership.kt").read_text(encoding="utf-8")
        for token in (
            "observedVisit && observedPrivateDetailVerified(snapshot)",
            "verifiedPrivateLedgerContactKey() != null",
            "taskOwnership.markPrivateQuotaReturnReady(sendConfirmationId)",
            "taskOwnership.recordPrivateSliceReceipt(receipt, participant ?: receipt)",
            "ensureAndroidRecoveryReady(snapshot, \"PRIVATE_QUOTA_RETURN\")",
            "reason=VERIFIED_GREETINGS_TAKEOVER",
            "taskOwnership.completeVerifiedGreetingsTakeover()",
        ):
            self.assertIn(token, runtime)
        self.assertIn("privateSliceQuota.record(receipt, participantKey)", owner)
        self.assertIn("privateSliceQuota.finishSlice()", owner)
        self.assertIn("privateToGreetingsHandoff = reason", owner)
        self.assertIn("!countedReceipts.add(receipt)", owner)
        self.assertIn("!countedParticipants.add(participantKey)", owner)
        self.assertIn("countedParticipants.clear()", owner)

    def test_live_entry_write_checks_and_terminal_recovery(self):
        adapter = (ROOT / WORKFLOW).read_text(encoding="utf-8")
        nav = (ROOT / NAV).read_text(encoding="utf-8")
        runtime = (ROOT / RUNTIME).read_text(encoding="utf-8")
        entry = adapter[adapter.index("    override fun performReceivedGreetingsIdleStep()"):adapter.index("    internal fun dispatchSayHiCardListTap()")]
        tokens = ("ENTRY_WRITE_AUTHORIZATION_NOT_READY", "observeStableEntryTarget(", "reserveEntryTap(tapRequest.id)", "host.gesturePolicy.execute(tapRequest", "override fun isDispatchTargetCurrent(", "inspectReceivedGreetingsTapTarget(tree.window, tree.windowId)", "override fun onDispatched(", "override fun onResult(", "finishEntryTap(")
        indices = [entry.index(token) for token in tokens]
        self.assertEqual(indices, sorted(indices))
        self.assertIn("host.isBoundAiReplyUiOperationOwned(executionContext.taskLease)", entry)
        self.assertIn("if (!isEntryRequestCurrent(requestId)) return false", nav)
        self.assertIn("receivedGreetingsTaskFlow?.isEntryNavigationPending()", runtime)
        flow = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt").read_text(encoding="utf-8")
        self.assertIn("pagePort?.isReceivedGreetingsEntryNavigationPending() == true", flow)
        self.assertIn("!verifiedEntrySource && !recoveryContext.pending", runtime)

class IdentityReuseAuthorityTest(unittest.TestCase):
    def test_reuse_is_not_new_identity_or_capture_authority(self):
        source = (ROOT / MANAGER).read_text(encoding="utf-8")
        start = source.index("    fun resolvePrivateInboxSnapshot(")
        end = source.index("    private companion object", start)
        body = source[start:end]
        for token in ("resolveSnapshot(snapshotId, observations, observedAtMillis)",
                      "counts[name] != 1 || matches.size > 1", "index !in nicknameReuseBlockedIndices",
                      "ContactIdentityConfidence.PLATFORM_ID_VERIFIED", "reusedFromNickname = true",
                      "repository.contactsSnapshot()"):
            self.assertIn(token, body)
        for token in ("upsertContact", "idFactory(", "dispatchGesture", "AccessibilityNodeInfo"):
            self.assertNotIn(token, body)
        components = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoInboxIdentityCaptureState.kt").read_text(encoding="utf-8")
        self.assertIn("key in failedInboxIdentityCaptureKeys ||", components)
        self.assertIn("pendingInboxIdentityCapture?.anchor?.opaqueKey() == key", components)
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt").read_text(encoding="utf-8")
        self.assertIn("if (!identityVerified && privateMessagesTraversalTaskExecutor.identityCaptureTerminalSessionKey != identitySessionKey)", runtime)
        self.assertIn("matchesRestoredChatSurface(snapshot)", runtime)

class UnifiedAuthorityPathsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {p.relative_to(ROOT).as_posix(): mask_kotlin_non_code(p.read_text(encoding="utf-8"))
                       for p in kotlin_sources(ROOT)}

    def test_repository_has_only_reviewed_authority_paths(self):
        self.assertEqual([], authority_violations(self.sources))

    def test_extra_dispatch_and_capability_paths_are_rejected(self):
        for fragment in (
            "session.dispatchTargetApplicationEvent(event)",
            "val bypass = session::dispatchGlobalTouchEvent",
            "TaskLease(id, generation, ui, revision)",
            "UiOperationLease(id, generation, revision)",
            "val gateway = UnifiedAccessibilityEntry { event -> consume(event) }",
            "var pageRuntime: PageRuntimeSessionState? = null",
        ):
            changed = dict(self.sources)
            changed["business/src/main/kotlin/UnexpectedR09c.kt"] = fragment
            with self.subTest(fragment=fragment):
                self.assertTrue(authority_violations(changed))

    def test_removed_route_guard_and_unbarriered_publication_rejected(self):
        for path, token in (
            (SESSION, "withTaskBarrier { pageRuntime = route }"),
            (WRITE, "return taskCoordinator.withCurrentLease(lease)"),
            (COMPOSITION, "aiReplyObservationRuntime.isPrivateFollowUpWriteBlocked()"),
            (PIPELINE, "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.TargetApplication(routedTargetEvent))"),
        ):
            self.assertIn(token, self.sources[path])
            changed = dict(self.sources)
            changed[path] = changed[path].replace(token, "R09C_REMOVED_BOUNDARY")
            with self.subTest(token=token):
                self.assertTrue(authority_violations(changed))

class ChildOperationAuthorityTest(unittest.TestCase):
    def test_live_child_proof_and_unchanged_final_authority(self):
        adapter = (ROOT / ADAPTER).read_text(encoding="utf-8")
        owner = (ROOT / CONTROLLER).read_text(encoding="utf-8")
        settings = owner.split("fun interceptionSettingsPage(", 1)[1].split("private fun observeInterceptionPage(", 1)[0]
        self.assertNotIn("tv_user_name", settings)
        self.assertNotIn("expectedChatTitle", settings)
        self.assertIn('interceptionNodeBounds(root, "setting_layout_harass", "android.widget.LinearLayout", clickable = true)', settings)
        self.assertIn("interceptionSettingsPage(root, child)", settings)
        self.assertIn("MomoInterceptionRecoveryPolicy.Page.SETTINGS_STATE_UNKNOWN -> child.interceptionState.interceptionSettingsObserved = true", owner)
        entry = adapter.split("fun inspectUnifiedEntryPage(", 1)[1].split("fingerprint to ownedNestedPage", 1)[0]
        self.assertIn("matches == 0 && currentTaskId != null", entry)
        self.assertIn("inspectPrivateFollowUpOwnedPage(root, window) ||", entry)
        self.assertIn("originalPrivateFollowUpChat(privateFollowUp)", entry)
        route = adapter.split("private fun inspectPrivateFollowUpOwnedPage(", 1)[1].split("override fun beginPrivateFollowUp(", 1)[0]
        for token in ("privateFollowUpController.followUpCurrent(child)", "accessibilityGateway.currentGestureWindow() == live",
                      "interceptionTransaction.interceptionSettingsPage(root, child)",
                      "MomoFreedomAlbumInspector.ownedSelectionTarget(it, targetPackage)",
                      "MomoFreedomAlbumInspector.ownedSendTarget(it, targetPackage)",
                      "live.windowId == album.windowId", "live.generation >= album.generation"):
            self.assertIn(token, route)
        permit = adapter.split("private fun <T : Any> submitVerifiedAlbumTap(", 1)[1].split("internal fun captureImageSendBaseline(", 1)[0]
        for token in ("isBoundAiReplyUiOperationOwned(lease)", "executionContext.taskLease != lease",
                      "resolve(freshRoot, freshWindow) == evidence", "permit.matchesCommand(commandId)",
                      "permit.confirmsCurrentTarget()"):
            self.assertIn(token, permit)

class EntryAuthorizationVerifierTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Share only immutable checkout content, never a detector verdict.
        cls.recovery_code = dict(guard.kotlin_test_baseline())

    def test_greetings_window_sync_must_precede_ui_ownership_even_if_later_fallback_remains(self):
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        code = dict(self.recovery_code)
        confirmation = (
            "val synchronized = receivedGreetingsTaskFlow?.synchronizeRecoveryConfirmation()"
        )
        self.assertIn(confirmation, code[ai])
        # A fallback call later in the function must not satisfy the safety gate.
        code[ai] = code[ai].replace(confirmation, "val synchronized = true", 1)
        self.assertTrue(any(
            "greetings adapter confirmation" in issue
            for issue in guard.automatic_recovery_hard_boundary_violations(code)
        ))
        code[ai] += "\n" + confirmation + "\n"
        self.assertTrue(any(
            "confirmation must precede UI ownership claim" in issue
            for issue in guard.automatic_recovery_hard_boundary_violations(code)
        ))

    def test_p1_business_entry_accepts_current_production_wiring(self):
        self.assertEqual(guard.unified_business_event_entry_violations(self.recovery_code), [])

    def test_p1_business_entry_rejects_service_window_bypass(self):
        changed = dict(self.recovery_code)
        service = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
        changed[service] += "\naiReplyObservationRuntime.onSelfNavigationAttached(transition)\n"
        self.assertTrue(any("directly bypasses" in item
                            for item in guard.unified_business_event_entry_violations(changed)))

    def test_p1_business_entry_rejects_direct_pipeline_binding(self):
        changed = dict(self.recovery_code)
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed[root] += "\ndispatchGlobalTouchEvent = runSessionCoordinator::dispatchGlobalTouchEvent,\n"
        self.assertTrue(any("direct business dispatch" in item
                            for item in guard.unified_business_event_entry_violations(changed)))

    def test_p1_business_entry_rejects_missing_gateway_wiring(self):
        changed = dict(self.recovery_code)
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed[root] = changed[root].replace(
            "unifiedAccessibilityEntry = unifiedAccessibilityEntry,",
            "missingGateway = null,"
        )
        self.assertTrue(any("wiring missing" in item
                            for item in guard.unified_business_event_entry_violations(changed)))

    def test_p4_authorization_accepts_current_production_outlets(self):
        self.assertEqual(guard.unified_ui_write_authorization_violations(self.recovery_code), [])

    def test_p4_rejects_broad_any_task_gateway_checks(self):
        changed = dict(self.recovery_code)
        gateway = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt"
        changed[gateway] += "\nval old = isUiOperationOwned()\n"
        self.assertTrue(any("broad any-task" in x
                            for x in guard.unified_ui_write_authorization_violations(changed)))

    def test_p4_rejects_unprotected_composer_semantic_write(self):
        changed = dict(self.recovery_code)
        gateway = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt"
        changed[gateway] = changed[gateway].replace(
            "): Boolean = uiWriteAuthorization.withAuthorizedWrite(UiWriteScope.AI_COMPOSER) {",
            "): Boolean = when (action) {"
        )
        self.assertTrue(any("P4 UI mutation authorization missing" in x or "input focus/set-text bypasses" in x
                            for x in guard.unified_ui_write_authorization_violations(changed)))

    def test_p4_rejects_ungated_global_action_and_browse_input(self):
        changed = dict(self.recovery_code)
        gateway = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt"
        changed[gateway] = changed[gateway].replace(
            "uiWriteAuthorization.withAuthorizedWrite(UiWriteScope.GLOBAL_NAVIGATION, submit)",
            "submit()"
        )
        changed[gateway] = changed[gateway].replace(
            "uiWriteAuthorization.withAuthorizedWrite(UiWriteScope.AUTONOMOUS_GESTURE, submit)",
            "submit()"
        )
        self.assertTrue(any("P4 UI mutation authorization missing" in x
                            for x in guard.unified_ui_write_authorization_violations(changed)))

    def test_p4_rejects_unapproved_platform_node_action_owner(self):
        changed = dict(self.recovery_code)
        changed["app/src/main/java/com/freedom/adapters/social/momo/Unsafe.kt"] = (
            "fun write(node: AccessibilityNodeInfo) = node.performAction(16)\n"
        )
        self.assertTrue(any("direct Android node/global mutation bypass" in x
                            for x in guard.unified_ui_write_authorization_violations(changed)))

    def test_p4_rejects_bypassed_shared_authorization_in_composition_root(self):
        changed = dict(self.recovery_code)
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed[root] = changed[root].replace(
            "uiWriteAuthorization = uiWriteAuthorization",
            "isUiOperationOwned = { root.taskCoordinator.activeTaskId() != null }"
        )
        self.assertTrue(any("P4" in x for x in guard.unified_ui_write_authorization_violations(changed)))

    def test_ui_platform_write_guard_accepts_current_audited_outlets(self):
        self.assertEqual(
            guard.android_ui_mutation_bypass_violations(self.recovery_code), []
        )

    def test_ui_platform_write_guard_rejects_renamed_and_null_safe_receivers(self):
        path = "app/src/main/java/com/freedom/adapters/social/momo/UnsafeWrite.kt"
        bypasses = (
            "liveNode.performAction(16)",
            "liveNode?.performAction(16)",
            "liveNode!!.performAction(16)",
            "renamedService.performGlobalAction(1)",
            "renamedService?.performGlobalAction(1)",
            "otherDispatcher.dispatchGesture(gesture, callback)",
        )
        for snippet in bypasses:
            with self.subTest(snippet=snippet):
                changed = dict(self.recovery_code)
                changed[path] = guard.mask_kotlin_non_code("fun bypass() = " + snippet)
                self.assertTrue(
                    any("Direct Android UI mutation bypass" in item
                        for item in guard.android_ui_mutation_bypass_violations(changed)),
                    snippet,
                )

    def test_ui_platform_write_guard_rejects_new_calls_inside_approved_owners(self):
        gateway = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt"
        dispatcher = (
            "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/"
            "android/AndroidGestureDispatcher.kt"
        )
        for path, snippet in (
            (gateway, "node.performAction(16)"),
            (gateway, "otherNode.performAction(16)"),
            (gateway, "service.performGlobalAction(1)"),
            (gateway, "otherService.performGlobalAction(1)"),
            (gateway, "gestureDispatcher.dispatchGesture(spec, listener)"),
            (gateway, "service.dispatchGesture(spec, callback)"),
            (dispatcher, "service.dispatchGesture(spec, callback)"),
            (dispatcher, "renamedService.dispatchGesture(spec, callback)"),
        ):
            with self.subTest(path=path, snippet=snippet):
                changed = dict(self.recovery_code)
                changed[path] += "\nfun bypass() = " + snippet + "\n"
                self.assertTrue(
                    guard.android_ui_mutation_bypass_violations(changed),
                    f"Approved file must not gain another raw outlet: {path}: {snippet}",
                )

    def test_ui_platform_write_guard_rejects_retired_system_back_capabilities(self):
        path = "app/src/main/java/com/freedom/adapters/social/momo/UnsafeBack.kt"
        for snippet in (
            "fun bypass() = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)",
            "fun bypass() = accessibilityGateway.performGlobalAction(GlobalAccessibilityAction.BACK)",
            "fun bypass() = accessibilityGateway.performVerifiedNavigationBack(window, activity, null)",
            "fun bypass() = uiWriteAuthorization.permits(UiWriteScope.VERIFIED_AI_BACK)",
        ):
            with self.subTest(snippet=snippet):
                changed = dict(self.recovery_code)
                changed[path] = guard.mask_kotlin_non_code(snippet)
                self.assertTrue(any("Retired system BACK capability" in item
                                    for item in guard.android_ui_mutation_bypass_violations(changed)))

    def test_ui_platform_write_guard_rejects_retired_semantic_popup_close(self):
        path = "app/src/main/java/com/freedom/adapters/social/momo/UnsafeClose.kt"
        for snippet in (
            "fun bypass() = node.performAction(AccessibilityNodeInfo.ACTION_DISMISS)",
            "fun bypass() = NodeAction.DISMISS",
            "fun bypass() = accessibilityGateway.performNodeAction(request)",
            "fun bypass() = uiWriteAuthorization.permits(UiWriteScope.BROWSE_NODE_ACTION)",
        ):
            with self.subTest(snippet=snippet):
                changed = dict(self.recovery_code)
                changed[path] = guard.mask_kotlin_non_code(snippet)
                self.assertTrue(any("Retired semantic popup close capability" in item
                                    for item in guard.android_ui_mutation_bypass_violations(changed)))

    def test_ui_platform_write_guard_rejects_expression_and_callable_reference_bypasses(self):
        path = "app/src/main/java/com/freedom/adapters/social/momo/UnsafeWrite.kt"
        for snippet in (
            "fun bypass() = (findNode()).performAction(16)",
            "fun bypass() = (getService()).performGlobalAction(1)",
            "fun bypass() = node::performAction",
            "fun bypass() = service::dispatchGesture",
        ):
            with self.subTest(snippet=snippet):
                changed = dict(self.recovery_code)
                changed[path] = guard.mask_kotlin_non_code(snippet)
                self.assertTrue(
                    guard.android_ui_mutation_bypass_violations(changed),
                    snippet,
                )

    def test_ui_platform_write_guard_accepts_gateway_forwarding_and_ignores_non_code(self):
        changed = dict(self.recovery_code)
        changed["app/src/main/java/com/freedom/adapters/social/momo/Forward.kt"] = (
            guard.mask_kotlin_non_code(
                'fun navigate() = accessibilityGateway.performGlobalAction(action)\n'
                '// unsafeNode.performAction(16)\n'
                'val example = "service.performGlobalAction(1)"\n'
            )
        )
        self.assertEqual(guard.android_ui_mutation_bypass_violations(changed), [])

    def test_unified_accessibility_entry_requires_single_forwarding_callback(self):
        valid = {
            "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt":
                "override fun onAccessibilityEvent(event: AccessibilityEvent?) {\n"
                "    accessibilityEventForwarder.accept(event)\n}\n"
        }
        self.assertEqual(guard.unified_accessibility_entry_violations(valid), [])

        bypass = dict(valid)
        bypass["app/src/main/java/com/freedom/accessibility/OtherService.kt"] = \
            "override fun onAccessibilityEvent(event: AccessibilityEvent?) { pipeline.process(event) }\n"
        violations = guard.unified_accessibility_entry_violations(bypass)
        self.assertTrue(any("declared exactly once" in item for item in violations))

        # The optional greeting hook consumes normalized events after the one service
        # callback. Its concrete production wiring must not become another callback.
        momo = "app/src/main/java/com/freedom/adapters/social/momo/"
        hook_path = momo + "shared/MomoAiPlatformOperations.kt"
        workflow_path = momo + "receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
        adapter_path = momo + "MomoSocialAdapter.kt"
        sources = {path: (ROOT / path).read_text(encoding="utf-8")
                   for path in (hook_path, workflow_path, adapter_path)}
        self.assertIn("fun consumeTaskAccessibilityEvidence(event: AccessibilityEventEnvelope)", sources[hook_path])
        self.assertIn("override fun consumeTaskAccessibilityEvidence(event: AccessibilityEventEnvelope) = handleSayHiRowTapClickEvidence(event)",
                      sources[workflow_path])
        self.assertIn("taskPlatformHooks()?.consumeTaskAccessibilityEvidence(event)\n        sessionComponents.sampleStore.recordAccessibilityEvent(event)",
                      sources[adapter_path])
        graph = dict(valid)
        graph.update({path: guard.mask_kotlin_non_code(source) for path, source in sources.items()})
        self.assertEqual(guard.unified_accessibility_entry_violations(graph), [])
        graph[workflow_path] = graph[workflow_path].replace(
            "override fun consumeTaskAccessibilityEvidence(", "override fun onAccessibilityEvent(", 1)
        self.assertTrue(any("declared exactly once" in issue
                            for issue in guard.unified_accessibility_entry_violations(graph)))


class BrowseReadOnlyAuthorityBoundaryTest(unittest.TestCase):
    """Browse protection preserved from 19ab986."""
    # AccountBrowseManualHandoffBoundaryTest#browseReadOnlyVerificationUsesEvidenceOnlyAndRetainsActionGate
    def test_browseReadOnlyVerificationUsesEvidenceOnlyAndRetainsActionGate(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        observation = workflow.split("private fun observeAccountBrowseRecoveryReadOnly() {", 1)[-1].split("private fun onCoalescedPageObservationRequested()", 1)[0]
        self.assertTrue(("socialBrowsePort.inspectFeed()" in observation))
        self.assertTrue(("accountBrowseRuntime.observeDynamicFeedFingerprintReadOnly(" in observation))
        self.assertTrue(("socialBrowsePort.inspectPopup() == null" in observation))
        self.assertTrue(("RecoveryTransactionState.ACTIVE" in observation))
        self.assertFalse(("if (handleMomoPopup()" in observation))
        self.assertFalse(("gesturePolicy.execute(" in observation))
        self.assertFalse(("performFeedScroll()" in observation))
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt").read_text(encoding="utf-8")
        dispatch = runtime.split("fun performStep() {", 1)[-1].split("fun resetSession(", 1)[0]
        self.assertTrue(("interactionPolicy.mayPerformAutomaticStep(" in dispatch))
        recovery = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt").read_text(encoding="utf-8")
        sampling = recovery.split("fun observeFingerprint(", 1)[-1].split("fun state()", 1)[0]
        self.assertTrue(("recoveryScheduler.begin(eventIdentity)" in sampling))


class FloatingMenuEntryBoundaryTest(unittest.TestCase):
    """Floating entry protection preserved from 19ab986."""
    # FloatingActionEntryPointBoundaryTest#globalNodeCollectionHasExactlyOneEntryInTheFloatingMenu
    def test_globalNodeCollectionHasExactlyOneEntryInTheFloatingMenu(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        menuFactory = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlayMenuViewFactory.kt").read_text(encoding="utf-8")
        actions = (ROOT / "app/src/main/java/com/freedom/adapters/android/MonitorActions.kt").read_text(encoding="utf-8")
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        home = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt").read_text(encoding="utf-8")
        records = (ROOT / "app/src/main/java/com/freedom/ui/logs/LogRecordsDialog.kt").read_text(encoding="utf-8")
        self.assertTrue(("icon = R.drawable.ic_floating_visualizer" in menuFactory))
        self.assertTrue(("requestNodeBounds(context)" in menuFactory))
        self.assertTrue(("requestNodeBounds = ::requestGlobalNodeLayoutBounds" in overlay))
        self.assertTrue(("ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS" in overlay))
        self.assertTrue(((len(overlay.split("ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS")) - 1) == 1), "Only the visualization callback may initiate global node collection")
        self.assertFalse(("MainActivity::class.java" in overlay))
        self.assertFalse(("ACTION_OPEN_NODE_VISUALIZER" in overlay))
        self.assertFalse((("节点可视化" in home) or ("onVisualizeNodes" in home)))
        self.assertFalse((("打开节点可视化" in records) or ("onVisualizeNodes" in records)))
        self.assertFalse(("ACTION_OPEN_NODE_VISUALIZER" in main))
        self.assertFalse((("showNodeInspector(" in main) or ("NodeInspectorDialog" in main)))
        self.assertTrue(("ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS" in actions))
        self.assertTrue(("ACTION_SHOW_GLOBAL_NODE_HIERARCHY" in actions))

    # FloatingActionEntryPointBoundaryTest#notificationPublishingIsUserManagedAndDoesNotGateRunStartup
    def test_notificationPublishingIsUserManagedAndDoesNotGateRunStartup(self):
        activity = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        config = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigPanel.kt").read_text(encoding="utf-8")
        toggle = activity.split("private fun toggleMonitoring()", 1)[-1].split("private fun showTargetEditor()", 1)[0]
        self.assertIn("private fun startMonitoringAfterPermissionChecks(", activity)
        start = activity.split("private fun startMonitoringAfterPermissionChecks(", 1)[1].split("@Suppress(\"DEPRECATION\")\n    override fun onRequestPermissionsResult", 1)[0]
        self.assertIn("runSessionCommands.requestStart()", start)
        self.assertIn("if (!isAccessibilityEnabled())", start)
        self.assertIn("if (!prepareRunStart(ocrPreflightAttempted)) return", start)
        self.assertNotIn("hasNotificationPermission()", toggle)
        self.assertNotIn("isNotificationEnabled()", toggle)
        self.assertTrue(("通知发布" in config))
        self.assertTrue(("isNotificationEnabled" in config))
        self.assertTrue(("requestNotificationPermission" in config))
        self.assertTrue(("startMonitoringAfterPermissionChecks()" in toggle))
        self.assertFalse(("hasNotificationPermission()" in start))
        self.assertFalse(("isNotificationEnabled()" in start))


class HistoricalArchitectureA03BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#readOnlyReadinessAndActualDispatchShareLiveEvaluationWithoutFalseRejectionLogs
    def test_readOnlyReadinessAndActualDispatchShareLiveEvaluationWithoutFalseRejectionLogs(self):
        source = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt").read_text(encoding="utf-8")
        readOnly = source.split("fun inspectRecoveryReadiness()", 1)[-1].split("private fun inspectAutonomousDispatchReadiness()", 1)[0]
        dispatch = source.split("private fun inspectAutonomousDispatchReadiness()", 1)[-1].split("private fun evaluateCurrentReadiness()", 1)[0]
        evaluation = source.split("private fun evaluateCurrentReadiness()", 1)[-1].split("private fun currentActiveWindowPackage()", 1)[0]
        self.assertTrue(("evaluateCurrentReadiness()" in readOnly))
        self.assertFalse(("emitReadinessRejection" in readOnly))
        self.assertTrue(("evaluateCurrentReadiness()" in dispatch))
        self.assertTrue(("emitReadinessRejection(" in dispatch))
        self.assertTrue(("targetAppReadinessController.evaluate(" in evaluation))
        self.assertTrue(("inspectPageReadiness(root, currentActivity, mode)" in evaluation))
        self.assertFalse(("emitReadinessRejection" in evaluation))

    # ArchitectureBoundaryTest#privateFollowUpRouteProofDoesNotAuthorizeUnboundDispatch
    def test_privateFollowUpRouteProofDoesNotAuthorizeUnboundDispatch(self):
        gateway = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt").read_text(encoding="utf-8")
        recovery = gateway.split("fun inspectRecoveryReadiness()", 1)[-1].split("private fun inspectAutonomousDispatchReadiness()", 1)[0]
        dispatch = gateway.split("private fun inspectAutonomousDispatchReadiness()", 1)[-1].split("private fun evaluateCurrentReadiness()", 1)[0]
        self.assertTrue(("observeChildPage = true" in recovery))
        self.assertFalse(("observeChildPage = true" in dispatch))
        adapter = (ROOT / ADAPTER).read_text(encoding="utf-8")
        proof = adapter.split("private fun inspectPrivateFollowUpOwnedPage(", 1)[-1].split("override fun beginPrivateFollowUp(", 1)[0]
        self.assertTrue(("interceptionSettingsPage(root, child)" in proof))
        self.assertTrue(("MomoAlbumArrivalInspector.isConfirmed" in proof))
        self.assertTrue(("accessibilityGateway.currentGestureWindow() == live" in proof))
        self.assertTrue(("observedOwnedChildPage = true" in proof))
        dispatchReadiness = adapter.split("fun inspectGesturePageReadiness(", 1)[-1].split("private val activeAlbumSelectorPermit", 1)[0]
        self.assertFalse(("observedOwnedChildPage" in dispatchReadiness))

    # ArchitectureBoundaryTest#privateFollowUpSurvivesTemporaryWriteVetoWithoutRemovingTheVeto
    def test_privateFollowUpSurvivesTemporaryWriteVetoWithoutRemovingTheVeto(self):
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt").read_text(encoding="utf-8")
        ownership = runtime.split("private fun ownsPrivateFollowUp(", 1)[-1].split("fun isPrivateFollowUpWriteBlocked()", 1)[0]
        self.assertTrue(("taskCoordinator?.isCurrent(it)" in ownership))
        self.assertFalse(("canPerformPrivateMessagesUiAction()" in ownership))
        begin = runtime.split("private fun startPrivateFollowUp(", 1)[-1].split("private fun privateFollowUpReturnedSnapshot(", 1)[0]
        self.assertTrue(("!ownsPrivateFollowUp(child) || !canPerformPrivateMessagesUiAction()" in begin))
        root = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        self.assertTrue(("aiReplyObservationRuntime.isPrivateFollowUpWriteBlocked()" in root))

    # ArchitectureBoundaryTest#greetingFilterIsNewAdmissionOnlyAndReusesIdentityObservation
    def test_greetingFilterIsNewAdmissionOnlyAndReusesIdentityObservation(self):
        adapter = (ROOT / WORKFLOW).read_text(encoding="utf-8")
        composition = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        processing = adapter.split("private fun processReceivedGreetingRows(", 1)[-1].split("private fun readSayHiFilterSettings(", 1)[0]
        profileReturn = processing.split("if (sayHiReadOnlyStage != SayHiReadOnlyStage.IDLE) return true", 1)[0]
        profile_return_code = mask_kotlin_non_code(profileReturn)
        finalDecision = profile_return_code.find("ConversationFilterPolicy.evaluate(settings, evidence)")
        self.assertTrue(0 <= profile_return_code.find("val resolvedContactId = sayHiSelectedContactIdentity") < finalDecision)
        self.assertTrue(0 <= profile_return_code.find("val priorSend = priorSendRecords.firstOrNull") < finalDecision)
        # The dispatch result now controls bounded relocation; it is no longer returned directly.
        row_dispatch = "dispatchSayHiReadOnlyRowTap(tree, row, target)"
        self.assertEqual(1, profile_return_code.count(row_dispatch))
        self.assertTrue(0 <= finalDecision < profile_return_code.find(row_dispatch))
        self.assertTrue(0 <= profile_return_code.find("if (!sayHiTraversalState.isDeferredRow(selected.rowKey))") < finalDecision)
        rejection = profileReturn.split("if (decision.result != ConversationFilterResult.ALLOW) {", 1)[-1].split("if (settings.hasEnabledConditions)", 1)[0]
        self.assertTrue(("markFilterSkipped" in rejection))
        self.assertTrue(("clearSayHiSelectedGreeting()" in rejection))
        self.assertTrue(("return true" in rejection))
        self.assertFalse(("deferSayHiRow(" in rejection))
        self.assertFalse(("markProcessedRow(" in rejection))
        self.assertFalse(("persistSayHiTraversalCheckpoint(" in rejection))
        self.assertNotIn(row_dispatch, mask_kotlin_non_code(rejection))
        newCandidates = processing.split("val unprocessedCandidates =", 1)[-1].split("val deferredRetryCandidates =", 1)[0]
        self.assertTrue(("passesSayHiListFilter" in newCandidates))
        recoveryCandidates = processing.split("val deferredRetryCandidates =", 1)[-1].split("val candidate =", 1)[0]
        self.assertTrue(("isDeferredRetryDue" in recoveryCandidates))
        self.assertFalse(("passesSayHiListFilter" in recoveryCandidates))
        processing_code = mask_kotlin_non_code(processing)
        self.assertTrue(0 <= processing_code.find("val pendingReturns =") < processing_code.find("val unprocessedCandidates ="))
        transaction = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoIdentityProfileTransaction.kt").read_text(encoding="utf-8")
        profile = adapter.split("internal fun inspectPendingSayHiAvatarProfile(", 1)[-1].split("internal fun returnFromSayHiIdentityProfile(", 1)[0]
        profile_code = mask_kotlin_non_code(profile)
        shared = transaction.split("fun advanceIdentityProfileCapture(", 1)[-1].split("fun isIdentityProfileActionWindow(", 1)[0]
        shared_code = mask_kotlin_non_code(shared)
        self.assertEqual(0, len(re.findall(r"\baccessibilityGateway\s*\.\s*inspectActiveWindow\s*\(", profile_code)))
        self.assertEqual(1, len(re.findall(r"\baccessibilityGateway\s*\.\s*inspectActiveWindow\s*\(", shared_code)))
        self.assertTrue(0 <= profile_code.find("advanceIdentityProfileCapture(") < profile_code.find("MomoConversationFilterEvidenceParser.fromProfile(tree)"))
        self.assertTrue(0 <= shared_code.find("val source = currentSourceEvidence()") < shared_code.find("onProfileObserved(tree)"))
        self.assertTrue(0 <= shared_code.find("onProfileObserved(tree)") < shared_code.find("executeIdentityProfileScroll("))
        self.assertTrue(("root.taskLaunchParametersRepository.read().conversationFilterSettings()" in composition))

    # ArchitectureBoundaryTest#presentationRefreshCannotWakeTheBusinessRuntime
    def test_presentationRefreshCannotWakeTheBusinessRuntime(self):
        root = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        actions = (ROOT / "app/src/main/java/com/freedom/adapters/android/MonitorActions.kt").read_text(encoding="utf-8")
        presenterWiring = root.split("val monitorLogPresenter by lazy", 1)[-1].split("val targetAppReadinessController", 1)[0]
        runtimeReceiver = service.split("private val refreshReceiver", 1)[-1].split("private val bootRecoveryReceiver", 1)[0]
        self.assertTrue(("ACTION_PRESENTATION_REFRESH = \"com.freedom.ACTION_PRESENTATION_REFRESH\"" in actions))
        self.assertTrue(("ACTION_REFRESH = \"com.freedom.ACTION_REFRESH\"" in actions))
        self.assertTrue(("Intent(MonitorActions.ACTION_PRESENTATION_REFRESH)" in presenterWiring))
        self.assertFalse(("Intent(MonitorActions.ACTION_REFRESH)" in presenterWiring))
        self.assertTrue(("MonitorOverlay.update(service)" in presenterWiring))
        self.assertTrue(("IntentFilter(MonitorActions.ACTION_REFRESH)" in service))
        self.assertFalse(("MonitorActions.ACTION_PRESENTATION_REFRESH" in service))
        actionGuard = runtimeReceiver.find("if (intent?.action != MonitorActions.ACTION_REFRESH) return")
        runtimeRefresh = runtimeReceiver.find("runSessionCoordinator.onExternalRefresh()")
        self.assertTrue(((actionGuard >= 0) and (runtimeRefresh > actionGuard)))
        self.assertTrue(("IntentFilter(MonitorActions.ACTION_REFRESH)" in main))
        self.assertTrue(("addAction(MonitorActions.ACTION_PRESENTATION_REFRESH)" in main))
        self.assertTrue(("sendBroadcast(Intent(MonitorActions.ACTION_REFRESH).setPackage(packageName))" in main))


class HistoricalAdapterA03BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#serviceIsOnlyTheAndroidEventCallbackForwarder
    def test_serviceIsOnlyTheAndroidEventCallbackForwarder(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt")
        activity = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt")
        pipeline = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt")
        forwarder = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventForwarder.kt")
        serviceText = service.read_text(encoding="utf-8")
        compositionRootText = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        activityText = activity.read_text(encoding="utf-8")
        pipelineText = pipeline.read_text(encoding="utf-8")
        self.assertTrue(("RunSessionCoordinator(" in compositionRootText), "Application composition root must own the runtime coordinator")
        self.assertTrue(("accessibilityEventForwarder.accept(event)" in serviceText), "Service must forward raw Android events to the Android entry adapter")
        self.assertFalse(("accessibilityEventPipeline.process(event, runMode)" in serviceText), "Service must not call the event pipeline directly")
        self.assertTrue(("AndroidAccessibilitySubscriptionPolicy.acceptsCallbackEvent" in forwarder.read_text(encoding="utf-8")), "The Android event entry must own callback filtering")
        pipelinePort = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AccessibilityEventPipelinePort.kt")
        self.assertTrue(("AccessibilityEventPipelinePort" in forwarder.read_text(encoding="utf-8")), "The Android event entry must depend on the named pipeline port")
        self.assertTrue((": AccessibilityEventPipelinePort" in pipelineText), "The Android pipeline must implement the named pipeline port")
        self.assertTrue(("pageObservationCoordinator?.signal(routedTargetEvent.type)" in pipelineText), "The Android pipeline must signal the shared page observation coordinator")
        self.assertTrue(("pipeline.process(event, runMode)" in forwarder.read_text(encoding="utf-8")), "The Android event entry must own pipeline forwarding")
        self.assertTrue(("fun process(event: AccessibilityEvent, runMode: RunMode)" in pipelinePort.read_text(encoding="utf-8")), "The pipeline port must expose normalized event processing")
        self.assertFalse(("AndroidAccessibilityEventNormalizer" in serviceText), "Service must not normalize Android events directly")
        self.assertFalse(("DefaultAccessibilityEventRoutePolicy" in serviceText) or ("shouldSuppressDuplicate" in serviceText), "Service must not apply event routing or log de-duplication directly")
        pipeline_code = mask_kotlin_non_code(pipelineText)
        self.assertTrue(0 <= pipeline_code.find("AndroidAccessibilityEventNormalizer.normalize(") < pipeline_code.find("routePolicy.route("),
                        "Android pipeline must normalize before routing; both calls must exist")
        self.assertTrue(("normalizedEvent.copy(pageGeneration = currentWindowGeneration())" in pipelineText), "AI Reply routing must stamp the current page generation before source classification")
        self.assertTrue(("unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.TargetApplication(normalizedEvent))" in pipelineText), "Android pipeline must dispatch target events exclusively through the unified entry")
        self.assertTrue(("eventForRouting.copy(inputOriginDecision = originDecision)" in pipelineText), "Android pipeline must attach the classified origin to global-touch events before dispatch")
        self.assertTrue(("unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.GlobalTouch(routedTouchEvent))" in pipelineText), "Android pipeline must own global-touch dispatch of the routed event")
        self.assertTrue(("private val unifiedAccessibilityEntry: UnifiedAccessibilityEntry," in pipelineText), "Unified business event entry must be a non-null mandatory constructor dependency")
        self.assertFalse(any(item in pipelineText for item in ["dispatchTargetApplicationEvent", "dispatchGlobalTouchEvent", "dispatchActivityTransition"]), "No legacy direct business dispatch callback may coexist with the unified entry")
        self.assertTrue(("routePolicy.route(" in pipelineText), "Android pipeline must own route policy decisions")
        self.assertTrue(("RunSessionCommandUseCase(" in compositionRootText), "Composition root must construct the application run-command use case")
        self.assertTrue(("runSessionCommands.requestStart(" in activityText) and ("runSessionCommands.requestStop()" in activityText), "Activity must submit commands through its injected application use case")
        self.assertFalse(("RunSessionCoordinator" in activityText), "Activity must not create a runtime coordinator")
        self.assertFalse(("accountBrowseWorkflow." in serviceText), "Service must not call the Android workflow directly")

    # ArchitectureBoundaryTest#floatingLogIsOptionalAndOverlayPermissionIsOnlyRequestedFromItsManualSwitch
    def test_floatingLogIsOptionalAndOverlayPermissionIsOnlyRequestedFromItsManualSwitch(self):
        mainActivity = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        configPanel = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigPanel.kt").read_text(encoding="utf-8")
        monitorStore = (ROOT / "app/src/main/java/com/freedom/data/MonitorStore.kt").read_text(encoding="utf-8")
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        toggleStart = mainActivity.find("private fun toggleMonitoring()")
        toggleEnd = mainActivity.find("private fun showTargetEditor()", toggleStart)
        self.assertTrue(toggleStart >= 0 and toggleEnd > toggleStart, "Monitoring start/stop handler must exist")
        toggleSource = mainActivity[toggleStart:toggleEnd]
        self.assertTrue(("isAccessibilityEnabled()" in toggleSource), "Monitoring must keep the accessibility authorization check")
        self.assertFalse(("canDrawOverlays" in toggleSource), "Monitoring must not require SYSTEM_ALERT_WINDOW")
        self.assertTrue(("getBoolean(KEY_FLOATING_LOG, false)" in monitorStore), "Floating-log preference must default to off")
        self.assertTrue(("if (enabled && !Settings.canDrawOverlays(activity))" in configPanel), "Floating-log switch must request overlay access only when manually enabled")
        self.assertTrue(("repository.setFloatingLogEnabled(enabled)" in configPanel), "Floating-log switch must persist its own enabled state")
        self.assertFalse(("悬浮窗权限设置" in mainActivity), "Permission settings must not expose a separate overlay permission row")
        self.assertFalse(("if (!Settings.canDrawOverlays(this))" in service), "Accessibility event monitoring must not stop when overlay permission is absent")

    # ArchitectureBoundaryTest#independentEntryKeepsObservingAndFilteredWindowMetadataNeverDispatchesBusiness
    def test_independentEntryKeepsObservingAndFilteredWindowMetadataNeverDispatchesBusiness(self):
        root = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        forwarder = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventForwarder.kt").read_text(encoding="utf-8")
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        filtered = forwarder.split("if (!accepted) {", 1)[-1].split("if (isGlobalTouch) onLog(\"全局触摸链路[SERVICE_ACCEPTED]", 1)[0]
        self.assertTrue(("if (isWindowEvent && isRunRequested() && !eventPackage.isNullOrBlank())" in filtered))
        self.assertTrue(("onFilteredWindowObservation(eventPackage)" in filtered))
        self.assertTrue(("return" in filtered))
        self.assertFalse(("pipeline.process" in filtered))
        self.assertTrue(("onFilteredWindowObservation = { sourcePackage ->" in service))
        self.assertTrue(("if (sourcePackage != packageName) dependencies.requestIndependentPageObservation()" in service))
        self.assertTrue(("entryPageRetry.update(shouldRetry, keepObserving = true)" in root))
        self.assertTrue(("routeIndependentPageTask(mode, targetTask, generation)" in root))
        self.assertTrue(("pageObservationCoordinator.matchFingerprint(fingerprint)" in root))
        self.assertTrue(("registerEntryPageRoutes(monitorRepository::targetPackage)" in root))
        self.assertTrue(("scheduleReadOnlyObservation = pageObservationCoordinator::scheduleReadOnlyObservation" in root))
        self.assertFalse(("UnifiedPageObservationBus(" in root))
        self.assertFalse(("pageObservationSnapshotSource =" in root))
        request = root.split("fun requestIndependentPageObservation()", 1)[-1].split("val activityEvidenceReader", 1)[0]
        self.assertTrue(("if (runSessionCoordinator.isPageObservationAllowed()) entryPageObservation.requestSnapshot()" in request))
        self.assertFalse(("routePageTask(" in request))


class RunAuthorizationPersistenceBoundaryTest(unittest.TestCase):
    def test_start_and_stop_use_durable_commit_result_and_fail_closed_dispatch(self):
        root = ROOT
        store = (root / "app/src/main/java/com/freedom/data/MonitorStore.kt").read_text(encoding="utf-8")
        command = (root / "app/src/main/java/com/freedom/application/runtime/RunSessionCommandUseCase.kt").read_text(encoding="utf-8")
        coordinator = (root / "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt").read_text(encoding="utf-8")
        activity = (root / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("store.edit().putBoolean(KEY_RUNNING, running).remove(LEGACY_ACTIVE_RUN_MODE).commit()", store)
        self.assertIn("if (!committed)", store)
        self.assertIn("if (!runStateStartupReady || !restoredRunReady || runStartTransactionPending || runStopFailClosed)", store)
        self.assertIn("if (!running) runStopFailClosed = true", store)
        self.assertIn("runStartTransactionPending = true", store)
        self.assertIn("runStartTransactionPending = false", store)
        self.assertIn("return state.setRunRequested(true)", command)
        self.assertIn("if (!persisted)", command)
        self.assertIn("旧磁盘授权可能在重启时恢复", command)
        stop = coordinator.split("fun stop(reason: String)", 1)[1].split("fun synchronizeRunRequest()", 1)[0]
        self.assertIn("if (!persisted)", stop)
        self.assertLess(stop.index("state.setRunRequested(false)"), stop.index("stopPageRuntime(reason"))
        self.assertIn('Thread({', activity)
        self.assertIn('}, "Freedom-RunAuthorization")', activity)
        self.assertIn("runSessionCommands.requestStart()", activity)
        self.assertIn("expectedTargetPackage = monitorRepository.targetPackage()", activity)
        self.assertIn("monitorRepository.targetPackage() != expectedTargetPackage", activity)
        self.assertIn("if (runAuthorizationWorker != null)", activity)
        self.assertIn("private fun completeAuthorizedRunStart(targetIntent: Intent)", activity)

    def test_stop_revocation_record_precedes_preference_and_survives_startup(self):
        store = (ROOT / "app/src/main/java/com/freedom/data/MonitorStore.kt").read_text(encoding="utf-8")
        recovery = store.split("internal fun persistedRunRequest(", 1)[1].split("private fun stopRevocationFence(", 1)[0]
        self.assertIn("!runStopFailClosed && runCatching", recovery)
        self.assertIn("stopRevocationFence(context).allowsRestore", recovery)
        self.assertIn(".getOrDefault(false)", recovery)
        readiness = store.split("internal fun completeRunStateStartup(", 1)[1].split("fun setRunning(", 1)[0]
        self.assertIn("restoredRunReady = !rawRequested || (persisted && resumedRunReady)", readiness)
        self.assertNotIn("runStopFailClosed = false", readiness)
        transaction = store.split("fun setRunning(", 1)[1].split("fun isKeepAliveEnabled(", 1)[0]
        self.assertLess(transaction.index("if (!running) runStopFailClosed = true"),
                        transaction.index("stopRevocationFence(context).recordStop()"))
        self.assertLess(transaction.index("stopRevocationFence(context).recordStop()"),
                        transaction.index("store.edit().putBoolean(KEY_RUNNING, running).remove(LEGACY_ACTIVE_RUN_MODE).commit()"))
        self.assertLess(transaction.index('beginRun(mode = "PAGE_OBSERVATION")'),
                        transaction.index("clearForExplicitStart()"))
        self.assertLess(transaction.index("clearForExplicitStart()"),
                        transaction.index("runStopFailClosed = false"))
        self.assertIn("return committed || (!running && stopRevocationRecorded)", transaction)
        self.assertEqual(1, transaction.count("runStopFailClosed = false"))

    def test_diagnostics_recovery_is_the_only_startup_gate_for_persisted_intent(self):
        root = ROOT
        manager = (root / "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt").read_text(encoding="utf-8")
        repository = (root / "app/src/main/java/com/freedom/data/MonitorStoreRepository.kt").read_text(encoding="utf-8")
        service = (root / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        self.assertIn("writer.execute {", manager)
        self.assertIn("recoverPreviousRunIfNeeded()", manager)
        self.assertIn("MonitorStore.persistedRunRequest(appContext)", manager)
        self.assertIn("MonitorStore.completeRunStateStartup(", manager)
        self.assertIn("override fun whenInitialized(onComplete: (Boolean) -> Unit)", manager)
        self.assertNotIn("@Synchronized\n    fun recoverPreviousRunIfNeeded()", manager)
        begin = manager.split("fun beginRun(mode: String", 1)[1].split("/** Records a redacted free-text log", 1)[0]
        self.assertIn("synchronized(runLifecycleLock)", begin)
        self.assertLess(begin.index("writeMarker("), begin.index("synchronized(this) {\n            check(activeRun == null"))
        self.assertIn("if (!stillRequested && activeRun != null)", manager)
        init = repository.split("init {", 1)[1].split("override fun targetPackage()", 1)[0]
        self.assertIn("RunDiagnosticsManager.get(appContext)", init)
        self.assertNotIn("recoverPreviousRunIfNeeded", init)
        self.assertIn("diagnostics.whenInitialized { initialized ->", service)
        self.assertIn("runSessionCoordinator.onExternalRefresh()", service)
