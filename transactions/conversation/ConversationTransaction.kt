package com.freedom.transactions.conversation

import android.os.Looper
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.conversation.api.ConversationScope
import com.freedom.conversation.api.ConversationDataException
import com.freedom.conversation.api.PrivateReplyFollowUps
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.message.api.*
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.transactions.message.*
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.page.*
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.profile.*
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import java.text.Normalizer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** The admitted parent owns list recognition and the selected direct-chat row, not detail-page
 * recognition. The fresh locator supplies the selected row, its owned avatar and entry region
 * from one sample, never cached coordinates. List-avatar intent selects pre-entry profile capture;
 * otherwise identity is verified from the entered conversation before message work. */
class ConversationEntry(
    val peerName: String,
    val expectedContactId: String?,
    val sourceMatches: (PageSnapshot) -> Boolean,
    val locateSelected: (PageSnapshot) -> Selection?,
    val captureListAvatar: Boolean,
    /** The caller persists the verified peer binding before message work. */
    val onCapturedIdentity: (String) -> Unit,
    val matchedContactId: String? = null,
    val browsePersonalDynamics: Boolean = false
) {
    /** The parent's selected-row facts for this invocation only; not a write grant. */
    class Selection(val row: NodeSnapshot, val avatar: NodeSnapshot? = null,
                    val region: ScreenBounds = row.bounds)

    /** Provided only by the admitted private-chat factory. Both thresholds belong
     * to its business intent; the child transactions never read configuration. */
    class FollowUps(
        val data: PrivateReplyFollowUps,
        val imageThreshold: Int,
        val interceptionThreshold: Int,
        val imageResourceCount: Int,
        val readImageStatus: (PageSnapshot, ScreenBounds, Boolean, () -> Boolean) -> MessageParser.ImageStatus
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
    internal fun entryBounds(page: PageSnapshot, tree: PageTree): ScreenBounds? {
        val selection = locateSelected(page) ?: return null
        val exact = tree.entries.singleOrNull {
            it.node === selection.row && tree.usable(it)
        } ?: return null
        return selection.region.takeIf {
            exact.node.bounds.contains(it) && tree.window.contains(it)
        }
    }

    internal fun avatarBounds(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page, requireText = false) ?: return null
        if (!captureListAvatar) return null
        val selection = locateSelected(page) ?: return null
        val row = selection.row
        val avatar = selection.avatar ?: return null
        return tree.entries.singleOrNull {
            it.node === avatar && tree.usable(it) &&
                it.parents.any { parent -> parent === row } && row.bounds.contains(it.node.bounds)
        }?.node?.bounds
    }
}

internal fun normalizedName(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(Regex("\\s+"), " ")

internal class ChatSurface(
    private val page: PageSnapshot,
    val title: String?,
    val structure: ChatPageStructure
) {
    val atLatest get() = structure.atLatest
    val windowId get() = page.window.windowId
    private val messages by lazy { MessageParser.parse(page, structure) }

    fun peerAvatar(): ScreenBounds? {
        // Use the parser's exact same-root incoming ownership. Never choose the other side
        // by geometry, toolbar avatar alone, or a generic visible image.
        val row = messages.rows.lastOrNull {
            it.direction == MessageDirection.INCOMING &&
                it.directionEvidence == DirectionEvidence.SAME_ROOT_AVATAR &&
                it.avatarBounds != null
        } ?: return null
        // The message parser above has already proved the incoming row and
        // its same-root direction. This remaining search consumes geometry.
        val tree = PageTree.read(page, requireText = false) ?: return null
        return tree.visible
            .singleOrNull { e ->
                e.id == "message_iv_userphoto" &&
                    e.kind == "ImageView" &&
                    tree.usable(e) &&
                    e.parents.any { it.viewId == "$MOMO:id/message_iv_avatar_container" && it.bounds == row.avatarBounds } &&
                    e.ancestor("message_root") &&
                    row.rowBounds.contains(e.node.bounds)
            }?.node
            ?.bounds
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

internal fun chatBackControl(tree: PageTree): ScreenBounds? {
    val w = tree.window
    return tree.visible.singleOrNull { e ->
        tree.usable(e) &&
            e.kind == "ImageButton" &&
            (e.ancestor("toolbar_id") || e.ancestor("appbar_id")) &&
            e.node.bounds.right <= w.left + (w.right - w.left) / 3 &&
            e.node.bounds.bottom <= w.top + (w.bottom - w.top) / 5
    }?.node?.bounds
}

internal fun chatSurface(page: PageSnapshot): ChatSurface? {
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
    data class Fact(val transactionId: String, val reason: String, val nature: String)
    fun execute(entryFact: PageSnapshot?, live: () -> Boolean): ConversationResult
}

fun createConversationTransaction(
    accessibility: AccessibilityClient,
    gestureTool: GestureApi,
    selected: ConversationEntry,
    request: MessageRequest,
    createMessage: (MessageTarget) -> MessageTransaction,
    followUps: ConversationEntry.FollowUps? = null,
    createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(accessibility, gestureTool, null, null, source, locate) },
    observe: ((ConversationTransaction.Fact) -> Unit)? = null,
    observeProfile: ((ProfileVisitTransaction.Fact) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): ConversationTransaction = ConversationTransactionImpl(accessibility, gestureTool, selected, request, createMessage, createDetail, followUps, observe, observeProfile, observeAction)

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
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val selected: ConversationEntry,
    private val request: MessageRequest,
    private val createMessage: (MessageTarget) -> MessageTransaction,
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction,
    private val followUps: ConversationEntry.FollowUps? = null,
    private val observe: ((ConversationTransaction.Fact) -> Unit)? = null,
    private val observeProfile: ((ProfileVisitTransaction.Fact) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null
) : ConversationTransaction {
    private val id = "conversation-" + UUID.randomUUID()
    private val connection = accessibility.status()


    private val actionConsumer = TransactionAction(accessibility, gestureTool, origin = { id }, observeAction = observeAction)
    private val nav = Navigation(accessibility, actionConsumer)

    private fun active(live: () -> Boolean): Boolean {
        if (Thread.currentThread().isInterrupted || !live()) return false
        val status = accessibility.status()
        return status.authorization == AccessibilityAuthorization.GRANTED &&
            status.bound && status.initialized && status.configurationApplied &&
            status.connectionGeneration == connection.connectionGeneration &&
            status.configurationGeneration == connection.configurationGeneration &&
            status.interruptCount == connection.interruptCount
    }

    private fun report(reason: String, nature: String) {
        observe?.let { sink -> runCatching { sink(ConversationTransaction.Fact(id, reason, nature)) } }
    }

    private val busy = AtomicBoolean(false)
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

    private fun sameChat(page: PageSnapshot): ChatSurface? {
        val surface = chatSurface(page) ?: return null
        return surface.takeIf { it.matchesOrigin(selected.peerName, chatWindow, originalAnchors.orEmpty()) }
    }

    private fun retry(reason: String) = ConversationResult(ConversationOutcome.RETRYABLE, reason)

    private fun captureIdentity(
        live: () -> Boolean,
        source: (PageSnapshot) -> Boolean,
        avatar: (PageSnapshot) -> ScreenBounds?
    ): ConversationResult? {
        if (final == null && (contactId == null || profile != null)) {
            if (profile == null) {
                val child = ProfileTransaction(
                    accessibility, gestureTool, source, avatar, selected.expectedContactId, selected.browsePersonalDynamics, createDetail, observe = observeProfile, observeAction = observeAction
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
                val parentPage: (PageSnapshot) -> Boolean = { sameChat(it) != null }
                if (nav.readExistingOrFresh(live, accept = parentPage) == null)
                    return ConversationResult(ConversationOutcome.FAILED, "FOLLOW_UP_SOURCE_UNCONFIRMED")
                followUpChild = when (action) {
                    PrivateFollowUpAction.IMAGE -> ImageSendTransaction(accessibility, gestureTool, config.readImageStatus,
                        progress.imageAttempt, { config.data.reservePrivateImage(scope, it) },
                        { config.data.releasePrivateImage(scope, it) }, parentPage, observeAction = observeAction)
                    PrivateFollowUpAction.INTERCEPTION -> InterceptionTransaction(accessibility, gestureTool, parentPage, observeAction = observeAction)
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
        message?.execute({ false }, messageRequest, null)
        followUpChild?.executeWorker { false }
        actionConsumer.retire(entry)
        actionConsumer.retire(back)
        // Keep any already determined business outcome; stop is not proof of return.
        val outcome = final
        return ConversationResult(outcome?.outcome ?: ConversationOutcome.CANCELLED,
            outcome?.reason ?: reason, finished = true, returnReason = reason).also { completed = it }
    }

    override fun execute(entryFact: PageSnapshot?, live: () -> Boolean): ConversationResult {
        if (Looper.myLooper() == Looper.getMainLooper() || !busy.compareAndSet(false, true))
            return retry("WORKER_OR_INVOCATION_BUSY")
        try {
            completed?.let { return it }
            if (!active(live)) return cancel("STOPPED")
            if (!actionConsumer.isDrained()) return retry("ACTION_DRAIN_PENDING")
            if (selected.captureListAvatar) {
                captureIdentity(live, selected.sourceMatches, selected::avatarBounds)?.let { return it }
            }
            if (final == null && chatWindow == null) {
                if (!entry.submitted) {
                    val page = nav.readExistingOrFresh({ active(live) }, accept = selected.sourceMatches) ?: return retry("SOURCE_NOT_CONFIRMED")
                    val tree = PageTree.read(page, requireText = false) ?: return retry("SOURCE_INCOMPLETE")
                    val region = selected.entryBounds(page, tree)
                    if (region == null) {
                        report("SELECTED_ROW_NOT_ACTIONABLE", "NORMAL")
                        final = retry("SELECTED_ROW_NOT_ACTIONABLE")
                    } else {
                        val status = actionConsumer.tap({ active(live) }, page, region, entry) { fresh ->
                            if (selected.sourceMatches(fresh))
                                PageTree.read(fresh, requireText = false)?.let { selected.entryBounds(fresh, it) }
                            else null
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) final = retry("ENTRY_NOT_DISPATCHED")
                    }
                }
                if (!actionConsumer.isDrained()) return retry("ACTION_DRAIN_PENDING")
                if (final == null) {
                    // Receipt status is not the destination. A verified unchanged source
                    // hands back a deferred visit instead of reserving a child forever.
                    val page = nav.settledTransition({ active(live) }, selected.sourceMatches) { sameChat(it) != null }
                        ?: return retry("CHAT_ARRIVAL_UNCONFIRMED")
                    actionConsumer.retire(entry)
                    if (selected.sourceMatches(page)) {
                        report("ENTRY_NO_PROGRESS",
                            if (entry.status == GestureStatus.COMPLETED) "FAULT" else "ANOMALY")
                        final = retry("ENTRY_NO_PROGRESS")
                    } else {
                        val surface = checkNotNull(sameChat(page))
                        chatWindow = page.window.windowId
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
                    val page = nav.confirmed({ active(live) }) { sameChat(it)?.atLatest == true }
                    if (page == null) {
                        final = retry("LATEST_POSITION_UNCONFIRMED")
                    } else {
                        val window = page.window.windowId
                        val contact = checkNotNull(contactId)
                        val conversationScope = ConversationScope(MOMO, contact)
                        val target = object : MessageTarget {
                            override val scope = conversationScope

                            private fun current(page: PageSnapshot) = chatSurface(page)?.takeIf {
                                it.matchesMessageTarget(selected.peerName, window)
                            }

                            override fun parentMatches(page: PageSnapshot) = sameChat(page) != null

                            override fun matches(page: PageSnapshot) = current(page) != null

                            override fun prove(page: PageSnapshot) =
                                current(page)?.let { ConversationProof(scope, true, it.atLatest, it.structure) }
                        }
                        message = createMessage(target)
                    }
                }
                if (final == null) {
                    val child = checkNotNull(message)
                    // Consume the direct result only after the actual same-page return is proved.
                    val result = child.execute({ active(live) }, messageRequest, entryFact)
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
            val outcome = checkNotNull(final)
            if (!active(live)) return cancel("STOPPED")
            // A local action receipt alone cannot finish navigation. A private
            // follow-up may finish with an unknown return, without inventing arrival.
            if (followUpReceipt?.returnedToParent == false &&
                nav.confirmed({ active(live) }) { sameChat(it) != null || selected.sourceMatches(it) } == null) {
                if (!active(live)) return cancel("STOPPED")
                if (!actionConsumer.isDrained()) return outcome
                return ConversationResult(outcome.outcome, outcome.reason,
                    finished = true, returnReason = "FOLLOW_UP_RETURN_UNCONFIRMED").also { completed = it }
            }
            val returned = nav.returnToComponent({ active(live) }, back, { sameChat(it) != null }, selected.sourceMatches,
                { _, tree -> chatBackControl(tree) },
                { fresh -> PageTree.read(fresh, requireText = false)?.let(::chatBackControl) })
                ?: run {
                    if (!active(live)) return cancel("STOPPED")
                    // Retain the private deferred exit and greeting's independent return policy.
                    if (followUps != null && actionConsumer.isDrained())
                        return ConversationResult(outcome.outcome, outcome.reason,
                            finished = true, returnReason = "CONVERSATION_RETURN_UNCONFIRMED").also { completed = it }
                    return outcome
                }
            if (!active(live)) return cancel("STOPPED")
            if (!returned.isCurrent(accessibility.status()) || !actionConsumer.isDrained()) return outcome
            return ConversationResult(outcome.outcome, outcome.reason, returnedToParent = true)
                .also { completed = it }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel("INTERRUPTED")
        } catch (e: ConversationDataException) {
            if (followUps != null && active(live)) {
                val failed = ConversationResult(ConversationOutcome.FAILED, "FOLLOW_UP_DATA_" + e.code.name)
                final = failed
                followUpChild = null
                followUpReceipt = null
                return failed // Next invocation consumes final via the original return path.
            }
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } catch (_: RuntimeException) {
            runCatching { report("TRANSACTION_EXECUTION_UNCONFIRMED", "FAULT") }
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } finally {
            busy.set(false)
        }
    }
}
