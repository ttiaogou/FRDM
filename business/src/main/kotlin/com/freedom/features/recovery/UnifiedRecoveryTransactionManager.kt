package com.freedom.features.recovery

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import java.security.MessageDigest

/**
 * P6 process-owned recovery transaction admission point.
 *
 * All identified UNKNOWN / recoverable events from AI Reply, Received Greetings and
 * AccountBrowse pass through this manager before their existing route-specific reducer.
 * The manager owns transaction identity and supersession; route-specific verifiers and
 * persisted read-only schedulers keep their existing independent state and timing.
 *
 * It never acquires task/UI leases, inspects Android nodes, or declares a page verified.
 */
class UnifiedRecoveryTransactionManager(
    private val currentRunGeneration: () -> Long,
    private val onLog: (String) -> Unit = {},
    private val onDiagnosticLog: ((RunDiagnosticInput) -> Unit)? = null
) {
    data class TransactionSnapshot(
        val taskId: String,
        val routeId: String,
        val runGeneration: Long,
        val checkpointId: String,
        val observationGeneration: Long,
        val state: RecoveryTransactionState
    )

    data class DispatchResult(val state: RecoveryTransactionState, val accepted: Boolean)

    private data class LaneKey(val taskId: String, val laneId: String)
    private val transactions = LinkedHashMap<LaneKey, TransactionSnapshot>()

    /**
     * Serializes admission and the *actual* state-machine event. A superseded callback
     * cannot mutate the old reducer, even when its Android observation arrives late.
     */
    @Synchronized
    fun dispatch(
        identity: RecoveryEventIdentity,
        event: RecoveryTransactionEvent,
        existingState: RecoveryTransactionState,
        laneId: String = PRIMARY_LANE,
        apply: () -> RecoveryTransactionState
    ): DispatchResult {
        val generation = currentRunGeneration()
        if (identity.runGeneration != generation) {
            onLog("recoveryManager=stale_generation;taskId=${identity.taskId};routeId=${identity.routeId};" +
                "event=${event.javaClass.simpleName};runGeneration=${identity.runGeneration};currentRunGeneration=$generation")
            return DispatchResult(existingState, false)
        }

        require(laneId.isNotBlank()) { "recovery laneId must not be blank" }
        val key = LaneKey(identity.taskId, laneId)
        val old = transactions[key]?.takeIf { it.runGeneration == generation }
        val same = old != null &&
            old.routeId == identity.routeId &&
            old.checkpointId == identity.checkpointId
        val beginning = event is RecoveryTransactionEvent.UnknownPage ||
            event is RecoveryTransactionEvent.CheckpointLoaded
        if (old != null && (!same || identity.observationGeneration < old.observationGeneration)) {
            // No event, including another UNKNOWN, may supersede an unresolved
            // checkpoint within the same run. A new run generation or verified
            // completion is required first.
            onLog("recoveryManager=stale_event;taskId=${identity.taskId};routeId=${identity.routeId};" +
                "checkpointId=${identity.checkpointId};event=${event.javaClass.simpleName}")
            return DispatchResult(existingState, false)
        }

        val next = apply()
        when {
            event is RecoveryTransactionEvent.StoppedByUser ->
                transactions.remove(key)
            event == RecoveryTransactionEvent.ResumeCompleted && next == RecoveryTransactionState.ACTIVE ->
                transactions.remove(key)
            // A fresh verification-only feed observation also belongs to this manager.
            // Only a reducer-confirmed non-ACTIVE state creates that initial slot.
            beginning || old != null || next != RecoveryTransactionState.ACTIVE -> transactions[key] = TransactionSnapshot(
                taskId = identity.taskId,
                routeId = identity.routeId,
                runGeneration = generation,
                checkpointId = identity.checkpointId,
                observationGeneration = identity.observationGeneration,
                state = next
            )
        }
        // Observe the admitted reducer result only; logging cannot grant a lease,
        // alter recovery, or certify a stale/unaccepted event.
        when {
            event is RecoveryTransactionEvent.UnknownPage && next == RecoveryTransactionState.RECOVERING ->
                diagnostic(identity, laneId, "OPENED", next, "UNKNOWN_PAGE", RunLogLevel.WARN)
            event is RecoveryTransactionEvent.StoppedByUser && old != null && next == RecoveryTransactionState.STOPPED_BY_USER ->
                diagnostic(identity, laneId, "INTERRUPTED", next, "USER_STOPPED", RunLogLevel.INFO)
            event == RecoveryTransactionEvent.ResumeCompleted && old != null &&
                existingState == RecoveryTransactionState.RESUMING && next == RecoveryTransactionState.ACTIVE ->
                diagnostic(identity, laneId, "RESOLVED", next, "RESUME_COMPLETED", RunLogLevel.INFO)
            next in setOf(RecoveryTransactionState.RECOVERING, RecoveryTransactionState.VERIFYING, RecoveryTransactionState.RESUMING) &&
                (next != existingState || event is RecoveryTransactionEvent.RetryScheduled ||
                    event is RecoveryTransactionEvent.VerificationSample) ->
                diagnostic(identity, laneId, "PROGRESS", next, event.javaClass.simpleName, RunLogLevel.INFO)
        }
        return DispatchResult(next, true)
    }

    /**
     * An unattributed pre-run observation is diagnostic evidence, not permission
     * to fabricate a task ID or checkpoint. The original fail-closed page gate remains.
     */
    fun onUnboundEvent(event: RecoveryTransactionEvent) {
        if (event is RecoveryTransactionEvent.UnknownPage ||
            event is RecoveryTransactionEvent.RetryScheduled
        ) onLog("recoveryManager=unbound_observation;event=${event.javaClass.simpleName};taskLease=false")
    }

    /**
     * A new fresh fingerprint invalidates an unfinished checkpoint *verification lane*
     * without replacing the owning task's primary UNKNOWN transaction or persisted
     * business checkpoint. The original route verifier must start from zero samples.
     */
    @Synchronized
    fun restartVerificationLane(identity: RecoveryEventIdentity, laneId: String): Boolean {
        if (laneId == PRIMARY_LANE || laneId.isBlank() ||
            identity.runGeneration != currentRunGeneration()
        ) return false
        val key = LaneKey(identity.taskId, laneId)
        val old = transactions[key] ?: return false
        if (old.routeId != identity.routeId ||
            old.runGeneration != identity.runGeneration ||
            old.checkpointId != identity.checkpointId ||
            identity.observationGeneration < old.observationGeneration
        ) return false
        transactions.remove(key)
        onLog("recoveryManager=verification_lane_restarted;taskId=${identity.taskId};" +
            "routeId=${identity.routeId};laneId=$laneId")
        return true
    }

    /**
     * Change only the execution destination of an unresolved checkpoint after the
     * feature has independently identified a fresh page. Never complete recovery
     * or grant ownership here: the new route starts with zero verification samples.
     */
    @Synchronized
    fun rebindPendingRoute(previous: RecoveryEventIdentity, next: RecoveryEventIdentity): Boolean {
        val generation = currentRunGeneration()
        if (previous.runGeneration != generation || next.runGeneration != generation ||
            previous.taskId != next.taskId || previous.checkpointId != next.checkpointId ||
            previous.routeId == next.routeId ||
            next.observationGeneration <= previous.observationGeneration
        ) return false
        val key = LaneKey(previous.taskId, PRIMARY_LANE)
        val old = transactions[key] ?: return false
        if (old.routeId != previous.routeId || old.checkpointId != previous.checkpointId ||
            old.runGeneration != generation ||
            previous.observationGeneration < old.observationGeneration ||
            old.state == RecoveryTransactionState.ACTIVE ||
            old.state == RecoveryTransactionState.STOPPED_BY_USER
        ) return false
        transactions[key] = old.copy(
            routeId = next.routeId,
            observationGeneration = next.observationGeneration,
            state = RecoveryTransactionState.RECOVERING
        )
        diagnostic(next, PRIMARY_LANE, "PROGRESS", RecoveryTransactionState.RECOVERING, "ROUTE_REBOUND", RunLogLevel.INFO)
        onLog("recoveryManager=route_rebound;taskId=${next.taskId};" +
            "oldRouteId=${previous.routeId};routeId=${next.routeId};checkpointId=${next.checkpointId}")
        return true
    }

    /** Called after the original route verifier and UI lease transfer both succeed. */
    @Synchronized
    fun completeVerified(identity: RecoveryEventIdentity): Boolean {
        if (identity.runGeneration != currentRunGeneration()) return false
        val primary = transactions[LaneKey(identity.taskId, PRIMARY_LANE)]
        if (primary != null && (primary.routeId != identity.routeId ||
                primary.checkpointId != identity.checkpointId ||
                identity.observationGeneration < primary.observationGeneration)
        ) return false
        val keys = transactions.filter { (key, state) ->
            key.taskId == identity.taskId &&
                state.runGeneration == identity.runGeneration &&
                state.checkpointId == identity.checkpointId
        }.keys.toList()
        keys.forEach { key ->
            transactions.remove(key)?.let { snapshot ->
                diagnostic(identity.copy(routeId = snapshot.routeId), key.laneId,
                    "RESOLVED", RecoveryTransactionState.ACTIVE, "VERIFIED_COMPLETION", RunLogLevel.INFO)
            }
        }
        return keys.isNotEmpty()
    }

    /**
     * Business owners report facts at their existing decision and continuation boundaries.
     * This is evidence only: no slot, lease, recovery state or completion is changed here.
     * The trace is the same primary-lane identity used by the transaction lifecycle.
     */
    fun recordBusinessRecovery(
        taskId: String, checkpointId: String, generation: Long,
        phase: String, target: String, reason: String, checkpointEvidence: String, result: String,
        decisionRule: String = "EXISTING_BUSINESS_GATE"
    ) {
        if (generation != currentRunGeneration()) return
        runCatching {
            val safeReason = reason.takeIf { it.matches(Regex("[A-Z0-9_]{1,100}")) }
                ?: "NON_CODE_RECOVERY_REASON"
            val trace = recoveryTrace(taskId, generation, checkpointId, PRIMARY_LANE)
            onDiagnosticLog?.invoke(RunDiagnosticInput(
                eventType = "RECOVERY_BUSINESS_EVIDENCE",
                level = RunLogLevel.INFO, category = RunLogCategory.TASK,
                component = "UnifiedRecovery",
                message = "Business recovery evidence;phase=$phase;target=$target;decision=$decisionRule;checkpoint=$checkpointEvidence;result=$result",
                taskId = taskId, traceId = trace, requestGeneration = generation,
                previousState = phase, currentState = target, reason = safeReason,
                result = result, inputOrigin = "BUSINESS_RECOVERY",
                inputOriginEvidence = checkpointEvidence
            ))
        }
    }

    /**
     * Producer-declared dispatcher evidence, with exactly the same transaction key as
     * OPENED/PROGRESS/RESOLVED. Neither accepted checkpoint bookkeeping nor stale
     * callbacks are new failures. Only the admitted reducer can declare an outcome.
     */
    internal fun recordDispatchObservation(
        identity: RecoveryEventIdentity, laneId: String, kind: String, accepted: Boolean, message: String
    ): Boolean {
        val sink = onDiagnosticLog ?: return false
        runCatching {
            sink(RunDiagnosticInput(
                eventType = "RECOVERY_TRANSACTION_OBSERVED",
                level = if (accepted) RunLogLevel.INFO else RunLogLevel.DEBUG,
                category = RunLogCategory.TASK, component = "UnifiedRecovery",
                message = message, taskId = identity.taskId,
                traceId = recoveryTrace(identity.taskId, identity.runGeneration, identity.checkpointId, laneId),
                requestGeneration = identity.runGeneration,
                result = if (accepted) "OBSERVED" else "STALE_DISCARDED",
                reason = kind
            ))
        }
        return true
    }

    private fun recoveryTrace(taskId: String, generation: Long, checkpointId: String, laneId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val fields = listOf(taskId, generation.toString(), checkpointId, laneId)
        return digest.digest(fields.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** The route may change; the same checkpoint/lane/run identity must not. */
    private fun diagnostic(
        identity: RecoveryEventIdentity, laneId: String, kind: String,
        state: RecoveryTransactionState, reason: String, level: RunLogLevel
    ) {
        runCatching {
            val trace = recoveryTrace(identity.taskId, identity.runGeneration, identity.checkpointId, laneId)
            onDiagnosticLog?.invoke(RunDiagnosticInput(
                eventType = "RECOVERY_TRANSACTION_$kind", level = level,
                category = RunLogCategory.TASK, component = "UnifiedRecovery",
                message = "恢复事务诊断；event=$kind；state=${state.name}；reason=$reason；observationGeneration=${identity.observationGeneration}",
                taskId = identity.taskId, traceId = trace, requestGeneration = identity.runGeneration,
                result = state.name, reason = reason
            ))
        }
    }

    @Synchronized
    fun snapshot(taskId: String, laneId: String = PRIMARY_LANE): TransactionSnapshot? =
        transactions[LaneKey(taskId, laneId)]?.takeIf {
            it.runGeneration == currentRunGeneration()
        }

    /**
     * Only explicit end of the user run retires unresolved recovery evidence. The run
     * coordinator revokes the old generation before invoking this hook, so do not filter
     * these records by the new current generation. A stop is not successful recovery.
     */
    @Synchronized
    fun onUserRunStopped(): Int {
        val interrupted = transactions.toList()
        transactions.clear()
        interrupted.forEach { (key, snapshot) ->
            diagnostic(
                RecoveryEventIdentity(
                    taskId = snapshot.taskId,
                    routeId = snapshot.routeId,
                    runGeneration = snapshot.runGeneration,
                    checkpointId = snapshot.checkpointId,
                    observationGeneration = snapshot.observationGeneration
                ),
                key.laneId, "INTERRUPTED", RecoveryTransactionState.STOPPED_BY_USER,
                "USER_STOPPED", RunLogLevel.INFO
            )
        }
        return interrupted.size
    }

    @Synchronized
    fun trackedTaskIds(): Set<String> =
        transactions.values.filter { it.runGeneration == currentRunGeneration() }
            .mapTo(linkedSetOf()) { it.taskId }

    companion object {
        const val PRIMARY_LANE = "primary"
    }
}
