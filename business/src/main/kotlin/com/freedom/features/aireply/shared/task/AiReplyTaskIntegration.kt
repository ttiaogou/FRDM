package com.freedom.features.aireply.shared.task

import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointVerification
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager

/** Opaque optional composition of the existing AI task integrations. */
public class AiReplyTaskIntegration internal constructor(
    internal val receivedGreetingsPagePort: ReceivedGreetingsPagePort?,
    internal val receivedGreetingsCheckpointRepository: MomoSayHiTraversalCheckpointRepository?,
    private val receivedGreetingsFlowFactory: (
        AiReplyTaskLeasePort,
        TaskScheduler,
        PageObservationCoordinator,
        () -> Boolean,
        () -> Unit,
        () -> Unit,
        () -> Long
    ) -> ReceivedGreetingsTaskFlowController,
    private val receivedGreetingsVerifierFactory: (
        TaskScheduler,
        () -> String,
        () -> Long,
        () -> Boolean,
        (Long) -> Unit,
        (String) -> Unit,
        RecoveryScheduleRepository?,
        UnifiedRecoveryTransactionManager?
    ) -> ReceivedGreetingsCheckpointVerification
) {
    internal fun buildReceivedGreetingsFlow(
        ownership: AiReplyTaskLeasePort,
        scheduler: TaskScheduler,
        pageObservationCoordinator: PageObservationCoordinator,
        sessionRunStarted: () -> Boolean,
        requestFallbackCheck: () -> Unit,
        requestSnapshot: () -> Unit,
        fallbackDelayMs: () -> Long
    ): ReceivedGreetingsTaskFlowController = receivedGreetingsFlowFactory(
        ownership,
        scheduler,
        pageObservationCoordinator,
        sessionRunStarted,
        requestFallbackCheck,
        requestSnapshot,
        fallbackDelayMs
    )

    internal fun buildReceivedGreetingsCheckpointVerifier(
        scheduler: TaskScheduler,
        targetPackage: () -> String,
        currentRunGeneration: () -> Long,
        shouldObserveReadOnly: () -> Boolean,
        scheduleFullInspection: (Long) -> Unit,
        onLog: (String) -> Unit,
        scheduleRepository: RecoveryScheduleRepository?,
        recoveryTransactionManager: UnifiedRecoveryTransactionManager?
    ): ReceivedGreetingsCheckpointVerification = receivedGreetingsVerifierFactory(
        scheduler,
        targetPackage,
        currentRunGeneration,
        shouldObserveReadOnly,
        scheduleFullInspection,
        onLog,
        scheduleRepository,
        recoveryTransactionManager
    )
}
