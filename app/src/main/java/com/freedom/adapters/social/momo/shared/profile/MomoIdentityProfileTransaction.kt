package com.freedom.adapters.social.momo.shared.profile

import android.os.SystemClock
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.adapters.accessibility.android.AndroidDialogWindowObservation
import com.freedom.adapters.accessibility.android.AndroidTargetWindowRoot
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController
import com.freedom.adapters.social.momo.MomoWindowPageFingerprint
import com.freedom.adapters.social.momo.shared.popup.MomoPopupInspector
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.GlobalActionEvidence
import com.freedom.core.accessibility.api.NavigationTransactionPolicy
import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureTerminalReceipt
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import java.util.concurrent.atomic.AtomicBoolean
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.TreeInspectionRequest
import com.freedom.core.accessibility.api.AccessibilityGateway
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityParser
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityStatus
import com.freedom.core.accessibility.gesture.toGestureCoordinateContext
import com.freedom.core.runtime.TaskLease
import com.freedom.gesture.api.GestureApi
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit

internal enum class ProfileSourceEvidence { NONE, LIST, CHAT }

internal class MomoIdentityProfileTransaction(
    private val accessibilityGateway: AccessibilityGateway,
    private val gesturePolicy: GestureApi,
    private val targetPackage: String,
    private val onLog: (String) -> Unit,
    private val diagnostics: RunDiagnosticsPort,
    private val rootAccess: AndroidActiveWindowRootAccess,
    private val popupInspector: MomoPopupInspector,
    private val pageNavigation: MomoNavigationController,
    private val latestDialogWindowObservation: () -> AndroidDialogWindowObservation?,
    private val activityClass: () -> String,
    private val ownsAi: () -> Boolean,
    private val touchActive: () -> Boolean,
    private val currentVisit: () -> MomoProfileCapture.PersonalVisit?,
    private val observePersonalPage: () -> NearbyObservation?,
    private val observePersonalRoot: (AccessibilityNodeInfo, WindowRef) -> NearbyObservation?,
    private val submitPersonalVisitAction: (NearbyAction, () -> Boolean, () -> Boolean, (ActionDispatchFact) -> Unit) -> Unit,
    private val maxBackAttempts: Int,
    private val personalVisitTerminalTimeoutMs: Long,
    private val captureLease: () -> TaskLease?,
    private val ownsBound: (TaskLease?) -> Boolean,
    private val currentSourceEvidence: () -> ProfileSourceEvidence,
    private val pageTimeoutMs: Long,
    private val scrollSettleMs: Long,
    private val scrollDurationMs: Long,
    private val maxReadAttempts: Int
) {
    /** Read-only result of the current visit; no contact resolution or navigation ownership. */
    sealed class IdentityProfileReadStep {
        object Waiting : IdentityProfileReadStep()
        data class SourcePage(val source: ProfileSourceEvidence) : IdentityProfileReadStep()
        data class Finished(val readout: MomoPlatformIdentityReadout) : IdentityProfileReadStep()
    }

    /**
     * The sole ID collection executor for both profile visitors. The caller supplies only
     * its existing scan budget, visit guards, optional metadata observer and stage callbacks.
     * No cached tree, viewport, candidate ID or action is shared across visits.
     */
    fun advanceIdentityProfileCapture(
        capture: MomoProfileCapture,
        taskId: String,
        ageMs: Long,
        scan: TreeInspectionRequest,
        finishUnavailableScan: Boolean,
        commandPrefix: String,
        description: String,
        isReadCurrent: () -> Boolean,
        isScrollCurrent: () -> Boolean,
        onProfileObserved: (AccessibilityTreeSnapshot) -> Unit = {},
        onScrollReserved: () -> Unit,
        onScrollSettled: () -> Unit
    ): IdentityProfileReadStep {
        val waiting = IdentityProfileReadStep.Waiting
        if (!isReadCurrent() || capture.profileReadCompleted || capture.profileBackInFlight ||
            capture.profileScrollInFlight ||
            capture.isProfileScrollSettling(System.currentTimeMillis(), scrollSettleMs)
        ) return waiting
        fun unavailable(reason: String): IdentityProfileReadStep {
            onLog("IDENTITY_PROFILE_READ task=$taskId;reason=$reason;result=RETRYABLE;rawId=false")
            return IdentityProfileReadStep.Finished(
                MomoPlatformIdentityReadout(null, MomoPlatformIdentityStatus.MISSING, 0, reason)
            )
        }
        val tree = accessibilityGateway.inspectActiveWindow(scan)
        if (!isReadCurrent()) return waiting
        if (tree == null || tree.window.packageName != targetPackage ||
            tree.window.windowId < 0 || !accessibilityGateway.isWindowCurrent(tree.window)
        ) {
            if (finishUnavailableScan && !capture.profileScrollOutcomeUnknown && ageMs >= pageTimeoutMs)
                return unavailable("PROFILE_SNAPSHOT_UNAVAILABLE")
            return waiting
        }
        if (finishUnavailableScan) capture.profileReadAttempts++
        if (tree.truncated || tree.walkTruncated || tree.depthTruncated || tree.timeBudgetExceeded ||
            tree.stopReason != null
        ) {
            if (finishUnavailableScan && !capture.profileScrollOutcomeUnknown &&
                capture.profileReadAttempts >= maxReadAttempts
            ) return unavailable(if (capture.profileScrollAttempted)
                "PROFILE_TREE_INCOMPLETE_AFTER_SCROLL" else "PROFILE_TREE_INCOMPLETE")
            return waiting
        }
        val source = currentSourceEvidence()
        if (source != ProfileSourceEvidence.NONE) {
            if (!isReadCurrent() || !accessibilityGateway.isWindowCurrent(tree.window)) return waiting
            return IdentityProfileReadStep.SourcePage(source)
        }
        if (!hasCurrentPersonalProfileStructure(tree)) return waiting
        if (!isReadCurrent()) return waiting
        onProfileObserved(tree)
        if (!isReadCurrent() || !accessibilityGateway.isWindowCurrent(tree.window)) return waiting
        val (readout, readDecision) = capture.readVerifiedProfile(tree.nodes)
        fun finishVerified(result: MomoPlatformIdentityReadout): IdentityProfileReadStep {
            // Bind the visit to the actual freshly observed profile and original
            // task lease, not to a cached ID or the first window of navigation.
            val lease = captureLease() ?: return waiting
            if (lease.taskId != taskId || !isReadCurrent() ||
                accessibilityGateway.currentGestureWindow() != tree.window ||
                !capture.beginPersonalVisit(tree.window, lease, SystemClock::uptimeMillis)) return waiting
            return IdentityProfileReadStep.Finished(result)
        }
        when (readDecision) {
            MomoProfileCapture.ReadDecision.UNIQUE_ID ->
                return finishVerified(readout)
            MomoProfileCapture.ReadDecision.FINAL_UNVERIFIED -> {
                onLog("IDENTITY_PROFILE_READ task=$taskId;status=${readout.status};" +
                    "scrollUnknown=${capture.profileScrollOutcomeUnknown};rawId=false;nextAction=VERIFY_ORIGINAL_RETURN")
                return finishVerified(readout)
            }
            MomoProfileCapture.ReadDecision.NEED_SCROLL -> Unit
        }

        // The same one-swipe budget and deferred gate own both callers. Read success
        // never depends on scroll readiness. A gesture not submitted consumes no attempt.
        if (!capture.mayAttemptProfileScroll(tree.window, SystemClock.uptimeMillis())) return waiting
        if (!isReadCurrent() || !isIdentityProfileActionWindow(tree)) return waiting
        val metrics = accessibilityGateway.displayMetrics()
        val decision = MomoProfileScrollPolicy.resolveIdentityViewport(
            nodes = tree.nodes, displayWidth = metrics.widthPixels, displayHeight = metrics.heightPixels
        )
        val viewport = decision.viewport
        if (viewport == null) {
            onLog("IDENTITY_PROFILE_SCROLL task=$taskId;reason=${decision.reason};" +
                "candidates=${decision.candidateCount};viewportUnavailable=true")
            if (ageMs < pageTimeoutMs) return waiting
            // Preserve explicit ambiguity; a missing viewport cannot invent a successful read.
            return finishVerified(readout.copy(
                source = "PROFILE_SCROLL_VIEWPORT_UNAVAILABLE:${decision.reason}"))
        }
        if (!isReadCurrent() || !accessibilityGateway.isWindowCurrent(tree.window)) return waiting
        val executionContext = gesturePolicy.captureContext(
            tree.window, metrics.toGestureCoordinateContext()
        ) ?: return waiting
        if (!isReadCurrent() || !ownsBound(executionContext.taskLease) ||
            !accessibilityGateway.isWindowCurrent(tree.window)
        ) return waiting
        val request = GestureIntentRequest(
            id = "$commandPrefix-${System.nanoTime()}",
            intent = GestureIntent.VerticalSwipe(
                viewport = viewport, direction = VerticalSwipeDirection.UP,
                durationMs = scrollDurationMs
            ),
            description = description,
            executionContext = executionContext
        )
        if (!capture.reserveProfileScroll(request.id, tree.window, SystemClock.uptimeMillis())) return waiting
        onScrollReserved()
        onLog("IDENTITY_PROFILE_SCROLL task=$taskId;fingerprint=${decision.reason};" +
            "candidates=${decision.candidateCount};targetPath=${decision.targetPath ?: "none"};" +
            "bounds=${viewport.left},${viewport.top},${viewport.right},${viewport.bottom};direction=UP;count=1")
        executeIdentityProfileScroll(taskId, request, capture, isScrollCurrent, onScrollSettled)
        return waiting
    }

    /** A profile action uses current shared structural evidence, not a self-proving ID result. */
    fun isIdentityProfileActionWindow(tree: AccessibilityTreeSnapshot): Boolean {
        if (!hasCurrentPersonalProfileStructure(tree)) return false
        if (currentSourceEvidence() != ProfileSourceEvidence.NONE) return false
        return accessibilityGateway.isWindowCurrent(tree.window)
    }

    fun hasCurrentPersonalProfileStructure(tree: AccessibilityTreeSnapshot): Boolean {
        if (tree.truncated || tree.window.packageName != targetPackage ||
            tree.window.windowId < 0 || !accessibilityGateway.isWindowCurrent(tree.window)
        ) return false
        val metrics = accessibilityGateway.displayMetrics()
        val display = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels)
        return MomoPersonalProfileProjection.projectIdentityProfile(display, tree) != null &&
            accessibilityGateway.isWindowCurrent(tree.window)
    }

    fun isProfileSurfacePresent(): Boolean {
        val tree = runCatching {
            accessibilityGateway.inspectActiveWindow(
                TreeInspectionRequest(maxNodes = 1_200, maxDepth = 48, maxDurationMs = 800L,
                    textCapture = NodeTextCapture.EPHEMERAL)
            )
        }.getOrNull() ?: return false
        return isIdentityProfileActionWindow(tree)
    }

    /** Both callers retire the same exact request as UNKNOWN, never as a completed swipe. */
    fun retireIdentityProfileScroll(
        capture: MomoProfileCapture, taskId: String, onRetired: () -> Unit
    ) {
        val retired = capture.retireProfileScroll(System.currentTimeMillis()) ?: return
        onRetired()
        runCatching { gesturePolicy.cancelActive(retired.requestId, "profile_scroll_callback_timeout") }
        recordIdentityProfileScrollResult(taskId, retired.requestId,
            ProfileScrollOutcome.UNKNOWN, "CALLBACK_TIMEOUT", windowId = retired.window.windowId)
    }

    /**
     * Both identity owners submit exactly one semantic swipe through the existing GestureApi.
     * Terminal callback wins over synchronous submission; request ownership also invalidates
     * late callbacks after a timeout, stop or task replacement. No tree, bounds or command
     * is retained for retry. The next observation must rebuild all of them.
     */
    fun executeIdentityProfileScroll(
        taskId: String,
        request: GestureIntentRequest,
        capture: MomoProfileCapture,
        isVisitCurrent: () -> Boolean,
        onSettled: () -> Unit
    ) {
        executeIdentityGesture(request, isCurrent = {
            isVisitCurrent() && capture.profileScrollRequestId == request.id
        }) { outcome, reason, dispatched, _ ->
            if (!isVisitCurrent() || !capture.settleProfileScroll(
                    request.id, outcome, System.currentTimeMillis(), SystemClock.uptimeMillis()
                )
            ) return@executeIdentityGesture
            if (isVisitCurrent()) onSettled()
            val context = request.executionContext
            val window = context.targetWindow
            recordIdentityProfileScrollResult(taskId, request.id, outcome, reason,
                context.runGeneration, window.windowId, window, dispatched)
        }
    }

    /** One terminal settlement for identity navigation; unknown execution is never replay permission. */
    fun executeIdentityGesture(
        request: GestureIntentRequest,
        isCurrent: () -> Boolean,
        onOutcome: (ProfileScrollOutcome, String, Boolean, Boolean) -> Unit
    ) {
        val terminal = java.util.concurrent.atomic.AtomicBoolean(false)
        val dispatchObserved = java.util.concurrent.atomic.AtomicBoolean(false)
        val context = request.executionContext
        val window = context.targetWindow
        fun finish(outcome: ProfileScrollOutcome, reason: String, deferred: Boolean = false) {
            if (!isCurrent() || !terminal.compareAndSet(false, true) || !isCurrent()) return
            onOutcome(outcome, reason, dispatchObserved.get(), deferred)
        }
        val submission = runCatching {
            gesturePolicy.execute(request, object : GestureExecutionListener {
                override fun isDispatchTargetCurrent(commandId: String): Boolean =
                    commandId == request.id && !terminal.get() && isCurrent() &&
                        accessibilityGateway.isWindowCurrent(window) &&
                        ownsBound(context.taskLease)

                override fun onDispatched(commandId: String, dispatchedAtUptimeMs: Long) {
                    if (commandId == request.id) dispatchObserved.set(true)
                }

                override fun onResult(result: com.freedom.core.accessibility.gesture.GestureExecutionResult) {
                    if (result.commandId != request.id) return
                    finish(MomoProfileDeferredRetryGate.classifyResult(result.status),
                        result.reason.ifBlank { result.status.name }, result.status == GestureExecutionStatus.DEFERRED)
                }
            })
        }.getOrElse {
            finish(ProfileScrollOutcome.UNKNOWN, "EXECUTION_EXCEPTION:${it.javaClass.simpleName}")
            return
        }
        MomoProfileDeferredRetryGate.classifySubmission(submission, dispatchObserved.get())?.let {
            finish(it, "SUBMISSION_${submission.name}", submission == GestureSubmission.DEFERRED_NOT_READY)
        }
    }

    fun recordIdentityAvatarResult(
        taskId: String,
        request: GestureIntentRequest,
        outcome: ProfileScrollOutcome,
        reason: String,
        dispatched: Boolean
    ) {
        val context = request.executionContext
        val window = context.targetWindow
        runCatching {
            diagnostics.recordInput(RunDiagnosticInput(
                eventType = "IDENTITY_AVATAR_RESULT",
                category = RunLogCategory.TASK,
                level = if (outcome == ProfileScrollOutcome.COMPLETED) RunLogLevel.INFO else RunLogLevel.WARN,
                component = "MomoSocialAdapter",
                taskId = taskId, actionId = request.id,
                requestGeneration = context.runGeneration, windowId = window.windowId,
                pageGeneration = window.generation, packageName = window.packageName,
                activityClass = window.activityClass, previousState = "AVATAR_TAP_PENDING",
                currentState = if (outcome == ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED)
                    "AVATAR_RETRY_WAITING" else "WAITING_PROFILE",
                reason = reason.take(160), result = outcome.name,
                message = "reacquire=true;dispatchObserved=$dispatched"
            ))
        }
    }

    /** Original request evidence only; a timeout must not substitute a later window's generation. */
    fun recordIdentityProfileScrollResult(
        taskId: String,
        actionId: String?,
        outcome: ProfileScrollOutcome,
        reason: String,
        runGeneration: Long? = null,
        windowId: Int? = null,
        window: WindowRef? = null,
        dispatchObserved: Boolean? = null
    ) {
        val next = when (outcome) {
            ProfileScrollOutcome.COMPLETED -> "FRESH_PROFILE_READ"
            ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED -> "FRESH_PROFILE_RELOCATE_AFTER_BACKOFF"
            ProfileScrollOutcome.UNKNOWN -> "FRESH_PROFILE_READ_NO_REPLAY"
        }
        onLog("PROFILE_SCROLL_RESULT task=$taskId;actionId=$actionId;outcome=${outcome.name};reason=$reason;next=$next")
        runCatching {
            diagnostics.recordInput(RunDiagnosticInput(
                eventType = "IDENTITY_PROFILE_SCROLL_RESULT",
                category = RunLogCategory.TASK,
                level = if (outcome == ProfileScrollOutcome.COMPLETED) RunLogLevel.INFO else RunLogLevel.WARN,
                component = "MomoSocialAdapter",
                taskId = taskId, actionId = actionId,
                requestGeneration = runGeneration, windowId = windowId,
                pageGeneration = window?.generation, packageName = window?.packageName,
                activityClass = window?.activityClass, previousState = "PROFILE_SCROLL_PENDING",
                currentState = "WAITING_PROFILE", reason = reason.take(160),
                result = outcome.name, message = "next=$next;reacquire=true;dispatchObserved=${dispatchObserved ?: "UNKNOWN"}"
            ))
        }
    }

    /** Navigation return is a separate observation from profile ID and business completion. */
    fun recordIdentityProfileReturn(
        taskId: String, anchorKey: String, window: WindowRef,
        verification: MomoIdentityVerificationResult, reason: String, next: String
    ) {
        runCatching {
            diagnostics.recordInput(RunDiagnosticInput(
                eventType = "IDENTITY_PROFILE_RETURN_VERIFIED",
                category = RunLogCategory.TASK,
                level = RunLogLevel.INFO,
                component = "MomoSocialAdapter",
                taskId = taskId,
                windowId = window.windowId,
                packageName = window.packageName,
                activityClass = window.activityClass,
                pageGeneration = window.generation,
                previousState = "PROFILE_RETURN_PENDING",
                currentState = "ORIGINAL_SOURCE_VERIFIED",
                reason = reason,
                result = verification.name,
                message = "anchorHash=${anchorKey.take(12)};navigationVerified=true;next=$next;businessCompletion=false"
            ))
        }
    }


    data class ProfileBackInspection(
        val window: WindowRef,
        val dialogHPresent: Boolean,
        val dialogHWindowId: Int,
        val profileIdVerified: Boolean
    )

    /**
     * Confirms the shared Momo chat-detail fingerprint from one fresh active-window tree.
     * Received-greetings and private-message detail pages use the same three UI anchors:
     * chat_user_name, message_ed_msgeditor, and message_btn_openemotes. Activity name,
     * message cards, avatars, and recycler contents are not page prerequisites.
     */
    fun advanceAiPersonalVisit(
        capture: MomoProfileCapture,
        ownerCurrent: () -> Boolean,
        onBackAccepted: () -> Unit
    ): Boolean {
        val visit = capture.personalVisit ?: return false
        if (touchActive()) visit.invalidateNavigation()
        if (!capture.profileReadCompleted || capture.profileScrollInFlight || capture.profileBackInFlight) return true
        fun current() = ownerCurrent() && capture.personalVisit === visit && currentVisit() === visit
        if (!current()) return true
        fun finish(action: NearbyAction, fact: ActionDispatchFact) {
            if (!current() || !visit.settle(action, fact)) return
            if (action.kind == NearbyActionKind.BACK) {
                if (fact == ActionDispatchFact.NOT_DISPATCHED) capture.profileBackRetryGate.invalidateSamples()
                else {
                    capture.recordProfileBackSubmission(action.window.windowId, false, -1,
                        maxBackAttempts, SystemClock.uptimeMillis())
                    onBackAccepted()
                }
            }
            if (fact == ActionDispatchFact.UNKNOWN || action.kind != NearbyActionKind.DYNAMIC_SCROLL) {
                runCatching {
                    diagnostics.recordInput(RunDiagnosticInput(
                        eventType = "PERSONAL_VISIT_ACTION_RECEIPT",
                        level = if (fact == ActionDispatchFact.UNKNOWN) RunLogLevel.WARN else RunLogLevel.INFO,
                        category = RunLogCategory.NAVIGATION, component = "MomoSocialAdapter",
                        taskId = visit.lease.taskId, requestGeneration = action.run, actionId = action.id,
                        packageName = action.window.packageName, activityClass = action.window.activityClass,
                        windowId = action.window.windowId, pageGeneration = action.window.generation,
                        result = fact.name, reason = action.kind.name,
                        message = "dynamicExit=${action.dynamicExitReason?.name ?: "NONE"};destinationPending=true"
                    ))
                }
            }
        }
        visit.pending?.let { pending ->
            if (SystemClock.uptimeMillis() - pending.reservedAt >= personalVisitTerminalTimeoutMs) {
                finish(pending.action, ActionDispatchFact.UNKNOWN)
                runCatching { gesturePolicy.cancelActive(pending.action.id, "personal_visit_callback_timeout") }
            }
            return true
        }
        fun mayWrite() = current() && ownsAi() &&
            ownsBound(visit.lease) && !touchActive()
        val snapshot = observePersonalPage()
        if (snapshot == null || !visit.owns(snapshot, captureLease()) || !mayWrite()) {
            visit.resetScrollProof()
            capture.profileBackRetryGate.invalidateSamples()
            return true
        }
        val action = when (val step = visit.plan(snapshot, captureLease()) {
            "personal-visit-${java.util.UUID.randomUUID()}"
        }) {
            PersonalDynamicVisit.Step.Waiting, PersonalDynamicVisit.Step.Advanced -> return true
            is PersonalDynamicVisit.Step.Blocked -> {
                onLog("PERSONAL_VISIT_WAIT task=${visit.lease.taskId};reason=${step.reason};retryable=true")
                return true
            }
            is PersonalDynamicVisit.Step.Dispatch -> step.action
        }
        val inspection = if (action.kind == NearbyActionKind.BACK) {
            val checked = inspectProfileReturnSource(action) ?: return true
            if (checked.dialogHPresent || checked.window != action.window) return true
            val sourceKey = MomoWindowPageFingerprint.windowIdentity(checked.window, targetPackage,
                if (snapshot.page is NearbyPage.Dynamic) "PROFILE_DYNAMIC_BACK" else "PROFILE_BACK")
            val forwardFromDialog = capture.profileBackDialogWindowId >= 0 &&
                rootAccess.isTargetWindowPresent(capture.profileBackDialogWindowId) == false
            if (!capture.profileBackRetryGate.maySubmitProfileBack(
                    sourceKey, SystemClock.uptimeMillis(), capture.backAttempts, maxBackAttempts,
                    checked.window.windowId == capture.profileBackWindowId, forwardFromDialog
                )) return true
            checked
        } else null
        if (!mayWrite() || accessibilityGateway.currentGestureWindow() != action.window ||
            !visit.reserve(action, SystemClock.uptimeMillis())) return true
        fun pendingCurrent() = current() && visit.pending?.action == action
        submitPersonalVisitAction(action, ::pendingCurrent, {
            pendingCurrent() && mayWrite() &&
                observePersonalPage()?.let { visit.permits(it, action.id, captureLease()) } == true &&
                (inspection == null || inspectProfileReturnSource(action) == inspection)
        }) { fact -> finish(action, fact) }
        return true
    }

    /** Inspect the actual profile and popup windows, without spending a retry or dispatching. */
    fun inspectProfileReturnSource(expectedAction: NearbyAction? = null): ProfileBackInspection? {
        val dialogObservation = latestDialogWindowObservation()
        val inspection = rootAccess.withTargetWindowRoots { windows ->
            if (windows.isEmpty()) return@withTargetWindowRoots null
            val active = windows.firstOrNull { it.active }
                ?: windows.firstOrNull { it.focused }
                ?: return@withTargetWindowRoots null
            if (active.window.packageName != targetPackage || active.window.windowId < 0)
                return@withTargetWindowRoots null
            val profileTree = accessibilityGateway.inspectActiveWindow(
                TreeInspectionRequest(maxNodes = 1_800, maxDepth = 48, maxDurationMs = 1_000L,
                    textCapture = NodeTextCapture.EPHEMERAL)
            ) ?: return@withTargetWindowRoots null
            val dynamicReturn = expectedAction?.let { it.dynamicExitReason != null || it.dynamicBottom } == true
            if (dynamicReturn) {
                if (profileTree.window != active.window || profileTree.truncated || profileTree.walkTruncated ||
                    profileTree.depthTruncated || profileTree.timeBudgetExceeded || profileTree.stopReason != null ||
                    observePersonalRoot(active.root, active.window)?.let(requireNotNull(expectedAction)::matches) != true
                ) return@withTargetWindowRoots null
            } else if (profileTree.window != active.window || !isIdentityProfileActionWindow(profileTree)) {
                onLog("资料页 BACK 拒绝[PROFILE_SOURCE_UNVERIFIED]：当前资料页或窗口证据不足")
                return@withTargetWindowRoots null
            }
            // Use current evidence, never an ID cached before the dynamic visit.
            val profileIdVerified = !dynamicReturn && MomoPlatformIdentityParser.parse(profileTree.nodes)
                .status == MomoPlatformIdentityStatus.CONFIRMED

            val dialogRoot = dialogObservation?.let { observation ->
                windows.firstOrNull { it.window.windowId == observation.windowId }
            }
            if (dialogObservation != null && dialogRoot == null) {
                val dialogWindowPresent = rootAccess.isTargetWindowPresent(dialogObservation.windowId)
                if (dialogWindowPresent != false) {
                    onLog(
                        "资料页 BACK 安全取证[DIALOG_H_ROOT_UNAVAILABLE]：" +
                            "observedClass=${dialogObservation.className}；" +
                            "observedWindowId=${dialogObservation.windowId}；" +
                            "windowPresent=$dialogWindowPresent；" +
                            "说明=无法取得当前 dialog.h 根节点或证明窗口已消失；拒绝 BACK"
                    )
                    return@withTargetWindowRoots null
                }
                onLog(
                    "资料页 BACK 安全取证[DIALOG_WINDOW_GONE]：" +
                        "observedClass=${dialogObservation.className}；" +
                        "observedWindowId=${dialogObservation.windowId}；" +
                        "observedAtUptimeMs=${dialogObservation.observedAtUptimeMs}；" +
                        "activeWindowId=${active.window.windowId}；" +
                        "说明=窗口集合已确认该 dialog.h 窗口消失；按当前资料页重新检查"
                )
            }

            val dialogPresent = dialogRoot != null
            val rootsToInspect = buildList {
                add(active)
                if (dialogRoot != null && dialogRoot.window.windowId != active.window.windowId) add(dialogRoot)
            }
            for (candidate in rootsToInspect) {
                val isDialogH = dialogObservation?.windowId == candidate.window.windowId
                val safety = popupInspector.inspectBlockingOverlay(
                    candidate.root,
                    if (isDialogH) dialogObservation?.className else candidate.window.activityClass
                )
                onLog(
                    "资料页 BACK 安全取证[WINDOW]：windowId=${candidate.window.windowId}；" +
                        "active=${candidate.active}；focused=${candidate.focused}；" +
                        "eventClass=${if (isDialogH) dialogObservation?.className else candidate.window.activityClass}；" +
                        "visited=${safety.visitedNodes}；elapsedMs=${safety.elapsedMs}；" +
                        "complete=${safety.complete}；stopReason=${safety.stopReason ?: "none"}；" +
                        "popupCandidates=${safety.popupCandidateCount}；" +
                        "blocking=${safety.blockingReason?.take(120) ?: "none"}"
                )
                if (!safety.complete || !safety.blockingReason.isNullOrBlank()) {
                    onLog("资料页 BACK 安全检查拒绝：活动窗口或当前存在的 dialog.h 窗口未能通过完整无阻断检查")
                    return@withTargetWindowRoots null
                }
            }
            ProfileBackInspection(
                window = active.window,
                dialogHPresent = dialogPresent,
                dialogHWindowId = dialogRoot?.window?.windowId ?: -1,
                profileIdVerified = profileIdVerified && !dialogPresent
            )
        } ?: return null

        if (!accessibilityGateway.isWindowCurrent(inspection.window)) {
            onLog("资料页专用 BACK 拒绝：安全检查后活动窗口或页面代次发生变化")
            return null
        }
        return inspection
    }

    /** Shared profile return; a dialog without a verified physical close target remains read-only. */
    fun submitVerifiedProfileBackNavigation(
        capture: MomoProfileCapture,
        ownerCurrent: () -> Boolean,
        onResult: (ProfileBackInspection) -> Unit
    ): Boolean {
        if (capture.profileBackInFlight) return true
        val lease = captureLease()
        fun mayWrite(): Boolean = ownerCurrent() && ownsAi() &&
            ownsBound(lease)
        if (!mayWrite()) return false
        val retryGate = capture.profileBackRetryGate
        val backAttempts = capture.backAttempts
        val previousBackWindowId = capture.profileBackWindowId
        val previousDialogWindowId = capture.profileBackDialogWindowId
        val inspection = inspectProfileReturnSource() ?: run {
            retryGate.invalidateSamples()
            return false
        }
        // X02: no verified physical close component has been established for dialog.h.
        // Never tap through the dialog or send a system BACK. Preserve the parent transaction
        // and require fresh observation before any later physical return.
        if (inspection.dialogHPresent) {
            retryGate.invalidateSamples()
            onLog("PROFILE_DIALOG_CLOSE_TARGET_UNVERIFIED windowId=${inspection.dialogHWindowId};retryable=true;submitted=false")
            return false
        }
        // A positively disappeared previously observed dialog is a new source step, not a replay.
        // Repeated physical returns still require the original settle + two-sample proof.
        val forwardFromDialog = previousDialogWindowId >= 0 && !inspection.dialogHPresent &&
            rootAccess.isTargetWindowPresent(previousDialogWindowId) == false
        val sourceKey = MomoWindowPageFingerprint.windowIdentity(
            inspection.window, targetPackage,
            if (inspection.dialogHPresent) "PROFILE_BACK_DIALOG_${inspection.dialogHWindowId}" else "PROFILE_BACK"
        )
        if (!retryGate.maySubmitProfileBack(
                sourceKey = sourceKey,
                nowMs = SystemClock.uptimeMillis(),
                acceptedAttempts = backAttempts,
                maxAttempts = maxBackAttempts,
                sameSourceWindow = inspection.window.windowId == previousBackWindowId,
                forwardFromDialog = forwardFromDialog
            )
        ) {
            onLog("PROFILE_BACK_RECOVERY_WAIT attempts=$backAttempts;freshSourceRequired=true;submitted=false")
            return false
        }
        val id = "profile-return-${java.util.UUID.randomUUID()}"
        val target = pageNavigation.findPageReturnTarget(MomoNavigationController.ReturnSource.PROFILE, inspection.window)
        if (target == null) {
            retryGate.invalidateSamples()
            return false
        }
        if (!capture.reserveProfileBack(id)) return false
        var awaitingDestination: Boolean? = null
        fun settle(receipt: GlobalActionEvidence) {
            if (!capture.finishProfileBack(id)) return
            awaitingDestination = NavigationTransactionPolicy.requiresDestinationVerification(receipt)
            if (!ownerCurrent()) return
            onLog("资料页 BACK 提交结果：accepted=${receipt.accepted}；fact=${receipt.fact}；reason=${receipt.reason}；sourceEvidence=" +
                if (inspection.profileIdVerified) "PROFILE_ID" else "ACTIVITY")
            if (awaitingDestination != true) {
                retryGate.invalidateSamples()
                return
            }
            capture.recordProfileBackSubmission(
                inspection.window.windowId, inspection.dialogHPresent, inspection.dialogHWindowId,
                maxBackAttempts, SystemClock.uptimeMillis()
            )
            if (backAttempts >= maxBackAttempts) {
                onLog("PROFILE_BACK_RECOVERY_REARMED freshSource=true;previousRoundAttempts=$backAttempts;submitted=true")
            }
            onResult(inspection)
        }
        pageNavigation.submitPageReturn(target, id, { capture.isProfileBackCurrent(id) }, {
            mayWrite() && inspectProfileReturnSource() == inspection
        }) { fact -> settle(GlobalActionEvidence(fact, "PROFILE_RETURN_GESTURE_${fact.name}")) }
        return awaitingDestination != false
    }


}
