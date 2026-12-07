package com.freedom.adapters.social.momo.receivedgreetings

import com.freedom.adapters.social.momo.shared.MomoAiPlatformOperations
import com.freedom.core.runtime.TargetAppReadinessSnapshot
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository

/** Greeting-only composition: persistence and READY observation belong to this registration. */
internal interface MomoReceivedGreetingsWorkflowHost : MomoAiPlatformOperations {
    val sayHiTraversalCheckpointRepository: MomoSayHiTraversalCheckpointRepository
    val receivedGreetingsSendReturnRepository: ReceivedGreetingsSendReturnRepository
    val inspectReceivedGreetingsReadiness: () -> TargetAppReadinessSnapshot
}

/** The common adapter never constructs or implements a greeting-specific host. */
internal fun createMomoReceivedGreetingsWorkflow(
    platform: MomoAiPlatformOperations,
    checkpointRepository: MomoSayHiTraversalCheckpointRepository,
    sendReturnRepository: ReceivedGreetingsSendReturnRepository,
    inspectReadiness: () -> TargetAppReadinessSnapshot
): MomoReceivedGreetingsWorkflow = MomoReceivedGreetingsWorkflow(
    object : MomoReceivedGreetingsWorkflowHost, MomoAiPlatformOperations by platform {
        override val sayHiTraversalCheckpointRepository = checkpointRepository
        override val receivedGreetingsSendReturnRepository = sendReturnRepository
        override val inspectReceivedGreetingsReadiness = inspectReadiness
    }
)
