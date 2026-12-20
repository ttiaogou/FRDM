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
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.PageTree
import com.freedom.transactions.page.Entry
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.id
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.subtract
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

internal enum class FactNature { NORMAL, FAULT }

/** One private inbox worker step, driven by this business's real facts and user lifetime. */
class PrivateMessagesBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val data: ConversationVisits,
    private val createProfile: (String?) -> ProfileVisitTransaction,
    private val createConversation: (ConversationEntry) -> ConversationTransaction,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val followUps: PrivateReplyFollowUps,
    @Suppress("UNUSED_PARAMETER") currentChange: () -> Long,
    @Suppress("UNUSED_PARAMETER") awaitChange: (Long, Long?) -> Boolean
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

    @Suppress("DEPRECATION")
    fun execute() {
        var admitted = false
        var complete = false
        var historyCoverage = true
        try {
            // Each iteration consumes the current native list and releases its references.
            fun step(action: (AccessibilityNodeInfo, PageTree, Entry, MutableSet<AccessibilityNodeInfo>) -> Boolean?): Boolean? {
                val page = service.rootInActiveWindow ?: return null
                try {
                    return PageTree.read(page)?.use { tree ->
                        val entry = privateList(tree) ?: return@use null
                        if (!admitted) {
                            admitted = true
                            report("ROUND_STARTED")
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
                var missing = false
                val rows = conversationNodes(list, owned) { missing = true }.toList()
                val readBoundary = rows.isNotEmpty() && !missing && rows.all {
                    val state = unreadState(it, list, owned)
                    state == null || state == Unread.READ
                }
                if (readBoundary || list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) false
                else if (submitScroll(page, tree, entry, VerticalSwipeDirection.UP)) true else null
            } ?: return) { }
            while (step { page, tree, entry, owned ->
                val list = entry.node
                val rows = conversationNodes(list, owned).sortedByDescending { it.bounds.top }.toList()
                val row = rows.firstOrNull { unreadState(it, list, owned) == Unread.UNREAD }
                if (row != null) {
                    val name = label(rowField(row, "chatlist_item_tv_name", owned))
                    val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                    if (name.isBlank() || region == null) {
                        report("UNREAD_TARGET_UNAVAILABLE", FactNature.FAULT)
                        null
                    } else if (processVisit(page, list, row, name, region, owned, rows)) true else null
                } else if (list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }) false
                else if (submitScroll(page, tree, entry, VerticalSwipeDirection.DOWN)) true else null
            } ?: return) { }
            while (step { page, tree, entry, owned ->
                val history = visits()
                if (history.isEmpty()) return@step false
                val list = entry.node
                val rows = conversationNodes(list, owned) { historyCoverage = false }.toList()
                if (rows.isEmpty() && list.childCount > 0) historyCoverage = false
                val named = rows.mapNotNull { row ->
                    if (nonUser(rowField(row, "chatlist_item_iv_face", owned))) return@mapNotNull null
                    val name = label(rowField(row, "chatlist_item_tv_name", owned))
                    if (name.isBlank()) { historyCoverage = false; null } else row to name
                }
                for ((row, name) in named) {
                    val nameKey = lookupKey(name)
                    val sameName = history.filter { it.nameKey == nameKey }
                    if (sameName.isEmpty()) continue
                    val key = rowKey(row, name, owned)
                    val visit = sameName.filter { it.rowKey == key || it.contactId != null }.singleOrNull()
                    val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                    val peers = named.filter { it.second == name }
                    if (visit == null || region == null || peers.any { (other, _) ->
                            other !== row && (visit.contactId != null || rowKey(other, name, owned) == visit.rowKey)
                        }) {
                        report("HISTORY_IDENTITY_UNCONFIRMED", FactNature.FAULT)
                        return@step null
                    }
                    return@step if (processVisit(page, list, row, name, region, owned, rows,
                        visit, key, peers.size == 1)) true else null
                }
                if (list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
                    return@step if (submitScroll(page, tree, entry, VerticalSwipeDirection.UP)) true else null
                if (!historyCoverage) {
                    report("HISTORY_ROWS_UNAVAILABLE", FactNature.FAULT)
                    return@step null
                }
                for (visit in history) {
                    if (!runCatching { data.clearVisit(visit) }.getOrDefault(false)) {
                        report("VISIT_CLEAR_UNCONFIRMED", FactNature.FAULT)
                        return@step null
                    }
                }
                false
            } ?: return) { }
            complete = visits().isEmpty()
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
        } finally {
            if (admitted) report(if (complete) "ROUND_COMPLETE" else "ROUND_DEFERRED")
        }
    }

    private fun privateList(tree: PageTree): Entry? {
        val list = tree.find("recyclerview")?.singleOrNull {
            it.kind == "RecyclerView" && it.ancestor("pagertabcontent") &&
                !it.ancestor("active_rv") && tree.usable(it)
        } ?: return null
        val titles = tree.find("tab_title")?.filter {
            it.node.isSelected && it.ancestor("tablayout_id") && tree.usable(it)
        } ?: return null
        if (titles.any { it.label() in setOf("招呼", "收到的招呼") }) return null
        if (titles.any { it.label() == "消息" }) return list
        if (tree.find("maintab_layout_chat")?.any {
                it.node.isSelected && tree.usable(it)
            } == true) return list
        return list.takeIf {
            listOf("session_global_search", "action_jump_contact").all { id ->
                tree.find(id)?.any { anchor ->
                    tree.usable(anchor) && anchor.node.isClickable &&
                        !Rect.intersects(anchor.node.bounds, list.node.bounds)
                } == true
            }
        }
    }

    private fun conversationNodes(list: AccessibilityNodeInfo,
                                  owned: MutableSet<AccessibilityNodeInfo>,
                                  missing: () -> Unit = {}): Sequence<AccessibilityNodeInfo> = sequence {
        for (index in 0 until list.childCount) {
            val holder = list.getChild(index)
            if (holder == null) { missing(); continue }
            if (holder !== list) owned.add(holder)
            if (holder.packageName != list.packageName || holder.windowId != list.windowId) {
                missing(); continue
            }
            if (!holder.isVisibleToUser || holder.bounds.intersection(list.bounds) == null) continue
            var recognized = false
            for (node in walkNodes(holder, identity = { it },
                descend = { !it.protectedText() && !it.kind("RecyclerView") &&
                    !it.id("item_layout") && !it.id("notice_layout_content_root") },
                childCount = { it.childCount }) { parent, childIndex ->
                    val child = parent.getChild(childIndex)
                    if (child == null) { missing(); return@walkNodes null }
                    if (child !== list) owned.add(child)
                    child.takeIf { it.packageName == list.packageName && it.windowId == list.windowId }
                        .also { if (it == null) missing() }
                }) {
                if (node.id("active_rv") || node.id("notice_layout_content_root")) recognized = true
                if (node.id("item_layout") && node.isVisibleToUser && !node.protectedText()) {
                    recognized = true
                    yield(node)
                }
            }
            if (!recognized) missing()
        }
    }

    private val countLabel = Regex("^(?:(\\d{1,4})条?(?:未读(?:消息)?|新消息|新信息)|(?:未读(?:消息)?|新消息|新信息)(\\d{1,4}))$")

    private fun unreadState(row: AccessibilityNodeInfo, list: AccessibilityNodeInfo,
                            owned: MutableSet<AccessibilityNodeInfo>): Unread? {
        var state = Unread.READ
        val fields = walkNodes(row, identity = { it },
            descend = { !it.protectedText() && !it.kind("RecyclerView") },
            childCount = { it.childCount }) { parent, index ->
            val child = parent.getChild(index)
            if (child == null) {
                if (state != Unread.UNREAD) state = Unread.UNKNOWN
                return@walkNodes null
            }
            if (child !== row && child !== list) owned.add(child)
            child.takeIf { it.packageName == row.packageName && it.windowId == row.windowId }
                .also { if (it == null && state != Unread.UNREAD) state = Unread.UNKNOWN }
        }
        for (node in fields) {
            if (node.protectedText()) continue
            if (node.id("chatlist_item_iv_face") && nonUser(node)) return null
            if (!node.id("chatlist_item_iv_status_point") && !node.id("chatlist_item_tv_status_new")) continue
            if (!node.isVisibleToUser || node.bounds.intersection(list.bounds) == null) {
                if (state != Unread.UNREAD) state = Unread.UNKNOWN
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
                else if (state != Unread.UNREAD && exact != 0 &&
                    value !in setOf("", "已读", "无未读", "没有未读")) state = Unread.UNKNOWN
            }
        }
        return if (state == Unread.READ && !list.bounds.contains(row.bounds)) Unread.UNKNOWN else state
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
            for (id in listOf("mf_view")) {
                val nodes = page.findAccessibilityNodeInfosByViewId("${page.packageName}:id/$id")
                nodes.forEach { if (it !== page && it !== list) refs.add(it) }
                for (node in nodes) {
                    if (node.packageName != page.packageName || node.windowId != page.windowId) continue
                    if (node.isVisibleToUser) blocked.add(node.bounds)
                }
            }
        } finally { refs.forEach { it.recycle() } }
        val exclusions = blocked.distinct()
        val region = exclusions.fold(listOf(bounds)) { regions, obstacle ->
            regions.flatMap { it.subtract(obstacle) }.filter {
                it.width() >= bounds.width() / 2 && it.height() >= bounds.height() / 4
            }.distinct()
        }.maxByOrNull { it.width().toLong() * it.height() }
        if (region == null) {
            RuntimeLog.fault("私聊", "列表滑动目标", "范围不可用", service)
            return false
        }
        val coordinates = gesture.coordinates() ?: run {
            RuntimeLog.fault("私聊", "列表滑动目标", "坐标不可用", service)
            return false
        }
        RuntimeLog.normal("私聊", "列表滑动目标", "direction=$direction")
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom), direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        if (gesture.submitDirect(service, page, request) != GestureStatus.COMPLETED) return false
        report("SCROLL_ACTION_COMPLETED")
        return true
    }

    private fun report(reason: String, nature: FactNature = FactNature.NORMAL) {
        if (nature == FactNature.FAULT) RuntimeLog.fault("私聊", "业务结果", reason, service)
        else RuntimeLog.normal("私聊", "业务结果", reason)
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
        val scope = target.scope
        val store = followUps
        repeat(2) {
            val child = run {
                if (settings == null) return null
                val progress = reconcileFollowUps(scope, settings)
                val image = progress.image == PrivateReplyFollowUps.Status.PENDING
                if (image) {
                    if (settings.image == 0 && progress.imageAttempt == null) return null
                    if (progress.imageAttempt == null && settings.resources.size != 1) {
                        report("IMAGE_RESOURCE_COUNT_UNAVAILABLE", FactNature.FAULT)
                        return MessageOutcome.FAILED to false
                    }
                } else if (progress.interception != PrivateReplyFollowUps.Status.PENDING ||
                    settings.interception == 0) return null
                val next = if (image) ImageSendTransaction(service, gesture, progress.imageAttempt,
                    { store.reservePrivateImage(scope, it) }, { store.releasePrivateImage(scope, it) },
                    target::matches)
                else InterceptionTransaction(service, gesture, target::matches)
                next
            }
            beforeChild()
            val receipt = try { child.executeWorker() } catch (failure: ConversationDataException) {
                report("FOLLOW_UP_DATA_${failure.code}", FactNature.FAULT)
                return (if ((child as? ImageSendTransaction)?.checkpoint != null)
                    MessageOutcome.SEND_UNKNOWN else MessageOutcome.FAILED) to false
            }
            val image = child is ImageSendTransaction
            if (receipt.reason == "FOLLOW_UP_SOURCE_UNCONFIRMED") return failure(receipt)
            val checkpoint = (child as? ImageSendTransaction)?.checkpoint
            if (receipt.status != PrivateFollowUpResult.Status.COMPLETED || !receipt.returnedToParent) {
                if (image && (settings == null || settings.interception > 0) &&
                    (receipt.status == PrivateFollowUpResult.Status.UNKNOWN || checkpoint != null)) {
                    try {
                        store.withdrawPrivateFollowUps(scope, image = false, interception = true)
                    } catch (_: ConversationDataException) {
                        report("IMAGE_INTERCEPTION_CANCEL_UNCONFIRMED", FactNature.FAULT)
                    }
                }
                return failure(receipt)
            }
            val recorded = try {
                store.completePrivateFollowUp(scope, image, checkpoint)
            } catch (_: ConversationDataException) { false }
            if (!recorded) {
                report("FOLLOW_UP_RECORD_UNCONFIRMED", FactNature.FAULT)
                // The child completed; only the durable visit cannot advance.
                return MessageOutcome.FAILED to false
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
                PrivateReplyFollowUps.Status.PENDING ->
                    if (settings != null && settings.interception > 0) return returnToList(MessageOutcome.RETRYABLE)
                PrivateReplyFollowUps.Status.NOT_DUE -> Unit
            }
            val result = createMessage(target).execute(initialRequest, intakePage)
            intakePage?.recycle()
            intakePage = null
            if (Thread.currentThread().isInterrupted || result in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED) ||
                result == MessageOutcome.SEND_UNKNOWN)
                return result to false
            if (result in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
                val latest = configuration.read()
                if (latest == null) report("FOLLOW_UP_CONFIGURATION_UNAVAILABLE", FactNature.FAULT)
                executeFollowUps(target, latest)?.let { return it }
                if (latest != null && latest.interception > 0 &&
                    followUps.privateReplyProgress(target.scope).interception == PrivateReplyFollowUps.Status.PENDING)
                    return returnToList(MessageOutcome.RETRYABLE)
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

    private fun rowKey(row: AccessibilityNodeInfo, name: String,
                       owned: MutableSet<AccessibilityNodeInfo>): String {
        var preview = ""
        var time = ""
        var fire = false
        for (node in rowNodes(row, owned)) {
            when {
                node.id("chatlist_item_tv_content") -> preview = label(node)
                node.id("chatlist_item_tv_timestamp") -> time = label(node)
                node.id("session_fire") && node.isVisibleToUser -> fire = true
            }
        }
        return lookupKey(name, preview, if (fire && !clock.matches(time.replace(" ", ""))) "fire" else time)
    }

    private fun privatePage(page: AccessibilityNodeInfo): Boolean =
        PageTree.read(page)?.use { privateList(it) != null } == true

    private fun visits() = data.pendingVisits(id, "com.immomo.momo")

    private fun processVisit(page: AccessibilityNodeInfo, list: AccessibilityNodeInfo,
                             row: AccessibilityNodeInfo, name: String, region: Rect,
                             owned: MutableSet<AccessibilityNodeInfo>,
                             rows: List<AccessibilityNodeInfo>,
                             historicalVisit: VisitCheckpoint? = null,
                             rowKey: String = rowKey(row, name, owned),
                             uniqueName: Boolean? = null): Boolean {
        val historical = historicalVisit != null
        val nameKey = historicalVisit?.nameKey ?: lookupKey(name)
        val existingVisit = historicalVisit ?: run {
            val matches = visits().filter { it.nameKey == nameKey && it.rowKey == rowKey }
            if (matches.size > 1) {
                report("VISIT_HINT_AMBIGUOUS", FactNature.FAULT)
                return false
            }
            matches.singleOrNull()
        }
        val taskId = existingVisit?.taskId ?: UUID.randomUUID().toString()
        RuntimeLog.normal("私聊", "会话目标", "historical=${historical}; rowKey=${rowKey}")
        return try {
            val visit = try {
                existingVisit ?: data.rememberVisit(
                    VisitCheckpoint(id, "com.immomo.momo", taskId, nameKey, rowKey)
                )
            } catch (failure: RuntimeException) {
                RuntimeLog.fault("私聊", "访问记录", failure.javaClass.simpleName, service)
                return false
            }
            val changedHistoricalRow = historical && visit.rowKey != rowKey
            val request = MessageRequest(
                visit.replyTaskId ?: visit.taskId,
                true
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
                    data.bindVisit(visit, contact)
                    if (gesture.tap(service, page, region) != GestureStatus.COMPLETED)
                        return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                } else {
                    val avatar = rowField(row, "chatlist_item_iv_face", owned)
                        ?.takeIf { it.isEnabled && row.bounds.contains(it.bounds) && list.bounds.contains(it.bounds) }
                        ?.bounds?.intersection(list.bounds)
                        ?: run {
                            report("PROFILE_AVATAR_UNAVAILABLE", FactNature.FAULT)
                            return@visitWork MessageOutcome.RETRYABLE to false
                        }
                    if (gesture.tap(service, page, avatar) != GestureStatus.COMPLETED)
                        return@visitWork (if (Thread.currentThread().isInterrupted) MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                    val profile = createProfile(visit.contactId)
                    val identity = profile.captureIdentity { selectedMainTab(it) != null || privatePage(it) }
                    if (identity.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
                        return@visitWork MessageOutcome.CANCELLED to false
                    contact = identity.contactId ?: return@visitWork MessageOutcome.IDENTITY_UNAVAILABLE to false
                    try {
                        data.bindVisit(visit, contact)
                        data.rememberIdentity(visit.platform, name, contact)
                    } catch (_: RuntimeException) {
                        report("IDENTITY_BINDING_UNCONFIRMED", FactNature.FAULT)
                        return@visitWork MessageOutcome.RETRYABLE to false
                    }
                    val dynamics = profile.browsePersonalDynamics(10) { selectedMainTab(it) != null || privatePage(it) }
                    if (dynamics.reason == "DYNAMIC_SCOPE_LEFT") return false
                    if (dynamics.status == ProfileVisitTransaction.Status.CANCELLED)
                        return@visitWork MessageOutcome.CANCELLED to false
                    if (dynamics.status != ProfileVisitTransaction.Status.COMPLETED || !dynamics.returnedToParent)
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
                                    val n = label(rowField(it, "chatlist_item_tv_name", refs))
                                    n == name && rowKey(it, n, refs) == rowKey
                                }.toList().singleOrNull()
                                val area = target?.takeIf { it.isEnabled }?.bounds?.intersection(current.bounds)
                                if (area == null) {
                                    report("SELECTED_ROW_NOT_ACTIONABLE", FactNature.FAULT)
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
                    report("CONVERSATION_ROOT_UNAVAILABLE", FactNature.FAULT)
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
            val cleared = if (completedVisit || (historical &&
                outcome != MessageOutcome.CANCELLED && outcome != MessageOutcome.SEND_UNKNOWN)) {
                runCatching {
                    val actual = visits().filter { it.taskId == visit.taskId }
                    actual.isEmpty() || (actual.size == 1 && data.clearVisit(actual.single(), completed = completedVisit))
                }.getOrDefault(false).also {
                    if (!it) report("VISIT_CLEAR_UNCONFIRMED", FactNature.FAULT)
                }
            } else false
            RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=$returned")
            if (historical && cleared) RuntimeLog.normal("私聊", "历史任务清理", "cleared=true")
            return returned
        } catch (_: RuntimeException) {
            report("PRIVATE_EXECUTION_UNCONFIRMED", FactNature.FAULT)
            return false
        }
    }

}
