package com.freedom.business.privatemessages

import com.freedom.runtimelog.RuntimeLog

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationVisits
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
import com.freedom.transactions.page.nativeActive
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
    private val followUps: PrivateReplyFollowUps,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) {
    private val configuration = PrivateReplyConfiguration(service)

    private val id = "private-messages"

    fun execute() {
        var admitted = false
        var complete = false
        val repliedUsers = mutableSetOf<String>()
        try {
            val limit = configuration.read()?.replyUsers ?: run {
                RuntimeLog.fault("私聊", "业务结果", "PRIVATE_CONFIGURATION_UNAVAILABLE")
                return
            }
            fun limitReached() = limit > 0 && repliedUsers.size >= limit
            // One recovery per interrupted step until a confirmed normal action progresses.
            var recoveryAttempted = false
            fun recoverBlocked(page: AccessibilityNodeInfo, source: String): Boolean {
                if (Thread.currentThread().isInterrupted || !nativeActive(page) || recoveryAttempted) return false
                recoveryAttempted = true
                val gestureResult = gesture.edgeBack(service, page, "private-unexpected-recovery-$source")
                val confirmed = if (gestureResult == GestureStatus.COMPLETED && !Thread.currentThread().isInterrupted)
                    service.rootInActiveWindow?.let { root ->
                        try { PageTree.read(root)?.use { privateList(it) != null } == true }
                        finally { root.recycle() }
                    } == true else false
                RuntimeLog.normal("私聊", "恢复结果", "source=$source; gesture=$gestureResult; listConfirmed=$confirmed")
                return confirmed
            }
            // Each iteration consumes the current native list and releases its references.
            fun step(action: (AccessibilityNodeInfo, PageTree, Entry, MutableSet<AccessibilityNodeInfo>) -> Boolean?): Boolean? {
                if (Thread.currentThread().isInterrupted) return null
                var page = service.rootInActiveWindow ?: return null
                try {
                    var tree = PageTree.read(page)
                    if (admitted && tree?.let(::privateList) == null) {
                        tree?.close()
                        tree = null
                        if (!recoverBlocked(page, "list")) return null
                        page.recycle()
                        page = service.rootInActiveWindow ?: return null
                        tree = PageTree.read(page)
                    }
                    return tree?.use { tree ->
                        val entry = privateList(tree) ?: return@use null
                        if (!admitted) {
                            admitted = true
                            RuntimeLog.normal("私聊", "业务结果", "ROUND_STARTED")
                        }
                        val owned = java.util.Collections.newSetFromMap(
                            java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
                        try {
                            val progressed = action(page, tree, entry, owned)
                            if (progressed == true) recoveryAttempted = false
                            progressed
                        } finally { owned.forEach { it.recycle() } }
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
            while (!limitReached() && (step { page, tree, entry, owned ->
                val list = entry.node
                val rows = conversationNodes(list, owned).sortedByDescending { it.bounds.top }.toList()
                for (row in rows) {
                    val fields = rowNodes(row, owned).toList()
                    if (unreadState(fields.asSequence(), list) != Unread.UNREAD) continue
                    val name = label(fields.firstOrNull { it.id("chatlist_item_tv_name") && it.isVisibleToUser })
                    val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                    if (name.isBlank() || region == null) {
                        RuntimeLog.fault("私聊", "业务结果", "UNREAD_TARGET_UNAVAILABLE")
                        return@step null
                    }
                    return@step processVisit(page, list, row, name, fields, repliedUsers)
                }
                if (list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }) false
                else if (submitScroll(page, tree, entry, VerticalSwipeDirection.DOWN)) true else null
            } ?: return)) { }
            while (!limitReached() && (step { page, tree, entry, owned ->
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
                    if (history.none { it.nameKey == nameKey }) continue
                    val region = row.bounds.intersection(list.bounds)?.takeIf { row.isEnabled }
                    if (region == null) {
                        RuntimeLog.fault("私聊", "业务结果", "HISTORY_IDENTITY_UNCONFIRMED")
                        return@step null
                    }
                    return@step processVisit(page, list, row, name, fields, repliedUsers, historical = true)
                }
                if (list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD })
                    return@step if (submitScroll(page, tree, entry, VerticalSwipeDirection.UP)) true else null
                false
            } ?: return)) { }
            complete = limitReached() || visits().isEmpty()
            if (!complete) return
            RuntimeLog.normal("私聊", "业务结果", "ROUND_COMPLETE; repliedUsers=${repliedUsers.size}")

            var direction = VerticalSwipeDirection.DOWN
            while (step { page, tree, entry, owned ->
                val list = entry.node
                val target = conversationNodes(list, owned).firstOrNull { row ->
                    rowNodes(row, owned).any {
                        it.id("chatlist_item_tv_name") && it.isVisibleToUser && label(it) == "收到的招呼"
                    }
                }
                if (target != null) {
                    val area = target.bounds.intersection(list.bounds) ?: return@step null
                    if (gesture.tap(service, page, area) != GestureStatus.COMPLETED) {
                        RuntimeLog.fault("私聊", "招呼入口", "GREETING_ENTRY_CLICK_FAILED")
                        return@step null
                    }
                    return@step false
                }
                if (direction == VerticalSwipeDirection.DOWN &&
                    list.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD })
                    direction = VerticalSwipeDirection.UP
                val action = if (direction == VerticalSwipeDirection.DOWN)
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                if (list.actionList.none { it.id == action }) {
                    RuntimeLog.fault("私聊", "招呼入口", "GREETING_ENTRY_UNCONFIRMED")
                    null
                } else if (submitScroll(page, tree, entry, direction)) true else null
            } ?: return) { }
            while (!Thread.currentThread().isInterrupted) {
                val boundary = currentChange()
                val page = service.rootInActiveWindow
                if (page != null) {
                    try {
                        if (page.packageName?.toString() != "com.immomo.momo") return
                        val clicked = PageTree.read(page)?.use { tree ->
                            val target = tree.find("close_container")?.firstNotNullOfOrNull { entry ->
                                val node = entry.node
                                if (!node.isClickable || !node.isEnabled || !node.isVisibleToUser)
                                    return@firstNotNullOfOrNull null
                                val area = node.bounds.intersection(tree.window)
                                    ?.takeIf(gesture::hasTapRegion) ?: return@firstNotNullOfOrNull null
                                for (index in 0 until node.childCount) {
                                    val child = node.getChild(index) ?: continue
                                    try {
                                        if (label(child) == "列表") return@firstNotNullOfOrNull area
                                    } finally { child.recycle() }
                                }
                                null
                            } ?: return@use null
                            gesture.tap(service, page, target) == GestureStatus.COMPLETED
                        }
                        if (clicked != null) {
                            if (clicked) RuntimeLog.normal("私聊", "招呼入口", "GREETING_LIST_CLICK_COMPLETED")
                            else RuntimeLog.fault("私聊", "招呼入口", "GREETING_LIST_CLICK_FAILED")
                            return
                        }
                    } finally { page.recycle() }
                }
                if (!awaitChange(boundary, null)) return
            }
        } catch (_: RuntimeException) {
            RuntimeLog.fault("私聊", "业务结果", "PRIVATE_EXECUTION_UNCONFIRMED")
        } finally {
            if (admitted && !complete) RuntimeLog.normal("私聊", "业务结果",
                "ROUND_DEFERRED; repliedUsers=${repliedUsers.size}")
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
        return list.takeIf { tree.find("maintab_layout_chat")?.any { it.node.isSelected } == true }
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
                else if (exact != 0 && value !in setOf("已读", "无未读", "没有未读")) uncertainBadge = true
            }
        }
        return if (state == Unread.UNREAD) state
        else if (uncertainBadge) Unread.UNKNOWN else Unread.READ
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
            RuntimeLog.fault("私聊", "列表滑动目标", "范围不可用")
            return false
        }
        val coordinates = gesture.coordinates() ?: run {
            RuntimeLog.fault("私聊", "列表滑动目标", "坐标不可用")
            return false
        }
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom), direction, 520L),
            GestureExecutionContext(coordinates), "private-list-scroll")
        if (gesture.submitDirect(service, page, request) != GestureStatus.COMPLETED) return false
        return true
    }

    private fun afterReply(
        target: MessageTarget, settings: PrivateReplyConfiguration.Settings,
        finishInterception: () -> Pair<MessageOutcome, Boolean>
    ): Pair<MessageOutcome, Boolean>? {
        val progress = followUps.privateReplyProgress(target.scope)
        if (progress.interceptionEnabled) return null

        fun execute(child: PrivateFollowUpTransaction): PrivateFollowUpResult? {
            if (Thread.currentThread().isInterrupted) return null
            return try { child.executeWorker() } catch (failure: ConversationDataException) {
                RuntimeLog.fault("私聊", "业务结果", "FOLLOW_UP_DATA_${failure.code}")
                null
            }
        }

        if (!progress.imageSent &&
                settings.image > 0 && progress.count >= settings.image) {
            val image = ImageSendTransaction(service, gesture, progress.imageAttempt,
                { followUps.savePrivateImageEvidence(target.scope, it) }, { followUps.clearPrivateImageEvidence(target.scope, it) },
                target::matches, currentChange, awaitChange)
            val receipt = execute(image) ?: return MessageOutcome.SENT to false
            if (!receipt.returnedToParent || receipt.status == PrivateFollowUpResult.Status.CANCELLED)
                return MessageOutcome.SENT to false
            if (receipt.status != PrivateFollowUpResult.Status.COMPLETED) return null
            val recorded = try { followUps.completePrivateFollowUp(target.scope, true, image.checkpoint) }
                catch (_: ConversationDataException) { false }
            if (!recorded) {
                RuntimeLog.fault("私聊", "业务结果", "FOLLOW_UP_RECORD_UNCONFIRMED")
                return null
            }
        }
        if (settings.interception > 0 && progress.count >= settings.interception) {
            val interception = InterceptionTransaction(service, gesture,
                { try { followUps.completePrivateFollowUp(target.scope, false) }
                  catch (_: ConversationDataException) { false } }, target::matches, currentChange, awaitChange)
            val receipt = execute(interception) ?: return MessageOutcome.SENT to false
            if (!receipt.returnedToParent) return MessageOutcome.SENT to false
            return finishInterception()
        }
        return null
    }

    private fun executeVisit(child: ConversationTransaction, initialRequest: MessageRequest, target: MessageTarget,
                             admittedPage: AccessibilityNodeInfo, onSent: () -> Unit): Pair<MessageOutcome, Boolean> {
        var intakePage: AccessibilityNodeInfo? = admittedPage
        try {
            fun returnToList(outcome: MessageOutcome): Pair<MessageOutcome, Boolean> {
                return outcome to (!Thread.currentThread().isInterrupted && child.returnToList() == true)
            }
            val progress = followUps.privateReplyProgress(target.scope)
            if (progress.interceptionEnabled) {
                return returnToList(MessageOutcome.NO_REPLY)
            }
            val message = createMessage(target)
            var request = initialRequest
            var sent = false
            while (true) {
                var receipt = message.execute(request, intakePage)
                intakePage?.recycle()
                intakePage = null
                val result = receipt.outcome
                if (result in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED, MessageOutcome.SEND_UNKNOWN))
                    return result to false
                if (result == MessageOutcome.SENT) {
                    sent = true
                    onSent()
                    if (Thread.currentThread().isInterrupted) return result to false
                    val latest = configuration.read()
                    if (latest == null) RuntimeLog.fault("私聊", "业务结果", "FOLLOW_UP_CONFIGURATION_UNAVAILABLE")
                    else afterReply(target, latest) {
                        val collected = message.collectBeforeReturn(receipt).outcome
                        if (collected in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED))
                            collected to false
                        else returnToList(collected)
                    }?.let { return it }
                }
                if (sent && result in setOf(MessageOutcome.SENT, MessageOutcome.NO_REPLY))
                    receipt = message.collectBeforeReturn(receipt)
                if (receipt.outcome in setOf(MessageOutcome.CANCELLED, MessageOutcome.FAILED))
                    return receipt.outcome to false
                if (receipt.appended.none {
                        it.direction == com.freedom.conversation.api.Direction.INCOMING && !it.nonReplyMedia
                    }) return returnToList(if (sent && result == MessageOutcome.NO_REPLY) MessageOutcome.SENT else result)
                if (Thread.currentThread().isInterrupted) return MessageOutcome.CANCELLED to false
                request = MessageRequest(UUID.randomUUID().toString(), initialRequest.includeHistory,
                    initialRequest.taskId, receipt)
            }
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
                             row: AccessibilityNodeInfo, name: String,
                             fields: List<AccessibilityNodeInfo>,
                             repliedUsers: MutableSet<String>,
                             historical: Boolean = false): Boolean? {
        val rowKey = if (historical) null else rowKey(name, fields.asSequence())
        RuntimeLog.normal("私聊", "会话目标", "historical=$historical; rowKey=$rowKey")
        return try {
            var matchedVisit: VisitCheckpoint? = null
            var existingVisit: VisitCheckpoint? = null
            val (outcome, returned) = run visitWork@{
                val avatar = fields.firstOrNull { it.id("chatlist_item_iv_face") && it.isVisibleToUser }
                    ?.takeIf { it.isEnabled }
                    ?.bounds?.intersection(row.bounds)?.intersection(list.bounds)
                    ?: run {
                        RuntimeLog.fault("私聊", "业务结果", "PROFILE_AVATAR_UNAVAILABLE")
                        return@visitWork MessageOutcome.RETRYABLE to false
                    }
                val entryStatus = gesture.tap(service, page, avatar)
                if (entryStatus != GestureStatus.COMPLETED)
                    RuntimeLog.normal("私聊", "资料入口动作结果", entryStatus.name)
                if (Thread.currentThread().isInterrupted)
                    return@visitWork MessageOutcome.CANCELLED to false
                val profile = createProfile(null)
                var capturedContact: String? = null
                val profileOutcome = try {
                    run profileWork@{
                        val identity = profile.captureIdentity()
                        if (identity.outcome == ProfileVisitTransaction.Outcome.CANCELLED)
                            return@profileWork MessageOutcome.CANCELLED
                        val contact = identity.contactId ?: return@profileWork MessageOutcome.IDENTITY_UNAVAILABLE
                        capturedContact = contact
                        val visit = try {
                            val matches = visits().filter { it.contactId == contact }
                            if (matches.size > 1) {
                                RuntimeLog.fault("私聊", "业务结果", "VISIT_ID_AMBIGUOUS")
                                return@profileWork MessageOutcome.RETRYABLE
                            }
                            existingVisit = matches.singleOrNull()
                            val selected = existingVisit ?: if (historical) null else data.rememberVisit(
                                VisitCheckpoint(id, "com.immomo.momo", UUID.randomUUID().toString(), lookupKey(name), checkNotNull(rowKey))
                            )
                            selected?.let { data.bindVisit(it, contact) }
                        } catch (failure: RuntimeException) {
                            RuntimeLog.fault("私聊", "业务结果", "IDENTITY_BINDING_UNCONFIRMED; type=${failure.javaClass.simpleName}; code=${(failure as? ConversationDataException)?.code?.name ?: "UNAVAILABLE"}")
                            return@profileWork MessageOutcome.RETRYABLE
                        }
                        matchedVisit = visit
                        if (visit != null) {
                            val dynamics = profile.browsePersonalDynamics(10)
                            if (dynamics.status == ProfileVisitTransaction.Status.CANCELLED)
                                return@profileWork MessageOutcome.CANCELLED
                            if (dynamics.status != ProfileVisitTransaction.Status.COMPLETED)
                                return@profileWork MessageOutcome.RETRYABLE
                        }
                        null
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    MessageOutcome.CANCELLED
                }
                if (Thread.currentThread().isInterrupted)
                    return@visitWork (profileOutcome ?: MessageOutcome.CANCELLED) to false
                val before = service.rootInActiveWindow ?: run {
                    RuntimeLog.fault("私聊", "业务结果", "SOURCE_NOT_CONFIRMED")
                    return@visitWork (profileOutcome ?: MessageOutcome.RETRYABLE) to false
                }
                val sourceTree = PageTree.read(before)
                val sourceEntry = try { sourceTree?.let(::privateList) }
                catch (failure: Throwable) {
                    sourceTree?.close()
                    before.recycle()
                    throw failure
                }
                val fresh = if (sourceEntry != null) before else {
                    sourceTree?.close()
                    if (profileOutcome == MessageOutcome.CANCELLED) {
                        before.recycle()
                        return@visitWork MessageOutcome.CANCELLED to false
                    }
                    val action = try { profile.returnFromProfile(before) } finally { before.recycle() }
                    if (Thread.currentThread().isInterrupted || action == ProfileVisitTransaction.Status.CANCELLED)
                        return@visitWork (profileOutcome ?: MessageOutcome.CANCELLED) to false
                    service.rootInActiveWindow ?: run {
                        RuntimeLog.fault("私聊", "业务结果", "SOURCE_NOT_CONFIRMED")
                        return@visitWork (profileOutcome ?: MessageOutcome.RETRYABLE) to false
                    }
                }
                if (fresh.packageName?.toString() != "com.immomo.momo" || Thread.currentThread().isInterrupted) {
                    if (sourceEntry != null) sourceTree?.close()
                    fresh.recycle()
                    return@visitWork (profileOutcome ?: MessageOutcome.CANCELLED) to false
                }
                try {
                    val clicked = (if (sourceEntry != null) sourceTree else PageTree.read(fresh))?.use { tree ->
                        val entry = sourceEntry ?: privateList(tree) ?: run {
                            RuntimeLog.fault("私聊", "业务结果", "SOURCE_NOT_CONFIRMED")
                            return@use false
                        }
                        if (profileOutcome != null) return@visitWork profileOutcome to true
                        val current = entry.node
                        val refs = java.util.Collections.newSetFromMap(
                            java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
                        try {
                            val target = if (matchedVisit == null) null else conversationNodes(current, refs).filter {
                                val fields = rowNodes(it, refs).toList()
                                val n = label(fields.firstOrNull { field ->
                                    field.id("chatlist_item_tv_name") && field.isVisibleToUser
                                })
                                n == name && fields.none { it.id("chatlist_item_iv_face") && nonUser(it) }
                            }.toList().singleOrNull()
                            if (target == null) {
                                if (Thread.currentThread().isInterrupted)
                                    return@visitWork MessageOutcome.CANCELLED to false
                                RuntimeLog.normal("私聊", "访问结束",
                                    if (matchedVisit == null) "HISTORY_ID_NOT_MATCHED" else "SELECTED_ROW_NO_LONGER_AVAILABLE")
                                if (existingVisit != null) return@visitWork MessageOutcome.RETRYABLE to true
                                val direction = if (historical) VerticalSwipeDirection.UP else VerticalSwipeDirection.DOWN
                                val action = if (historical) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                                if (current.actionList.none { it.id == action }) return false
                                return if (submitScroll(fresh, tree, entry, direction)) true else null
                            }
                            val area = target.takeIf { it.isEnabled }?.bounds?.intersection(current.bounds)
                            if (area == null) {
                                RuntimeLog.fault("私聊", "业务结果", "SELECTED_ROW_NOT_ACTIONABLE")
                                false
                            } else gesture.tap(service, fresh, area) == GestureStatus.COMPLETED
                        } finally { refs.forEach { it.recycle() } }
                    } == true
                    if (!clicked) return@visitWork (profileOutcome ?: if (Thread.currentThread().isInterrupted)
                        MessageOutcome.CANCELLED else MessageOutcome.RETRYABLE) to false
                } finally { fresh.recycle() }
                val request = MessageRequest(checkNotNull(matchedVisit).taskId, true)
                val contact = checkNotNull(capturedContact)
                val child = createConversation(ConversationEntry(name, contact))
                val admittedPage = service.rootInActiveWindow ?: run {
                    RuntimeLog.fault("私聊", "业务结果", "CONVERSATION_ROOT_UNAVAILABLE")
                    return@visitWork MessageOutcome.RETRYABLE to false
                }
                val (target, failure) = try { child.enter(admittedPage) }
                catch (e: Throwable) { admittedPage.recycle(); throw e }
                if (target == null) {
                    admittedPage.recycle()
                    val blocked = service.rootInActiveWindow
                    if (blocked != null) {
                        try {
                            if (failure == MessageOutcome.RETRYABLE &&
                                PageTree.read(blocked)?.use { privateList(it) == null } == true &&
                                recoverBlocked(blocked, "conversation"))
                                return@visitWork MessageOutcome.RETRYABLE to true
                        } finally { blocked.recycle() }
                    }
                    return@visitWork (failure ?: MessageOutcome.FAILED) to false
                }
                executeVisit(child, request, target, admittedPage) { repliedUsers.add(contact) }
            }
            val clearTarget = if (returned && outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED, MessageOutcome.NO_REPLY))
                matchedVisit else if (outcome != MessageOutcome.CANCELLED && !Thread.currentThread().isInterrupted)
                existingVisit else null
            if (clearTarget != null) {
                val cleared = runCatching {
                    val actual = visits().filter { it.taskId == clearTarget.taskId }
                    actual.isEmpty() || (actual.size == 1 && data.clearVisit(actual.single()))
                }.getOrDefault(false)
                if (!cleared) {
                    RuntimeLog.fault("私聊", "业务结果", "VISIT_CLEAR_UNCONFIRMED")
                    return null
                }
            }
            RuntimeLog.normal("私聊", "访问结束", "outcome=$outcome; childReturnResult=$returned")
            if (!returned || Thread.currentThread().isInterrupted || outcome == MessageOutcome.CANCELLED) return null
            return true
        } catch (_: RuntimeException) {
            RuntimeLog.fault("私聊", "业务结果", "PRIVATE_EXECUTION_UNCONFIRMED")
            return null
        }
    }

}
