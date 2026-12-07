package com.freedom.features.aireply.receivedgreetings.policy

import com.freedom.features.aireply.ai.AiDecisionTaskIds
import com.freedom.features.aireply.ai.AiReplyModelContracts
import com.freedom.features.aireply.ai.ModelContextScope
import com.freedom.features.aireply.shared.reply.ReplyOriginPolicy
import com.freedom.features.aireply.policy.TaskPolicy
import com.freedom.features.aireply.policy.ContextPolicy
import com.freedom.features.aireply.policy.AiReplyTaskPolicyDefaults

/**
 * Stranger greeting: only current-window verified messages may enter the shared draft flow.
 * No history preload/lookup, send, navigation or recovery action is owned by this policy.
 */
object ReceivedGreetingsPolicy : TaskPolicy {
    override val taskId: String = AiDecisionTaskIds.RECEIVED_GREETINGS
    override val replyOriginPolicy = ReplyOriginPolicy.BOUND_SOURCE_HASH
    override fun contextPolicy(): ContextPolicy = AiReplyTaskPolicyDefaults.receivedGreetingsContext
    override fun modelContract() = AiReplyModelContracts.currentOutput()
}
