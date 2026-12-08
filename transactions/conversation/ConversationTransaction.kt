package com.freedom.transactions.conversation

import android.os.Looper
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.conversation.api.ConversationScope
import com.freedom.gesture.api.GestureStatus
import com.freedom.message.api.*
import com.freedom.runtime.api.*
import com.freedom.transactions.message.*
import com.freedom.transactions.navigation.*
import com.freedom.transactions.profile.*
import java.text.Normalizer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** The admitted parent owns list recognition and the selected direct-chat row, not detail-page
 * recognition. A fresh locator must return the actual currently selected row node, never cached
 * coordinates. The verified peer profile identifies the direct conversation. */
class ConversationEntry(
    val peerName: String,
    val expectedContactId: String?,
    val sourceMatches: (PageSnapshot) -> Boolean,
    val locateSelectedRow: (PageSnapshot) -> NodeSnapshot?,
    /** The caller persists the verified peer binding before message work starts. */
    val onIdentity: (String) -> Unit
) {
    init {
        require(peerName.isNotBlank() && peerName.length <= 256)
        require(expectedContactId == null || expectedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
    }
}

internal fun normalizedName(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(Regex("\\s+"), " ")

internal class ChatSurface(
    val tree: PageTree,
    val title: String,
    val list: Entry,
    val messages: MessageObservation
) {
    val atLatest get() = list.node.canScrollForward == false &&
        (list.node.canScrollBackward == true || !list.node.scrollable)

    fun peerAvatar(): ScreenBounds? {
        // Use the parser's exact same-root incoming ownership. Never choose the other side
        // by geometry, toolbar avatar alone, or a generic visible image.
        val row = messages.rows.lastOrNull {
            it.direction == MessageDirection.INCOMING &&
                it.directionEvidence == DirectionEvidence.SAME_ROOT_AVATAR &&
                it.avatarBounds != null
        } ?: return null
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
    val anchors get() = messages.rows
        .filter {
            it.structureConfirmed &&
                it.direction != MessageDirection.UNKNOWN &&
                it.quality == ContentQuality.VERIFIED &&
                !it.rawText.isNullOrBlank()
        }.map { it.direction.name + ":" + it.contentRevision }
        .toSet()
}

internal fun chatSurface(page: PageSnapshot): ChatSurface? {
    val tree = PageTree.read(page) ?: return null
    val v = tree.visible
    val title = v.singleOrNull {
        it.id == "chat_user_name" &&
            it.kind == "TextView" &&
            it.ancestor("toolbar_id") &&
            it.ancestor("appbar_id") &&
            tree.window.contains(it.node.bounds)
    }
        ?: return null
    val name = normalizedName(title.label()).let {
        if (it.startsWith("与") && it.endsWith("对话")) it.removePrefix("与").removeSuffix("对话").trim() else it
    }
    if (name.isBlank()) return null
    val editor = v.singleOrNull {
        it.id == "message_ed_msgeditor" &&
            it.kind == "EditText" &&
            it.node.editable &&
            !it.node.password
    } ?: return null
    if (editor.parents.none { it.viewId == "$MOMO:id/editor_layout" } ||
        v.none { it.id == "message_btn_openemotes" && it.kind == "ImageView" }
    ) return null
    val list = v.singleOrNull { it.id == "message_chat_recycler_view" && it.kind == "RecyclerView" } ?: return null
    val parsed = MessageParser.parse(page)
    if (!parsed.chatCandidate ||
        parsed.listBounds != list.node.bounds ||
        parsed.status in setOf(ObservationStatus.TRUNCATED, ObservationStatus.NO_UNIQUE_LIST, ObservationStatus.NOT_CHAT)
    ) return null
    return ChatSurface(tree, name, list, parsed)
}

enum class ConversationOutcome { SENT, ALREADY_COMPLETED, RETRYABLE, IDENTITY_UNAVAILABLE, SEND_UNKNOWN, FAILED, CANCELLED }

class ConversationResult(
    val outcome: ConversationOutcome,
    val reason: String,
    val returnedToParent: Boolean = false
)

/** Public conversation-detail child, created once per selected row. The caller owns the worker
 * and retries this same instance on fresh page evidence; no main-business admission here. */
class ConversationTransaction(
    private val runtime: PublicRuntime,
    private val selected: ConversationEntry,
    private val request: MessageRequest,
    private val createMessage: (MessageTarget) -> MessageTransaction
) : RuntimeTransaction {
    override val id = "conversation-" + UUID.randomUUID()
    override val needsPageText = true

    override fun onPage(snapshot: PageSnapshot) = Unit

    private val nav = Navigation(runtime)

    override fun onActionResult(receipt: RuntimeActionReceipt) = nav.receipt(receipt)

    private val busy = AtomicBoolean(false)
    private val entry = ActionStep()
    private val back = ActionStep()
    private var authorization: ChildAuthorization? = null
    private var originalAnchors: Set<String>? = null
    private var returnedWindow: Int? = null
    private var profile: ProfileTransaction? = null
    private var profileAuth: ChildAuthorization? = null
    private var profileResult: ProfileResult? = null
    private var identityBound = false
    private var message: MessageTransaction? = null
    private var messageAuth: ChildAuthorization? = null
    private var messageResult: MessageResult? = null
    private var final: ConversationResult? = null

    private fun sameChat(page: PageSnapshot): ChatSurface? {
        val surface = chatSurface(page) ?: return null
        if (surface.title != normalizedName(selected.peerName)) return null
        val old = originalAnchors
        if (old != null && (old.isEmpty() || surface.anchors.intersect(old).isEmpty())) return null
        return surface
    }

    fun resultFor(auth: ChildAuthorization): ConversationResult? = final.takeIf { authorization === auth }

    private fun retry(reason: String) = ConversationResult(ConversationOutcome.RETRYABLE, reason)

    fun execute(auth: ChildAuthorization): ConversationResult {
        if (Looper.myLooper() == Looper.getMainLooper() || auth.owner != id || !busy.compareAndSet(false, true))
            return retry("WORKER_OR_INVOCATION_BUSY")
        try {
            if (authorization != null && authorization !== auth)
                return ConversationResult(ConversationOutcome.CANCELLED, "AUTH_CHANGED")
            authorization = auth
            if (profileAuth == null && messageAuth == null && !nav.active(auth))
                return ConversationResult(ConversationOutcome.CANCELLED, "AUTH_REVOKED")
            if (final == null && originalAnchors == null) {
                if (!entry.submitted) {
                    val page = nav.read(auth, selected.sourceMatches) ?: return retry("SOURCE_NOT_CONFIRMED")
                    val tree = PageTree.read(page) ?: return retry("SOURCE_INCOMPLETE")
                    val target = selected.locateSelectedRow(page) ?: run {
                        runtime.reportPageFault(auth, "SELECTED_ROW_NOT_FOUND")
                        return retry("SELECTED_ROW_NOT_FOUND")
                    }
                    val exact = tree.entries.singleOrNull { it.node === target && tree.usable(it) && target.clickable }
                        ?: run {
                            runtime.reportPageFault(auth, "SELECTED_ROW_NOT_ACTIONABLE");
                            return retry("SELECTED_ROW_NOT_ACTIONABLE")
                        }
                    if (nav.tap(auth, page, exact.node.bounds, entry) == GestureStatus.NOT_DISPATCHED)
                        return retry("ENTRY_NOT_DISPATCHED")
                }
                if (entry.status != GestureStatus.COMPLETED) return retry("ENTRY_UNCONFIRMED")
                val page = nav.confirmed(auth) { sameChat(it) != null } ?: return retry("CHAT_ARRIVAL_UNCONFIRMED")
                val surface = checkNotNull(sameChat(page))
                if (surface.anchors.isEmpty()) return retry("CHAT_RETURN_ANCHOR_UNAVAILABLE")
                originalAnchors = surface.anchors
            }
            if (final == null && (profileResult == null || profileAuth != null)) {
                if (profile == null) {
                    val page = nav.read(auth) { sameChat(it)?.peerAvatar() != null } ?: return retry("PEER_AVATAR_UNAVAILABLE")
                    val child = ProfileTransaction(
                        runtime, { sameChat(it) != null }, { sameChat(it)?.peerAvatar() },
                        selected.expectedContactId
                    )
                    val granted = runtime.authorizeChild(auth, page.version, child) { owner, _ ->
                        profileResult = child.resultFor(owner)
                    } ?: return retry("PROFILE_AUTHORIZATION_PENDING")
                    profile = child;
                    profileAuth = granted
                }
                val child = checkNotNull(profile)
                val owner = checkNotNull(profileAuth)
                val result = child.execute(owner)
                if (!result.returnedToParent || !nav.active(auth)) return retry("PROFILE_" + result.outcome.name)
                profileAuth = null
                profileResult = result
            }
            if (final == null && profileResult?.outcome != ProfileOutcome.CAPTURED)
                final = ConversationResult(ConversationOutcome.IDENTITY_UNAVAILABLE, "PROFILE_ID_UNCONFIRMED")
            if (final == null && !identityBound) {
                val contact = checkNotNull(profileResult?.contactId)
                selected.onIdentity(contact)
                identityBound = true
            }
            if (final == null && (messageResult == null || messageAuth != null)) {
                if (message == null) {
                    val page = nav.confirmed(auth) { sameChat(it)?.atLatest == true } ?: return retry("LATEST_POSITION_UNCONFIRMED")
                    returnedWindow = page.window.windowId
                    val contact = checkNotNull(profileResult?.contactId)
                    val conversationScope = ConversationScope(MOMO, contact)
                    val target = object : MessageTarget {
                        override val scope = conversationScope

                        override fun matches(page: PageSnapshot) =
                            page.window.windowId == returnedWindow &&
                                sameChat(page) != null

                        override fun prove(page: PageSnapshot) =
                            ConversationProof(scope, true, true)
                                .takeIf { matches(page) && sameChat(page)?.atLatest == true }
                    }
                    val child = createMessage(target)
                    val granted = runtime.authorizeChild(auth, page.version, child) { owner, _ ->
                        messageResult = child.resultFor(owner)
                    } ?: return retry("MESSAGE_AUTHORIZATION_PENDING")
                    message = child;
                    messageAuth = granted
                }
                val child = checkNotNull(message)
                val owner = checkNotNull(messageAuth)
                // A failed handoff must not run message generation or send a second time.
                val result = if (child.resultFor(owner) == null) child.execute(owner, request) else child.retryHandoff(owner)
                if (!result.returnedToParent || !nav.active(auth)) return retry("MESSAGE_HANDOFF_PENDING")
                messageAuth = null
                messageResult = result
            }
            if (final == null) {
                val result = checkNotNull(messageResult)
                val outcome = when (result.outcome) {
                    MessageOutcome.SENT -> ConversationOutcome.SENT
                    MessageOutcome.ALREADY_COMPLETED -> ConversationOutcome.ALREADY_COMPLETED
                    MessageOutcome.SEND_UNKNOWN -> ConversationOutcome.SEND_UNKNOWN
                    MessageOutcome.CANCELLED -> ConversationOutcome.CANCELLED
                    MessageOutcome.IDENTITY_UNAVAILABLE -> ConversationOutcome.IDENTITY_UNAVAILABLE
                    MessageOutcome.FAILED -> ConversationOutcome.FAILED
                    else -> ConversationOutcome.RETRYABLE
                }
                final = ConversationResult(outcome, result.reason)
            }
            val outcome = checkNotNull(final)
            val returned = nav.returnTo(auth, ReturnSource.CHAT, back, { sameChat(it) != null }, selected.sourceMatches)
                ?: return outcome
            val status = when (outcome.outcome) {
                ConversationOutcome.SENT, ConversationOutcome.ALREADY_COMPLETED -> ChildResult.Status.COMPLETED
                ConversationOutcome.SEND_UNKNOWN -> ChildResult.Status.UNKNOWN
                ConversationOutcome.CANCELLED -> ChildResult.Status.CANCELLED
                else -> ChildResult.Status.FAILED
            }
            return ConversationResult(
                outcome.outcome, outcome.reason,
                runtime.completeChild(auth, returned.version, ChildResult(status, true))
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ConversationResult(ConversationOutcome.CANCELLED, "INTERRUPTED")
        } catch (_: RuntimeException) {
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } finally {
            busy.set(false)
        }
    }
}
