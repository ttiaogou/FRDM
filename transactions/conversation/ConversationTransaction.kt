package com.freedom.transactions.conversation

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationScope
import com.freedom.conversation.api.ConversationDataException
import com.freedom.conversation.api.PrivateReplyFollowUps
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.message.api.*
import com.freedom.transactions.message.*
import com.freedom.transactions.page.*
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.profile.*
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import java.text.Normalizer
import java.util.UUID

/** The admitted parent owns list recognition and the selected direct-chat row, not detail-page
 * recognition. The fresh locator supplies the selected row, its owned avatar and entry region
 * from one sample, never cached coordinates. List-avatar intent selects pre-entry profile capture;
 * otherwise identity is verified from the entered conversation before message work. */
class ConversationEntry(
    val peerName: String,
    val expectedContactId: String?,
    val sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    val locateSelected: (AccessibilityNodeInfo) -> Selection?,
    val captureListAvatar: Boolean,
    /** The caller persists the verified peer binding before message work. */
    val onCapturedIdentity: (String) -> Unit,
    val matchedContactId: String? = null,
    val browsePersonalDynamics: Boolean = false
) {
    /** The parent's selected-row facts for this invocation only; not a write grant. */
    /** The locator transfers native row/avatar references to the caller of Selection. */
    @Suppress("DEPRECATION")
    class Selection(val row: AccessibilityNodeInfo, val avatar: AccessibilityNodeInfo? = null,
                    val region: Rect = Rect().also { row.getBoundsInScreen(it) }) : AutoCloseable {
        override fun close() {
            if (avatar != null && avatar !== row) avatar.recycle()
            row.recycle()
        }
    }

    /** Provided only by the admitted private-chat factory. Both thresholds belong
     * to its business intent; the child transactions never read configuration. */
    class FollowUps(
        val data: PrivateReplyFollowUps,
        val imageThreshold: Int,
        val interceptionThreshold: Int,
        val imageResourceCount: Int
    ) {
        init {
            require(imageThreshold >= 0 && interceptionThreshold >= 0 && imageResourceCount >= 0)
            require(imageThreshold == 0 || interceptionThreshold == 0 || imageThreshold <= interceptionThreshold)
        }
    }

    init {
        require(peerName.isNotBlank() && peerName.length <= 256)
        require(expectedContactId == null || expectedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || matchedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || expectedContactId == null || matchedContactId == expectedContactId)
        require(matchedContactId == null || captureListAvatar && !browsePersonalDynamics)
    }
    /** Validate the selected node's actual native ancestry; no search of other list rows. */
    @Suppress("DEPRECATION")
    private fun selectedEntry(node: AccessibilityNodeInfo, tree: PageTree,
                              accept: (Entry) -> Boolean): Boolean {
        val parents = ArrayList<AccessibilityNodeInfo>()
        var current = node
        try {
            while (current != tree.root) {
                if (current.packageName?.toString() != MOMO || current.windowId != tree.root.windowId ||
                    parents.size >= 64) return false
                val parent = current.parent ?: return false
                parents.add(parent)
                current = parent
            }
            return tree.usable(Entry(node, parents.asReversed())) && accept(Entry(node, parents.asReversed()))
        } finally { parents.asReversed().forEach { it.recycle() } }
    }

    internal fun entryBounds(page: AccessibilityNodeInfo, tree: PageTree): Rect? =
        locateSelected(page)?.use { selection ->
            val region = Rect(selection.region)
            region.takeIf { it.valid() && selectedEntry(selection.row, tree) {
                selection.row.bounds.contains(region) && tree.window.contains(region)
            } }
        }

    internal fun avatarBounds(page: AccessibilityNodeInfo): Rect? {
        if (!captureListAvatar) return null
        return PageTree.read(page)?.use { tree ->
            locateSelected(page)?.use selection@{ selection ->
                val avatar = selection.avatar ?: return@selection null
                if (!selectedEntry(selection.row, tree) { true }) return@selection null
                avatar.bounds.takeIf { selectedEntry(avatar, tree) { e ->
                    e.parents.any { it == selection.row } && selection.row.bounds.contains(avatar.bounds)
                } }
            }
        }
    }
}

internal fun normalizedName(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(Regex("\\s+"), " ")

internal class ChatSurface(
    private val page: AccessibilityNodeInfo,
    val title: String?,
    val structure: ChatPageStructure
) {
    val atLatest get() = structure.atLatest
    val windowId get() = page.windowId
    private val messages by lazy { MessageParser.parse(page) }

    fun peerAvatar(): Rect? {
        // Use the parser's exact same-root incoming ownership. Never choose the other side
        // by geometry, toolbar avatar alone, or a generic visible image.
        val row = messages.rows.lastOrNull {
            it.direction == MessageDirection.INCOMING &&
                it.directionEvidence == DirectionEvidence.SAME_ROOT_AVATAR &&
                it.avatarBounds != null
        } ?: return null
        // The message parser above has already proved the incoming row and
        // its same-root direction. This remaining search consumes geometry.
        return PageTree.read(page)?.use { tree ->
            tree.find("message_iv_userphoto")?.singleOrNull { e ->
                e.kind == "ImageView" && tree.usable(e) &&
                    e.parents.any { it.viewIdResourceName == "$MOMO:id/message_iv_avatar_container" && it.bounds == row.avatarBounds } &&
                    e.ancestor("message_root") && row.rowBounds.contains(e.node.bounds)
            }?.node?.bounds
        }
    }

    // Transient return evidence only; never a persistent identity or a replacement for the profile ID.
    val anchors by lazy {
        messages.rows.filter {
            it.structureConfirmed &&
                it.direction != MessageDirection.UNKNOWN &&
                it.quality == ContentQuality.VERIFIED &&
                !it.rawText.isNullOrBlank()
        }.map { it.direction.name + ":" + it.contentRevision }.toSet()
    }
}

/** The verified list avatar ID and authorized row navigation establish identity.
 * Same-window continuity does not require a particular message to remain visible.
 * A changed window needs positive overlap in addition to the same title. */
internal fun ChatSurface.matchesOrigin(name: String, window: Int?, anchors: Set<String>): Boolean =
    title == normalizedName(name) &&
        (window == null || windowId == window ||
            (anchors.isNotEmpty() && this.anchors.any { it in anchors }))

/** Writes stay bound to the verified chat window and title; content freshness belongs
 * to the message transaction's existing pre-input, pre-send and receipt checks. */
internal fun ChatSurface.matchesMessageTarget(name: String, window: Int): Boolean =
    title == normalizedName(name) && windowId == window

internal fun chatBackControl(tree: PageTree): Rect? {
    val w = tree.window
    val matches = ArrayList<Entry>()
    for (id in listOf("toolbar_id", "appbar_id")) {
        for (container in tree.find(id) ?: return null) {
            for (entry in tree.descendants(container) ?: return null) {
                if (tree.usable(entry) && entry.kind == "ImageButton" && entry.below(container) &&
                    entry.node.bounds.right <= w.left + w.width() / 3 &&
                    entry.node.bounds.bottom <= w.top + w.height() / 5 &&
                    matches.none { it.node == entry.node }) matches.add(entry)
            }
        }
    }
    return matches.singleOrNull()?.node?.bounds
}

internal fun chatSurface(page: AccessibilityNodeInfo): ChatSurface? {
    val structure = MessageParser.chatPageStructure(page) ?: return null
    val name = structure.title?.let(::normalizedName)?.let {
        if (it.startsWith("与") && it.endsWith("对话")) it.removePrefix("与").removeSuffix("对话").trim() else it
    }?.takeIf { it.isNotBlank() }
    return ChatSurface(page, name, structure)
}

enum class ConversationOutcome { SENT, ALREADY_COMPLETED, NO_REPLY, RETRYABLE, IDENTITY_UNAVAILABLE, SEND_UNKNOWN, FAILED, CANCELLED }

class ConversationResult(
    val outcome: ConversationOutcome,
    val reason: String,
    val returnedToParent: Boolean = false,
    val finished: Boolean = returnedToParent,
    // The business result remains distinct from the navigation result.
    val returnReason: String? = null
)

/** Public conversation-detail child, created once per selected row. The caller owns the worker
 * and retries this same instance on fresh page evidence; no main-business admission here. */
interface ConversationTransaction {
    fun execute(live: () -> Boolean): ConversationResult
}

fun createConversationTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    selected: ConversationEntry,
    request: MessageRequest,
    createMessage: (MessageTarget) -> MessageTransaction,
    followUps: ConversationEntry.FollowUps? = null,
    createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(service, gestureTool, null, source, locate) },
    observation: Observation? = null,
    observationOrigin: RoundOrigin? = null
): ConversationTransaction = ConversationTransactionImpl(service, gestureTool, selected, request, createMessage, createDetail, followUps, observation, observationOrigin)

internal enum class PrivateFollowUpAction { IMAGE, INTERCEPTION }

/** Result of one private follow-up visit, not a cross-business or physical authority. */
internal data class PrivateFollowUpResult(
    val status: Status,
    val returnedToParent: Boolean,
    val reason: String,
    val finished: Boolean = true
) {
    enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
}

internal interface PrivateFollowUpTransaction {
    fun executeWorker(live: () -> Boolean): PrivateFollowUpResult
}

/** Pending image owns the earlier slot; a possible historical dispatch is read-only even if disabled. */
internal fun nextPrivateFollowUp(progress: PrivateReplyFollowUps.Progress, imageThreshold: Int,
                                 interceptionThreshold: Int): PrivateFollowUpAction? = when {
    progress.image == PrivateReplyFollowUps.Status.PENDING ->
        PrivateFollowUpAction.IMAGE.takeIf { imageThreshold > 0 || progress.imageAttempt != null }
    progress.interception == PrivateReplyFollowUps.Status.PENDING && interceptionThreshold > 0 ->
        PrivateFollowUpAction.INTERCEPTION
    else -> null
}

internal class ConversationTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val selected: ConversationEntry,
    private val request: MessageRequest,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    private val followUps: ConversationEntry.FollowUps? = null,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : ConversationTransaction {
    private val id = "conversation-" + UUID.randomUUID()


    private val actionConsumer = TransactionAction(service, gestureTool, origin = { id }, observation = observation, observationOrigin = observationOrigin)

    private fun active(live: () -> Boolean) = !Thread.currentThread().isInterrupted && live()

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo? {
        if (!active(current)) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!nativeActive(root) || !active(current) || !accept(root)) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    /** The conversation owns page evidence and decides whether a transition actually arrived. */
    private fun confirmed(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        readRoot(current, accept)

    private fun settledTransition(current: () -> Boolean,
                                  source: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val page = readRoot(current) ?: return null
        if (source(page) == destination(page)) {
            roots.remove(page)
            page.recycle()
            return null
        }
        return page
    }

    private fun returnToComponent(current: () -> Boolean, step: ActionStep,
                                  sourceMatches: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean,
                                  existing: AccessibilityNodeInfo? = null,
                                  control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? =
        returnToComponent(current, step, { page ->
            val from = sourceMatches(page)
            val to = destination(page)
            if (from == to) null else to
        }, existing, control)

    private fun returnToComponent(current: () -> Boolean, step: ActionStep,
                                  side: (AccessibilityNodeInfo) -> Boolean?,
                                  existing: AccessibilityNodeInfo? = null,
                                  control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? {
        if (!active(current)) return null
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = readRoot(current) ?: return null
            val value = side(page)
            if (value == null) {
                roots.remove(page)
                page.recycle()
                return null
            }
            return page to value
        }
        val prepared = if (!step.submitted && existing != null && nativeActive(existing))
            side(existing)?.let { existing to it } else null
        var observation = prepared ?: readSide() ?: return null
        if (step.submitted || observation.second) {
            if (prepared != null) observation = readSide() ?: return null
            if (observation.second) {
                if (!active(current)) return null
                actionConsumer.clearReturnCheckpoint(step)
                return observation.first
            }
            if (step.submitted && step.status == null) return null
            if (actionConsumer.clearReturnCheckpoint(step) == GestureStatus.COMPLETED)
                report("RETURN_NO_PROGRESS", "FAULT")
        }
        val page = observation.first
        val target = control(page) ?: run {
            report("RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return null
        }
        if (actionConsumer.tap(current, page, target, step) { fresh -> if (side(fresh) == false) control(fresh) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        val arrived = confirmed(current) { side(it) == true } ?: return null
        if (!active(current)) return null
        actionConsumer.clearReturnCheckpoint(step)
        return arrived
    }

    private fun report(reason: String, nature: String) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.conversation", observationOrigin, id,
                reason, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
    }

    private val entry = ActionStep()
    private val back = ActionStep()
    @Volatile private var originalAnchors: Set<String>? = null
    @Volatile private var chatWindow: Int? = null
    private var profile: ProfileTransaction? = null
    private var contactId: String? = selected.matchedContactId
    private var message: MessageTransaction? = null
    private var messageResult: MessageResult? = null
    private var messageRequest = request
    private var followUpChild: PrivateFollowUpTransaction? = null
    private var followUpReceipt: PrivateFollowUpResult? = null
    private var final: ConversationResult? = null
    private var completed: ConversationResult? = null

    private fun sameChat(page: AccessibilityNodeInfo): ChatSurface? {
        val surface = chatSurface(page) ?: return null
        return surface.takeIf { it.matchesOrigin(selected.peerName, chatWindow, originalAnchors.orEmpty()) }
    }

    private fun retry(reason: String) = ConversationResult(ConversationOutcome.RETRYABLE, reason)

    private fun captureIdentity(
        live: () -> Boolean,
        source: (AccessibilityNodeInfo) -> Boolean,
        avatar: (AccessibilityNodeInfo) -> Rect?
    ): ConversationResult? {
        if (final == null && (contactId == null || profile != null)) {
            if (profile == null) {
                val child = ProfileTransaction(
                    service, gestureTool, source, avatar, selected.expectedContactId, selected.browsePersonalDynamics, createDetail, observation = observation, observationOrigin = observationOrigin
                )
                profile = child
            }
            val child = checkNotNull(profile)
            val result = child.execute { active(live) }
            if (!active(live)) return cancel("STOPPED")
            if (!result.returnedToParent) {
                if (!result.finished) return retry("PROFILE_" + result.outcome.name)
                return ConversationResult(ConversationOutcome.IDENTITY_UNAVAILABLE, "PROFILE_RETURN_UNCONFIRMED",
                    finished = true, returnReason = result.dynamicResult?.reason ?: "PROFILE_RETURN_UNCONFIRMED")
                    .also { completed = it }
            }
            contactId = result.takeIf { it.outcome == ProfileOutcome.CAPTURED }?.contactId
            profile = null
            val captured = contactId
            if (captured == null) {
                final = ConversationResult(ConversationOutcome.IDENTITY_UNAVAILABLE, "PROFILE_ID_UNCONFIRMED")
            } else {
                try {
                    selected.onCapturedIdentity(captured)
                } catch (_: RuntimeException) {
                    final = retry("IDENTITY_BINDING_UNCONFIRMED")
                }
            }
        }
        return null
    }

    /** The direct parent consumes the formal child result, separately from parent-page proof.
     * A non-returned terminal result stops this visit; it never authorizes a sibling. */
    private fun advanceFollowUps(live: () -> Boolean, scope: ConversationScope,
                                 config: ConversationEntry.FollowUps): ConversationResult? {
        repeat(2) {
            if (followUpChild == null) {
                val saved = config.data.privateReplyProgress(scope)
                val withdrawImage = config.imageThreshold == 0 &&
                    saved.image == PrivateReplyFollowUps.Status.PENDING && saved.imageAttempt == null
                val withdrawInterception = config.interceptionThreshold == 0 &&
                    saved.interception == PrivateReplyFollowUps.Status.PENDING
                var progress = if (withdrawImage || withdrawInterception)
                    config.data.withdrawPrivateFollowUps(scope, withdrawImage, withdrawInterception)
                else saved
                // The durable reply count already belongs to this contact. Reconcile
                // eligibility here even after a restart between confirm and arm.
                val imageDue = config.imageThreshold > 0 && progress.count >= config.imageThreshold &&
                    progress.image == PrivateReplyFollowUps.Status.NOT_DUE &&
                    progress.interception != PrivateReplyFollowUps.Status.COMPLETED
                val interceptionDue = config.interceptionThreshold > 0 &&
                    progress.count >= config.interceptionThreshold &&
                    progress.interception == PrivateReplyFollowUps.Status.NOT_DUE &&
                    progress.image != PrivateReplyFollowUps.Status.PENDING
                if (imageDue || interceptionDue)
                    progress = config.data.armPrivateFollowUps(scope, imageDue, interceptionDue)
                val action = nextPrivateFollowUp(progress, config.imageThreshold, config.interceptionThreshold)
                    ?: return null
                if (action == PrivateFollowUpAction.IMAGE && progress.imageAttempt == null &&
                    config.imageResourceCount != 1)
                    return ConversationResult(ConversationOutcome.FAILED, "IMAGE_RESOURCE_COUNT_UNAVAILABLE")
                val parentPage: (AccessibilityNodeInfo) -> Boolean = { sameChat(it) != null }
                if (readRoot(live, parentPage) == null)
                    return ConversationResult(ConversationOutcome.FAILED, "FOLLOW_UP_SOURCE_UNCONFIRMED")
                followUpChild = when (action) {
                    PrivateFollowUpAction.IMAGE -> ImageSendTransaction(service, gestureTool,
                        progress.imageAttempt, { config.data.reservePrivateImage(scope, it) },
                        { config.data.releasePrivateImage(scope, it) }, parentPage, observation = observation, observationOrigin = observationOrigin)
                    PrivateFollowUpAction.INTERCEPTION -> InterceptionTransaction(service, gestureTool, parentPage, observation = observation, observationOrigin = observationOrigin)
                }
            }
            val child = checkNotNull(followUpChild)
            val receipt = child.executeWorker(live)
            if (!receipt.finished || !live()) return retry("FOLLOW_UP_IN_PROGRESS")
            followUpReceipt = receipt
            if (receipt.status != PrivateFollowUpResult.Status.COMPLETED || !receipt.returnedToParent) {
                followUpChild = null
                // Keep a false terminal receipt until this parent finishes its own handoff.
                if (receipt.returnedToParent) followUpReceipt = null
                val cancelInterception = child is ImageSendTransaction && config.interceptionThreshold > 0 &&
                    (receipt.status == PrivateFollowUpResult.Status.UNKNOWN || child.checkpoint != null)
                val cancelled = if (cancelInterception) try {
                    config.data.withdrawPrivateFollowUps(scope, image = false, interception = true)
                    true
                } catch (_: ConversationDataException) {
                    false
                } else true
                val outcome = when (receipt.status) {
                    PrivateFollowUpResult.Status.UNKNOWN -> ConversationOutcome.SEND_UNKNOWN
                    PrivateFollowUpResult.Status.CANCELLED -> ConversationOutcome.CANCELLED
                    else -> ConversationOutcome.FAILED
                }
                return ConversationResult(outcome, if (!cancelled) "IMAGE_INTERCEPTION_CANCEL_UNCONFIRMED"
                    else receipt.reason)
            }
            val image = child is ImageSendTransaction
            val checkpoint = (child as? ImageSendTransaction)?.checkpoint
            val recorded = try {
                config.data.completePrivateFollowUp(scope, image, checkpoint)
            } catch (_: ConversationDataException) {
                false // The data owner already reports storage/capacity failure; no success is fabricated.
            }
            followUpChild = null
            followUpReceipt = null
            if (!recorded) return ConversationResult(ConversationOutcome.FAILED, "FOLLOW_UP_RECORD_UNCONFIRMED")
            // The next iteration reads the newly committed progress and reconciles
            // interception eligibility only after a confirmed image result.
        }
        return null
    }

    private fun cancel(reason: String): ConversationResult {
        profile?.execute { false }
        message?.execute({ false }, messageRequest)
        followUpChild?.executeWorker { false }
        actionConsumer.retire(entry)
        actionConsumer.retire(back)
        // Keep any already determined business outcome; stop is not proof of return.
        val outcome = final
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.conversation", observationOrigin, id,
                reason, false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
        } }
        return ConversationResult(outcome?.outcome ?: ConversationOutcome.CANCELLED,
            outcome?.reason ?: reason, finished = true, returnReason = reason).also { completed = it }
    }

    override fun execute(live: () -> Boolean): ConversationResult {
        if (Looper.myLooper() == Looper.getMainLooper())
            return retry("WORKER_REQUIRED")
        try {
            completed?.let { return it }
            if (!active(live)) return cancel("STOPPED")
            if (selected.captureListAvatar) {
                captureIdentity(live, selected.sourceMatches, selected::avatarBounds)?.let { return it }
            }
            if (final == null && chatWindow == null) {
                if (!entry.submitted) {
                    val page = readRoot({ active(live) }, selected.sourceMatches) ?: return retry("SOURCE_NOT_CONFIRMED")
                    val region = PageTree.read(page)?.use { selected.entryBounds(page, it) }
                    if (region == null) {
                        report("SELECTED_ROW_NOT_ACTIONABLE", "FAULT")
                        final = retry("SELECTED_ROW_NOT_ACTIONABLE")
                    } else {
                        val status = actionConsumer.tap({ active(live) }, page, region, entry) { fresh ->
                            if (selected.sourceMatches(fresh))
                                PageTree.read(fresh)?.use { selected.entryBounds(fresh, it) }
                            else null
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) final = retry("ENTRY_NOT_DISPATCHED")
                    }
                }
                    if (final == null) {
                    // Receipt status is not the destination. A verified unchanged source
                    // hands back a deferred visit instead of reserving a child forever.
                    var sourceConfirmed = false
                    var arrivedSurface: ChatSurface? = null
                    val page = settledTransition({ active(live) }, { root ->
                        selected.sourceMatches(root).also { sourceConfirmed = it }
                    }) { root ->
                        sameChat(root).also { arrivedSurface = it } != null
                    }.owned()
                        ?: run {
                            if (active(live)) report("CHAT_ARRIVAL_UNCONFIRMED", "FAULT")
                            return retry("CHAT_ARRIVAL_UNCONFIRMED")
                        }
                    actionConsumer.retire(entry)
                    if (sourceConfirmed) {
                        report("ENTRY_NO_PROGRESS",
                            if (entry.status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
                        final = retry("ENTRY_NO_PROGRESS")
                    } else {
                        val surface = checkNotNull(arrivedSurface)
                        chatWindow = page.windowId
                        originalAnchors = surface.anchors
                    }
                }
            }
            if (!selected.captureListAvatar) {
                captureIdentity(live, { sameChat(it) != null }, { sameChat(it)?.peerAvatar() })?.let { return it }
            }
            if (final == null && followUps != null && messageResult == null && message == null) {
                val scope = ConversationScope(MOMO, checkNotNull(contactId))
                val result = advanceFollowUps({ active(live) }, scope, followUps)
                if (result?.outcome == ConversationOutcome.RETRYABLE) return result
                final = result
                // An image-only recovery cannot complete an unrelated new unread visit.
                // Continue the existing message contract: its durable reply task, not
                // contact-level media completion, decides whether this visit already sent.
                if (final == null) {
                    val progress = followUps.data.privateReplyProgress(scope)
                    when (progress.interception) {
                        PrivateReplyFollowUps.Status.COMPLETED -> {
                            if (request.taskId in progress.unresolvedTextTaskIds)
                                messageRequest = MessageRequest(request.taskId, request.mode,
                                    resumeOnly = true, readOnlyRecovery = true)
                            else final = ConversationResult(ConversationOutcome.NO_REPLY, "PRIVATE_INTERCEPTION_ALREADY_ENABLED")
                        }
                        PrivateReplyFollowUps.Status.PENDING ->
                            if (followUps.interceptionThreshold > 0) final = retry("PRIVATE_INTERCEPTION_PENDING")
                        PrivateReplyFollowUps.Status.NOT_DUE -> Unit
                    }
                }
            }
            if (final == null && (messageResult == null || message != null)) {
                if (message == null) {
                    val page = confirmed({ active(live) }) { sameChat(it)?.atLatest == true }.owned()
                    if (page == null) {
                        report("LATEST_POSITION_UNCONFIRMED", "FAULT")
                        final = retry("LATEST_POSITION_UNCONFIRMED")
                    } else {
                        val window = page.windowId
                        val contact = checkNotNull(contactId)
                        val conversationScope = ConversationScope(MOMO, contact)
                        val target = object : MessageTarget {
                            override val scope = conversationScope

                            private fun current(page: AccessibilityNodeInfo) = chatSurface(page)?.takeIf {
                                it.matchesMessageTarget(selected.peerName, window)
                            }

                            override fun parentMatches(page: AccessibilityNodeInfo) = sameChat(page) != null

                            override fun matches(page: AccessibilityNodeInfo) = current(page) != null

                            override fun prove(page: AccessibilityNodeInfo) =
                                current(page)?.let { ConversationProof(scope, true, it.atLatest, it.structure) }
                        }
                        message = createMessage(target)
                    }
                }
                if (final == null) {
                    val child = checkNotNull(message)
                    // Consume the direct result only after the actual same-page return is proved.
                    val result = child.execute({ active(live) }, messageRequest)
                    if (!active(live)) return cancel("STOPPED")
                    if (!result.returnedToParent) {
                        if (!result.finished) return retry("MESSAGE_RETURN_PENDING")
                        val outcome = when (result.outcome) {
                            MessageOutcome.SEND_UNKNOWN -> ConversationOutcome.SEND_UNKNOWN
                            MessageOutcome.SENT -> ConversationOutcome.SENT
                            MessageOutcome.ALREADY_COMPLETED -> ConversationOutcome.ALREADY_COMPLETED
                            MessageOutcome.NO_REPLY -> ConversationOutcome.NO_REPLY
                            MessageOutcome.CANCELLED -> ConversationOutcome.CANCELLED
                            else -> ConversationOutcome.FAILED
                        }
                        return ConversationResult(outcome, result.reason, finished = true,
                            returnReason = "MESSAGE_RETURN_UNCONFIRMED").also { completed = it }
                    }
                    messageResult = result
                    message = null
                }
            }
            if (final == null) {
                val result = checkNotNull(messageResult)
                if (followUps != null && result.outcome in setOf(MessageOutcome.SENT, MessageOutcome.ALREADY_COMPLETED)) {
                    val scope = ConversationScope(MOMO, checkNotNull(contactId))
                    val deferred = advanceFollowUps({ active(live) }, scope, followUps)
                    if (deferred?.outcome == ConversationOutcome.RETRYABLE) return deferred
                    if (deferred != null) final = deferred
                    else if (followUps.interceptionThreshold > 0 &&
                        followUps.data.privateReplyProgress(scope).interception == PrivateReplyFollowUps.Status.PENDING)
                        final = retry("PRIVATE_INTERCEPTION_PENDING")
                }
                val outcome = when (result.outcome) {
                    MessageOutcome.SENT -> ConversationOutcome.SENT
                    MessageOutcome.ALREADY_COMPLETED -> ConversationOutcome.ALREADY_COMPLETED
                    MessageOutcome.NO_REPLY -> ConversationOutcome.NO_REPLY
                    MessageOutcome.SEND_UNKNOWN -> ConversationOutcome.SEND_UNKNOWN
                    MessageOutcome.CANCELLED -> ConversationOutcome.CANCELLED
                    MessageOutcome.IDENTITY_UNAVAILABLE -> ConversationOutcome.IDENTITY_UNAVAILABLE
                    MessageOutcome.FAILED -> ConversationOutcome.FAILED
                    else -> ConversationOutcome.RETRYABLE
                }
                if (final == null) final = ConversationResult(outcome, result.reason)
            }
            return finishReturn(live, checkNotNull(final))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel("INTERRUPTED")
        } catch (e: ConversationDataException) {
            if (followUps != null && active(live)) {
                val failed = ConversationResult(ConversationOutcome.FAILED, "FOLLOW_UP_DATA_" + e.code.name)
                final = failed
                followUpChild = null
                followUpReceipt = null
                report(failed.reason, "FAULT")
                return finishReturn(live, failed)
            }
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } catch (_: RuntimeException) {
            runCatching { report("TRANSACTION_EXECUTION_UNCONFIRMED", "FAULT") }
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun finishReturn(live: () -> Boolean, outcome: ConversationResult): ConversationResult {
        if (!active(live)) return cancel("STOPPED")
        // A local action receipt alone cannot finish navigation. A private
        // follow-up may finish with an unknown return, without inventing arrival.
        if (followUpReceipt?.returnedToParent == false &&
            confirmed({ active(live) }) { sameChat(it) != null || selected.sourceMatches(it) }.owned() == null) {
            if (!active(live)) return cancel("STOPPED")
            report("FOLLOW_UP_RETURN_UNCONFIRMED", "FAULT")
            return ConversationResult(outcome.outcome, outcome.reason,
                finished = true, returnReason = "FOLLOW_UP_RETURN_UNCONFIRMED").also { completed = it }
        }
        val returned = returnToComponent({ active(live) }, back, { sameChat(it) != null }, selected.sourceMatches,
            control = { fresh -> PageTree.read(fresh)?.use(::chatBackControl) }).owned()
            ?: run {
                if (!active(live)) return cancel("STOPPED")
                // Retain the private deferred exit and greeting's independent return policy.
                if (followUps != null) {
                    report("CONVERSATION_RETURN_UNCONFIRMED", "FAULT")
                    return ConversationResult(outcome.outcome, outcome.reason,
                        finished = true, returnReason = "CONVERSATION_RETURN_UNCONFIRMED").also { completed = it }
                }
                return outcome
            }
        if (!active(live)) return cancel("STOPPED")
        if (!nativeActive(returned)) return outcome
        // Arrival is a distinct normal fact, even when the message outcome was not successful.
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.conversation", observationOrigin, id,
                "CONVERSATION_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                .copy(attributes = mapOf("business_outcome" to outcome.outcome.name)),
                occurredAtNanos = System.nanoTime())
        } }
        return ConversationResult(outcome.outcome, outcome.reason, returnedToParent = true)
            .also { completed = it }
    }

}
