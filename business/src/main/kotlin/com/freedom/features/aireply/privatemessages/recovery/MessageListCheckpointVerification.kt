package com.freedom.features.aireply.privatemessages.recovery

import com.freedom.features.aireply.PrivateMessagesTaskController
import com.freedom.features.aireply.PrivateListRecoveryFaultEvidence
import com.freedom.features.aireply.assessPrivateListRecoveryFault
import com.freedom.features.aireply.shared.recovery.CheckpointVerificationWiring

import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import com.freedom.features.recovery.RecoveryCheckpointAdapterContext
import com.freedom.features.recovery.RecoveryEventIdentity
import com.freedom.features.recovery.RecoveryCheckpointRestoreSource
import com.freedom.features.recovery.RecoveryCheckpointVerificationCoordinator
import com.freedom.features.recovery.RecoveryCheckpointVerificationResult
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryTransactionState
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager

/**
 * 消息列表检查点的只读验证接线。页面身份与结构指纹由原 AI 页面观察链提供；
 * 只调用通用检查点验证器，不获取 UI 租约、不推进遍历游标、不执行任何手势。
 *
 * 旧代次、错误路由及不稳定页面不能完成恢复；页面结构变化会重新执行两次新鲜采样，
 * 业务检查点仍由原来的 PrivateMessagesTraversalCheckpointRepository 负责保存。
 */
internal class MessageListCheckpointVerification(
    private val scheduler: TaskScheduler,
    private val targetPackage: () -> String,
    private val currentRunGeneration: () -> Long,
    private val onReadOnlyObservation: () -> Unit,
    private val onLog: (String) -> Unit = {},
    private val scheduleRepository: RecoveryScheduleRepository? = null,
    private val recoveryTransactionManager: UnifiedRecoveryTransactionManager? = null
) {
    var checkpointRestored = false
    var checkpointForUnified: PrivateMessagesTraversalCheckpoint? = null
    var checkpointRestoreSource = RecoveryCheckpointRestoreSource.PROCESS_RESTART
    var recoveryReasonAfterObservedDetail: String? = null
    var messageRecoveryVerificationPending = false

    private data class Binding(
        val checkpointId: String,
        val savedAtEpochMs: Long,
        val phase: String,
        val runGeneration: Long,
        val pageFingerprint: String,
        val admittedFaultEvidence: PrivateListRecoveryFaultEvidence?
    )

    private val adapter = PrivateMessagesRecoveryCheckpointAdapter()
    private var schedule: RecoveryScheduler? = null
    private var verifier: RecoveryCheckpointVerificationCoordinator? = null
    private var binding: Binding? = null
    private var lastObservationGeneration = -1L

    // One-shot observation retry debt before or outside the retained checkpoint plan.
    var messageRecoveryRetryAttempt = 0

    fun observe(
        checkpoint: PrivateMessagesTraversalCheckpoint,
        checkpointId: String,
        recoveryReason: String,
        restoreSource: RecoveryCheckpointRestoreSource,
        snapshot: ChatPageSnapshot,
        pageFingerprint: String,
        routeVerified: Boolean,
        observationGeneration: Long,
        originalFaultEvidence: PrivateListRecoveryFaultEvidence =
            assessPrivateListRecoveryFault(checkpoint, recoveryReason, snapshot)
    ): RecoveryCheckpointVerificationResult {
        if (observationGeneration <= lastObservationGeneration) {
            return RecoveryCheckpointVerificationResult.StaleEvidence
        }
        if (!routeVerified ||
            snapshot.packageName != targetPackage() ||
            snapshot.pageKind != ChatPageKind.CHAT_LIST ||
            pageFingerprint.isBlank()
        ) return reject(observationGeneration)

        lastObservationGeneration = observationGeneration
        val newBinding = Binding(
            checkpointId = checkpointId,
            savedAtEpochMs = checkpoint.savedAtEpochMs,
            phase = checkpoint.phase,
            runGeneration = currentRunGeneration(),
            pageFingerprint = pageFingerprint,
            // A scope transition (local remediation vs fully cleared) requires its
            // own two samples without changing the adapter's actual page fingerprint.
            admittedFaultEvidence = originalFaultEvidence.takeIf { it.allowsResume }
        )
        if (verifier == null || binding != newBinding) {
            // A fresh binding invalidates only this checkpoint's verification lane.
            // The primary UNKNOWN transaction and durable business cursor remain owned elsewhere.
            restartVerificationLane()
            // Never use an old viewport or contact name as a page fingerprint. The caller passes
            // the existing recoveryStructuralKey obtained from a fresh, route-matched read.
            val unified = adapter.adapt(
                checkpoint,
                RecoveryCheckpointAdapterContext(
                    checkpointId = checkpointId,
                    runGeneration = currentRunGeneration(),
                    targetPackage = targetPackage(),
                    pageType = ChatPageKind.CHAT_LIST.name,
                    pageFingerprint = pageFingerprint,
                    recoveryReason = recoveryReason
                )
            )
            val observationSchedule = schedule ?: RecoveryScheduler(
                scheduler = scheduler,
                nowEpochMs = System::currentTimeMillis,
                onReadOnlyObservation = { onReadOnlyObservation() },
                onLog = onLog,
                scheduleRepository = scheduleRepository
            ).also { schedule = it }
            verifier = RecoveryCheckpointVerificationCoordinator(
                transaction = CheckpointVerificationWiring.newDispatcher(
                    onLog, recoveryTransactionManager, VERIFICATION_LANE
                ),
                scheduler = observationSchedule,
                onLog = onLog
            ).also { it.restore(unified, restoreSource) }
            binding = newBinding
        }
        val evidence = if (!originalFaultEvidence.allowsResume) {
            // Both outcomes must cross the same shared observation boundary.
            onLog("消息列表统一检查点[ORIGINAL_FAULT_WAIT]：reason=$recoveryReason；" +
                "evidence=${originalFaultEvidence.name}；原始业务阻塞未解除，不确认恢复")
            CheckpointVerificationWiring.rejectedEvidence(
                runGeneration = currentRunGeneration(),
                observationGeneration = observationGeneration
            )
        } else CheckpointVerificationWiring.verifiedEvidence(
            snapshot = snapshot,
            pageFingerprint = pageFingerprint,
            runGeneration = currentRunGeneration(),
            observationGeneration = observationGeneration
        )
        return requireNotNull(verifier).observe(evidence)
    }

    /** A new non-matching observation invalidates earlier stable samples, not the checkpoint. */
    fun reject(observationGeneration: Long): RecoveryCheckpointVerificationResult {
        if (observationGeneration <= lastObservationGeneration) {
            return RecoveryCheckpointVerificationResult.StaleEvidence
        }
        lastObservationGeneration = observationGeneration
        val activeVerifier = verifier ?: return RecoveryCheckpointVerificationResult.NoActiveCheckpoint
        return activeVerifier.observe(
            CheckpointVerificationWiring.rejectedEvidence(
                runGeneration = currentRunGeneration(),
                observationGeneration = observationGeneration
            )
        )
    }

    /** On a denied task lease, require fresh verification again instead of reusing ResumeReady. */
    fun deferOwnership() {
        restartVerificationLane()
        verifier = null
        binding = null
    }

    /** A verified cross-task handoff suspends callbacks, not the original retry plan. */
    fun suspendForTaskHandoff() {
        deferOwnership()
        schedule?.suspendForServiceDisconnect()
    }

    fun hasRetainedObservationPlan(): Boolean = schedule?.currentPlan() != null

    /** Only the task owner can acknowledge the shared proof after reclaiming its UI lease. */
    fun completeResume(): Boolean {
        val current = verifier ?: return false
        if (current.state() != RecoveryTransactionState.RESUMING || !current.completeResume()) {
            return false
        }
        verifier = null
        binding = null
        return true
    }

    /** Service boundaries invalidate all pending read-only callbacks and verification samples. */
    fun reset() {
        restartVerificationLane()
        schedule?.suspendForServiceDisconnect()
        schedule = null
        verifier = null
        binding = null
        lastObservationGeneration = -1L
    }


    /**
     * The old verifier's last sample belongs to a separate, non-primary lane.
     * Retire that lane before a replacement emits CheckpointLoaded(generation=0),
     * otherwise the shared manager rejects the replacement as an older observation.
     */
    private fun restartVerificationLane() {
        val previous = binding ?: return
        recoveryTransactionManager?.restartVerificationLane(
            RecoveryEventIdentity(
                taskId = PrivateMessagesTaskController.TASK_ID,
                routeId = PrivateMessagesTaskController.TASK_ID,
                runGeneration = previous.runGeneration,
                checkpointId = previous.checkpointId,
                observationGeneration = lastObservationGeneration.coerceAtLeast(0L)
            ),
            VERIFICATION_LANE
        )
    }

    private companion object {
        const val VERIFICATION_LANE = "AI_REPLY_PRIVATE_MESSAGES_CHECKPOINT"
    }

    fun hasActiveVerification(): Boolean = verifier != null
}
