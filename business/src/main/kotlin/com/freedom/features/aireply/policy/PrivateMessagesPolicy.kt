package com.freedom.features.aireply.policy

import com.freedom.features.aireply.ai.AiDecisionTaskIds
import com.freedom.features.aireply.ai.AiReplyModelContracts
import com.freedom.features.aireply.ai.ModelContextScope
import com.freedom.features.aireply.shared.reply.ReplyOriginPolicy

/**
 * Private messages: verified contact history is allowed, never required.
 * If identity/history are unavailable, existing validated current-window fallback remains.
 * This policy does not resolve contacts, perform OCR or control task leases.
 */
object PrivateMessagesPolicy : TaskPolicy {
    override val taskId: String = AiDecisionTaskIds.PRIVATE_MESSAGES
    override val replyOriginPolicy = ReplyOriginPolicy.ORIGINAL_VISIT_LINK
    override fun contextPolicy(): ContextPolicy = AiReplyTaskPolicyDefaults.privateMessagesContext
    override fun modelContract() = AiReplyModelContracts.currentOutput()
}
