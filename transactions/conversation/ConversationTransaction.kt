package com.freedom.transactions.conversation

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.os.Looper
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.conversation.api.ConversationScope
import com.freedom.gesture.api.*
import com.freedom.message.api.*
import com.freedom.transactions.message.*
import com.freedom.transactions.page.*
import com.freedom.gesture.api.ActionStep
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
    val dynamicCountThreshold: Int? = null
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

    init {
        require(peerName.isNotBlank() && peerName.length <= 256)
        require(expectedContactId == null || expectedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || matchedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || expectedContactId == null || matchedContactId == expectedContactId)
        require(matchedContactId == null || captureListAvatar && dynamicCountThreshold == null)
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
    /** Target on successful entry, existing result on incomplete/failed entry; both null on stop between steps. */
    fun enter(live: () -> Boolean): Pair<MessageTarget?, ConversationResult?>
    /** null: awaiting physical drain or valid page facts; false: return could not complete; true: confirmed list. */
    fun returnToList(live: () -> Boolean): Boolean?
    fun cancel(reason: String): ConversationResult
}

fun createConversationTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    selected: ConversationEntry,
    createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(service, gestureTool, null, source, locate) },
    observation: Observation? = null,
    observationOrigin: RoundOrigin? = null
): ConversationTransaction = ConversationTransactionImpl(service, gestureTool, selected, createDetail, observation, observationOrigin)

internal class ConversationTransactionImpl(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val selected: ConversationEntry,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : ConversationTransaction {
    private val id = "conversation-" + UUID.randomUUID()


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
    private var entryFailure: ConversationResult? = null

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
        if (entryFailure == null && (contactId == null || profile != null)) {
            val child = profile ?: ProfileTransaction(
                    service, gestureTool, source, avatar, selected.expectedContactId, selected.dynamicCountThreshold, createDetail, observation = observation, observationOrigin = observationOrigin
                ).also { profile = it }
            val result = child.execute { active(live) }
            if (!active(live)) return cancel("STOPPED")
            if (!result.returnedToParent) {
                if (!result.finished) return retry("PROFILE_" + result.outcome.name)
                return ConversationResult(ConversationOutcome.IDENTITY_UNAVAILABLE, "PROFILE_RETURN_UNCONFIRMED",
                    finished = true, returnReason = result.dynamicResult?.reason ?: "PROFILE_RETURN_UNCONFIRMED")
                    .also { entryFailure = it }
            }
            contactId = result.takeIf { it.outcome == ProfileOutcome.CAPTURED }?.contactId
            profile = null
            val captured = contactId
            if (captured == null) {
                entryFailure = ConversationResult(ConversationOutcome.IDENTITY_UNAVAILABLE, "PROFILE_ID_UNCONFIRMED")
            } else {
                try {
                    selected.onCapturedIdentity(captured)
                } catch (_: RuntimeException) {
                    entryFailure = retry("IDENTITY_BINDING_UNCONFIRMED")
                }
            }
        }
        return null
    }

    override fun cancel(reason: String): ConversationResult {
        profile?.execute { false }
        gestureTool.retire(entry)
        gestureTool.retire(back)
        // Preserve an entry failure; stop is not proof of return.
        val failure = entryFailure
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.conversation", observationOrigin, id,
                reason, false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
        } }
        return ConversationResult(failure?.outcome ?: ConversationOutcome.CANCELLED,
            failure?.reason ?: reason, finished = true, returnReason = reason).also { entryFailure = it }
    }

    /** Enter the selected conversation and bind its identity; caller owns the visit outcome. */
    private fun enterConversation(live: () -> Boolean): ConversationResult? {
        if (selected.captureListAvatar) {
            captureIdentity(live, selected.sourceMatches, selected::avatarBounds)?.let { return it }
        }
        if (entryFailure == null && chatWindow == null) {
            if (!entry.submitted) {
                val page = readRoot({ active(live) }, selected.sourceMatches) ?: return retry("SOURCE_NOT_CONFIRMED")
                val region = PageTree.read(page)?.use { selected.entryBounds(page, it) }
                if (region == null) {
                    report("SELECTED_ROW_NOT_ACTIONABLE", "FAULT")
                    entryFailure = retry("SELECTED_ROW_NOT_ACTIONABLE")
                } else {
                    val status = gestureTool.tap(service, { active(live) }, page, region, entry) { fresh ->
                        if (selected.sourceMatches(fresh))
                            PageTree.read(fresh)?.use { selected.entryBounds(fresh, it) }
                        else null
                    }
                    if (status == GestureStatus.NOT_DISPATCHED) entryFailure = retry("ENTRY_NOT_DISPATCHED")
                }
            }
            if (entryFailure == null) {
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
                gestureTool.retire(entry)
                if (sourceConfirmed) {
                    report("ENTRY_NO_PROGRESS",
                        if (entry.status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
                    entryFailure = retry("ENTRY_NO_PROGRESS")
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
        return null
    }

    override fun enter(live: () -> Boolean): Pair<MessageTarget?, ConversationResult?> {
        entryResult {
            entryFailure?.let { return@entryResult if (it.finished) it else finishEntryFailure(live, it) }
            if (!active(live)) return@entryResult cancel("STOPPED")
            enterConversation(live) ?: entryFailure?.let { finishEntryFailure(live, it) }
        }?.let { return null to it }
        if (!live()) return null to null
        val target = messageTarget(live)
        if (!live()) return null to null
        if (target != null) return target to null
        return null to entryResult { finishEntryFailure(live, checkNotNull(entryFailure)) }
    }

    private fun entryResult(step: () -> ConversationResult?): ConversationResult? {
        if (Looper.myLooper() == Looper.getMainLooper()) return retry("WORKER_REQUIRED")
        try {
            return step()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel("INTERRUPTED")
        } catch (_: RuntimeException) {
            report("TRANSACTION_EXECUTION_UNCONFIRMED", "FAULT")
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun messageTarget(live: () -> Boolean): MessageTarget? {
        if (entryFailure != null) return null
        val contact = contactId
        if (contact == null || chatWindow == null) {
            entryFailure = retry("CONVERSATION_TARGET_UNCONFIRMED")
            report("CONVERSATION_TARGET_UNCONFIRMED", "FAULT")
            return null
        }
        try {
            val page = readRoot(live) { sameChat(it) != null }
            if (page == null) {
                entryFailure = retry("CONVERSATION_TARGET_UNCONFIRMED")
                report("CONVERSATION_TARGET_UNCONFIRMED", "FAULT")
                return null
            }
            val window = page.windowId
            val conversationScope = ConversationScope(MOMO, contact)
            return object : MessageTarget {
                override val scope = conversationScope
                private fun current(page: AccessibilityNodeInfo) = chatSurface(page)?.takeIf {
                    it.matchesMessageTarget(selected.peerName, window)
                }
                override fun parentMatches(page: AccessibilityNodeInfo) = sameChat(page) != null
                override fun matches(page: AccessibilityNodeInfo) = current(page) != null
                override fun prove(page: AccessibilityNodeInfo) =
                    current(page)?.let { ConversationProof(scope, true, it.atLatest, it.structure) }
            }
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    override fun returnToList(live: () -> Boolean): Boolean? {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        try {
            if (!active(live)) return null
            val returned = returnToParent(live)
            if (!active(live)) return null
            if (returned == true) report("CONVERSATION_RETURN_CONFIRMED", "NORMAL")
            return returned
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            cancel("INTERRUPTED")
            return false
        } catch (_: RuntimeException) {
            report("TRANSACTION_EXECUTION_UNCONFIRMED", "FAULT")
            return false
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun returnToParent(live: () -> Boolean): Boolean? {
        fun awaitingDrain() = back.submitted &&
            (back.status == null || back.resultNotBeforeMillis < 0L)
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = readRoot({ active(live) }) ?: return null
            val from = sameChat(page) != null
            val to = selected.sourceMatches(page)
            if (from == to) {
                roots.remove(page)
                page.recycle()
                return null
            }
            return page to to
        }
        if (!active(live) || awaitingDrain()) return null
        var observed = readSide() ?: return null
        if (!observed.second && !back.submitted && back.status != GestureStatus.NOT_DISPATCHED) {
            val page = observed.first
            val control = PageTree.read(page)?.use(::chatBackControl) ?: run {
                report("RETURN_CONTROL_UNAVAILABLE", "FAULT")
                return false
            }
            val status = gestureTool.tap(service, { active(live) }, page, control, back) { fresh ->
                val from = sameChat(fresh) != null
                val to = selected.sourceMatches(fresh)
                if (from && !to) PageTree.read(fresh)?.use(::chatBackControl) else null
            }
            if (status == GestureStatus.NOT_DISPATCHED) {
                if (!active(live)) return null
                report("RETURN_NOT_DISPATCHED", "FAULT")
                return false
            }
            if (!active(live) || awaitingDrain()) return null
            observed = readSide() ?: return null
        }
        if (!active(live) || !nativeActive(observed.first)) return null
        if (observed.second) {
            gestureTool.clearActionStep(back)
            return true
        }
        // A drained or rejected request with the original chat still visible cannot
        // authorize a second tap or claim arrival at the caller's list.
        report(if (back.status == GestureStatus.NOT_DISPATCHED) "RETURN_NOT_DISPATCHED"
            else "RETURN_NO_PROGRESS", "FAULT")
        return false
    }

    private fun finishEntryFailure(live: () -> Boolean, failure: ConversationResult): ConversationResult {
        if (!active(live)) return cancel("STOPPED")
        val returned = returnToList(live)
        if (!active(live)) return cancel("STOPPED")
        if (returned == null) return failure
        return ConversationResult(failure.outcome, failure.reason, returnedToParent = returned,
            finished = true, returnReason = if (returned) failure.returnReason else "CONVERSATION_RETURN_UNCONFIRMED")
            .also { entryFailure = it }
    }
}
