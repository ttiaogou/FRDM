package com.freedom.message.momo

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import java.security.MessageDigest
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale

/** Momo-specific detached evidence only. No platform entry or retained observation state. */
internal object MomoMessages {
    private const val PREFIX = "com.immomo.momo:id/"
    private const val ROOT = "message_root"
    private const val CONTENT = "message_content_layout"
    private const val CONTAINER = "message_layout_messagecontainer"
    private const val LIST = "message_chat_recycler_view"
    private const val GALLERY = "message_editor_gallery"
    private const val EDITOR = "message_ed_msgeditor"
    private const val BODY = "message_tv_layouttextview"
    private val payloadLayouts = setOf(
        "message_layout_leftcontainer", "message_layout_rightcontainer",
        CONTAINER, "message_bubble"
    )
    private val media = mapOf(
        MessageKind.IMAGE to setOf("msg_image", "message_image", "chat_image", "photo_content", "image_content", "message_gifview"),
        MessageKind.VOICE to setOf("msg_voice", "message_voice", "voice_wave", "audio_message"),
        MessageKind.VIDEO to setOf("msg_video", "message_video", "video_content")
    )
    private const val INCOMING_AVATAR = "message_iv_avatar_container"
    private const val OUTGOING_AVATAR = "message_layout_avatarcontainer"

    private class Entry(
        val node: AccessibilityNodeInfo,
        val parents: List<AccessibilityNodeInfo>
    ) {
        val id get() = resource(node)
        val trail get() = parents + node
    }

    private class Scan(
        val entries: List<Entry>,
        val complete: Boolean
    )

    private fun resource(n: AccessibilityNodeInfo): String =
        n.viewIdResourceName
            ?.takeIf { it.startsWith(PREFIX) }
            ?.removePrefix(PREFIX)
            ?.lowercase(Locale.ROOT)
            .orEmpty()

    private fun cls(
        n: AccessibilityNodeInfo,
        name: String
    ) = n.className?.toString()?.substringAfterLast('.')?.equals(name, true) == true

    private fun good(b: Rect) = b.left < b.right && b.top < b.bottom

    internal fun contains(
        a: Rect,
        b: Rect
    ) = good(a) &&
        good(b) &&
        b.left >= a.left &&
        b.top >= a.top &&
        b.right <= a.right &&
        b.bottom <= a.bottom

    private fun visible(e: Entry) =
        e.node.isVisibleToUser &&
            good(e.node.bounds) &&
            e.trail.none { it.isPassword || it.isEditable }

    private fun <T> frozen(v: List<T>): List<T> = Collections.unmodifiableList(ArrayList(v))

    /** Invocation-local native traversal; caller owns the root, this scan owns children. */
    @Suppress("DEPRECATION")
    private fun <T> scan(root: AccessibilityNodeInfo, consume: (Scan) -> T): T {
        val entries = ArrayList<Entry>()
        val owned = ArrayList<AccessibilityNodeInfo>()
        var complete = true
        val pkg = root.packageName?.toString()
        val windowId = root.windowId
        fun visit(node: AccessibilityNodeInfo, parents: List<AccessibilityNodeInfo>) {
            if (parents.size > 32 || entries.size >= 1000 ||
                node.packageName?.toString() != pkg || node.windowId != windowId) {
                complete = false
                return
            }
            entries += Entry(node, parents)
            for (index in 0 until node.childCount) {
                if (!complete) break
                val child = node.getChild(index)
                if (child == null) {
                    complete = false
                    break
                }
                owned += child
                visit(child, parents + node)
            }
        }
        try {
            try { visit(root, emptyList()) } catch (_: RuntimeException) { complete = false }
            return consume(Scan(entries, complete))
        } finally {
            owned.asReversed().forEach { it.recycle() }
        }
    }

    private val AccessibilityNodeInfo.bounds: Rect
        get() = Rect().also { getBoundsInScreen(it) }

    @Suppress("DEPRECATION")
    private fun activeChatBounds(root: AccessibilityNodeInfo): Rect? {
        if (root.packageName?.toString() != "com.immomo.momo") return null
        val window = root.window ?: return null
        try {
            if (!window.isActive || window.id != root.windowId) return null
            return Rect().also { window.getBoundsInScreen(it) }.takeIf(::good)
        } finally { window.recycle() }
    }

    private fun chatCandidate(seen: List<Entry>, anyList: Boolean): Boolean {
        fun has(id: String) = seen.any { it.id == id }
        val bottomEditor = has("paper_single_chat_bottom_container") &&
            seen.any {
                it.id == "message_layout_editor_text" && it.parents.any { n -> resource(n) == GALLERY }
            } && (has(EDITOR) || has("message_btn_openemotes"))
        return (has("chat_user_name") && has(EDITOR)) ||
            (has("chat_toolbar_avatar") && anyList) ||
            (anyList && has(GALLERY)) ||
            bottomEditor
    }

    fun chatPageStructure(root: AccessibilityNodeInfo): ChatPageStructure? {
        val bounds = activeChatBounds(root) ?: return null
        return scan(root) { all ->
            if (!all.complete) return@scan null
            val seen = all.entries.filter { it.node.isVisibleToUser && contains(bounds, it.node.bounds) }
            if (!chatCandidate(seen, all.entries.any { it.id == LIST && it.node.isVisibleToUser })) return@scan null
            val eligible = all.entries.filter(::visible)
            val title = eligible.filter {
                it.node.viewIdResourceName == "${PREFIX}chat_user_name" && contains(bounds, it.node.bounds)
            }.singleOrNull { it.node.className?.toString()?.substringAfterLast('.') == "TextView" }?.node
            val list = eligible.singleOrNull { it.node.viewIdResourceName == PREFIX + LIST }?.node?.takeIf {
                it.className?.toString() == "androidx.recyclerview.widget.RecyclerView" && contains(bounds, it.bounds)
            }
            val atLatest = list?.let { !it.canScrollForward && (it.canScrollBackward || !it.isScrollable) } == true
            val label = title?.let {
                it.text?.toString()?.trim()?.takeIf { text -> text.isNotBlank() }
                    ?: it.contentDescription?.toString()?.trim().orEmpty()
            }
            val atStart = list?.let { !it.canScrollBackward || !it.isScrollable } == true
            ChatPageStructure(label, atLatest, atStart)
        }
    }

    private val AccessibilityNodeInfo.canScrollForward: Boolean
        get() = actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
    private val AccessibilityNodeInfo.canScrollBackward: Boolean
        get() = actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }

    fun parse(root: AccessibilityNodeInfo): MessageObservation {
        val observation = MessageObservationId(root.windowId, SystemClock.elapsedRealtime())
        val bounds = activeChatBounds(root)
            ?: return MessageObservation(observation, false, ObservationStatus.NOT_CHAT, null, emptyList())
        return scan(root) { all -> parse(observation, bounds, all) }
    }

    private fun parse(observation: MessageObservationId, bounds: Rect, all: Scan): MessageObservation {
        fun result(candidate: Boolean, status: ObservationStatus, listBounds: Rect? = null,
                   rows: List<MessageRow> = emptyList()) =
            MessageObservation(observation, candidate, status, listBounds, frozen(rows))
        if (!all.complete) return result(false, ObservationStatus.TRUNCATED)
        val seen = all.entries.filter { it.node.isVisibleToUser && contains(bounds, it.node.bounds) }
        val listEvidence = all.entries.filter { it.id == LIST && it.node.isVisibleToUser }
        val lists = seen.filter { it.id == LIST && it.node.className?.toString() == "androidx.recyclerview.widget.RecyclerView" }
        val candidate = chatCandidate(seen, listEvidence.isNotEmpty())
        if (!candidate) return result(false, ObservationStatus.NOT_CHAT)
        if (lists.size != 1 || listEvidence.size != 1)
            return result(true, ObservationStatus.NO_UNIQUE_LIST)
        val list = lists.single().node
        val slots = all.entries.filter { it.parents.lastOrNull() === list }
            .map { it.node }.withIndex().filter { it.value.isVisibleToUser }
        val bySlot = IdentityHashMap<AccessibilityNodeInfo, MutableList<Entry>>()
        for (entry in all.entries) {
            val listIndex = entry.parents.indexOfFirst { it === list }
            if (listIndex < 0) continue
            val parents = entry.parents.drop(listIndex + 1)
            val slot = parents.firstOrNull() ?: entry.node
            bySlot.getOrPut(slot) { ArrayList() }.add(Entry(entry.node, parents))
        }
        val ordered = slots.sortedWith(compareBy<IndexedValue<AccessibilityNodeInfo>> { it.value.bounds.top }
            .thenBy { it.value.bounds.bottom }.thenBy { it.index })
        val rows = ArrayList<MessageRow>()
        var previous: Rect? = null
        for ((_, node) in ordered) {
            val parsed = parseRow(rows.size, node, bySlot[node].orEmpty(), list.bounds, previous) ?: continue
            rows += parsed
            previous = node.bounds
        }
        val status = when {
            rows.any { it.status == RowStatus.UNRESOLVED || it.status == RowStatus.UNKNOWN_DIRECTION } -> ObservationStatus.PARTIAL
            rows.any { it.status == RowStatus.OCR_REQUIRED } -> ObservationStatus.OCR_REQUIRED
            else -> ObservationStatus.COMPLETE
        }
        return result(true, status, list.bounds, rows)
    }

    private fun parseRow(
        index: Int,
        row: AccessibilityNodeInfo,
        entries: List<Entry>,
        list: Rect,
        previous: Rect?
    ): MessageRow? {
        // A resource ID alone is not a message. Admit only a payload in its
        // established message-root/content ancestry, including the existing
        // exact missing-ID OCR structure. Do not classify other list slots.
        fun rootPath(e: Entry): List<AccessibilityNodeInfo>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            return if (nearest < 0) null else e.parents.drop(nearest + 1)
        }

        fun layoutWrapper(n: AccessibilityNodeInfo) =
            resource(n).isEmpty() &&
                (cls(n, "LinearLayout") || cls(n, "RelativeLayout") || cls(n, "FrameLayout"))

        fun payloadPath(parents: List<AccessibilityNodeInfo>): Boolean =
            parents.firstOrNull()?.let(::resource) == CONTENT &&
                parents.drop(1).all { resource(it) in payloadLayouts || layoutWrapper(it) }

        val formal = entries.filter { it.id == BODY && rootPath(it)?.let(::payloadPath) == true }
        val mediaBodies = entries.mapNotNull { e ->
            val parents = rootPath(e) ?: return@mapNotNull null
            if (!payloadPath(parents)) return@mapNotNull null
            val kind = media.entries.singleOrNull { e.id in it.value }?.key ?: return@mapNotNull null
            // PP-DEV's captured image-send row also uses a direct, clickable ImageView
            // under message_content_layout, without message_layout_messagecontainer.
            val directImage = e.id == "image_content" && parents.size == 1 &&
                cls(e.node, "ImageView") && e.node.isClickable && visible(e) &&
                contains(parents.single().bounds, e.node.bounds)
            if (!directImage && parents.none { resource(it) == CONTAINER }) return@mapNotNull null
            e to kind
        }
        val supplemental = if (formal.isEmpty() && mediaBodies.isEmpty()) entries.filter { e ->
            val chain = rootPath(e) ?: return@filter false
            val ids = chain.map(::resource)
            !e.node.isClickable &&
                cls(e.node, "TextView") &&
                e.node.childCount == 0 &&
                ids.size >= 3 &&
                ids[0] == CONTENT &&
                ids[1] in setOf("message_layout_leftcontainer", "message_layout_rightcontainer") &&
                ids[2] == CONTAINER &&
                chain.drop(2).all { it.childCount == 1 && !it.isClickable && !it.isEditable } &&
                chain.drop(3).all(::layoutWrapper)
        }.singleOrNull() else null
        if (formal.isEmpty() && mediaBodies.isEmpty() && supplemental == null) return null

        val timestamp = entries
            .filter { it.id == "message_tv_timestamp" && visible(it) }
            .singleOrNull()
            ?.node
            ?.text?.toString()
            ?.takeIf { it.length <= 80 }
        val payloads = formal + mediaBodies.map { it.first } + listOfNotNull(supplemental)
        val structure = payloads.joinToString(";") { entry ->
            entry.trail.joinToString("/") { resource(it) + ":" + it.className?.toString().orEmpty() }
        }

        fun build(
            kind: MessageKind,
            status: RowStatus,
            quality: ContentQuality,
            direction: MessageDirection = MessageDirection.UNKNOWN,
            evidence: DirectionEvidence = DirectionEvidence.AMBIGUOUS,
            bubble: Rect? = null,
            avatar: Rect? = null,
            raw: String? = null,
            tokens: List<MessageToken> = emptyList(),
            projection: String? = null,
            crop: Rect? = null,
            projectionStatus: ProjectionStatus = if (projection == null) ProjectionStatus.NONE else if (tokens.any {
                    it.kind != TokenKind.TEXT
                }
            ) ProjectionStatus.PARTIAL else ProjectionStatus.COMPLETE,
            structureConfirmed: Boolean = status in setOf(RowStatus.CONFIRMED, RowStatus.OCR_REQUIRED)
        ): MessageRow {
            // Text and following rows are excluded from the visual identity. Geometry is provisional.
            val identity = digest(
                listOf(
                    index, row.bounds, bubble, avatar, direction, timestamp,
                    previous, structure
                ).joinToString("\u001f")
            )
            return MessageRow(
                index, row.bounds, bubble, avatar, direction, evidence, kind, status, quality,
                raw, frozen(tokens), projection, timestamp, identity, digest(raw.orEmpty()), crop, projectionStatus,
                structureConfirmed = structureConfirmed
            )
        }

        fun unresolved() = build(MessageKind.UNKNOWN, RowStatus.UNRESOLVED, ContentQuality.AMBIGUOUS)
        // Keep the row geometry and ambiguity checks; unrelated descendants
        // are not part of the local message evidence budget.
        if (!contains(list, row.bounds)) return unresolved()
        val roots = entries.filter { it.id == ROOT }
        val root = roots.singleOrNull()?.node?.takeIf {
            cls(it, "RelativeLayout") &&
                it.isVisibleToUser &&
                contains(row.bounds, it.bounds)
        } ?: return unresolved()

        fun scoped(e: Entry): List<AccessibilityNodeInfo>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            if (nearest < 0 || e.parents[nearest] !== root) return null
            return e.parents.drop(nearest + 1)
        }

        if (formal.size + mediaBodies.size > 1) return unresolved()
        val body = formal.singleOrNull() ?: mediaBodies.singleOrNull()?.first ?: supplemental
            ?: return unresolved()
        val ancestors = scoped(body)?.takeIf {
            visible(body) && contains(root.bounds, body.node.bounds)
        } ?: return unresolved()
        // Geometry belongs to crop selection only, never to sender identity.
        val bubble = ancestors
            .map { it.bounds }
            .filter {
                contains(root.bounds, it) && contains(it, body.node.bounds)
            }.minByOrNull { it.right.toLong() - it.left } ?: body.node.bounds
        val marks = entries.filter { e ->
            scoped(e) != null &&
                e.id in setOf(INCOMING_AVATAR, OUTGOING_AVATAR) &&
                e.parents.none { resource(it) == CONTAINER }
        }
        // Read the formal container or its proven noninteractive descendant, never a sibling label.
        val textEntries = if (supplemental != null || mediaBodies.isNotEmpty()) emptyList() else entries
            .filter { e ->
                visible(e) && contains(body.node.bounds, e.node.bounds) &&
                    (e.node === body.node || (
                        e.parents.any { it === body.node } &&
                            e.parents.drop(e.parents.indexOfFirst { it === body.node } + 1).all(::layoutWrapper) &&
                            e.id.isEmpty() && !e.node.isClickable && cls(e.node, "TextView") && e.node.childCount == 0
                        ))
            }
        // The local limit covers only positive payload, direction and native-text paths.
        val structuralEntries = listOf(body) + marks + textEntries
        val structuralNodes = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
        for (entry in structuralEntries) {
            if (entry.parents.size >= 32) return unresolved()
            structuralNodes.addAll(entry.trail)
            if (structuralNodes.size > 64) return unresolved()
        }
        val marker = marks.singleOrNull()?.takeIf {
            cls(it.node, "RelativeLayout") && visible(it) && contains(root.bounds, it.node.bounds)
        }
        val avatar = marker?.node?.bounds
        val direction = when (marker?.id) {
            INCOMING_AVATAR -> MessageDirection.INCOMING
            OUTGOING_AVATAR -> MessageDirection.OUTGOING
            else -> MessageDirection.UNKNOWN
        }
        val evidence = if (marker == null) DirectionEvidence.AMBIGUOUS else DirectionEvidence.SAME_ROOT_AVATAR
        val success = if (direction == MessageDirection.UNKNOWN) RowStatus.UNKNOWN_DIRECTION else RowStatus.CONFIRMED
        mediaBodies.singleOrNull()?.let { (_, kind) ->
            return build(kind, success, ContentQuality.NOT_TEXT, direction, evidence, bubble, avatar)
        }
        if (supplemental != null && marker == null) return unresolved()
        val textEvidence = textEntries.mapNotNull { e ->
            val value = e.node.text?.toString()?.takeIf { it.isNotBlank() }
                ?: e.node.contentDescription?.toString()?.takeIf { cls(e.node, "TextView") && !e.node.isClickable && it.isNotBlank() }
            value?.let { it to e.node.bounds }
        }.distinct()
        val native = textEvidence.singleOrNull()?.first
        if (native == null) {
            val crop = if (marker != null) cropRegion(body.node.bounds, root.bounds, bubble) else null
            return build(
                MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                if (textEvidence.size > 1) ContentQuality.AMBIGUOUS else ContentQuality.UNEXPOSED,
                direction, evidence, bubble, avatar, crop = crop, structureConfirmed = marker != null
            )
        }
        if (native.length > 4000) return unresolved()
        val tokens = ContentSeparation.tokenize(native)
        val projection = ContentSeparation.textOf(tokens).takeIf { it.isNotBlank() }
        val emojiOnly = tokens.any { it.kind == TokenKind.EMOJI } &&
            tokens.filter { it.value.isNotBlank() }.all { it.kind == TokenKind.EMOJI }
        if (projection == null && !emojiOnly) {
            val crop = if (marker != null) cropRegion(body.node.bounds, root.bounds, bubble) else null
            return build(
                MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                ContentQuality.AMBIGUOUS, direction, evidence, bubble, avatar, native, tokens, crop = crop,
                structureConfirmed = marker != null
            )
        }
        val kind = if (emojiOnly) MessageKind.EMOJI else MessageKind.TEXT
        return build(
            kind, success, if (emojiOnly) ContentQuality.NOT_TEXT else ContentQuality.VERIFIED,
            direction, evidence, bubble, avatar, native, tokens,
            projection.takeIf { direction != MessageDirection.UNKNOWN }
        )
    }

    private fun cropRegion(
        body: Rect,
        root: Rect,
        bubble: Rect
    ): Rect? {
        if (!contains(root, body) || !contains(bubble, body)) return null
        val crop = Rect(
            maxOf(root.left.toLong(), bubble.left.toLong(), body.left.toLong() - 8).toInt(),
            maxOf(root.top.toLong(), bubble.top.toLong(), body.top.toLong() - 8).toInt(),
            minOf(root.right.toLong(), bubble.right.toLong(), body.right.toLong() + 8).toInt(),
            minOf(root.bottom.toLong(), bubble.bottom.toLong(), body.bottom.toLong() + 8).toInt()
        )
        return crop.takeIf { it.right.toLong() - it.left >= 8 && it.bottom.toLong() - it.top >= 8 }
    }

    internal fun digest(value: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
