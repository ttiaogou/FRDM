package com.freedom.business.privatemessages

import com.freedom.runtimelog.RuntimeLog

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.ConversationScope
import com.freedom.conversation.api.ConversationDataException
import com.freedom.conversation.api.PrivateReplyFollowUps
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Unread
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.page.PageTree
import com.freedom.transactions.page.Entry
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.id
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.safeViewport
import android.graphics.Rect
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageRequest
import com.freedom.transactions.message.MessageTarget
import com.freedom.transactions.message.MessageTransaction
import com.freedom.transactions.message.MessageOutcome
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.*
import java.util.UUID


/** One private inbox worker step, driven by this business's real facts and user lifetime. */
class PrivateMessagesBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createProfile: (String?) -> ProfileVisitTransaction,
    private val createConversation: (ConversationEntry) -> ConversationTransaction,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val followUps: PrivateReplyFollowUps
) {
    private val configuration = PrivateReplyConfiguration(service)

    private fun reconcileFollowUps(scope: ConversationScope, settings: PrivateReplyConfiguration.Settings): PrivateReplyFollowUps.Progress {
        val saved = followUps.privateReplyProgress(scope)
        val withdrawImage = settings.image == 0 &&
            saved.image == PrivateReplyFollowUps.Status.PENDING && saved.imageAttempt == null
        val withdrawInterception = settings.interception == 0 &&
            saved.interception == PrivateReplyFollowUps.Status.PENDING
        val progress = if (withdrawImage || withdrawInterception)
            followUps.withdrawPrivateFollowUps(scope, withdrawImage, withdrawInterception)
        else saved
        val imageDue = settings.image > 0 && progress.count >= settings.image &&
            progress.image == PrivateReplyFollowUps.Status.NOT_DUE &&
            progress.interception != PrivateReplyFollowUps.Status.COMPLETED
        val interceptionDue = settings.interception > 0 &&
            progress.count >= settings.interception &&
            progress.interception == PrivateReplyFollowUps.Status.NOT_DUE &&
            progress.image != PrivateReplyFollowUps.Status.PENDING
        return if (imageDue || interceptionDue)
            followUps.armPrivateFollowUps(scope, imageDue, interceptionDue)
        else progress
    }
    private val id = "private-messages"

    /** True consumes exactly one explicitly armed test, even when no valid row exists. */
    fun executeInputComparison(): Boolean {
        val page = service.rootInActiveWindow ?: return false
        try {
            return PageTree.read(page)?.use { tree ->
                val list = privateList(tree)?.node ?: return@use false
                val owned = java.util.Collections.newSetFromMap(
                    java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
                try {
                    val rows = conversationNodes(list, owned).sortedBy { it.bounds.top }.toList()
                    for (row in rows) {
                        val fields = rowNodes(row, owned).toList()
                        val avatar = fields.firstOrNull { it.id("chatlist_item_iv_face") && it.isVisibleToUser }
                        if (avatar == null || nonUser(avatar)) continue
                        val name = label(fields.firstOrNull { it.id("chatlist_item_tv_name") && it.isVisibleToUser })
                        val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                        if (name.isBlank() || region == null) continue
                        RuntimeLog.normal("输入对照测试", "选择", "PRIVATE")
                        processVisit(page, list, row, name, region, owned, rows, fields,
                            rowKey = rowKey(name, fields.asSequence()), inputComparison = true)
                        return@use true
                    }
                    RuntimeLog.normal("输入对照测试", "结束", "PRIVATE_NO_VALID_ROW")
                    true
                } finally { owned.forEach { it.recycle() } }
            } ?: false
        } finally { page.recycle() }
    }

    fun execute() {
        var admitted = false
        var complete = false
        try {
            // Each iteration consumes the current native list and releases its references.
            fun step(action: (AccessibilityNodeInfo, PageTree, Entry, MutableSet<AccessibilityNodeInfo>) -> Boolean?): Boolean? {
                val page = service.rootInActiveWindow ?: return null
                try {
                    return PageTree.read(page)?.use { tree ->
                        val entry = privateList(tree) ?: return@use null
                        if (!admitted) {
                            admitted = true
                            RuntimeLog.normal("私聊", "业务结果", "ROUND_STARTED")
                        }
                        val owned = java.util.Collections.newSetFromMap(
                            java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
                        try { action(page, tree, entry, owned) }
                        finally { owned.forEach { it.recycle() } }
                    }
                } finally { page.recycle() }
            }
            while (step { page, tree, entry, owned ->
                val list = entry.node
                val rows = conversationNodes(list, owned).toList()
                val readBoundary = rows.isNotEmpty() && rows.all {
                    val state = unreadState(rowNodes(it, owned), list)
                    state == null || state == Unread.READ
                }
                if (readBoundary || list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) false
                else if (submitScroll(page, tree, entry, VerticalSwipeDirection.UP)) true else null
            } ?: return) { }
            while (step { page, tree, entry, owned ->
                val list = entry.node
                val rows = conversationNodes(list, owned).sortedByDescending { it.bounds.top }.toList()
                for (row in rows) {
                    val fields = rowNodes(row, owned).toList()
                    if (unreadState(fields.asSequence(), list) != Unread.UNREAD) continue
                    val name = label(fields.firstOrNull { it.id("chatlist_item_tv_name") && it.isVisibleToUser })
                    val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                    if (name.isBlank() || region == null) {
                        RuntimeLog.fault("私聊", "业务结果", "UNREAD_TARGET_UNAVAILABLE", service)
                        return@step null
                    }
                    return@step if (processVisit(page, list, row, name, region, owned, rows,
                        fields, rowKey = rowKey(name, fields.asSequence()))) true else null
                }
                if (list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }) false
                else if (submitScroll(page, tree, entry, VerticalSwipeDirection.DOWN)) true else null
            } ?: return) { }
            while (step { page, tree, entry, owned ->
                val history = visits()
                if (history.isEmpty()) return@step false
                val list = entry.node
                val rows = conversationNodes(list, owned).toList()
                val named = rows.mapNotNull { row ->
                    val fields = rowNodes(row, owned).toList()
                    var name = ""
                    for (field in fields) {
                        if (field.id("chatlist_item_iv_face") && nonUser(field)) return@mapNotNull null
                        if (field.id("chatlist_item_tv_name") && field.isVisibleToUser && name.isEmpty())
                            name = label(field)
                    }
                    if (name.isBlank()) null else Triple(row, name, fields)
                }
                for ((row, name, fields) in named) {
                    val nameKey = lookupKey(name)
                    val sameName = history.filter { it.nameKey == nameKey }
                    if (sameName.isEmpty()) continue
                    val key = rowKey(name, fields.asSequence())
                    val visit = sameName.filter { it.rowKey == key || it.contactId != null }.singleOrNull()
                    val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                    val peers = named.filter { it.second == name }
                    if (visit == null || region == null || peers.any { (other, _, otherFields) ->
                            other !== row && (visit.contactId != null || rowKey(name, otherFields.asSequence()) == visit.rowKey)
                        }) {
                        RuntimeLog.fault("私聊", "业务结果", "HISTORY_IDENTITY_UNCONFIRMED", service)
                        return@step null
                    }
                    return@step if (processVisit(page, list, row, name, region, owned, rows,
                        fields, visit, key, peers.size == 1)) true else null
                }
                if (list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
                    return@step if (submitScroll(page, tree, entry, VerticalSwipeDirection.UP)) true else null
                false
            } ?: return) { }
            complete = visits().isEmpty()
        } catch (_: RuntimeException) {
            RuntimeLog.fault("私聊", "业务结果", "PRIVATE_EXECUTION_UNCONFIRMED", service)
        } finally {
            if (admitted) RuntimeLog.normal("私聊", "业务结果", if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED")
        }
    }

    private fun privateList(tree: PageTree): Entry? {
        val list = tree.find("recyclerview")?.singleOrNull {
            it.kind == "RecyclerView" && !it.ancestor("active_rv") &&
                it.node.isVisibleToUser && it.node.bounds.intersection(tree.window) != null
        } ?: return null
        val titles = tree.find("tab_title").orEmpty().filter { it.node.isSelected }
        if (titles.any { it.label() in setOf("招呼", "收到的招呼") }) return null
        if (titles.any { it.label() == "消息" }) return list
        if (tree.find("maintab_layout_chat")?.any { it.node.isSelected } == true) return list
        return list.takeIf {
            listOf("session_global_search", "action_jump_contact").all { id ->
                tree.find(id)?.any { it.node.isVisibleToUser } == true
            }
        }
    }

    private fun conversationNodes(list: AccessibilityNodeInfo,
                                  owned: MutableSet<AccessibilityNodeInfo>): Sequence<AccessibilityNodeInfo> = sequence {
        for (index in 0 until list.childCount) {
            val holder = list.getChild(index)
            if (holder == null) continue
            if (holder !== list) owned.add(holder)
            if (holder.packageName != list.packageName || holder.windowId != list.windowId) {
                continue
            }
            if (!holder.isVisibleToUser || holder.bounds.intersection(list.bounds) == null) continue
            for (node in walkNodes(holder, identity = { it },
                descend = { !it.protectedText() && !it.kind("RecyclerView") &&
                    !it.id("item_layout") && !it.id("notice_layout_content_root") },
                childCount = { it.childCount }) { parent, childIndex ->
                    val child = parent.getChild(childIndex)
                    if (child == null) return@walkNodes null
                    if (child !== list) owned.add(child)
                    child.takeIf { it.packageName == list.packageName && it.windowId == list.windowId }
                }) {
                if (node.id("item_layout") && node.isVisibleToUser && !node.protectedText()) {
                    yield(node)
                }
            }
        }
    }

    private val countLabel = Regex("^(?:(\\d{1,4})条?(?:未读(?:消息)?|新消息|新信息)|(?:未读(?:消息)?|新消息|新信息)(\\d{1,4}))$")

    private fun unreadState(fields: Sequence<AccessibilityNodeInfo>, list: AccessibilityNodeInfo): Unread? {
        var state = Unread.UNKNOWN
        var explicitRead = false
        var uncertainBadge = false
        for (node in fields) {
            if (node.id("chatlist_item_iv_face") && nonUser(node)) return null
            if (!node.id("chatlist_item_iv_status_point") && !node.id("chatlist_item_tv_status_new")) continue
            if (!node.isVisibleToUser || node.bounds.intersection(list.bounds) == null) {
                uncertainBadge = true
                continue
            }
            if (node.id("chatlist_item_iv_status_point")) state = Unread.UNREAD
            else {
                val value = node.text?.toString().orEmpty().trim().replace(Regex("\\s+"), "")
                val exact = if (Regex("^\\d+$").matches(value)) value.toIntOrNull()
                    else countLabel.matchEntire(value)?.groupValues?.drop(1)
                        ?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
                if (Regex("^[1-9]\\d*\\+$").matches(value) || (exact != null && exact > 0))
                    state = Unread.UNREAD
                else if (exact == 0 || value in setOf("已读", "无未读", "没有未读")) explicitRead = true
                else uncertainBadge = true
            }
        }
        return if (state == Unread.UNREAD) state
        else if (explicitRead && !uncertainBadge) Unread.READ else Unread.UNKNOWN
    }

    private fun nonUser(avatar: AccessibilityNodeInfo?) =
        avatar != null && avatar.kind("FrameLayout") && !avatar.isClickable && !avatar.isFocusable &&
            avatar.actionList.none { it.id == AccessibilityNodeInfo.ACTION_CLICK }

    private fun rowNodes(row: AccessibilityNodeInfo,
                         owned: MutableSet<AccessibilityNodeInfo>): Sequence<AccessibilityNodeInfo> =
        walkNodes(row, identity = { it },
            descend = { !it.protectedText() && !it.kind("RecyclerView") },
            childCount = { it.childCount }) { parent, index ->
            val child = parent.getChild(index) ?: return@walkNodes null
            if (child !== row) owned.add(child)
            child.takeIf { it.packageName == row.packageName && it.windowId == row.windowId }
        }.filter { !it.protectedText() }

    private fun rowField(row: AccessibilityNodeInfo, id: String,
                         owned: MutableSet<AccessibilityNodeInfo>) =
        rowNodes(row, owned).firstOrNull { it.id(id) && it.isVisibleToUser }

    private fun submitScroll(page: AccessibilityNodeInfo, tree: PageTree, entry: Entry,
                             direction: VerticalSwipeDirection): Boolean {
        val list = entry.node
        val bounds = list.bounds.intersection(tree.window) ?: return false
        val blocked = mutableListOf<Rect>()
        val refs = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        try {
            for (node in walkNodes(list, identity = { it },
                descend = { it === list || (!it.protectedText() && !it.id("item_layout") &&
                    !it.kind("RecyclerView") && !it.id("notice_layout_content_root")) },
                childCount = { it.childCount }) { parent, index ->
                    val child = parent.getChild(index) ?: return@walkNodes null
                    if (child !== list) refs.add(child)
                    child.takeIf { it.packageName == list.packageName && it.windowId == list.windowId }
                }) {
                if (node !== list && node.isVisibleToUser &&
                    (node.kind("RecyclerView") || node.id("active_rv") || node.id("notice_layout_content_root")))
                    blocked.add(node.bounds)
            }
            val nodes = page.findAccessibilityNodeInfosByViewId("${page.packageName}:id/mf_view")
            nodes.forEach { if (it !== page && it !== list) refs.add(it) }
            for (node in nodes) {
                if (node.packageName != page.packageName || node.windowId != page.windowId) continue
                if (node.isVisibleToUser) blocked.add(node.bounds)
            }
        } finally { refs.forEach { it.recycle() } }
        val region = safeViewport(bounds, blocked.distinct())
        if (region == null) {
            RuntimeLog.fault("私聊", "列表滑动目标", "范围不可用", service)
            return false
        }
        val coordinates = gesture.coordinates() ?: run {
            RuntimeLog.fault("私聊", "列表滑动目标", "坐标不可用", service)
            return false
        }
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom), direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        if (gesture.submitDirect(service, page, request) != GestureStatus.COMPLETED) return false
        return true
    }

    private fun executeFollowUps(
        target: MessageTarget, settings: PrivateReplyConfiguration.Settings?,
        beforeChild: () -> Unit = {}
    ): Pair<MessageOutcome, Boolean>? {
        fun failure(result: PrivateFollowUpResult): Pair<MessageOutcome, Boolean> {
            val outcome = when (result.status) {
                PrivateFollowUpResult.Status.UNKNOWN -> MessageOutcome.SEND_UNKNOWN
                PrivateFollowUpResult.Status.CANCELLED -> MessageOutcome.CANCELLED
                else -> MessageOutcome.FAILED
            }
            return outcome to false
        }
        if (settings == null) return null
        repeat(2) {
            val progress = reconcileFollowUps(target.scope, settings)
            val imagePending = progress.image == PrivateReplyFollowUps.Status.PENDING
            if (!imagePending && progress.interception != PrivateReplyFollowUps.Status.PENDING) return null
            val child = if (imagePending) ImageSendTransaction(service, gesture, progress.imageAttempt,
                { followUps.reservePrivateImage(target.scope, it) }, { followUps.releasePrivateImage(target.scope, it) },
                target::matches)
            else InterceptionTransaction(service, gesture, target::matches)

            beforeChild()
            val receipt = try { child.executeWorker() } catch (failure: ConversationDataException) {
                RuntimeLog.fault("私聊", "业务结果", "FOLLOW_UP_DATA_${failure.code}", service)
                return (if ((child as? ImageSendTransaction)?.checkpoint != null)
                    MessageOutcome.SEND_UNKNOWN else MessageOutcome.FAILED) to false
            }
            val checkpoint = (child as? ImageSendTransaction)?.checkpoint
            if (receipt.status != PrivateFollowUpResult.Status.COMPLETED) {
                if (imagePending && settings.interception > 0 &&
                    (receipt.status == PrivateFollowUpResult.Status.UNKNOWN || checkpoint != null)) {
                    try {
                        followUps.withdrawPrivateFollowUps(target.scope, image = false, interception = true)
                    } catch (_: ConversationDataException) {
                        RuntimeLog.fault("私聊", "业务结果", "IMAGE_INTERCEPTION_CANCEL_UNCONFIRMED", service)
                    }
                }
                return failure(receipt)
            }
            val recorded = try {
                followUps.completePrivateFollowUp(target.scope, imagePending, checkpoint)
            } catch (_: ConversationDataException) { false }
            if (!recorded) {
                RuntimeLog.fault("私聊", "业务结果", "FOLLOW_UP_RECORD_UNCONFIRMED", service)
                return MessageOutcome.RETRYABLE to false
            }
        }
        return null
    }

    private fun executeVisit(child: ConversationTransaction, initialRequest: MessageRequest, target: MessageTarget,
                             admittedPage: AccessibilityNodeInfo): Pair<MessageOutcome, Boolean> {
        var intakePage: AccessibilityNodeInfo? = admittedPage
        try {
            fun returnToList(outcome: MessageOutcome): Pair<MessageOutcome, Boolean> {
                return outcome to (child.returnToList() == true)
            }
            if (initialRequest.inputComparison) {
                return createMessage(target).execute(initialRequest, intakePage) to false
            }
            val settings = configuration.read()
            executeFollowUps(target, settings) {
                intakePage?.recycle()
                intakePage = null
            }?.let { return it }
            val progress = followUps.privateReplyProgress(target.scope)
            when (progress.interception) {
                PrivateReplyFollowUps.Status.COMPLETED -> {
                    return returnToList(if (initialRequest.taskId in progress.unresolvedTextTaskIds)
                        MessageOutcome.SEND_UNKNOWN else MessageOutcome.NO_REPLY)
                }
                PrivateReplyFollowUps.Status.PENDING, PrivateReplyFollowUps.Status.NOT_DUE -> Unit
            }
            val result = createMessage(target).execute(initialRequest, intakePage)
            intakePage?.recycle()
            intakePage = null
            if (result in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED, MessageOutcome.SEND_UNKNOWN))
                return result to false
            if (result in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
                val latest = configuration.read()
                if (latest == null) RuntimeLog.fault("私聊", "业务结果", "FOLLOW_UP_CONFIGURATION_UNAVAILABLE", service)
                executeFollowUps(target, latest)?.let { return it }
            }
            return returnToList(result)
        } finally { intakePage?.recycle() }
    }

    private fun label(node: AccessibilityNodeInfo?) =
        (node?.text?.toString()?.takeIf { it.isNotBlank() } ?: node?.contentDescription?.toString())
            ?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    private val clock =
        Regex("^(?:\\d{1,2}:\\d{2}|(?:昨天|前天|周[一二三四五六日天])\\d{1,2}:\\d{2}|(?:昨天|前天)?\\d{1,2}月\\d{1,2}日?|\\d{1,2}-\\d{1,2}|\\d{1,4}分钟前|\\d{1,3}(?:小时|天)前)$")

    private fun lookupKey(vararg parts: String) =
        java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun rowKey(name: String, fields: Sequence<AccessibilityNodeInfo>): String {
        val visible = fields.filter { it.isVisibleToUser }.toList()
        val preview = label(visible.firstOrNull { it.id("chatlist_item_tv_content") })
        val time = label(visible.firstOrNull { it.id("chatlist_item_tv_timestamp") })
        val fire = visible.any { it.id("session_fire") }
        return lookupKey(name, preview, if (fire && !clock.matches(time.replace(" ", ""))) "fire" else time)
    }

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    private fun processVisit(page: AccessibilityNodeInfo, list: AccessibilityNodeInfo,
                             row: AccessibilityNodeInfo, name: String, region: Rect,
                             owned: MutableSet<AccessibilityNodeInfo>,
                             rows: List<AccessibilityNodeInfo>,
                             fields: List<AccessibilityNodeInfo>,
                             historicalVisit: VisitCheckpoint? = null,
                             rowKey: String,
                             uniqueName: Boolean? = null,
                             inputComparison: Boolean = false): Boolean {
        val nameKey = historicalVisit?.nameKey ?: lookupKey(name)
        val existingVisit = if (inputComparison) null else historicalVisit ?: run {
            val matches = visits().filter { it.nameKey == nameKey && it.rowKey == rowKey }
            if (matches.size > 1) {
                RuntimeLog.fault("私聊", "业务结果", "VISIT_HINT_AMBIGUOUS", service)
                return false
            }
            matches.singleOrNull()
        }
        val taskId = existingVisit?.taskId ?: UUID.randomUUID().toString()
        RuntimeLog.normal("私聊", "会话目标", "historical=${historicalVisit != null}; rowKey=${rowKey}")
        return try {
            val visit = try {
                if (inputComparison) VisitCheckpoint(id, "com.immomo.momo", taskId, nameKey, rowKey)
                else existingVisit ?: data.rememberVisit(
                    VisitCheckpoint(id, "com.immomo.momo", taskId, nameKey, rowKey)
                )
            } catch (failure: RuntimeException) {
                RuntimeLog.fault("私聊", "访问记录", failure.javaClass.simpleName, service)
                return false
            }
            val changedHistoricalRow = historicalVisit != null && visit.rowKey != rowKey
            val request = MessageRequest(
                visit.replyTaskId ?: visit.taskId,
                true, inputComparison
            )
            val (outcome, returned) = run visitWork@{
                val matched = if (changedHistoricalRow) null
                    else data.lookupContactId(visit.platform, name)?.takeIf { contact ->
                        (visit.contactId == null || visit.contactId == contact) &&
                            (uniqueName ?: rows.none {
                                it !== row && label(rowField(it, "chatlist_item_tv_name", owned)) == name
                            })
                    }
                val contact: String
                if (matched != null) {
                    contact = matched
                    if (!inputComparison) data.bindVisit(visit, contact)
                    if (gesture.tap(service, page, region) != GestureStatus.COMPLETED)
                        return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                } else {
                    val avatar = fields.firstOrNull { it.id("chatlist_item_iv_face") && it.isVisibleToUser }
                        ?.takeIf { it.isEnabled }
                        ?.bounds?.intersection(row.bounds)?.intersection(list.bounds)
                        ?: run {
                            RuntimeLog.fault("私聊", "业务结果", "PROFILE_AVATAR_UNAVAILABLE", service)
                            return@visitWork MessageOutcome.RETRYABLE to false
                        }
                    if (gesture.tap(service, page, avatar) != GestureStatus.COMPLETED)
                        return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                    val profile = createProfile(visit.contactId)
                    val identity = profile.captureIdentity()
                    if (identity.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
                        return@visitWork MessageOutcome.CANCELLED to false
                    contact = identity.contactId ?: return@visitWork MessageOutcome.IDENTITY_UNAVAILABLE to false
                    try {
                        if (!inputComparison) {
                            data.bindVisit(visit, contact)
                            data.rememberIdentity(visit.platform, name, contact)
                        }
                    } catch (_: RuntimeException) {
                        RuntimeLog.fault("私聊", "业务结果", "IDENTITY_BINDING_UNCONFIRMED", service)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    }
                    val dynamics = profile.browsePersonalDynamics(10)
                    if (dynamics.status == ProfileVisitTransaction.Status.CANCELLED)
                        return@visitWork MessageOutcome.CANCELLED to false
                    if (dynamics.status != ProfileVisitTransaction.Status.COMPLETED)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    if (profile.returnFromProfile() != ProfileVisitTransaction.Status.COMPLETED)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    val fresh = service.rootInActiveWindow ?: return@visitWork MessageOutcome.RETRYABLE to false
                    try {
                        val clicked = PageTree.read(fresh)?.use { tree ->
                            val current = privateList(tree)?.node ?: return@use false
                            val refs = java.util.Collections.newSetFromMap(
                                java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
                            try {
                                val target = conversationNodes(current, refs).filter {
                                    val fields = rowNodes(it, refs).toList()
                                    val n = label(fields.firstOrNull { field ->
                                        field.id("chatlist_item_tv_name") && field.isVisibleToUser
                                    })
                                    n == name && rowKey(n, fields.asSequence()) == rowKey
                                }.toList().singleOrNull()
                                val area = target?.takeIf { it.isEnabled }?.bounds?.intersection(current.bounds)
                                if (area == null) {
                                    RuntimeLog.fault("私聊", "业务结果", "SELECTED_ROW_NOT_ACTIONABLE", service)
                                    false
                                } else gesture.tap(service, fresh, area) == GestureStatus.COMPLETED
                            } finally { refs.forEach { it.recycle() } }
                        } == true
                        if (!clicked) return@visitWork (if (Thread.currentThread().isInterrupted)
                            MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                    } finally { fresh.recycle() }
                }
                val child = createConversation(ConversationEntry(name, contact))
                val admittedPage = service.rootInActiveWindow ?: run {
                    RuntimeLog.fault("私聊", "业务结果", "CONVERSATION_ROOT_UNAVAILABLE", service)
                    return@visitWork MessageOutcome.RETRYABLE to false
                }
                val (target, failure) = try { child.enter(admittedPage) }
                catch (e: Throwable) { admittedPage.recycle(); throw e }
                if (target == null) {
                    admittedPage.recycle()
                    return@visitWork (failure ?: MessageOutcome.FAILED) to false
                }
                executeVisit(child, request, target, admittedPage)
            }
            val completedVisit = outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY)
            if (!inputComparison && completedVisit) {
                runCatching {
                    val actual = visits().filter { it.taskId == visit.taskId }
                    actual.isEmpty() || (actual.size == 1 && data.clearVisit(actual.single(), completed = true))
                }.getOrDefault(false).also {
                    if (!it) RuntimeLog.fault("私聊", "业务结果", "VISIT_CLEAR_UNCONFIRMED", service)
                }
            }
            RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=$returned")
            return returned
        } catch (_: RuntimeException) {
            RuntimeLog.fault("私聊", "业务结果", "PRIVATE_EXECUTION_UNCONFIRMED", service)
            return false
        }
    }

}
