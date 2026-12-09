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
 * recognition. Fresh locators must return the actual selected row and its owned list avatar,
 * never cached coordinates. The verified peer ID is acquired before conversation entry. */
class ConversationEntry(
    val peerName: String,
    val expectedContactId: String?,
    val sourceMatches: (PageSnapshot) -> Boolean,
    val locateSelectedRow: (PageSnapshot) -> NodeSnapshot?,
    val locateSelectedAvatar: (PageSnapshot) -> NodeSnapshot?,
    /** The caller persists the verified peer binding before entering the conversation. */
    val onCapturedIdentity: (String) -> Unit,
    val matchedContactId: String? = null
) {
    init {
        require(peerName.isNotBlank() && peerName.length <= 256)
        require(expectedContactId == null || expectedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || matchedContactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
        require(matchedContactId == null || expectedContactId == null || matchedContactId == expectedContactId)
    }
    internal fun avatarBounds(page: PageSnapshot): ScreenBounds? {
        val tree = PageTree.read(page) ?: return null
        val row = locateSelectedRow(page) ?: return null
        val avatar = locateSelectedAvatar(page) ?: return null
        return tree.entries.singleOrNull {
            it.node === avatar && tree.usable(it) && it.node.clickable &&
                it.parents.any { parent -> parent === row } && row.bounds.contains(it.node.bounds)
        }?.node?.bounds
    }
}

internal fun normalizedName(text: String) = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replace(Regex("\\s+"), " ")

internal class ChatSurface(
    val tree: PageTree,
    val title: String?,
    private val list: Entry?
) {
    private val messages by lazy { MessageParser.parse(tree.page) }
    val atLatest get() = list?.node?.let {
        it.canScrollForward == false && (it.canScrollBackward == true || !it.scrollable)
    } == true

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
        (window == null || tree.page.window.windowId == window ||
            (anchors.isNotEmpty() && this.anchors.any { it in anchors }))

/** Known contradictory message evidence must not be treated as a verified send target.
 * Unlike navigation, writes require the verified detail window and any available positive anchors. */
internal fun ChatSurface.matchesMessageTarget(name: String, window: Int, anchors: Set<String>): Boolean =
    title == normalizedName(name) && tree.page.window.windowId == window &&
        (anchors.isEmpty() || this.anchors.any { it in anchors })

internal fun chatSurface(page: PageSnapshot): ChatSurface? {
    if (!MessageParser.isChatPage(page)) return null
    val tree = PageTree.read(page) ?: return null
    val v = tree.visible
    val title = v.singleOrNull {
        it.id == "chat_user_name" && it.kind == "TextView" && tree.window.contains(it.node.bounds)
    }
    val name = title?.label()?.let(::normalizedName)?.let {
        if (it.startsWith("与") && it.endsWith("对话")) it.removePrefix("与").removeSuffix("对话").trim() else it
    }?.takeIf { it.isNotBlank() }
    val list = v.singleOrNull { it.id == "message_chat_recycler_view" }?.takeIf {
        it.node.className == "androidx.recyclerview.widget.RecyclerView" && tree.window.contains(it.node.bounds)
    }
    return ChatSurface(tree, name, list)
}

enum class ConversationOutcome { SENT, ALREADY_COMPLETED, RETRYABLE, IDENTITY_UNAVAILABLE, SEND_UNKNOWN, FAILED, CANCELLED }

class ConversationResult(
    val outcome: ConversationOutcome,
    val reason: String,
    val returnedToParent: Boolean = false
)

/** Public conversation-detail child, created once per selected row. The caller owns the worker
 * and retries this same instance on fresh page evidence; no main-business admission here. */
interface ConversationTransaction : RuntimeTransaction {
    fun execute(auth: ChildAuthorization): ConversationResult
    fun resultFor(auth: ChildAuthorization): ConversationResult?
}

fun createConversationTransaction(
    runtime: PublicRuntime,
    selected: ConversationEntry,
    request: MessageRequest,
    createMessage: (MessageTarget) -> MessageTransaction
): ConversationTransaction = ConversationTransactionImpl(runtime, selected, request, createMessage)

internal class ConversationTransactionImpl(
    private val runtime: PublicRuntime,
    private val selected: ConversationEntry,
    private val request: MessageRequest,
    private val createMessage: (MessageTarget) -> MessageTransaction
) : ConversationTransaction {
    override val id = "conversation-" + UUID.randomUUID()
    override val needsPageText = true


    private val nav = Navigation(runtime)

    override fun onActionResult(receipt: RuntimeActionReceipt) = nav.receipt(receipt)

    private val busy = AtomicBoolean(false)
    private val entry = ActionStep()
    private val back = ActionStep()
    private var authorization: ChildAuthorization? = null
    private var originalAnchors: Set<String>? = null
    private var chatWindow: Int? = null
    private var profile: ProfileTransaction? = null
    private var profileAuth: ChildAuthorization? = null
    private var contactId: String? = selected.matchedContactId
    private var message: MessageTransaction? = null
    private var messageAuth: ChildAuthorization? = null
    private var messageResult: MessageResult? = null
    private var final: ConversationResult? = null

    private fun sameChat(page: PageSnapshot): ChatSurface? {
        val surface = chatSurface(page) ?: return null
        return surface.takeIf { it.matchesOrigin(selected.peerName, chatWindow, originalAnchors.orEmpty()) }
    }

    override fun resultFor(auth: ChildAuthorization): ConversationResult? = final.takeIf { authorization === auth }

    private fun retry(reason: String) = ConversationResult(ConversationOutcome.RETRYABLE, reason)

    override fun execute(auth: ChildAuthorization): ConversationResult {
        if (Looper.myLooper() == Looper.getMainLooper() || auth.owner != id || !busy.compareAndSet(false, true))
            return retry("WORKER_OR_INVOCATION_BUSY")
        try {
            if (authorization != null && authorization !== auth)
                return ConversationResult(ConversationOutcome.CANCELLED, "AUTH_CHANGED")
            authorization = auth
            if (profileAuth == null && messageAuth == null && !nav.active(auth))
                return ConversationResult(ConversationOutcome.CANCELLED, "AUTH_REVOKED")
            // A caller-bound unique nickname hit starts with its ID. Otherwise capture
            // the list avatar ID and return before persisting the binding and entering.
            if (final == null && (contactId == null || profileAuth != null)) {
                if (profile == null) {
                    val page = nav.read(auth, selected.sourceMatches) ?: return retry("SOURCE_NOT_CONFIRMED")
                    val child = ProfileTransaction(
                        runtime, selected.sourceMatches, selected::avatarBounds, selected.expectedContactId
                    )
                    val granted = runtime.authorizeChild(auth, page.version, child) { owner, _ ->
                        contactId = child.resultFor(owner)
                            ?.takeIf { it.outcome == ProfileOutcome.CAPTURED }
                            ?.contactId
                    } ?: return retry("PROFILE_AUTHORIZATION_PENDING")
                    profile = child
                    profileAuth = granted
                }
                val child = checkNotNull(profile)
                val owner = checkNotNull(profileAuth)
                val result = child.execute(owner)
                if (!result.returnedToParent || !nav.active(auth)) return retry("PROFILE_" + result.outcome.name)
                profileAuth = null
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
            if (final == null && chatWindow == null) {
                if (!entry.submitted) {
                    val page = nav.read(auth, selected.sourceMatches) ?: return retry("SOURCE_NOT_CONFIRMED")
                    val tree = PageTree.read(page) ?: return retry("SOURCE_INCOMPLETE")
                    val target = selected.locateSelectedRow(page)
                    val exact = tree.entries.singleOrNull {
                        it.node === target && tree.usable(it) && it.node.clickable
                    }
                    if (exact == null) {
                        runtime.reportPageFact(auth, "SELECTED_ROW_NOT_ACTIONABLE", faultConfirmed = false)
                        final = retry("SELECTED_ROW_NOT_ACTIONABLE")
                    } else if (nav.tap(auth, page, exact.node.bounds, entry) == GestureStatus.NOT_DISPATCHED) {
                        final = retry("ENTRY_NOT_DISPATCHED")
                    }
                }
                if (final == null) {
                    // Receipt status is not the destination. A verified unchanged source
                    // hands back a deferred visit instead of reserving a child forever.
                    val page = nav.settledTransition(auth, selected.sourceMatches) { sameChat(it) != null }
                        ?: return retry("CHAT_ARRIVAL_UNCONFIRMED")
                    if (selected.sourceMatches(page)) {
                        runtime.reportPageFact(auth, "ENTRY_NO_PROGRESS",
                            faultConfirmed = entry.status == GestureStatus.COMPLETED)
                        final = retry("ENTRY_NO_PROGRESS")
                    } else {
                        val surface = checkNotNull(sameChat(page))
                        chatWindow = page.window.windowId
                        originalAnchors = surface.anchors
                    }
                }
            }
            if (final == null && (messageResult == null || messageAuth != null)) {
                if (message == null) {
                    val page = nav.confirmed(auth) { sameChat(it)?.atLatest == true }
                    if (page == null) {
                        final = retry("LATEST_POSITION_UNCONFIRMED")
                    } else {
                        val window = page.window.windowId
                        val anchors = originalAnchors.orEmpty().ifEmpty { checkNotNull(sameChat(page)).anchors }
                        val contact = checkNotNull(contactId)
                        val conversationScope = ConversationScope(MOMO, contact)
                        val target = object : MessageTarget {
                            override val scope = conversationScope

                            private fun current(page: PageSnapshot) = chatSurface(page)?.takeIf {
                                it.matchesMessageTarget(selected.peerName, window, anchors)
                            }

                            override fun parentMatches(page: PageSnapshot) = sameChat(page) != null

                            override fun matches(page: PageSnapshot) = current(page) != null

                            override fun prove(page: PageSnapshot) =
                                ConversationProof(scope, true, true).takeIf { current(page)?.atLatest == true }
                        }
                        val child = createMessage(target)
                        val granted = runtime.authorizeChild(auth, page.version, child) { owner, _ ->
                            messageResult = child.resultFor(owner)
                        } ?: return retry("MESSAGE_AUTHORIZATION_PENDING")
                        message = child
                        messageAuth = granted
                    }
                }
                if (final == null) {
                    val child = checkNotNull(message)
                    val owner = checkNotNull(messageAuth)
                    // A failed handoff must not run message generation or send a second time.
                    val result = child.execute(owner, request)
                    if (!result.returnedToParent || !nav.active(auth)) return retry("MESSAGE_HANDOFF_PENDING")
                    messageAuth = null
                }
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
                runtime.completeChild(auth, returned.version, ChildResult(status, true, outcome.reason))
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ConversationResult(ConversationOutcome.CANCELLED, "INTERRUPTED")
        } catch (_: RuntimeException) {
            runCatching { runtime.reportPageFact(auth, "TRANSACTION_EXECUTION_UNCONFIRMED", faultConfirmed = true) }
            return retry("TRANSACTION_EXECUTION_UNCONFIRMED")
        } finally {
            busy.set(false)
        }
    }
}
