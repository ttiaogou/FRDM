package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.BrowsePageEvidence
import com.freedom.features.accountbrowse.ports.BrowsePageKind
import com.freedom.features.recovery.RecoveryEventDispatcher
import com.freedom.features.recovery.RecoveryEventIdentity
import com.freedom.features.recovery.RecoveryTransactionEvent
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryCheckpoint
import com.freedom.features.recovery.RecoveryCheckpointRestoreSource
import com.freedom.features.recovery.RecoveryCheckpointVerificationCoordinator
import com.freedom.features.recovery.RecoveryCheckpointVerificationResult
import com.freedom.features.recovery.RecoveryVerificationEvidence
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.recovery.UnifiedRecoveryTransactionStateMachine
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager

/**
 * Owns dynamic-page recovery verification without owning page inspection or browse actions.
 * The caller supplies fresh page evidence and remains responsible for scheduling and actions.
 */
class DynamicPageRecovery(
    scheduler: TaskScheduler,
    private val targetPackage: () -> String,
    private val currentRunGeneration: () -> Long,
    private val onLog: (String) -> Unit = {},
    onReadOnlyObservation: () -> Unit = {},
    scheduleRepository: RecoveryScheduleRepository? = null,
    sharedManager: UnifiedRecoveryTransactionManager? = null
) {
    private val recoveryTransactionManager = sharedManager
    private val dispatcher = RecoveryEventDispatcher(
        UnifiedRecoveryTransactionStateMachine(),
        onLog,
        sharedManager = sharedManager
    )
    /** Checkpoint samples start at zero and must never rewind the primary UNKNOWN lane. */
    private val checkpointDispatcher = RecoveryEventDispatcher(
        UnifiedRecoveryTransactionStateMachine(),
        onLog,
        sharedManager = sharedManager,
        managerLaneId = "ACCOUNT_BROWSE_CHECKPOINT"
    )
    /** Independent from the stable-sample count; never reuse an earlier event identity. */
    private var recoveryObservationGeneration = 0L

    private val taskId = "ACCOUNT_BROWSE"
    private val routeId = "account-browse"
    private val checkpointId = "account-browse-checkpoint"
    private val recoveryScheduler = RecoveryScheduler(
        scheduler = scheduler,
        nowEpochMs = System::currentTimeMillis,
        onReadOnlyObservation = { plan ->
            if (plan.runGeneration == currentRunGeneration()) onReadOnlyObservation()
        },
        onLog = onLog,
        scheduleRepository = scheduleRepository
    )

    // The restored-checkpoint branch uses the same dispatcher and read-only scheduler as UNKNOWN.
    // The ordinary dynamic-page recovery branch is unchanged.
    @Volatile private var checkpointVerifier: RecoveryCheckpointVerificationCoordinator? = null
    private var verifiedCheckpointFingerprint: String? = null
    private var checkpointObservationGeneration: Long = 0L
    private var checkpointRestoreSource: RecoveryCheckpointRestoreSource =
        RecoveryCheckpointRestoreSource.PROCESS_RESTART

    fun restoreFromCheckpoint(savedAtEpochMs: Long) {
        restoreObservationPlan(
            if (savedAtEpochMs > 0L) {
                RecoveryTransactionEvent.Source.PROCESS_RESTART
            } else {
                RecoveryTransactionEvent.Source.SERVICE_RECONNECT
            }
        )
    }

    fun suspendForServiceDisconnect() = recoveryScheduler.suspendForServiceDisconnect()

    fun restoreAfterServiceReconnect() =
        restoreObservationPlan(RecoveryTransactionEvent.Source.SERVICE_RECONNECT)

    private fun restoreObservationPlan(source: RecoveryTransactionEvent.Source) {
        // Verification samples and event generation from the old service are no longer valid.
        checkpointVerifier = null
        checkpointDispatcher.reset()
        verifiedCheckpointFingerprint = null
        checkpointObservationGeneration = 0L
        checkpointRestoreSource = if (source == RecoveryTransactionEvent.Source.SERVICE_RECONNECT) {
            RecoveryCheckpointRestoreSource.SERVICE_RECONNECT
        } else {
            RecoveryCheckpointRestoreSource.PROCESS_RESTART
        }
        dispatcher.reset()
        val eventIdentity = identity("CHECKPOINT_LOADED")
        dispatcher.activate(eventIdentity)
        dispatcher.dispatch(RecoveryTransactionEvent.CheckpointLoaded(source), eventIdentity)
        val plan = recoveryScheduler.restorePersisted(eventIdentity)
        onLog(plan.logFields("recovery_plan_rebound_" + source.name))
    }

    /**
     * A persisted AccountBrowse checkpoint is verified only from newly read, confirmed feed
     * evidence. Mapping and route checks remain with the feature runtime; this is a second
     * defense before giving fresh evidence to the shared checkpoint verification coordinator.
     *
     * A changing feed fingerprint resets only its verification samples; the business checkpoint
     * and existing read-only backoff schedule are retained.
     */
    fun observeRestoredCheckpoint(
        checkpoint: RecoveryCheckpoint,
        page: BrowsePageEvidence
    ): Boolean {
        if (checkpoint.taskId != taskId ||
            checkpoint.routeId != routeId ||
            checkpoint.checkpointId != checkpointId ||
            checkpoint.runGeneration != currentRunGeneration() ||
            page.packageName != targetPackage() ||
            page.pageKind != BrowsePageKind.DYNAMIC_FEED ||
            page.confidence < 80 ||
            !page.windowAvailable ||
            page.fingerprint.isBlank() ||
            checkpoint.pageFingerprint.isBlank()
        ) {
            invalidateRestoredCheckpointEvidence()
            return false
        }
        if (checkpointVerifier == null ||
            verifiedCheckpointFingerprint != checkpoint.pageFingerprint
        ) {
            // The expected fingerprint is established from a fresh, route-verified feed read.
            // A changed feed starts a new checkpoint verification lane with zero samples,
            // while retaining the original task UNKNOWN transaction and business checkpoint.
            if (checkpointVerifier != null &&
                verifiedCheckpointFingerprint != checkpoint.pageFingerprint
            ) {
                checkpointDispatcher.currentIdentity()?.let { active ->
                    recoveryTransactionManager?.restartVerificationLane(
                        active, "ACCOUNT_BROWSE_CHECKPOINT"
                    )
                }
            }
            checkpointDispatcher.reset()
            val verifier = RecoveryCheckpointVerificationCoordinator(
                transaction = checkpointDispatcher,
                scheduler = recoveryScheduler,
                onLog = onLog
            )
            checkpointVerifier = verifier
            verifiedCheckpointFingerprint = checkpoint.pageFingerprint
            verifier.restore(checkpoint, checkpointRestoreSource)
        }
        check(checkpointObservationGeneration < Long.MAX_VALUE) {
            "Recovery observation generation exhausted"
        }
        val generation = ++checkpointObservationGeneration
        val result = requireNotNull(checkpointVerifier).observe(
            RecoveryVerificationEvidence(
                packageName = page.packageName,
                pageType = page.pageKind.name,
                pageFingerprint = checkpoint.pageFingerprint,
                targetIdentityFingerprint = checkpoint.targetIdentityFingerprint,
                runGeneration = currentRunGeneration(),
                observationGeneration = generation
            )
        )
        if (result !is RecoveryCheckpointVerificationResult.ResumeReady ||
            result.executionPhase != checkpoint.executionPhase
        ) return false
        if (!requireNotNull(checkpointVerifier).completeResume()) return false
        // The shared checkpoint verifier has provided two fresh verified samples.
        // Only after its explicit acknowledgement may the original UNKNOWN lane
        // be closed; no UI permission is minted by this bookkeeping step.
        dispatcher.currentIdentity()?.let { recoveryTransactionManager?.completeVerified(it) }
        dispatcher.reset()
        checkpointVerifier = null
        checkpointDispatcher.reset()
        verifiedCheckpointFingerprint = null
        onLog("recoveryAction=account_browse_shared_checkpoint_verified; runGeneration=${currentRunGeneration()}")
        return true
    }

    /** A rejected fresh observation must reset the shared verifier's stable-sample counter. */
    fun invalidateRestoredCheckpointEvidence() {
        val verifier = checkpointVerifier ?: return
        check(checkpointObservationGeneration < Long.MAX_VALUE) {
            "Recovery observation generation exhausted"
        }
        verifier.observe(
            RecoveryVerificationEvidence(
                packageName = "",
                pageType = BrowsePageKind.UNKNOWN.name,
                pageFingerprint = "",
                targetIdentityFingerprint = null,
                runGeneration = currentRunGeneration(),
                observationGeneration = ++checkpointObservationGeneration
            )
        )
    }

    /**
     * A feed may change after the shared checkpoint verified it but before the ordinary
     * WAIT_FOR_FEED_STABLE phase consumes that proof. Start a new UNKNOWN transaction with a
     * fresh event generation, rather than reusing the shared verifier's stale event identity.
     */
    fun rejectVerifiedFeedBeforeResume() {
        checkpointVerifier = null
        verifiedCheckpointFingerprint = null
        checkpointObservationGeneration = 0L
        dispatcher.reset()
        val reason = "BROWSE_VERIFIED_FEED_CHANGED_BEFORE_RESUME"
        val eventIdentity = identity(reason)
        dispatcher.activate(eventIdentity)
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage(reason), eventIdentity)
        recoveryScheduler.begin(eventIdentity)
    }

    /**
     * An unclassified interaction notification is not a new page sample. Keep the
     * current transaction and its already armed read-only deadline. Real UNKNOWN
     * page observations still go through observePage and invalidate the samples.
     */
    fun continuePendingObservation(): Boolean {
        val active = dispatcher.currentIdentity() ?: return false
        if (active.runGeneration != currentRunGeneration() ||
            dispatcher.state !in setOf(RecoveryTransactionState.RECOVERING, RecoveryTransactionState.VERIFYING)
        ) return false
        recoveryScheduler.begin(active)
        return true
    }

    fun observePage(page: BrowsePageEvidence): RecoveryTransactionState {
        val unknown = page.pageKind == BrowsePageKind.UNKNOWN ||
            page.packageName.isBlank() ||
            page.packageName != targetPackage() ||
            page.fingerprint.isBlank() ||
            page.confidence < 80
        if (!unknown) return dispatcher.state

        val reason = page.reason.ifBlank { "ACCOUNT_BROWSE_PAGE_UNKNOWN" }
        dispatcher.activate(identity(reason))
        val eventIdentity = requireNotNull(dispatcher.currentIdentity())
        dispatcher.dispatch(RecoveryTransactionEvent.UnknownPage(reason), eventIdentity)
        // Both the reducer and the observation plan must accept the same touch edges.
        recoveryScheduler.begin(eventIdentity)
        return dispatcher.state
    }

    fun observeFingerprint(fingerprint: String): Boolean {
        // Even the pre-UNKNOWN feed stability gate must use the identified
        // manager route, not the dispatcher's former unbound fingerprint bypass.
        val eventIdentity = identity("DYNAMIC_FEED_FINGERPRINT_OBSERVATION")
        dispatcher.activate(eventIdentity)
        if (fingerprint.isNotBlank() &&
            (dispatcher.state == RecoveryTransactionState.RECOVERING ||
                dispatcher.state == RecoveryTransactionState.ACTIVE)
        ) {
            // A new feed verification needs fresh samples even when its fingerprint
            // equals the last completed verification's fingerprint.
            dispatcher.dispatch(RecoveryTransactionEvent.VerificationStarted(1))
        }
        dispatcher.observeFingerprint(fingerprint)
        if (dispatcher.state != RecoveryTransactionState.VERIFYING ||
            dispatcher.stableVerificationSamples < UnifiedRecoveryTransactionStateMachine.REQUIRED_STABLE_SAMPLES
        ) {
            // The normal phase scheduler is deliberately blocked while VERIFYING.
            // Arm the existing read-only recovery lane, not the automatic action lane.
            if (dispatcher.state == RecoveryTransactionState.VERIFYING ||
                dispatcher.state == RecoveryTransactionState.RECOVERING
            ) {
                recoveryScheduler.begin(eventIdentity)
                if (fingerprint.isNotBlank()) {
                    recoveryScheduler.onFreshPageVerificationSample(eventIdentity)
                }
            }
            return false
        }
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeRequested)
        dispatcher.dispatch(RecoveryTransactionEvent.ResumeCompleted)
        if (dispatcher.state != RecoveryTransactionState.ACTIVE) return false
        recoveryScheduler.completeRecovery(identity("RECOVERY_VERIFIED"))
        return true
    }

    /**
     * During restored-checkpoint verification, expose that independent reducer's
     * current safety state. The owning UNKNOWN lane stays tracked by the same
     * process manager; callers must never see ACTIVE until both samples finish.
     */
    fun state(): RecoveryTransactionState =
        if (checkpointVerifier != null) checkpointDispatcher.state else dispatcher.state

    fun stableSamples(): Int =
        if (checkpointVerifier != null) checkpointDispatcher.stableVerificationSamples
        else dispatcher.stableVerificationSamples

    fun hasPendingVerification(): Boolean =
        checkpointVerifier != null || dispatcher.state != RecoveryTransactionState.ACTIVE

    fun onUserInteractionStarted() {
        dispatcher.currentIdentity()?.let(recoveryScheduler::onUserInteractionStarted)
    }

    fun onUserInteractionEnded() {
        dispatcher.currentIdentity()?.let(recoveryScheduler::onUserInteractionEnded)
    }

    /** Discard volatile verification, never the durable observation plan. */
    fun suspendAndResetVolatileState() {
        recoveryScheduler.suspendForServiceDisconnect()
        checkpointVerifier = null
        checkpointDispatcher.reset()
        verifiedCheckpointFingerprint = null
        checkpointObservationGeneration = 0L
        dispatcher.reset()
    }

    fun reset() {
        dispatcher.currentIdentity()?.let(recoveryScheduler::stopByUser)
        checkpointVerifier = null
        checkpointDispatcher.reset()
        verifiedCheckpointFingerprint = null
        checkpointObservationGeneration = 0L
        dispatcher.reset()
    }

    private fun identity(reason: String): RecoveryEventIdentity {
        check(recoveryObservationGeneration < Long.MAX_VALUE) {
            "Recovery observation generation exhausted"
        }
        return RecoveryEventIdentity(
            taskId = taskId,
            routeId = routeId,
            runGeneration = currentRunGeneration().coerceAtLeast(0L),
            checkpointId = checkpointId,
            observationGeneration = ++recoveryObservationGeneration,
            unknownReason = reason
        )
    }
}
