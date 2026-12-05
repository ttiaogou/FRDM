package com.freedom.features.conversation.domain.contact

import com.freedom.features.aireply.ai.VerifiedDraftHistory
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.conversation.ports.ConversationRepository

/** 使用已采集的平台联系人记录找回历史；昵称只作查找入口，不新建或伪造平台身份。 */
class ContactHistoryResolver(private val repository: ConversationRepository) {
    fun resolve(identity: ContactRowIdentity?, chatTitle: String?): ContactRowIdentity? {
        if (identity?.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED &&
            !identity.contactId.isNullOrBlank()) return identity
        val matches = repository.contactsSnapshot().filter {
            it.confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED &&
                it.contactId.isNotBlank() &&
                ChatSessionManagementPolicy.matchChatHeader(it.displayName, chatTitle) != null
        }.distinctBy { it.contactId }
        val contact = matches.singleOrNull() ?: return null
        return ContactRowIdentity(
            identity?.snapshotId.orEmpty(), identity?.temporaryUserId.orEmpty(),
            contact.contactId, ContactIdentityConfidence.PLATFORM_ID_VERIFIED
        )
    }

    fun loadDraftHistory(identity: ContactRowIdentity?, chatTitle: String?): VerifiedDraftHistory? {
        val resolved = resolve(identity, chatTitle) ?: return null
        val contactId = resolved.contactId ?: return null
        val conversationId = "momo-direct-$contactId"
        val messages = repository.messagesForConversation(contactId, conversationId)
        return VerifiedDraftHistory(
            accountKey = "", contactId = contactId, conversationId = conversationId,
            messages = messages, lookupSource = "LOCAL_PLATFORM_CONTACT"
        )
    }

    /**
     * One runtime-local, single-use preload slot. The caller retains task-policy admission
     * and clears before preparing another visit or generating a greeting draft.
     * No process-wide cache, repository duplication, scheduling, or task authority.
     */
    class DraftHistoryPreload(
        private val loadHistory: (ContactRowIdentity, String?) -> VerifiedDraftHistory?,
        private val addLog: (String) -> Unit
    ) {
        data class Context(
            val visitToken: String,
            val runGeneration: Long,
            val taskId: String,
            val windowSessionKey: String?
        ) {
            internal fun isComplete(): Boolean = visitToken.isNotBlank() && runGeneration >= 0L &&
                taskId.isNotBlank() && !windowSessionKey.isNullOrBlank()
        }

        private data class PreparedHistory(
            val context: Context,
            val contactId: String,
            val history: VerifiedDraftHistory
        )

        private var preparedDraftHistory: PreparedHistory? = null

        fun clear() {
            preparedDraftHistory = null
        }

        fun prepare(verifiedIdentity: ContactRowIdentity, chatTitle: String?, context: Context) {
            clear()
            if (!context.isComplete()) {
                addLog("AI 草稿历史预加载：visit/run/task/window 上下文不完整；跳过缓存")
                return
            }
            val history = loadHistory(verifiedIdentity, chatTitle)
            val verifiedContactId = verifiedIdentity.contactId
            val reusableHistory = history?.takeIf {
                !verifiedContactId.isNullOrBlank() && it.contactId == verifiedContactId
            }
            preparedDraftHistory = reusableHistory?.let {
                PreparedHistory(context, requireNotNull(verifiedContactId), it)
            }
            addLog(
                if (reusableHistory != null) {
                    "AI 草稿历史预加载：已验证联系人历史=${reusableHistory.messages.size}条；OCR 尚未启动"
                } else {
                    "AI 草稿历史预加载：未找到可用历史；OCR 尚未启动"
                }
            )
        }

        fun consume(
            verifiedIdentity: ContactRowIdentity?,
            chatTitle: String?,
            context: Context
        ): VerifiedDraftHistory? = if (verifiedIdentity != null) {
            val prepared = preparedDraftHistory
            if (prepared != null && prepared.contactId == verifiedIdentity.contactId &&
                prepared.history.contactId == verifiedIdentity.contactId && prepared.context == context &&
                context.isComplete()
            ) {
                clear()
                addLog("AI 草稿历史读取：复用当前 visit/run/task/window 的单次预加载；不重复查询")
                prepared.history
            } else {
                if (prepared != null) {
                    clear()
                    addLog("AI 草稿历史读取：预加载联系人或 visit/run/task/window 已变化；丢弃旧历史并重新查询")
                }
                runCatching {
                    loadHistory(verifiedIdentity, chatTitle)
                }.onFailure {
                    addLog(
                        "AI 草稿历史读取失败：CONTACT_HISTORY_READ_FAILED；" +
                            "contactIdVerified=true；exception=${it.javaClass.simpleName}；" +
                            "降级为仅当前窗口上下文"
                    )
                }.getOrNull()
            }
        } else {
            preparedDraftHistory = null
            addLog("AI 草稿上下文：身份未达到 PLATFORM_ID_VERIFIED；不加载联系人历史；仅当前窗口上下文")
            null
        }
    }
}
