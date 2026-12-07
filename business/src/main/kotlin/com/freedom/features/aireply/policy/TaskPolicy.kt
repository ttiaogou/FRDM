package com.freedom.features.aireply.policy

import com.freedom.features.aireply.shared.reply.ReplyOriginPolicy

import com.freedom.features.aireply.ai.ModelContextScope
import com.freedom.features.aireply.ai.ModelOutputContract
import com.freedom.features.aireply.ai.VerifiedDraftHistory
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity

/**
 * Declarative context/model contract consumed by the shared draft coordinator.
 * Task admission, perception limits, recovery and action authorization remain with their
 * existing runtime owners.
 */
interface TaskPolicy {
    val taskId: String
    val replyOriginPolicy: ReplyOriginPolicy

    fun contextPolicy(): ContextPolicy
    fun modelContract(): ModelOutputContract
}

/** Source evidence used by the single shared reply transaction owner. */
/**
 * Declares which context a business may use. Identity admission mirrors the existing
 * private-message preload check; current-window-only strategies never read history.
 * This does not resolve contacts or inspect pages, and cannot grant a task lease.
 */
data class ContextPolicy(val scope: ModelContextScope) {
    fun verifiedHistoryIdentity(identity: ContactRowIdentity?): ContactRowIdentity? =
        if (scope == ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW) {
            identity?.takeIf {
                it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED &&
                    !it.contactId.isNullOrBlank()
            }
        } else {
            null
        }

    fun selectHistory(history: VerifiedDraftHistory?): VerifiedDraftHistory? =
        if (scope == ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW) history else null
}
