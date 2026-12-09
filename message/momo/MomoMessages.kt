package com.freedom.message.momo

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import com.freedom.runtime.api.PageSnapshot
import java.security.MessageDigest
import java.util.Collections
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
    private val bodies = setOf("message_tv_layouttextview", "message_text", "msg_text", "chat_content", "bubble_text")
    private val ignored = setOf(
        "message_tv_timestamp", "message_tv_noticemessage", "tv_show", "rd_tv_show",
        "tv_tips", "tv_desc", "tv_loading_tips"
    )
    private val payloadLayouts = setOf(
        "message_layout_leftcontainer", "message_layout_rightcontainer",
        CONTAINER, "message_bubble"
    )
    private val media = mapOf(
        MessageKind.IMAGE to setOf("msg_image", "message_image", "chat_image", "photo_content", "image_content", "message_gifview"),
        MessageKind.VOICE to setOf("msg_voice", "message_voice", "voice_wave", "audio_message"),
        MessageKind.VIDEO to setOf("msg_video", "message_video", "video_content")
    )
    private val mediaIds = media.values.flatten().toSet()
    private const val INCOMING_AVATAR = "message_iv_avatar_container"
    private const val OUTGOING_AVATAR = "message_layout_avatarcontainer"

    private class Entry(
        val node: NodeSnapshot,
        val parents: List<NodeSnapshot>
    ) {
        val id get() = resource(node)
        val trail get() = parents + node
    }

    private class Scan(
        val entries: List<Entry>,
        val complete: Boolean
    )

    private fun resource(n: NodeSnapshot): String =
        n.viewId
            ?.takeIf { it.startsWith(PREFIX) }
            ?.removePrefix(PREFIX)
            ?.lowercase(Locale.ROOT)
            .orEmpty()

    private fun cls(
        n: NodeSnapshot,
        name: String
    ) = n.className?.substringAfterLast('.')?.equals(name, true) == true

    private fun good(b: ScreenBounds) = b.left < b.right && b.top < b.bottom

    private fun contains(
        a: ScreenBounds,
        b: ScreenBounds
    ) = good(a) &&
        good(b) &&
        b.left >= a.left &&
        b.top >= a.top &&
        b.right <= a.right &&
        b.bottom <= a.bottom

    private fun visible(e: Entry) =
        e.node.visibleToUser &&
            good(e.node.bounds) &&
            e.trail.none { it.password || it.editable }

    private fun <T> frozen(v: List<T>): List<T> = Collections.unmodifiableList(ArrayList(v))

    private fun scan(
        root: NodeSnapshot,
        limit: Int? = null
    ): Scan {
        val output = ArrayList<Entry>()
        var complete = true

        fun visit(
            node: NodeSnapshot,
            parents: List<NodeSnapshot>
        ) {
            if (limit != null && (output.size >= limit || parents.size >= 32)) {
                complete = false;
                return
            }
            output += Entry(node, parents)
            if (node.truncated) complete = false
            for (child in node.children) {
                if (limit != null && output.size >= limit) {
                    complete = false;
                    break
                }
                visit(child, parents + node)
            }
        }
        visit(root, emptyList())
        return Scan(output, complete)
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

    fun chatPageStructure(page: PageSnapshot): ChatPageStructure? {
        if (page.window.packageName != "com.immomo.momo" || !page.window.isActive ||
            !good(page.window.bounds) || page.partialReason != null
        ) return null
        val all = scan(page.nodes)
        if (!all.complete) return null
        val seen = all.entries.filter { it.node.visibleToUser && contains(page.window.bounds, it.node.bounds) }
        if (!chatCandidate(seen, all.entries.any { it.id == LIST && it.node.visibleToUser })) return null
        val eligible = all.entries.filter(::visible)
        val title = eligible.singleOrNull {
            it.node.viewId == "${PREFIX}chat_user_name" &&
                it.node.className?.substringAfterLast('.') == "TextView" &&
                contains(page.window.bounds, it.node.bounds)
        }?.node
        val list = eligible.singleOrNull { it.node.viewId == PREFIX + LIST }?.node?.takeIf {
            it.className == "androidx.recyclerview.widget.RecyclerView" &&
                contains(page.window.bounds, it.bounds)
        }
        val atLatest = list?.let {
            it.canScrollForward == false && (it.canScrollBackward == true || !it.scrollable)
        } == true
        val label = title?.let {
            it.text?.trim()?.takeIf { text -> text.isNotBlank() } ?: it.contentDescription?.trim().orEmpty()
        }
        return ChatPageStructure(label, atLatest)
    }

    fun parse(page: PageSnapshot): MessageObservation {
        val observation = MessageObservationId(
            page.generation.value, page.version, page.connectionGeneration,
            page.configurationGeneration, page.window.windowId, page.windowRevision, page.capturedAtMillis
        )

        fun result(
            candidate: Boolean,
            status: ObservationStatus,
            bounds: ScreenBounds? = null,
            rows: List<MessageRow> = emptyList()
        ) = MessageObservation(observation, candidate, status, bounds, frozen(rows))
        if (page.window.packageName != "com.immomo.momo" || !page.window.isActive || !good(page.window.bounds))
            return result(false, ObservationStatus.NOT_CHAT)
        val all = scan(page.nodes)
        if (!all.complete || page.partialReason != null) return result(false, ObservationStatus.TRUNCATED)
        val seen = all.entries.filter { it.node.visibleToUser && contains(page.window.bounds, it.node.bounds) }

        val listEvidence = all.entries.filter { it.id == LIST && it.node.visibleToUser }
        val lists = seen.filter { it.id == LIST && it.node.className == "androidx.recyclerview.widget.RecyclerView" }
        val candidate = chatCandidate(seen, listEvidence.isNotEmpty())
        if (!candidate) return result(false, ObservationStatus.NOT_CHAT)
        if (lists.size != 1 || listEvidence.size != 1)
            return result(true, ObservationStatus.NO_UNIQUE_LIST)
        val list = lists.single().node
        val slots = list.children.withIndex().filter { it.value.visibleToUser }
        if (slots.size > 48) return result(true, ObservationStatus.TRUNCATED, list.bounds)
        val ordered = slots.sortedWith(
            compareBy<IndexedValue<NodeSnapshot>> { it.value.bounds.top }
                .thenBy { it.value.bounds.bottom }
                .thenBy { it.index }
        )
        val rows = ArrayList<MessageRow>()
        var previous: ScreenBounds? = null
        for ((index, node) in ordered) {
            rows += parseRow(index, node, list.bounds, previous)
            previous = node.bounds
        }
        val status = when {
            rows.any { it.status == RowStatus.UNRESOLVED || it.status == RowStatus.UNKNOWN_DIRECTION } ->
                ObservationStatus.PARTIAL
            rows.any { it.status == RowStatus.OCR_REQUIRED } -> ObservationStatus.OCR_REQUIRED
            else -> ObservationStatus.COMPLETE
        }
        return result(true, status, list.bounds, rows)
    }

    private fun parseRow(
        index: Int,
        row: NodeSnapshot,
        list: ScreenBounds,
        previous: ScreenBounds?
    ): MessageRow {
        val scanned = scan(row, 64)
        val entries = scanned.entries
        val timestamp = entries
            .filter { it.id == "message_tv_timestamp" && visible(it) }
            .singleOrNull()
            ?.node
            ?.text
            ?.takeIf { it.length <= 80 }
        val structure = entries.joinToString(";") { it.parents.size.toString() + ":" + it.id + ":" + it.node.className.orEmpty() }

        fun build(
            kind: MessageKind,
            status: RowStatus,
            quality: ContentQuality,
            direction: MessageDirection = MessageDirection.UNKNOWN,
            evidence: DirectionEvidence = DirectionEvidence.AMBIGUOUS,
            bubble: ScreenBounds? = null,
            avatar: ScreenBounds? = null,
            raw: String? = null,
            tokens: List<MessageToken> = emptyList(),
            projection: String? = null,
            crop: ScreenBounds? = null,
            projectionStatus: ProjectionStatus = if (projection == null) ProjectionStatus.NONE else if (tokens.any {
                    it.kind != TokenKind.TEXT
                }
            ) ProjectionStatus.PARTIAL else ProjectionStatus.COMPLETE,
            structureConfirmed: Boolean = status in setOf(RowStatus.CONFIRMED, RowStatus.OCR_REQUIRED, RowStatus.AUXILIARY)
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
        if (!scanned.complete || !contains(list, row.bounds)) return unresolved()
        val roots = entries.filter { it.id == ROOT }
        val notice = entries.filter { it.id == "message_tv_noticemessage" && visible(it) }

        fun nonMessage() = build(MessageKind.UNKNOWN, RowStatus.AUXILIARY, ContentQuality.NOT_TEXT)
        if (roots.isEmpty()) {
            // A complete row without positive payload evidence is outside the message sequence.
            // A misplaced formal payload is unresolved, not proof of a non-message.
            if (entries.any { it.id in bodies || it.id in mediaIds } || notice.size > 1) return unresolved()
            if (notice.size == 1) return build(
                MessageKind.SYSTEM, RowStatus.CONFIRMED, ContentQuality.NOT_TEXT,
                raw = notice.single().node.text
            )
            return nonMessage()
        }
        val root = roots.singleOrNull()?.node?.takeIf {
            cls(it, "RelativeLayout") &&
                it.visibleToUser &&
                contains(row.bounds, it.bounds)
        } ?: return unresolved()

        fun scoped(e: Entry): List<NodeSnapshot>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            if (nearest < 0 || e.parents[nearest] !== root) return null
            return e.parents.drop(nearest + 1)
        }

        fun bodyBranch(e: Entry): List<NodeSnapshot>? {
            val parents = scoped(e) ?: return null
            val ids = parents.map(::resource)
            if (CONTENT !in ids ||
                ids.any { it in ignored } ||
                !visible(e) ||
                !contains(root.bounds, e.node.bounds)
            ) return null
            return parents
        }

        // Positive payload ancestry: named message layouts or anonymous layout wrappers.
        // An arbitrary presentation branch does not become a message by exposing media or text.
        fun payloadPath(parents: List<NodeSnapshot>): Boolean {
            val ids = parents.map(::resource)
            return ids.firstOrNull() == CONTENT &&
                parents.drop(1).all {
                    resource(it) in payloadLayouts ||
                        resource(it).isEmpty() &&
                        (cls(it, "LinearLayout") || cls(it, "RelativeLayout") || cls(it, "FrameLayout"))
                }
        }

        fun payloadBranch(e: Entry) = bodyBranch(e)?.takeIf(::payloadPath)
        val formal = entries.filter { it.id in bodies && payloadBranch(it) != null }
        val mediaBodies = entries.mapNotNull { e ->
            val parents = payloadBranch(e) ?: return@mapNotNull null
            if (parents.none { resource(it) == CONTAINER }) return@mapNotNull null
            val kind = media.entries.singleOrNull { e.id in it.value }?.key ?: return@mapNotNull null
            e to kind
        }
        val possibleBody = entries.any { e ->
            e.id in bodies ||
                e.id in mediaIds &&
                (
                    scoped(e)?.let { parents ->
                        // Misplaced media without a content ancestor is unresolved; media decoration
                        // under a distinct presentation branch is not a positive message payload.
                        parents.none { resource(it) == CONTENT } || payloadPath(parents)
                    } != false
                )
        }
        if (notice.isNotEmpty() && (possibleBody || notice.size > 1)) return unresolved()
        if (notice.size == 1) return build(
            MessageKind.SYSTEM, RowStatus.CONFIRMED, ContentQuality.NOT_TEXT,
            raw = notice.single().node.text
        )
        if (formal.size + mediaBodies.size > 1) return unresolved()
        // Missing-ID OCR fallback: exactly one leaf at the end of the established payload chain.
        // A nonformal label is never admitted as native conversation text.
        val supplemental = if (formal.isEmpty() && mediaBodies.isEmpty()) entries
            .filter { e ->
                val chain = bodyBranch(e) ?: return@filter false
                val ids = chain.map(::resource)
                !e.node.clickable &&
                    cls(e.node, "TextView") &&
                    e.node.children.isEmpty() &&
                    e.id !in ignored &&
                    e.id !in bodies &&
                    ids.size >= 3 &&
                    ids[0] == CONTENT &&
                    ids[1] in setOf("message_layout_leftcontainer", "message_layout_rightcontainer") &&
                    ids[2] == CONTAINER &&
                    chain.drop(2).all { it.children.size == 1 && !it.clickable && !it.editable } &&
                    chain.drop(3).all {
                        resource(it).isEmpty() &&
                            (cls(it, "LinearLayout") || cls(it, "RelativeLayout") || cls(it, "FrameLayout"))
                    }
            }.singleOrNull() else null
        val body = formal.singleOrNull() ?: mediaBodies.singleOrNull()?.first ?: supplemental
            ?: return if (possibleBody) unresolved() else nonMessage()
        val ancestors = bodyBranch(body) ?: return unresolved()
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
        // Read the formal container or its proven noninteractive descendant, never a sibling label.
        val textEvidence = if (supplemental != null) emptyList() else entries
            .filter { e ->
                (e.node === body.node || body.node in e.parents) &&
                    bodyBranch(e) != null &&
                    e.id !in ignored &&
                    (e.node === body.node || (!e.node.clickable && cls(e.node, "TextView") && e.node.children.isEmpty()))
            }.mapNotNull { e ->
                val value = e.node.text?.takeIf { it.isNotBlank() }
                    ?: e.node.contentDescription?.takeIf { cls(e.node, "TextView") && !e.node.clickable && it.isNotBlank() }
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
        if (tokens.isEmpty() || tokens.any { it.kind == TokenKind.PLACEHOLDER }) {
            val crop = if (marker != null) cropRegion(body.node.bounds, root.bounds, bubble) else null
            return build(
                MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                ContentQuality.AMBIGUOUS, direction, evidence, bubble, avatar, native, tokens, crop = crop,
                structureConfirmed = marker != null
            )
        }
        val projection = ContentSeparation.textOf(tokens)
        val kind = if (projection.isBlank() && tokens.any { it.kind == TokenKind.EMOJI }) MessageKind.EMOJI else MessageKind.TEXT
        return build(
            kind, success, ContentQuality.VERIFIED, direction, evidence, bubble, avatar, native, tokens,
            projection.takeIf { kind == MessageKind.TEXT && direction != MessageDirection.UNKNOWN && it.isNotBlank() }
        )
    }

    private fun cropRegion(
        body: ScreenBounds,
        root: ScreenBounds,
        bubble: ScreenBounds
    ): ScreenBounds? {
        if (!contains(root, body) || !contains(bubble, body)) return null
        val crop = ScreenBounds(
            maxOf(root.left.toLong(), bubble.left.toLong(), body.left.toLong() - 8).toInt(),
            maxOf(root.top.toLong(), bubble.top.toLong(), body.top.toLong() - 8).toInt(),
            minOf(root.right.toLong(), bubble.right.toLong(), body.right.toLong() + 8).toInt(),
            minOf(root.bottom.toLong(), bubble.bottom.toLong(), body.bottom.toLong() + 8).toInt()
        )
        return crop.takeIf { it.right.toLong() - it.left >= 8 && it.bottom.toLong() - it.top >= 8 }
    }

    private fun digest(value: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
