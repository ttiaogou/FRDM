package com.freedom.features.accountbrowse

import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.InputOrigin
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.features.accountbrowse.ports.FeedCardAdmissionStage
import com.freedom.features.accountbrowse.ports.FeedSelectionResult
import com.freedom.core.logging.BusinessCycleBoundary
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.features.accountbrowse.ports.BrowsePageEvidence
import com.freedom.features.accountbrowse.ports.BrowsePageKind
import com.freedom.features.accountbrowse.ports.BrowseContentCount
import com.freedom.features.accountbrowse.ports.BrowseContentEvidence
import com.freedom.features.accountbrowse.ports.BrowseContentUnavailable
import com.freedom.features.accountbrowse.ports.BrowseContentRequest
import kotlin.random.Random
import com.freedom.features.accountbrowse.ports.ImageIndexReadResult
import com.freedom.features.accountbrowse.ports.ImageCommentOverlay
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpoint
import com.freedom.features.accountbrowse.ports.AccountBrowseCheckpointRepository
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryCheckpointAdapterContext

/**
 * Coordinates the automatic-browse phase dispatch independently from Android Service APIs.
 *
 * The controller owns the current phase and the per-session evidence state.
 * Platform operations are supplied by the AccountBrowse Android execution adapter.
 */
class AccountBrowseRuntime(
    scheduler: TaskScheduler,
    private val canScheduleStep: () -> Boolean,
    private val isSessionEnabled: () -> Boolean,
    private val isTouchActive: () -> Boolean,
    private val targetPackage: () -> String,
    private val checkpointRepository: AccountBrowseCheckpointRepository? = null,
    private val onResetSession: () -> Unit,
    private val actions: Actions,
    private val currentRunGeneration: () -> Long = { 0L },
    private val interactionPolicy: AccountBrowseInteractionPolicy = AccountBrowseInteractionPolicy(),
    private val onReadOnlyRecoveryObservation: () -> Unit = {},
    private val onLog: (String) -> Unit = {},
    recoveryScheduleRepository: RecoveryScheduleRepository? = null,
    private val recoveryTransactionManager: UnifiedRecoveryTransactionManager? = null,
    /** Production selects this business before activating any persisted recovery. */
    pageSelectedStartup: Boolean = false,
    private val onDiagnosticLog: (com.freedom.core.logging.RunDiagnosticInput) -> Unit = {},
    private val captureCycleOrigin: (String?, Long?) -> BusinessCycleOrigin? = { _, _ -> null },
    private val readingClockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val readingRandom: Random = Random.Default
) {
    data class Actions(
        val waitForDynamicTab: () -> Unit,
        val verifyNavigationAction: () -> Unit,
        val refreshDynamicFeed: () -> Unit,
        val verifyDynamicFeedRefresh: () -> Unit,
        val waitForFeedStable: () -> Unit,
        val runFirstSwipeCountdown: () -> Unit,
        val performFeedScroll: () -> Unit,
        val verifyInitialSwipe: () -> Unit,
        val openVisibleFeedCard: () -> Unit,
        val checkDetailPageLoaded: () -> Unit,
        val returnFromDetailPage: () -> Unit,
        val waitForImageBrowserReturn: () -> Unit,
        val waitForDetailRestabilize: () -> Unit,
        val checkFeedListReturned: () -> Unit
    )

    private val stepScheduler = AccountBrowseScheduler(scheduler, canScheduleStep,
        createTrace = ::newStepTrace) { performStep() }

    fun pendingObservationDiagnostics(): String =
        "phase=${phase.name};step=${stepScheduler.diagnosticState()};recovery=${recoveryState().name};" +
            "checkpointPending=${hasPendingCheckpointVerification()};imagePaging=${session.imagePagingProgress != null}"

    /** The platform workflow supplies facts only after its existing decision branches. */
    fun recordBusinessBoundary(fact: BusinessCycleBoundary, reason: String) {
        runCatching {
            onDiagnosticLog(fact.input("ACCOUNT_BROWSE", "ACCOUNT_BROWSE",
                currentRunGeneration(), "AccountBrowseRuntime", reason))
        }
    }

    private fun newStepTrace(token: Long): (String, String) -> Unit {
        val run = currentRunGeneration()
        val originalPhase = phase.name
        val cycleOrigin = runCatching { captureCycleOrigin("ACCOUNT_BROWSE", run) }.getOrNull()
        return { result, reason ->
            runCatching {
                if (currentRunGeneration() == run) onDiagnosticLog(com.freedom.core.logging.RunDiagnosticInput(
                    eventType = "BUSINESS_OBSERVATION_LIFECYCLE",
                    level = com.freedom.core.logging.RunLogLevel.INFO,
                    category = com.freedom.core.logging.RunLogCategory.TASK,
                    component = "AccountBrowseRuntime", message = "Browse step: $result; $reason",
                    taskId = "ACCOUNT_BROWSE", requestGeneration = run,
                    traceId = "page-recovery:ACCOUNT_BROWSE:$run",
                    requestId = "browse-step:$run:$token", actionId = "browse-step:$run:$token",
                    previousState = originalPhase, currentState = phase.name,
                    result = result, reason = reason, inputOrigin = "EXISTING_BROWSE_OWNER",
                    inputOriginEvidence = "token=$token;businessCompletion=false",
                    cycleOrigin = cycleOrigin
                ))
            }
        }
    }

    // Diagnostic-only episode. A scroll, candidate, or gesture receipt is not detail progress.
    // Retain across normal rechecks/swipes; retire on actual detail verification or task exit.
    private data class CardAdmissionEpisode(val run: Long, val trace: String, val count: Int)
    private var cardAdmissionEpisode: CardAdmissionEpisode? = null

    fun recordCardAdmissionBlocked(
        stages: Set<FeedCardAdmissionStage>,
        window: WindowRef?,
        selection: FeedSelectionResult? = null,
        actionId: String? = null,
        continuationFailure: String? = null
    ) {
        if ((stages.isEmpty() && continuationFailure == null) ||
            !isSessionEnabled() || isTouchActive()
        ) return
        val run = currentRunGeneration()
        val cycleOrigin = runCatching { captureCycleOrigin("ACCOUNT_BROWSE", run) }.getOrNull()
        val input = synchronized(this) {
            val prior = cardAdmissionEpisode?.takeIf { it.run == run }
            val count = ((prior?.count ?: 0) + 1).coerceAtMost(999)
            val trace = prior?.trace ?: "browse-card:$run:${java.util.UUID.randomUUID()}"
            cardAdmissionEpisode = CardAdmissionEpisode(run, trace, count)
            val reason = continuationFailure ?: stages.map { it.name }.sorted().joinToString("+")
            // A bounded ordinary retry is not a stall. A real continuation failure,
            // such as rejection of the rescan scheduler, needs evidence immediately.
            // It belongs to this same episode and is resolved only by existing detail proof.
            val trigger = count == 3 || continuationFailure != null
            RunDiagnosticInput(
                eventType = "BROWSE_CARD_ADMISSION", component = "AccountBrowseRuntime",
                level = if (trigger) RunLogLevel.WARN else RunLogLevel.INFO,
                category = RunLogCategory.NAVIGATION, taskId = "ACCOUNT_BROWSE",
                requestGeneration = run, traceId = trace, requestId = trace, actionId = actionId,
                previousState = phase.name, currentState = phase.name,
                result = when {
                    continuationFailure != null -> "CONTINUATION_FAILED"
                    trigger -> "CONTINUOUS_NO_PROGRESS"
                    else -> "RETRY_PENDING"
                }, reason = reason,
                message = "Browse card admission: stages=$reason; consecutiveNoProgress=$count;" +
                    " inspected=${selection?.inspectedCount}; unconfirmed=${selection?.unconfirmedCount};" +
                    " incomplete=${selection?.incompleteCount}; noSafeRegion=${selection?.noSafeRegionCount}",
                windowId = window?.windowId, packageName = window?.packageName,
                activityClass = window?.activityClass, pageGeneration = window?.generation,
                windowGeneration = window?.generation, cycleOrigin = cycleOrigin
            )
        }
        runCatching { onDiagnosticLog(input) }
    }

    fun recordCardAdmissionDetailConfirmed() = finishCardAdmissionEpisode("DETAIL_CONFIRMED")

    private fun finishCardAdmissionEpisode(result: String) {
        val prior = synchronized(this) {
            cardAdmissionEpisode.also { cardAdmissionEpisode = null }
        } ?: return
        if (prior.run != currentRunGeneration()) return
        runCatching {
            onDiagnosticLog(RunDiagnosticInput(
                eventType = "BROWSE_CARD_ADMISSION", component = "AccountBrowseRuntime",
                level = RunLogLevel.INFO, category = RunLogCategory.NAVIGATION,
                taskId = "ACCOUNT_BROWSE", requestGeneration = prior.run,
                traceId = prior.trace, requestId = prior.trace, previousState = phase.name,
                result = result, reason = result,
                message = "Browse card admission: $result; consecutiveNoProgress=${prior.count}"
            ))
        }
    }

    fun recordRecoveryObservation(pageKind: String, verified: Boolean) {
        newStepTrace(-1L)(if (verified) "CHECKPOINT_VERIFIED" else "CHECKPOINT_NOT_CONFIRMED", pageKind)
    }
    private val dynamicPageRecovery = DynamicPageRecovery(
        scheduler = scheduler,
        targetPackage = targetPackage,
        currentRunGeneration = currentRunGeneration,
        onLog = onLog,
        onReadOnlyObservation = onReadOnlyRecoveryObservation,
        scheduleRepository = recoveryScheduleRepository,
        sharedManager = recoveryTransactionManager
    )

    fun beginDetailReading(fingerprint: String) {
        val progress = DetailReadingProgress(currentRunGeneration(), nextReadingVisitId(), fingerprint)
        sessionStateOwner.update { it.copy(detailReading = progress, imageReading = null, imagePagingProgress = null) }
    }

    private fun nextReadingVisitId(): Long = System.nanoTime()

    fun hasDetailReading(): Boolean = sessionStateOwner.snapshot().detailReading != null

    fun clearDetailReading() {
        sessionStateOwner.update { it.copy(detailReading = null, imageReading = null) }
    }

    fun suspendDetailReading() {
        val now = readingClockMs()
        sessionStateOwner.update { snapshot ->
            snapshot.copy(
                detailReading = snapshot.detailReading?.let { it.copy(wait = it.wait.suspend(now)) },
                imageReading = snapshot.imageReading?.suspend(now)
            )
        }
    }

    fun advanceDetailReading(
        fingerprint: String,
        currentWindow: WindowRef?,
        retryMs: Long,
        read: (BrowseContentRequest) -> BrowseContentEvidence
    ): DetailReadingStep {
        val original = sessionStateOwner.snapshot().detailReading ?: return DetailReadingStep.Return
        if (original.finished) return DetailReadingStep.Return
        if (!canExecuteAutomaticStep() || phase != AccountBrowsePhase.DETAIL_DWELL) {
            return DetailReadingStep.Wait(retryMs)
        }
        val now = readingClockMs()
        var progress = original.copy(wait = original.wait.resume(now))
        fun save(next: DetailReadingProgress) {
            sessionStateOwner.update { it.copy(detailReading = next) }
        }
        fun finish(reason: String): DetailReadingStep {
            save(progress.copy(pending = null, finished = true))
            recordAdaptiveReading("DETAIL_READING_ENDED", reason, progress.visit, progress.pending?.content?.request,
                "confirmed=${progress.verifiedSwipes};remainingMs=${progress.wait.remainingAt(now)}",
                actionId = progress.pending?.requestId)
            return DetailReadingStep.Return
        }
        if (progress.run != currentRunGeneration() || fingerprint != progress.fingerprint) {
            return finish("VISIT_CHANGED")
        }
        save(progress)
        val readingRemaining = progress.wait.dueAt - now
        if (readingRemaining > 0) return DetailReadingStep.Wait(readingRemaining)
        val pending = progress.pending
        if (pending != null && pending.verifyBy == null) return DetailReadingStep.Wait(retryMs)
        if (pending == null && progress.hasReadScreen && !progress.allowScroll)
            return finish(progress.stopReason ?: "NO_FRESH_SCROLL_EVIDENCE")

        val request = currentWindow?.let {
            BrowseContentRequest(progress.pageKind, fingerprint, it, progress.run, progress.visit)
        }
        val sample = request?.let(read)
            ?: BrowseContentEvidence.Unknown(BrowseContentUnavailable.OBSERVED_WINDOW_MISSING)
        val content = (sample as? BrowseContentEvidence.Detail)?.takeIf { it.request == request }
        // Partial nodes may determine reading time, never prove movement, end, or a safe scroll.
        val completeContent = content?.takeIf { it.incompleteReason == null }

        fun readScreen(allowScroll: Boolean): DetailReadingStep {
            val tier = DetailReadingTier.from(content)
            val wait = progress.wait.start(now, readingRandom.nextLong(tier.minimumMs, tier.maximumMs + 1))
            save(progress.copy(
                wait = wait,
                hasReadScreen = true,
                allowScroll = allowScroll,
                stopReason = when {
                    allowScroll -> null
                    content == null -> "CONTENT_EVIDENCE_UNAVAILABLE_SAFE_RETURN"
                    completeContent?.endVisible == true -> "CONTENT_END_CONFIRMED"
                    else -> "NO_FRESH_SCROLL_EVIDENCE"
                }
            ))
            val quality = when {
                content == null -> (sample as? BrowseContentEvidence.Unknown)?.reason?.name ?: "UNAVAILABLE"
                content.incompleteReason != null || content.commentCount is BrowseContentCount.Unknown -> "PARTIAL"
                else -> "CONFIRMED"
            }
            recordAdaptiveReading("DETAIL_READING_WAIT", quality, progress.visit, request,
                "tier=${tier.name};confirmed=${progress.verifiedSwipes};remainingMs=${wait.remainingAt(now)};" +
                    "bodyNodes=${content?.bodyNodes};commentNodes=${content?.commentNodes};" +
                    "countKnown=${content?.commentCount is BrowseContentCount.Known};" +
                    "scrollable=${content?.canContinue};viewport=${content?.viewport?.isEmpty == false};" +
                    "missing=${content?.incompleteReason?.name}",
                actionId = pending?.requestId)
            return DetailReadingStep.Wait((wait.dueAt - now).coerceAtLeast(0))
        }
        if (pending != null) {
            if (pending.mayVerify && pending.positionObserved && now <= requireNotNull(pending.verifyBy) &&
                completeContent != null && pending.content.incompleteReason == null &&
                completeContent.request == pending.content.request &&
                completeContent.contentSignature != pending.content.contentSignature
            ) {
                progress = progress.copy(
                    pending = null, verifiedSwipes = progress.verifiedSwipes + 1,
                    noProgressProbes = 0, deferredOnce = false, initialRetry = false
                )
                return readScreen(completeContent.canContinue && !pending.stopAfterVerification)
            }
            // A completed, actually dispatched probe with fresh same-window evidence
            // can establish a content boundary, but a failed command or missing snapshot cannot.
            val sameContent = pending.mayVerify && !pending.stopAfterVerification &&
                pending.dispatchedAtUptime != null && completeContent != null &&
                pending.content.incompleteReason == null && completeContent.request == pending.content.request &&
                completeContent.contentSignature == pending.content.contentSignature
            val unchanged = if (sameContent) (pending.unchangedSamples + 1).coerceAtMost(2) else 0
            if (sameContent && completeContent?.endVisible == true) {
                return finish("CONTENT_END_CONFIRMED")
            }
            if (now < requireNotNull(pending.verifyBy) && currentWindow == pending.content.request.window) {
                save(progress.copy(pending = pending.copy(unchangedSamples = unchanged)))
                return DetailReadingStep.Wait(retryMs)
            }
            if (sameContent && unchanged >= 2 && !pending.positionObserved && completeContent != null) {
                if (progress.noProgressProbes >= 1) return finish("STABLE_CONTENT_END")
                // The previous command is terminal and its fresh snapshots stayed
                // unchanged. Permit one independent, freshly scoped bottom probe.
                // Never replay an unknown or failed command.
                if (completeContent.canContinue) {
                    save(progress.copy(pending = null, noProgressProbes = 1, deferredOnce = false))
                    return DetailReadingStep.Scroll(completeContent)
                }
                return finish("NO_FRESH_SCROLL_EVIDENCE")
            }
            return finish(if (currentWindow != pending.content.request.window) "WINDOW_CHANGED" else "ACTION_UNVERIFIED")
        }
        // One bounded fresh read per screen, including partial scans and missing safe viewport.
        // Pending commands use only their existing verification deadline, never this retry.
        if (completeContent == null && !progress.initialRetry) {
            save(progress.copy(initialRetry = true))
            recordAdaptiveReading("DETAIL_CONTENT_RETRY",
                content?.incompleteReason?.name ?: (sample as? BrowseContentEvidence.Unknown)?.reason?.name ?: "UNAVAILABLE",
                progress.visit, request, "attempt=1;hasReadScreen=${progress.hasReadScreen}")
            return DetailReadingStep.Wait(retryMs)
        }
        if (!progress.hasReadScreen) return readScreen(completeContent?.canContinue == true)
        return if (completeContent?.canContinue == true) DetailReadingStep.Scroll(completeContent)
            else finish("NO_FRESH_SCROLL_EVIDENCE")
    }

    /** A terminal receipt alone cannot advance the reading cursor. */
    fun startDetailScroll(requestId: String, content: BrowseContentEvidence.Detail): Boolean {
        val progress = sessionStateOwner.snapshot().detailReading ?: return false
        if (progress.pending != null || progress.finished || !canExecuteAutomaticStep() ||
            phase != AccountBrowsePhase.DETAIL_DWELL ||
            content.request.runGeneration != currentRunGeneration() ||
            progress.visit != content.request.visitId || progress.fingerprint != content.request.fingerprint ||
            progress.pageKind != content.request.pageKind || content.incompleteReason != null ||
            !content.canContinue || content.viewport.isEmpty
        ) return false
        sessionStateOwner.update { it.copy(detailReading = progress.copy(pending = PendingDetailScroll(requestId, content))) }
        return true
    }

    fun noteDetailScrollDispatch(requestId: String, dispatchedAtUptime: Long) {
        sessionStateOwner.update { snapshot ->
            val progress = snapshot.detailReading ?: return@update snapshot
            val pending = progress.pending?.takeIf { it.requestId == requestId } ?: return@update snapshot
            if (progress.run != currentRunGeneration()) return@update snapshot
            snapshot.copy(detailReading = progress.copy(pending = pending.copy(dispatchedAtUptime = dispatchedAtUptime)))
        }
    }

    fun observeDetailScrollPosition(event: AccessibilityEventEnvelope) {
        if (event.type != AccessibilityEventType.VIEW_SCROLLED || isTouchActive() ||
            event.inputOriginDecision?.origin in setOf(InputOrigin.PHYSICAL_USER, InputOrigin.EXTERNAL_INJECTED)
        ) return
        val source = event.source ?: return
        val bounds = source.bounds ?: return
        if (source.className.substringAfterLast('.') != "RecyclerView" || !source.scrollable) return
        sessionStateOwner.update { snapshot ->
            val progress = snapshot.detailReading ?: return@update snapshot
            val pending = progress.pending ?: return@update snapshot
            val started = pending.dispatchedAtUptime ?: return@update snapshot
            val window = pending.content.request.window
            val expected = pending.content.viewport
            if (progress.run != currentRunGeneration() || event.packageName != window.packageName ||
                event.windowId != window.windowId || event.pageGeneration != window.generation ||
                event.eventTimeMillis < started || bounds.left > expected.left || bounds.top > expected.top ||
                bounds.right < expected.right || bounds.bottom < expected.bottom
            ) return@update snapshot
            snapshot.copy(detailReading = progress.copy(pending = pending.copy(positionObserved = true)))
        }
    }

    fun settleDetailScroll(
        requestId: String,
        deferred: Boolean,
        completed: Boolean,
        touchOverlap: Boolean,
        verifyMs: Long
    ) {
        val now = readingClockMs()
        sessionStateOwner.update { snapshot ->
            val progress = snapshot.detailReading ?: return@update snapshot
            val pending = progress.pending?.takeIf { it.requestId == requestId } ?: return@update snapshot
            if (progress.run != currentRunGeneration()) return@update snapshot
            val next = if (deferred) {
                progress.copy(pending = null, allowScroll = !progress.deferredOnce && !touchOverlap, deferredOnce = true)
            } else {
                progress.copy(pending = pending.copy(
                    verifyBy = now + verifyMs,
                    mayVerify = !touchOverlap,
                    stopAfterVerification = !completed
                ))
            }
            val reading = snapshot.imageReading
            val comment = reading?.comment
            snapshot.copy(detailReading = next, imageReading =
                if (touchOverlap && progress.pageKind == BrowsePageKind.IMAGE_VIEWER && reading != null && comment != null)
                    reading.copy(comment = comment.copy(stage = ImageCommentReadingStage.ABANDONED))
                else reading)
        }
    }

    private fun recordAdaptiveReading(
        result: String, reason: String, visitId: Long, request: BrowseContentRequest?, summary: String,
        actionId: String? = null
    ) {
        val run = currentRunGeneration()
        val window = request?.window
        val trace = "browse-reading:$run:$visitId"
        runCatching {
            onDiagnosticLog(RunDiagnosticInput(
                eventType = "BUSINESS_OBSERVATION_LIFECYCLE", level = RunLogLevel.INFO,
                category = RunLogCategory.TASK, component = "AccountBrowseRuntime",
                message = "Adaptive reading: $result", taskId = "ACCOUNT_BROWSE", traceId = trace,
                requestId = trace, requestGeneration = run, actionId = actionId,
                packageName = window?.packageName, windowId = window?.windowId,
                windowGeneration = window?.generation, activityClass = window?.activityClass,
                currentState = phase.name, result = result, reason = reason,
                inputOrigin = "EXISTING_BROWSE_OWNER", inputOriginEvidence = summary,
                cycleOrigin = captureCycleOrigin("ACCOUNT_BROWSE", run)
            ))
        }
    }

    fun recordImageReadingObstruction() {
        val reading = sessionStateOwner.snapshot().imageReading ?: return
        val progress = session.imagePagingProgress
        recordAdaptiveReading("IMAGE_READING_SUSPENDED", "NAVIGATION_OBSTRUCTION_OR_WINDOW_INVALID", reading.visitId, reading.request,
            "planned=${progress?.plan?.swipeCount ?: 0};confirmed=${progress?.confirmedSwipes ?: 0};" +
                "remainingMs=${reading.remainingAt(readingClockMs())};navigationCheck=BLOCKED")
    }

    fun imageCommentProgress(): ImageCommentReadingProgress? = sessionStateOwner.snapshot().imageReading?.comment

    /** Reserve a fresh command on the existing visit, including a verified same-source retry. */
    fun reserveImageCommentReturnCommand(comment: ImageCommentReadingProgress): String? {
        if (!comment.ownsReturn || !canExecuteAutomaticStep() ||
            phase !in setOf(AccountBrowsePhase.DETAIL_DWELL, AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        ) return null
        val id = "accountbrowse-detail-comment-return-${comment.openCommandId}-${java.util.UUID.randomUUID()}"
        updateImageComment { if (it == comment) it.copy(returnCommandId = id) else it }
        return id.takeIf { imageCommentProgress()?.returnCommandId == it }
    }

    /** Observation may identify an actually dispatched opening, never authorize a write.
     * Action readiness is available only for the exact pending scroll or the original detail return. */
    fun imageCommentReadinessScope(commandId: String?, observation: Boolean): ImageCommentReadinessScope? {
        val snapshot = sessionStateOwner.snapshot()
        val comment = snapshot.imageReading?.comment ?: return null
        val returnVerification = phase == AccountBrowsePhase.WAIT_FOR_LIST_RETURN && comment.ownsReturn
        if (!isSessionEnabled() || isTouchActive() ||
            (phase != AccountBrowsePhase.DETAIL_DWELL && !returnVerification) ||
            comment.request.runGeneration != currentRunGeneration() || !comment.dispatched ||
            comment.stage !in setOf(ImageCommentReadingStage.OPENING, ImageCommentReadingStage.READING,
                ImageCommentReadingStage.DONE)) return null
        if (comment.stage == ImageCommentReadingStage.DONE && !comment.ownsReturn) return null
        if (observation && commandId == null) return ImageCommentReadinessScope(comment)
        if (commandId.isNullOrBlank() || !comment.completed || !canExecuteAutomaticStep()) return null
        return when (comment.stage) {
            ImageCommentReadingStage.READING -> snapshot.detailReading?.pending?.takeIf {
                it.requestId == commandId && it.content.request == comment.request &&
                    it.verifyBy == null && it.dispatchedAtUptime == null
            }?.let { ImageCommentReadinessScope(comment, it.content) }
            ImageCommentReadingStage.DONE -> if (comment.ownsReturn && comment.returnCommandId == commandId)
                ImageCommentReadinessScope(comment) else null
            else -> null
        }
    }

    fun recordImageCommentDecision(evidence: BrowseContentEvidence, eligible: Boolean) {
        val reading = sessionStateOwner.snapshot().imageReading ?: return
        val image = (evidence as? BrowseContentEvidence.Image)?.takeIf { it.request == reading.request }
        val knownComments = image?.comments is BrowseContentCount.Known
        val knownLikes = image?.likes is BrowseContentCount.Known
        val reason = when {
            image == null -> "UNAVAILABLE"
            image.incompleteReason != null || !knownComments || !knownLikes -> "PARTIAL"
            else -> "CONFIRMED"
        }
        val missing = image?.incompleteReason ?: (evidence as? BrowseContentEvidence.Unknown)?.reason
        recordAdaptiveReading("IMAGE_COMMENT_DECISION", reason, reading.visitId, reading.request,
            "likesKnown=$knownLikes;commentsKnown=$knownComments;eligible=$eligible;" +
                "entry=${image?.commentEntry != null};missing=${missing?.name}")
    }

    fun isImageCommentHeatEligible(content: BrowseContentEvidence.Image): Boolean {
        val index = content.index as? ImageIndexReadResult.Confirmed ?: return false
        val count = content.comments as? BrowseContentCount.Known ?: return false
        return when (ImageReadingTier.from(index.position.total, content.likes, count)) {
            ImageReadingTier.LOW -> false
            ImageReadingTier.MEDIUM -> count.value >= 10
            ImageReadingTier.HIGH, ImageReadingTier.VERY_HIGH -> count.value > 0
        }
    }

    fun beginImageCommentOpen(content: BrowseContentEvidence.Image, commandId: String, verifyMs: Long): Boolean {
        val snapshot = sessionStateOwner.snapshot()
        val reading = snapshot.imageReading ?: return false
        val index = content.index as? ImageIndexReadResult.Confirmed ?: return false
        if (!isImageCommentHeatEligible(content) || reading.comment != null || snapshot.imagePagingProgress?.finished != true ||
            content.overlay != ImageCommentOverlay.CLOSED || content.commentEntry?.isEmpty != false ||
            reading.request != content.request || content.request.runGeneration != currentRunGeneration() ||
            index.targetWindow != content.request.window || index.pageFingerprint != content.request.fingerprint ||
            !canExecuteAutomaticStep() || phase != AccountBrowsePhase.DETAIL_DWELL) return false
        val paging = snapshot.imagePagingProgress ?: return false
        if (index.position.total != 1 && (paging.plan == null || paging.stopAfterVerification ||
                paging.confirmedSwipes != paging.plan.swipeCount ||
                index.position.total != paging.plan.startPosition.total ||
                index.position.current != paging.plan.startPosition.current +
                    (if (paging.plan.direction == ImageSwipeDirection.LEFT) 1 else -1) * paging.confirmedSwipes)) return false
        val comment = ImageCommentReadingProgress(content.request, index.position, commandId,
            deadlineAt = readingClockMs() + verifyMs)
        sessionStateOwner.update { it.copy(imageReading = reading.copy(comment = comment)) }
        recordAdaptiveReading("IMAGE_COMMENT_OPEN_REQUESTED", "CONFIRMED_ENTRY", reading.visitId,
            content.request, "index=${index.position.current}/${index.position.total}", commandId)
        return true
    }

    private fun updateImageComment(transform: (ImageCommentReadingProgress) -> ImageCommentReadingProgress) {
        sessionStateOwner.update { snapshot ->
            val reading = snapshot.imageReading ?: return@update snapshot
            val comment = reading.comment ?: return@update snapshot
            if (comment.request.runGeneration != currentRunGeneration()) return@update snapshot
            snapshot.copy(imageReading = reading.copy(comment = transform(comment)))
        }
    }

    fun noteImageCommentDispatch(commandId: String) = updateImageComment {
        if (it.stage == ImageCommentReadingStage.OPENING && it.openCommandId == commandId)
            it.copy(dispatched = true) else it
    }

    fun settleImageCommentOpen(commandId: String, completed: Boolean, verifyMs: Long) = updateImageComment {
        if (it.stage != ImageCommentReadingStage.OPENING || it.openCommandId != commandId) it
        else if (completed && it.dispatched) it.copy(completed = true, deadlineAt = readingClockMs() + verifyMs)
        else it.copy(stage = ImageCommentReadingStage.ABANDONED)
    }

    fun acceptImageCommentOpen(content: BrowseContentEvidence.Image): Boolean {
        val snapshot = sessionStateOwner.snapshot()
        val reading = snapshot.imageReading ?: return false
        val comment = reading.comment ?: return false
        if (comment.stage != ImageCommentReadingStage.OPENING || !comment.completed ||
            !comment.sheetConfirmed(content) || comment.request.runGeneration != currentRunGeneration() ||
            !canExecuteAutomaticStep()) return false
        val detail = DetailReadingProgress(comment.request.runGeneration, comment.request.visitId,
            comment.request.fingerprint, pageKind = BrowsePageKind.IMAGE_VIEWER)
        sessionStateOwner.update {
            it.copy(imageReading = reading.copy(comment = comment.copy(stage = ImageCommentReadingStage.READING)),
                detailReading = detail)
        }
        recordAdaptiveReading("IMAGE_COMMENT_OPEN_CONFIRMED", "OWNED_SHEET", reading.visitId,
            content.request, "overlay=OPEN", comment.openCommandId)
        return true
    }

    fun imageCommentVerificationExpired(): Boolean =
        imageCommentProgress()?.let { it.deadlineAt > 0L && readingClockMs() >= it.deadlineAt } == true

    /** End reading without navigating. The parent visit owns the single normal BACK. */
    fun finishImageCommentReading(): Boolean {
        val snapshot = sessionStateOwner.snapshot()
        val reading = snapshot.imageReading ?: return false
        val comment = reading.comment ?: return false
        if (comment.stage != ImageCommentReadingStage.READING || !comment.dispatched || !comment.completed ||
            snapshot.detailReading?.finished != true || !canExecuteAutomaticStep() ||
            phase != AccountBrowsePhase.DETAIL_DWELL ||
            comment.request.runGeneration != currentRunGeneration()) return false
        sessionStateOwner.update { it.copy(
            imageReading = reading.copy(comment = comment.copy(stage = ImageCommentReadingStage.DONE)),
            detailReading = null
        ) }
        recordAdaptiveReading("IMAGE_COMMENT_READING_ENDED", "HANDOFF_TO_DETAIL_RETURN", reading.visitId,
            comment.request, "navigation=DETAIL_BACK", comment.openCommandId)
        return true
    }

    fun observeImageCommentClosed(content: BrowseContentEvidence.Image): Boolean {
        val snapshot = sessionStateOwner.snapshot()
        val reading = snapshot.imageReading ?: return false
        val comment = reading.comment ?: return false
        if (!comment.matches(content) || content.overlay != ImageCommentOverlay.CLOSED ||
            comment.request.runGeneration != currentRunGeneration()) return false
        if (comment.stage == ImageCommentReadingStage.OPENING && !imageCommentVerificationExpired()) return false
        val samples = (comment.closedSamples + 1).coerceAtMost(2)
        val done = samples >= 2
        sessionStateOwner.update {
            it.copy(imageReading = reading.copy(comment = comment.copy(
                closedSamples = samples, stage = if (done) ImageCommentReadingStage.DONE else comment.stage,
                completed = if (done) false else comment.completed)),
                detailReading = if (done) null else it.detailReading)
        }
        if (done) recordAdaptiveReading("IMAGE_COMMENT_CLOSED", "SHEET_NOT_OWNED_OR_NO_LONGER_VISIBLE", reading.visitId,
            content.request, "overlay=CLOSED", comment.openCommandId)
        return done
    }

    fun invalidateImageCommentClosedSamples() = updateImageComment { it.copy(closedSamples = 0) }

    fun imageContentRequest(fingerprint: String, window: WindowRef): BrowseContentRequest {
        val reading = sessionStateOwner.snapshot().imageReading
        val run = currentRunGeneration()
        // A replaced window may be inspected for obstruction, but never inherits the old paging cursor.
        reading?.request?.takeIf {
            it.fingerprint == fingerprint && it.window == window && it.runGeneration == run
        }?.let { return it }
        if (reading != null && reading.request == null && reading.runGeneration == run &&
            reading.fingerprint == fingerprint && session.detailFingerprint == fingerprint &&
            session.imagePagingProgress?.fingerprint == fingerprint &&
            window.packageName == targetPackage() && window.windowId >= 0 &&
            phase == AccountBrowsePhase.DETAIL_DWELL && canExecuteAutomaticStep()
        ) {
            // The caller supplied the fresh observed window. Fill only the missing request
            // in the existing visit, preserving its plan, dwell and confirmed cursor.
            val request = BrowseContentRequest(BrowsePageKind.IMAGE_VIEWER, fingerprint, window, run, reading.visitId)
            sessionStateOwner.update { snapshot ->
                if (snapshot.imageReading == reading) snapshot.copy(imageReading = reading.copy(request = request))
                else snapshot
            }
            recordAdaptiveReading("IMAGE_CONTENT_REQUEST_BOUND", "MISSING_INITIAL_REQUEST", reading.visitId,
                request, "reuseVisit=true;replan=false")
            return request
        }
        return BrowseContentRequest(BrowsePageKind.IMAGE_VIEWER, fingerprint, window, run, nextReadingVisitId())
    }

    fun imageReadingDelayMs(fingerprint: String): Long {
        val reading = sessionStateOwner.snapshot().imageReading?.takeIf { it.fingerprint == fingerprint } ?: return 0L
        val now = readingClockMs()
        val resumed = reading.resume(now)
        if (resumed != reading) {
            val resumeDelay = (resumed.wait.dueAt - now).coerceAtLeast(0)
            sessionStateOwner.update {
                val paging = it.imagePagingProgress
                it.copy(imageReading = resumed, imagePagingProgress = if (
                    paging != null && !paging.finished && !paging.awaitingVerification
                ) paging.copy(deadlineAt = paging.deadlineAt + resumeDelay) else paging)
            }
        }
        return (resumed.wait.dueAt - now).coerceAtLeast(0)
    }

    /** Read-only image evidence initializes the Feature-owned visit cursor; no gesture admission. */
    fun initializeImagePaging(
        page: BrowsePageEvidence,
        readImagePosition: (BrowsePageEvidence) -> ImageIndexReadResult,
        navigationActionVerifyTimeoutMs: Long,
        addLog: (String) -> Unit,
        content: BrowseContentEvidence? = null,
        contentRequest: BrowseContentRequest? = null
    ) {
        // A newly initialized visit cannot inherit the preceding recovery trace.
        recoveryOutcomeEvidence = null
        sessionStateOwner.update { it.copy(imagePagingProgress = null, imageReading = null) }
        if (page.pageKind != BrowsePageKind.IMAGE_VIEWER) return
        val matchingContent = (content as? BrowseContentEvidence.Image)?.takeIf { it.request == contentRequest }
        val sampledIndex = matchingContent?.index as? ImageIndexReadResult.Confirmed
        val evidence = sampledIndex?.takeIf {
            matchingContent.incompleteReason == null && it.targetWindow == page.observedWindow &&
                it.viewport?.isEmpty == false
        } ?: (readImagePosition(page) as? ImageIndexReadResult.Confirmed)
        val samePosition = sampledIndex == null || (
            evidence?.position == sampledIndex.position && evidence?.targetWindow == sampledIndex.targetWindow
        )
        val tier = ImageReadingTier.from(
            evidence?.position?.total, matchingContent?.likes?.takeIf { samePosition }, matchingContent?.comments?.takeIf { samePosition }
        )
        val readingNow = readingClockMs()
        val reading = if (content == null) null
        else ImageReadingProgress(page.fingerprint, contentRequest, tier,
            visitId = contentRequest?.visitId ?: nextReadingVisitId(),
            runGeneration = currentRunGeneration()
        ).readNext(readingNow, readingRandom)
        val plan = if (reading == null) {
            evidence?.let { ImageBrowsePlanningPolicy.plan(it.position) }
        } else evidence?.let {
            ImageBrowsePlanningPolicy.plan(it.position, readingRandom, tier)
        }
        val progress = ImagePagingProgress(
            fingerprint = page.fingerprint, plan = plan,
            deadlineAt = if (reading == null) {
                session.detailDwellDueAt + navigationActionVerifyTimeoutMs
            } else {
                System.currentTimeMillis() + navigationActionVerifyTimeoutMs + (reading.wait.dueAt - readingNow)
            },
            finished = evidence?.position?.total == 1
        )
        sessionStateOwner.update { it.copy(imagePagingProgress = progress, imageReading = reading) }
        if (evidence?.position?.total == 1 && matchingContent?.overlay != ImageCommentOverlay.OPEN)
            recordBusinessBoundary(BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED, "SINGLE_IMAGE_INDEX_CONFIRMED")
        if (reading != null) {
            val quality = when {
                evidence == null || matchingContent == null || !samePosition -> "UNAVAILABLE"
                matchingContent.incompleteReason != null || matchingContent.likes is BrowseContentCount.Unknown ||
                    matchingContent.comments is BrowseContentCount.Unknown -> "PARTIAL"
                else -> "CONFIRMED"
            }
            recordAdaptiveReading("IMAGE_READING_STARTED", quality, reading.visitId, reading.request,
                "tier=${tier.name};planned=${plan?.swipeCount ?: 0};confirmed=0;" +
                    "remainingMs=${reading.wait.remainingAt(readingNow)};overlay=${matchingContent?.overlay ?: ImageCommentOverlay.UNKNOWN};" +
                    "likesKnown=${matchingContent?.likes is BrowseContentCount.Known};" +
                    "commentsKnown=${matchingContent?.comments is BrowseContentCount.Known};" +
                    "viewport=${evidence?.viewport?.isEmpty == false};" +
                    "missing=${matchingContent?.incompleteReason?.name ?: (content as? BrowseContentEvidence.Unknown)?.reason?.name}")
        }
        addLog("图片翻阅计划[INIT]：direction=${plan?.direction}；count=${plan?.swipeCount}；tier=${reading?.tier}")
    }

    /** Commit only the already verified swipe from the existing image decision branch. */
    fun markImagePagingVerified(progress: ImagePagingProgress, nextDeadlineAt: Long): ImagePagingProgress {
        val verified = progress.markVerified(nextDeadlineAt)
        val reading = sessionStateOwner.snapshot().imageReading
        if (reading == null) {
            session.imagePagingProgress = verified
        } else {
            val now = readingClockMs()
            val next = reading.readNext(now, readingRandom)
            val afterReading = verified.copy(deadlineAt = nextDeadlineAt + (next.wait.dueAt - now))
            sessionStateOwner.update { it.copy(imagePagingProgress = afterReading, imageReading = next) }
            recordAdaptiveReading("IMAGE_READING_WAIT", "INDEX_CONFIRMED", next.visitId, next.request,
                "tier=${next.tier.name};planned=${verified.plan?.swipeCount ?: 0};" +
                    "confirmed=${verified.confirmedSwipes};remainingMs=${next.wait.remainingAt(now)}",
                actionId = progress.pendingActionId)
        }
        if (verified.finished && !verified.stopAfterVerification &&
            verified.confirmedSwipes == verified.plan?.swipeCount)
            recordBusinessBoundary(BusinessCycleBoundary.BROWSE_IMAGE_VERIFIED, "PLANNED_IMAGE_SWIPES_CONFIRMED")
        recordBrowseRecovery(recoveryOutcomeEvidence, phase.name, "IMAGE_VIEWER",
            "FRESH_IMAGE_INDEX_VERIFIED", "IMAGE_SWIPE_CONFIRMED")
        return verified
    }

    /** The Feature owner updates return samples before applying the unchanged verification policy. */
    fun observeFeedReturn(
        currentSnapshot: String,
        isFeedList: Boolean,
        positionMatches: Boolean,
        requiredSamples: Int
    ): FeedReturnVerificationPolicy.Decision {
        val stability = FeedReturnStability.update(
            previousSnapshot = session.lastReturnedSnapshot,
            previousSamples = session.returnedStableSamples,
            currentSnapshot = currentSnapshot,
            isFeedPage = isFeedList,
            positionMatches = positionMatches,
            requiredSamples = requiredSamples
        )
        session.lastReturnedSnapshot = stability.lastSnapshot
        session.returnedStableSamples = stability.stableSamples
        return FeedReturnVerificationPolicy.decide(
            isFeedPage = isFeedList,
            positionMatches = positionMatches,
            positionStable = stability.isStable,
            deadlineReached = System.currentTimeMillis() >= session.deadlineAt
        ).also { decision ->
            if (decision == FeedReturnVerificationPolicy.Decision.RESTORED) {
                recordBrowseRecovery(recoveryOutcomeEvidence, phase.name, "DYNAMIC_FEED",
                    "ORIGINAL_POSITION_VERIFIED", "FEED_POSITION_VERIFIED")
                recoveryOutcomeEvidence = null
            }
        }
    }

    /** Project the existing session facts for the interaction classifiers. */
    fun interactionContext(
        isMainActivity: (String) -> Boolean,
        isDetailActivity: (String) -> Boolean
    ): AccountBrowseInteractionContext = AccountBrowseInteractionContext(
        phase = phase,
        isMainActivity = isMainActivity(session.currentActivityClass),
        isDetailActivity = isDetailActivity(session.currentActivityClass),
        touchActive = session.touchActive,
        lastGlobalTouchEventAt = session.lastGlobalTouchEventAt,
        lastGlobalTouchEventName = session.lastGlobalTouchEventName,
        lastGlobalTouchDuringGesture = session.lastGlobalTouchDuringGesture,
        gestureInFlight = session.gestureInFlight,
        ignoreManualEventsUntil = session.ignoreManualEventsUntil,
        programmaticActionLabel = session.programmaticActionLabel,
        programmaticActionKind = session.programmaticActionKind,
        dynamicTabWaitStartedAt = session.dynamicTabWaitStartedAt,
        feedRefreshRecoveryActive = session.feedRefreshRecoveryActive,
        detailDwellStartedAt = session.detailDwellStartedAt,
        feedRefreshActionAt = session.feedRefreshActionAt
    )

    fun scheduleStep(delayMs: Long) = stepScheduler.schedule(delayMs)

    // Retain the original visit and phase. Only known non-dispatch uses this cadence;
    // the next ordinary step re-reads the page and locates a new return component.
    private var deferredReturnRecheckAttempt = 0

    fun scheduleDeferredReturnRecheck() {
        if (!isSessionEnabled() || phase == AccountBrowsePhase.IDLE ||
            phase == AccountBrowsePhase.PAUSED || recoveryState() != RecoveryTransactionState.ACTIVE
        ) return
        deferredReturnRecheckAttempt = (deferredReturnRecheckAttempt + 1)
            .coerceAtMost(RecoveryScheduler.fastRetryCount + 1)
        val delay = RecoveryScheduler.readOnlyRetryDelayMs(deferredReturnRecheckAttempt)
        cancelScheduledStep()
        scheduleStep(delay)
    }

    fun resetDeferredReturnRecheck() { deferredReturnRecheckAttempt = 0 }

    /** A page observer cannot decide phases or advance tasks; runtime owns that decision. */
    fun onCoalescedPageObservation(eligiblePhases: Set<AccountBrowsePhase>, delayMs: Long) {
        if (!isSessionEnabled() || isTouchActive() || phase == AccountBrowsePhase.IDLE) return
        // Recovery observations are not ordinary business steps. A coalesced event can
        // supply the first fresh page sample even in a phase that has no normal event wake.
        // The existing read-only observer decides validity; invalid events never grant writes
        // or reset the recovery backoff.
        if (dynamicPageRecovery.state() in setOf(
                RecoveryTransactionState.RECOVERING, RecoveryTransactionState.VERIFYING
            )
        ) {
            onReadOnlyRecoveryObservation()
            return
        }
        if (phase !in eligiblePhases) return
        scheduleStep(delayMs)
    }

    fun cancelScheduledStep() = stepScheduler.cancel()

    /**
     * AccountBrowse Runtime owns the session snapshot. The exposed port is a command surface whose
     * setters atomically replace the private immutable snapshot; adapters never receive storage.
     */
    private val sessionStateOwner = AccountBrowseSessionStateOwner()
    val session: AccountBrowseSessionStatePort = sessionStateOwner.port
    private var restoredCheckpointPhase: AccountBrowsePhase? = null
    private var restoredBusinessCheckpoint: AccountBrowseCheckpoint? = null
    private var verifiedFeedAwaitingPhaseResume: String? = null
    private var preparedRecoveryGeneration: Long? = null
    // Diagnostic correlation only. Never consulted by an admission, retry or phase decision.
    private var recoveryOutcomeEvidence: UnifiedRecoveryTransactionManager.TransactionSnapshot? = null
    private val checkpointAdapter = AccountBrowseRecoveryCheckpointAdapter()

    private val stateMachine = AccountBrowseStateMachine()
    val phase: AccountBrowsePhase
        get() = stateMachine.phase

    init {
        if (!pageSelectedStartup) checkpointRepository?.load()?.let { checkpoint ->
            restoredBusinessCheckpoint = checkpoint
            restoredCheckpointPhase = runCatching { AccountBrowsePhase.valueOf(checkpoint.phase) }
                .getOrDefault(AccountBrowsePhase.PAUSED)
            // A restored checkpoint is never executable immediately. The workflow must first
            // re-observe the page and satisfy the shared two-sample verification gate.
            stateMachine.transitionTo(AccountBrowsePhase.PAUSED)
            dynamicPageRecovery.restoreFromCheckpoint(checkpoint.savedAtEpochMs)
            sessionStateOwner.update { current ->
                current.copy(
                    sourceFingerprint = checkpoint.sourceFingerprint,
                    detailFingerprint = checkpoint.detailFingerprint,
                    lastStableFingerprint = checkpoint.lastStableFingerprint,
                    sourceSnapshot = checkpoint.sourceSnapshot,
                    currentActivityClass = checkpoint.currentActivityClass,
                    imageBrowserActive = checkpoint.imageBrowserActive,
                    swipeCount = checkpoint.swipeCount,
                    feedRefreshRecoveryActive = checkpoint.feedRefreshRecoveryActive,
                    feedRefreshLastSnapshot = checkpoint.feedRefreshLastSnapshot
                )
            }
        }
    }

    /** Restore only when the current business run still has a valid checkpoint. */
    fun restoreAfterServiceReconnect(): Boolean {
        val checkpoint = checkpointRepository?.load() ?: return false
        restoredBusinessCheckpoint = checkpoint
        recoveryOutcomeEvidence = null
        preparedRecoveryGeneration = null
        // Restore durable progress only. A new feed read will supply all current locators,
        // verification samples, window identities and action deadlines.
        session.swipeCount = checkpoint.swipeCount
        verifiedFeedAwaitingPhaseResume = null
        restoredCheckpointPhase = runCatching { AccountBrowsePhase.valueOf(checkpoint.phase) }
            .getOrDefault(AccountBrowsePhase.PAUSED)
        // Old execution state and gestures must never be resumed before fresh page verification.
        stateMachine.transitionTo(AccountBrowsePhase.PAUSED)
        dynamicPageRecovery.restoreAfterServiceReconnect()
        return true
    }

    /** Cancel read-only recovery observations without starting another recovery transaction. */
    fun suspendRecoveryObservation() = dynamicPageRecovery.suspendForServiceDisconnect()

    /** Reset transient execution state; persisted progress and recovery schedule survive. */
    fun suspendSession() {
        resetDeferredReturnRecheck()
        finishCardAdmissionEpisode("INTERRUPTED")
        cancelScheduledStep()
        dynamicPageRecovery.suspendAndResetVolatileState()
        recoveryOutcomeEvidence = null
        preparedRecoveryGeneration = null
        stateMachine.reset()
        restoredCheckpointPhase = null
        restoredBusinessCheckpoint = null
        verifiedFeedAwaitingPhaseResume = null
        // The Android adapter restores overlay touchability before entering this boundary.
        // Unlike ordinary reset, completed page-exit cleanup retains no overlay latch.
        sessionStateOwner.resetAfterPlatformCleanup()
    }

    fun saveCheckpointBeforePageExit() {
        if (phase != AccountBrowsePhase.IDLE && restoredBusinessCheckpoint == null) persistCheckpoint()
    }

    fun hasPendingCheckpointVerification(): Boolean = restoredCheckpointPhase != null

    /** Moves a restored session into a read-only feed verification phase. */
    fun beginCheckpointVerification(): Boolean {
        if (restoredCheckpointPhase == null) return false
        transitionTo(AccountBrowsePhase.WAIT_FOR_FEED_STABLE)
        return true
    }

    /** Normalizes page-observation uncertainty before any AccountBrowse action is authorized. */
    fun observeRecoveryPage(page: BrowsePageEvidence): RecoveryTransactionState {
        val previous = dynamicPageRecovery.state()
        if (previous == RecoveryTransactionState.ACTIVE) preparedRecoveryGeneration = null
        val state = dynamicPageRecovery.observePage(page)
        if (state != RecoveryTransactionState.ACTIVE) {
            suspendDetailReading()
            verifiedFeedAwaitingPhaseResume = null
        }
        if (previous == RecoveryTransactionState.ACTIVE && state == RecoveryTransactionState.RECOVERING) {
            recoveryOutcomeEvidence = null
            recordBrowseRecovery(recoveryTransactionManager?.snapshot("ACCOUNT_BROWSE"),
                phase.name, "FRESH_PAGE_OBSERVATION", page.reason, "RECOVERY_ROUTE_SELECTED")
        }
        return state
    }

    private fun recordBrowseRecovery(
        transaction: UnifiedRecoveryTransactionManager.TransactionSnapshot?,
        originalPhase: String, target: String, reason: String, result: String
    ) {
        if (transaction == null) return
        val progress = session.imagePagingProgress
        recoveryTransactionManager?.recordBusinessRecovery(
            transaction.taskId, transaction.checkpointId, transaction.runGeneration,
            originalPhase, target, reason,
            "sourceRetained=${session.sourceFingerprint.isNotBlank()};imagePending=${progress?.awaitingVerification == true};confirmed=${progress?.confirmedSwipes ?: 0}",
            result
        )
    }

    fun recoveryState(): RecoveryTransactionState = dynamicPageRecovery.state()

    /** Read-only veto at the final platform authority, including queued actions.
     * Do not query the synchronized mode coordinator from inside the lease barrier. */
    fun isRecoveryWriteBlocked(): Boolean =
        dynamicPageRecovery.state() != RecoveryTransactionState.ACTIVE || isTouchActive()

    /**
     * A reserved task slot is not authorization to dispatch a delayed UI action.
     * Recheck the existing interaction policy at the actual dispatch boundary.
     */
    fun canExecuteAutomaticStep(): Boolean = interactionPolicy.mayPerformAutomaticStep(
        sessionEnabled = isSessionEnabled(),
        touchActive = isTouchActive(),
        phase = phase,
        recoveryState = dynamicPageRecovery.state()
    )

    fun recoveryStableSamples(): Int = dynamicPageRecovery.stableSamples()

    /** Touch only changes observation cadence; it never establishes a manual-resume latch. */
    fun onUserInteractionStarted() {
        // A physical interaction revokes the automation's ownership of a comment sheet.
        // Never adopt or close a user-controlled sheet using an earlier open receipt.
        updateImageComment {
            if (it.stage != ImageCommentReadingStage.DONE || it.ownsReturn)
                it.copy(stage = ImageCommentReadingStage.ABANDONED, completed = false) else it
        }
        sessionStateOwner.update { snapshot ->
            val progress = snapshot.detailReading ?: return@update snapshot
            val pending = progress.pending ?: return@update snapshot
            snapshot.copy(detailReading = progress.copy(pending = pending.copy(
                dispatchedAtUptime = null, positionObserved = false, mayVerify = false
            )))
        }
        dynamicPageRecovery.onUserInteractionStarted()
    }

    fun onUserInteractionEnded() = dynamicPageRecovery.onUserInteractionEnded()

    /**
     * Replaces the dynamic-feed-local stableSamples decision with the shared two-sample gate.
     * The caller still owns fingerprint extraction and all feed actions.
     */
    fun observeDynamicFeedFingerprint(
        fingerprint: String,
        page: BrowsePageEvidence? = null,
        routeVerified: Boolean = false
    ): Boolean {
        val checkpoint = restoredBusinessCheckpoint
        if (checkpoint != null) {
            // A verified route and newly inspected feed are required; stored business data
            // alone never proves that the page is ready for an action.
            if (!routeVerified || page == null ||
                page.pageKind != BrowsePageKind.DYNAMIC_FEED ||
                page.packageName != targetPackage() ||
                page.confidence < 80 ||
                !page.windowAvailable ||
                page.fingerprint.isBlank() ||
                fingerprint.isBlank()
            ) {
                dynamicPageRecovery.invalidateRestoredCheckpointEvidence()
                return false
            }
            val unified = runCatching {
                checkpointAdapter.adapt(
                    checkpoint,
                    RecoveryCheckpointAdapterContext(
                        checkpointId = "account-browse-checkpoint",
                        runGeneration = currentRunGeneration().coerceAtLeast(0L),
                        targetPackage = targetPackage(),
                        pageType = page.pageKind.name,
                        pageFingerprint = fingerprint,
                        recoveryReason = "CHECKPOINT_LOADED"
                    )
                )
            }.getOrElse {
                // Invalid persisted metadata must not bypass the checkpoint verification gate.
                dynamicPageRecovery.invalidateRestoredCheckpointEvidence()
                onLog("自动浏览统一检查点适配未通过；保留只读恢复观察，不执行自动操作")
                return false
            }
            if (!dynamicPageRecovery.observeRestoredCheckpoint(unified, page)) return false
            restoredBusinessCheckpoint = null
            restoredCheckpointPhase = null
            preparedRecoveryGeneration = null
            // Keep the existing WAIT_FOR_FEED_STABLE -> FIRST_SWIPE_COUNTDOWN transition.
            // A later, fresh feed read in that phase must still agree with this fingerprint.
            verifiedFeedAwaitingPhaseResume = fingerprint
            return true
        }

        val pendingVerifiedFingerprint = verifiedFeedAwaitingPhaseResume
        if (pendingVerifiedFingerprint != null) {
            verifiedFeedAwaitingPhaseResume = null
            if (routeVerified && page != null &&
                page.pageKind == BrowsePageKind.DYNAMIC_FEED &&
                page.packageName == targetPackage() &&
                page.confidence >= 80 && page.windowAvailable &&
                page.fingerprint.isNotBlank() &&
                fingerprint == pendingVerifiedFingerprint
            ) {
                return true
            }
            dynamicPageRecovery.rejectVerifiedFeedBeforeResume()
            return false
        }

        if (!dynamicPageRecovery.observeFingerprint(fingerprint)) return false
        preparedRecoveryGeneration = null
        restoredCheckpointPhase = null
        return true
    }

    /**
     * The independent recovery callback contributes evidence only. When it finishes
     * WAIT_FOR_FEED_STABLE, the original phase still needs its own fresh matching read
     * before countdown; do not start another verification round or replay a gesture.
     */
    fun observeDynamicFeedFingerprintReadOnly(
        fingerprint: String,
        page: BrowsePageEvidence,
        routeVerified: Boolean
    ): Boolean {
        if (!isSessionEnabled() || phase == AccountBrowsePhase.IDLE ||
            dynamicPageRecovery.state() == RecoveryTransactionState.ACTIVE
        ) return false
        val confirmed = !isTouchActive() && routeVerified && page.pageKind == BrowsePageKind.DYNAMIC_FEED &&
            page.packageName == targetPackage() && page.confidence >= 80 &&
            page.windowAvailable && page.fingerprint.isNotBlank()
        val freshFingerprint = if (confirmed) fingerprint else ""
        val transaction = recoveryTransactionManager?.snapshot("ACCOUNT_BROWSE")
        val recovered = observeDynamicFeedFingerprint(freshFingerprint, page, confirmed)
        if (recovered && phase == AccountBrowsePhase.WAIT_FOR_FEED_STABLE) {
            verifiedFeedAwaitingPhaseResume = freshFingerprint
        }
        if (recovered) {
            recoveryOutcomeEvidence = transaction
            recordBrowseRecovery(transaction, phase.name, "DYNAMIC_FEED",
                "FRESH_FEED_VERIFIED", "FEED_EVIDENCE_READY_POSITION_NOT_YET_VERIFIED")
        }
        return recovered
    }

    /**
     * A live detail phase can recover from fresh detail evidence without navigating
     * away to the feed. Persisted checkpoint restoration still requires its own feed
     * verifier. This method neither changes the phase nor grants a UI lease.
     */
    fun clearCardEntryEvidence() { session.cardEntryEvidence = null }

    /** Shared card-entry evidence for the live visit; does not grant another lease. */
    private fun matchesObservedCardChild(page: BrowsePageEvidence, entry: BrowseCardEntryEvidence): Boolean {
        val window = page.observedWindow ?: return false
        return page.pageKind.isDynamicContent && page.confidence >= 80 &&
            entry.runGeneration == currentRunGeneration() && window.packageName == entry.source.packageName &&
            window.generation >= entry.source.generation &&
            (window.windowId == entry.source.windowId || window.generation > entry.source.generation) &&
            entry.destination?.let {
                it.targetWindowId == window.windowId && it.targetPageGeneration == window.generation &&
                    it.targetActivityClass == window.activityClass
            } != false
    }

    /** Keep the real card receipt only when it can belong to this positively observed child. */
    fun retainCardEntryForObservedChild(page: BrowsePageEvidence) {
        val entry = session.cardEntryEvidence ?: return
        if (phase != AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD || !entry.completed ||
            isTouchActive() || !matchesObservedCardChild(page, entry)
        ) clearCardEntryEvidence()
    }

    /** Positive current route evidence from the existing phase/visit, independent of action readiness. */
    fun ownsObservedBrowsePage(page: BrowsePageEvidence, returnedFromMedia: Boolean = false): Boolean {
        val window = page.observedWindow ?: return false
        if (!page.windowAvailable || page.confidence < 80 || page.fingerprint.isBlank() ||
            page.obstructionEvidence != null || page.packageName != targetPackage() ||
            window.packageName != page.packageName || page.windowId != window.windowId ||
            window.windowId < 0 || window.generation < 0L
        ) return false
        val navigationPhase = phase in setOf(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB,
            AccountBrowsePhase.VERIFY_NAVIGATION_ACTION, AccountBrowsePhase.REFRESH_DYNAMIC_FEED,
            AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH, AccountBrowsePhase.WAIT_FOR_FEED_STABLE)
        if (page.pageKind == BrowsePageKind.HOME) return navigationPhase
        if (restoredBusinessCheckpoint != null) return false
        if (page.pageKind == BrowsePageKind.LOCATION_FEED) return matchesLocationRecoveryWindow(window)
        if (!page.pageKind.isDynamicContent) return false
        // Known dynamic content is a valid input to the existing navigation recovery, not
        // evidence that an arbitrary UNKNOWN page is a child. The return target is still guarded.
        if (phase == AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB ||
            phase == AccountBrowsePhase.VERIFY_NAVIGATION_ACTION
        ) return true
        val visit = sessionStateOwner.snapshot()
        if (visit.sourceFingerprint.isBlank() || visit.sourceSnapshot.isBlank() ||
            page.fingerprint == visit.sourceFingerprint
        ) return false
        return when (phase) {
            AccountBrowsePhase.WAIT_FOR_CARD_OPEN ->
                visit.cardEntryEvidence?.let { matchesObservedCardChild(page, it) } == true
            AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD ->
                visit.cardEntryEvidence?.let { it.completed && matchesObservedCardChild(page, it) } == true ||
                    (visit.stableSamples > 0 && visit.lastStableFingerprint == page.fingerprint)
            AccountBrowsePhase.DETAIL_DWELL -> visit.detailFingerprint == page.fingerprint
            AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN,
            AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE ->
                visit.detailFingerprint.isNotBlank() && (visit.detailFingerprint == page.fingerprint ||
                    visit.imageBrowserActive)
            AccountBrowsePhase.WAIT_FOR_LIST_RETURN ->
                visit.detailFingerprint == page.fingerprint || matchesMediaParentDetail(page, returnedFromMedia) ||
                    (visit.detailFingerprint.isBlank() &&
                        visit.cardEntryEvidence?.let { it.completed && matchesObservedCardChild(page, it) } == true)
            else -> false
        }
    }

    fun recordCardEntryDispatch(source: com.freedom.core.accessibility.api.WindowRef, dispatchedAtUptimeMs: Long) {
        if (phase != AccountBrowsePhase.WAIT_FOR_CARD_OPEN || source.windowId < 0 ||
            source.packageName != targetPackage() || dispatchedAtUptimeMs < 0L ||
            session.sourceFingerprint.isBlank() || session.sourceSnapshot.isBlank()) return
        session.cardEntryEvidence = BrowseCardEntryEvidence(source, currentRunGeneration(), dispatchedAtUptimeMs)
    }

    fun completeCardEntryDispatch() {
        session.cardEntryEvidence?.let { session.cardEntryEvidence = it.copy(completed = true) }
    }

    fun attachCardNavigation(transition: com.freedom.core.accessibility.events.SelfNavigationTransition) {
        val entry = session.cardEntryEvidence ?: return
        if (phase !in setOf(AccountBrowsePhase.WAIT_FOR_CARD_OPEN, AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD) ||
            entry.runGeneration != currentRunGeneration() || entry.destination != null ||
            transition.sourcePageGeneration != entry.source.generation ||
            transition.targetPageGeneration <= entry.source.generation ||
            transition.targetWindowId < 0 || transition.targetWindowId == entry.source.windowId ||
            transition.transitionAtUptimeMs < entry.dispatchedAtUptimeMs ||
            transition.actionId.isBlank() || isTouchActive()) return
        session.cardEntryEvidence = entry.copy(destination = transition)
    }

    /** Does not grant a lease; the normal runtime, recovery and global write gates still apply. */
    fun isLocationRecoveryWindow(window: com.freedom.core.accessibility.api.WindowRef): Boolean =
        isSessionEnabled() && !isTouchActive() && matchesLocationRecoveryWindow(window)

    private fun matchesLocationRecoveryWindow(window: WindowRef): Boolean {
        val entry = session.cardEntryEvidence ?: return false
        val destination = entry.destination ?: return false
        return restoredBusinessCheckpoint == null &&
            (phase in setOf(AccountBrowsePhase.WAIT_FOR_CARD_OPEN, AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD) ||
                (phase == AccountBrowsePhase.WAIT_FOR_LIST_RETURN && session.detailFingerprint.isBlank())) &&
            (phase == AccountBrowsePhase.WAIT_FOR_CARD_OPEN || entry.completed) &&
            entry.runGeneration == currentRunGeneration() && session.sourceFingerprint.isNotBlank() &&
            session.sourceSnapshot.isNotBlank() && window.packageName == targetPackage() &&
            window.windowId == destination.targetWindowId && window.generation == destination.targetPageGeneration &&
            window.activityClass == destination.targetActivityClass
    }

    fun observeDetailFingerprintReadOnly(
        page: BrowsePageEvidence,
        identityConfirmed: Boolean,
        navigationActionVerifyTimeoutMs: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        require(navigationActionVerifyTimeoutMs > 0L)
        if (!isSessionEnabled() || restoredBusinessCheckpoint != null ||
            dynamicPageRecovery.state() == RecoveryTransactionState.ACTIVE ||
            phase !in setOf(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD,
                AccountBrowsePhase.DETAIL_DWELL, AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE,
                AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN, AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        ) return false
        val location = page.pageKind == BrowsePageKind.LOCATION_FEED &&
            page.locationWindow?.let(::isLocationRecoveryWindow) == true
        val confirmed = !isTouchActive() && identityConfirmed && (page.pageKind.isDynamicContent || location) &&
            page.packageName == targetPackage() && page.confidence >= 80 &&
            page.windowAvailable && page.fingerprint.isNotBlank() &&
            session.sourceFingerprint.isNotBlank() && page.fingerprint != session.sourceFingerprint
        // Detail and feed observations must never count as two samples of one page.
        val fingerprint = if (confirmed) "${if (location) "location" else "detail"}:${page.fingerprint}" else ""
        val transaction = recoveryTransactionManager?.snapshot("ACCOUNT_BROWSE")
        return dynamicPageRecovery.observeFingerprint(fingerprint).also { recovered ->
            if (recovered) {
                recoveryOutcomeEvidence = transaction
                preparedRecoveryGeneration = null
                // Only the existing recovery's two positive samples can replace the old
                // detail binding. A changed fingerprint is not proof of the old child or
                // its pending actions: retire that child, keep the parent list checkpoint,
                // then use the ordinary guarded detail-return path, without replay.
                if (confirmed && page.pageKind.isDynamicContent && phase == AccountBrowsePhase.DETAIL_DWELL &&
                    session.detailFingerprint.isNotBlank() && session.detailFingerprint != page.fingerprint
                ) {
                    recordBrowseRecovery(transaction, phase.name, page.pageKind.name,
                        "VERIFIED_DETAIL_BINDING_CHANGED", "OLD_CHILD_RETIRED")
                    sessionStateOwner.update { it.copy(
                        detailFingerprint = page.fingerprint,
                        detailActivityClass = page.activityClass,
                        detailReading = null,
                        imageReading = null,
                        imagePagingProgress = null,
                        cardEntryEvidence = null
                    ) }
                    onLog("BROWSE_DETAIL_RECOVERY_REBOUND oldChildRetired=true;replay=false")
                    return@also
                }
                // A temporary obstruction is not an image verification opportunity.
                // Once the original window earns both fresh samples, reacquire the
                // index within the existing timeout. Do not count or replay a swipe.
                if (page.pageKind == BrowsePageKind.IMAGE_VIEWER) {
                    val progress = session.imagePagingProgress
                    if (progress?.fingerprint != page.fingerprint) recoveryOutcomeEvidence = null
                    val renewed = progress?.resumeVerificationAfterRecovery(
                        page.fingerprint, nowMillis + navigationActionVerifyTimeoutMs
                    )
                    if (renewed != null && renewed != progress) {
                        session.imagePagingProgress = renewed
                        onLog("BROWSE_IMAGE_RECOVERY_VERIFICATION_REARMED awaitingResult=${renewed.awaitingVerification};" +
                            "confirmedSwipes=${renewed.confirmedSwipes};replay=false")
                        recordBrowseRecovery(transaction, phase.name, "IMAGE_VIEWER",
                            "ORIGINAL_IMAGE_WINDOW_VERIFIED", "IMAGE_VERIFICATION_REARMED")
                    }
                }
            }
        }
    }

    /**
     * A confirmed feed during a live content visit means the visit has ended,
     * regardless of whether BACK, a user action or the app caused the return.
     * This permits only the existing list-position verification phase.
     */
    fun canResumeFeedReturn(page: BrowsePageEvidence, routeVerified: Boolean): Boolean =
        restoredBusinessCheckpoint == null && canExecuteAutomaticStep() &&
            phase in setOf(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD,
                AccountBrowsePhase.DETAIL_DWELL, AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN,
                AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE) &&
            session.sourceFingerprint.isNotBlank() && routeVerified &&
            page.pageKind == BrowsePageKind.DYNAMIC_FEED && page.packageName == targetPackage() &&
            page.windowAvailable && page.confidence >= 80 && page.fingerprint.isNotBlank()

    /** A media BACK may expose its ordinary parent detail, not the source list.
     * This is phase reconciliation only; the original load/return gates still own UI writes.
     */
    fun canResumeMediaParentDetail(page: BrowsePageEvidence, returnedFromMedia: Boolean): Boolean =
        canExecuteAutomaticStep() && matchesMediaParentDetail(page, returnedFromMedia)

    private fun matchesMediaParentDetail(page: BrowsePageEvidence, returnedFromMedia: Boolean): Boolean =
        returnedFromMedia && restoredBusinessCheckpoint == null &&
            phase == AccountBrowsePhase.WAIT_FOR_LIST_RETURN &&
            session.sourceFingerprint.isNotBlank() && session.sourceSnapshot.isNotBlank() &&
            session.detailFingerprint.isNotBlank() && page.pageKind == BrowsePageKind.DETAIL &&
            page.packageName == targetPackage() && page.windowAvailable && page.confidence >= 80 &&
            page.fingerprint.isNotBlank() && page.fingerprint != session.sourceFingerprint &&
            page.fingerprint != session.detailFingerprint

    /** The AccountBrowse workflow owns all phase transitions. */
    fun transitionTo(nextPhase: AccountBrowsePhase) {
        if (phase != nextPhase) resetDeferredReturnRecheck()
        stateMachine.transitionTo(nextPhase)
        persistCheckpoint()
    }

    private fun persistCheckpoint() {
        // A provisional recovery phase must not overwrite the original durable cursor.
        if (restoredBusinessCheckpoint != null) return
        val snapshot = sessionStateOwner.snapshot()
        checkpointRepository?.save(
            AccountBrowseCheckpoint(
                phase = phase.name,
                sourceFingerprint = snapshot.sourceFingerprint,
                detailFingerprint = snapshot.detailFingerprint,
                lastStableFingerprint = snapshot.lastStableFingerprint,
                sourceSnapshot = snapshot.sourceSnapshot,
                currentActivityClass = snapshot.currentActivityClass,
                imageBrowserActive = snapshot.imageBrowserActive,
                swipeCount = snapshot.swipeCount,
                feedRefreshRecoveryActive = snapshot.feedRefreshRecoveryActive,
                feedRefreshLastSnapshot = snapshot.feedRefreshLastSnapshot,
                savedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    /** Allows the shared page router to persist the current browse checkpoint before takeover. */
    fun saveRecoveryCheckpoint() = persistCheckpoint()

    /**
     * Execute the existing phase-to-action mapping.
     *
     * A disabled or departed runtime cannot execute a step or erase a checkpoint.
     * Only the explicit lifecycle stop clears persisted state.
     */
    fun performStep() {
        if (!isSessionEnabled()) {
            // An obsolete scheduled step is not an explicit user stop.
            newStepTrace(-2L)("STEP_GATE_REJECTED", "SESSION_DISABLED")
            cancelScheduledStep()
            return
        }
        if (!interactionPolicy.mayPerformAutomaticStep(
                sessionEnabled = true,
                touchActive = isTouchActive(),
                phase = phase,
                recoveryState = dynamicPageRecovery.state()
            )
        ) {
            newStepTrace(-2L)("STEP_GATE_REJECTED", "INTERACTION_OR_RECOVERY_GATE")
            return
        }

        newStepTrace(-2L)("PHASE_DISPATCHED", phase.name)
        when (phase) {
            AccountBrowsePhase.IDLE,
            AccountBrowsePhase.PAUSED -> return
            AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB -> actions.waitForDynamicTab()
            AccountBrowsePhase.VERIFY_NAVIGATION_ACTION -> actions.verifyNavigationAction()
            AccountBrowsePhase.REFRESH_DYNAMIC_FEED -> actions.refreshDynamicFeed()
            AccountBrowsePhase.VERIFY_DYNAMIC_FEED_REFRESH -> actions.verifyDynamicFeedRefresh()
            AccountBrowsePhase.WAIT_FOR_FEED_STABLE -> actions.waitForFeedStable()
            AccountBrowsePhase.FIRST_SWIPE_COUNTDOWN -> actions.runFirstSwipeCountdown()
            AccountBrowsePhase.WAIT_FOR_LIST_SCROLL -> actions.performFeedScroll()
            AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE -> actions.verifyInitialSwipe()
            AccountBrowsePhase.WAIT_FOR_CARD_OPEN,
            AccountBrowsePhase.WAIT_FOR_SAFE_CARD -> actions.openVisibleFeedCard()
            AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD -> actions.checkDetailPageLoaded()
            AccountBrowsePhase.DETAIL_DWELL -> actions.returnFromDetailPage()
            AccountBrowsePhase.WAIT_FOR_IMAGE_BROWSER_RETURN -> actions.waitForImageBrowserReturn()
            AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE -> actions.waitForDetailRestabilize()
            AccountBrowsePhase.WAIT_FOR_LIST_RETURN -> actions.checkFeedListReturned()
        }
    }

    /**
     * Reset session state while preserving the former Service side-effect order.
     * External Android/UI cleanup is supplied by the caller at the original boundaries.
     */
    fun resetSession(
        beforeReset: () -> Unit,
        afterReset: () -> Unit
    ) {
        beforeReset()
        resetDeferredReturnRecheck()
        finishCardAdmissionEpisode("INTERRUPTED")
        cancelScheduledStep()
        checkpointRepository?.clear()
        stateMachine.reset()
        restoredCheckpointPhase = null
        restoredBusinessCheckpoint = null
        verifiedFeedAwaitingPhaseResume = null
        dynamicPageRecovery.reset()
        recoveryOutcomeEvidence = null
        preparedRecoveryGeneration = null
        session.reset()
        afterReset()
    }

    /**
     * Unknown or unsafe evidence pauses only dangerous operations.  The task remains alive in
     * RECOVERING and the shared scheduler continues fresh, read-only page observations.
     */
    fun requestRecovery(
        reason: String,
        beforePause: () -> Unit,
        hideCountdown: () -> Unit,
        onPauseReasonChanged: (String) -> Unit,
        observationHint: Boolean = false
    ) {
        val generation = currentRunGeneration()
        val state = dynamicPageRecovery.state()
        val interruptedPhase = phase.name
        val alreadyPrepared = preparedRecoveryGeneration == generation &&
            state in setOf(RecoveryTransactionState.RECOVERING, RecoveryTransactionState.VERIFYING)
        // Unattributed target-event notifications may preserve an in-progress sample.
        // Confirmed touch, fresh UNKNOWN and other safety failures remain invalidating.
        if (alreadyPrepared && observationHint && !isTouchActive() &&
            dynamicPageRecovery.continuePendingObservation()
        ) return

        if (!alreadyPrepared) {
            suspendDetailReading()
            beforePause()
            preparedRecoveryGeneration = generation
            session.gestureInFlight = false
            session.countdownRemaining = 0
            hideCountdown()
            session.deadlineAt = 0L
        }
        verifiedFeedAwaitingPhaseResume = null
        dynamicPageRecovery.invalidateRestoredCheckpointEvidence()
        // With no admitted sample left to invalidate, a repeat request need not
        // dispatch UNKNOWN or write another copy of the same checkpoint.
        if (alreadyPrepared && state == RecoveryTransactionState.RECOVERING &&
            dynamicPageRecovery.continuePendingObservation()
        ) return
        if (session.pauseReason != reason) {
            session.pauseReason = reason
            onPauseReasonChanged(reason)
        }
        persistCheckpoint()
        val recoveredState = dynamicPageRecovery.observePage(
            BrowsePageEvidence(
                packageName = "",
                activityClass = "",
                pageKind = com.freedom.features.accountbrowse.ports.BrowsePageKind.UNKNOWN,
                fingerprint = "",
                confidence = 0,
                reason = reason
            )
        )
        if (state == RecoveryTransactionState.ACTIVE && recoveredState == RecoveryTransactionState.RECOVERING) {
            recoveryOutcomeEvidence = null
            recordBrowseRecovery(recoveryTransactionManager?.snapshot("ACCOUNT_BROWSE"),
                interruptedPhase, "FRESH_PAGE_OBSERVATION", reason, "RECOVERY_ROUTE_SELECTED")
        }
    }

    /** Move only recovery-state preparation; Android overlay and Handler operations stay outside. */
    fun beginNavigationRecovery(
        reason: String,
        beforeRecovery: () -> Unit,
        initialDynamicTabWaitTimeoutMs: Long,
        pageStatePollMs: Long,
        currentTimeMillis: () -> Long,
        onStarted: (String) -> Unit,
        scheduleStep: (Long) -> Unit
    ) {
        beforeRecovery()
        resetDeferredReturnRecheck()
        session.pauseReason = reason
        session.navigationActionKey = ""
        session.navigationBeforeActivity = ""
        session.navigationBeforeFingerprint = ""
        session.navigationActionDeadlineAt = 0L
        session.navigationActionAttempts = 0
        session.recoveryBackAttempts = 0
        session.recoveryHomeClickAttempts = 0
        session.recoveryDynamicClickAttempts = 0
        session.dynamicTabClickConfirmed = false
        session.lastDynamicTabWaitReason = ""
        stateMachine.transitionTo(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
        session.deadlineAt = currentTimeMillis() + initialDynamicTabWaitTimeoutMs
        onStarted(reason)
        scheduleStep(pageStatePollMs)
    }

}
