package com.freedom.message.momo

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import com.freedom.accessibility.api.PageSnapshot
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

    internal fun contains(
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

    private fun scan(page: PageSnapshot): Scan {
        val partial = page.partialReason != null
        if (partial && (page.partialReason != ReadRejection.BUDGET_FIELD ||
                page.sampledRevisionsUnchanged != true)
        ) return Scan(emptyList(), false)
        val output = ArrayList<Entry>()
        var complete = true
        var fieldOmitted = false

        fun visit(
            node: NodeSnapshot,
            parents: List<NodeSnapshot>
        ) {
            output += Entry(node, parents)
            if (!partial && node.truncated) complete = false
            if (partial) {
                if (node.directChildrenComplete != true || node.childGaps.isNotEmpty() ||
                    node.viewIdRead != FieldRead.COMPLETE
                ) complete = false
                if (node.classNameRead == FieldRead.TRUNCATED ||
                    node.textRead == FieldRead.TRUNCATED ||
                    node.contentDescriptionRead == FieldRead.TRUNCATED
                ) fieldOmitted = true
            }
            for (child in node.children) {
                visit(child, parents + node)
            }
        }
        visit(page.nodes, emptyList())
        return Scan(output, complete && (!partial || fieldOmitted))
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
            !good(page.window.bounds)
        ) return null
        val all = scan(page)
        if (!all.complete) return null
        val seen = all.entries.filter { it.node.visibleToUser && contains(page.window.bounds, it.node.bounds) }
        if (!chatCandidate(seen, all.entries.any { it.id == LIST && it.node.visibleToUser })) return null
        val eligible = all.entries.filter(::visible)
        val titleCandidates = eligible.filter {
            it.node.viewId == "${PREFIX}chat_user_name" && contains(page.window.bounds, it.node.bounds)
        }
        val title = titleCandidates.takeIf { candidates ->
            page.partialReason == null || candidates.all { it.node.classNameRead == FieldRead.COMPLETE }
        }?.singleOrNull { it.node.className?.substringAfterLast('.') == "TextView" }?.node
        val list = eligible.singleOrNull { it.node.viewId == PREFIX + LIST }?.node?.takeIf {
            (page.partialReason == null || it.classNameRead == FieldRead.COMPLETE) &&
                it.className == "androidx.recyclerview.widget.RecyclerView" &&
                contains(page.window.bounds, it.bounds)
        }
        val atLatest = list?.let {
            it.canScrollForward == false && (it.canScrollBackward == true || !it.scrollable)
        } == true
        val label = title?.takeIf {
            page.partialReason == null ||
                it.textRead == FieldRead.COMPLETE && it.contentDescriptionRead == FieldRead.COMPLETE
        }?.let {
            it.text?.trim()?.takeIf { text -> text.isNotBlank() } ?: it.contentDescription?.trim().orEmpty()
        }
        val atStart = list?.let { it.canScrollBackward == false || !it.scrollable } == true
        return ChatPageStructure(label, atLatest, atStart, page) { parse(page, all) }
    }

    fun parse(page: PageSnapshot): MessageObservation = parse(page, null)

    private fun parse(page: PageSnapshot, scanned: Scan?): MessageObservation {
        val observation = MessageObservationId(
            page.version, page.sampledStatus.connectionGeneration,
            page.sampledStatus.configurationGeneration, page.window.windowId,
            page.sampledStatus.windowRevision, page.capturedAtMillis
        )

        fun result(
            candidate: Boolean,
            status: ObservationStatus,
            bounds: ScreenBounds? = null,
            rows: List<MessageRow> = emptyList()
        ) = MessageObservation(observation, candidate, status, bounds, frozen(rows))
        if (page.window.packageName != "com.immomo.momo" || !page.window.isActive || !good(page.window.bounds))
            return result(false, ObservationStatus.NOT_CHAT)
        val all = scanned ?: scan(page)
        if (!all.complete) return result(false, ObservationStatus.TRUNCATED)
        val seen = all.entries.filter { it.node.visibleToUser && contains(page.window.bounds, it.node.bounds) }

        val listEvidence = all.entries.filter { it.id == LIST && it.node.visibleToUser }
        val lists = seen.filter { it.id == LIST && it.node.className == "androidx.recyclerview.widget.RecyclerView" }
        val candidate = chatCandidate(seen, listEvidence.isNotEmpty())
        if (!candidate) return result(false, ObservationStatus.NOT_CHAT)
        if (page.partialReason != null && listEvidence.any { it.node.classNameRead != FieldRead.COMPLETE })
            return result(true, ObservationStatus.TRUNCATED)
        if (lists.size != 1 || listEvidence.size != 1)
            return result(true, ObservationStatus.NO_UNIQUE_LIST)
        val list = lists.single().node
        // The list supplies the actual ordered row range. A missing or
        // truncated value in this range must not become a complete message,
        // alignment baseline or receipt. Text elsewhere is not consumed.
        if (page.partialReason != null && all.entries.any { entry ->
                entry.parents.any { it === list } &&
                    (entry.node.classNameRead != FieldRead.COMPLETE ||
                        visible(entry) && (entry.node.textRead != FieldRead.COMPLETE ||
                            entry.node.contentDescriptionRead != FieldRead.COMPLETE))
            }
        ) return result(true, ObservationStatus.TRUNCATED, list.bounds)
        val slots = list.children.withIndex().filter { it.value.visibleToUser }
        // Reuse the complete page scan. Only entries belonging to a visible list slot
        // can reach the positive message-structure gate.
        val bySlot = IdentityHashMap<NodeSnapshot, MutableList<Entry>>()
        for (entry in all.entries) {
            val listIndex = entry.parents.indexOfFirst { it === list }
            if (listIndex < 0) continue
            val parents = entry.parents.drop(listIndex + 1)
            val slot = parents.firstOrNull() ?: entry.node
            bySlot.getOrPut(slot) { ArrayList() }.add(Entry(entry.node, parents))
        }
        val ordered = slots.sortedWith(
            compareBy<IndexedValue<NodeSnapshot>> { it.value.bounds.top }
                .thenBy { it.value.bounds.bottom }
                .thenBy { it.index }
        )
        val rows = ArrayList<MessageRow>()
        var previous: ScreenBounds? = null
        for ((_, node) in ordered) {
            val parsed = parseRow(rows.size, node, bySlot[node].orEmpty(), list.bounds, previous)
                ?: continue
            rows += parsed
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
        entries: List<Entry>,
        list: ScreenBounds,
        previous: ScreenBounds?
    ): MessageRow? {
        // A resource ID alone is not a message. Admit only a payload in its
        // established message-root/content ancestry, including the existing
        // exact missing-ID OCR structure. Do not classify other list slots.
        fun rootPath(e: Entry): List<NodeSnapshot>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            return if (nearest < 0) null else e.parents.drop(nearest + 1)
        }

        fun layoutWrapper(n: NodeSnapshot) =
            resource(n).isEmpty() &&
                (cls(n, "LinearLayout") || cls(n, "RelativeLayout") || cls(n, "FrameLayout"))

        fun payloadPath(parents: List<NodeSnapshot>): Boolean =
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
                cls(e.node, "ImageView") && e.node.clickable && visible(e) &&
                contains(parents.single().bounds, e.node.bounds)
            if (!directImage && parents.none { resource(it) == CONTAINER }) return@mapNotNull null
            e to kind
        }
        val supplemental = if (formal.isEmpty() && mediaBodies.isEmpty()) entries.filter { e ->
            val chain = rootPath(e) ?: return@filter false
            val ids = chain.map(::resource)
            !e.node.clickable &&
                cls(e.node, "TextView") &&
                e.node.children.isEmpty() &&
                ids.size >= 3 &&
                ids[0] == CONTENT &&
                ids[1] in setOf("message_layout_leftcontainer", "message_layout_rightcontainer") &&
                ids[2] == CONTAINER &&
                chain.drop(2).all { it.children.size == 1 && !it.clickable && !it.editable } &&
                chain.drop(3).all(::layoutWrapper)
        }.singleOrNull() else null
        if (formal.isEmpty() && mediaBodies.isEmpty() && supplemental == null) return null

        val timestamp = entries
            .filter { it.id == "message_tv_timestamp" && visible(it) }
            .singleOrNull()
            ?.node
            ?.text
            ?.takeIf { it.length <= 80 }
        val payloads = formal + mediaBodies.map { it.first } + listOfNotNull(supplemental)
        val structure = payloads.joinToString(";") { entry ->
            entry.trail.joinToString("/") { resource(it) + ":" + it.className.orEmpty() }
        }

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
                it.visibleToUser &&
                contains(row.bounds, it.bounds)
        } ?: return unresolved()

        fun scoped(e: Entry): List<NodeSnapshot>? {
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
                            e.id.isEmpty() && !e.node.clickable && cls(e.node, "TextView") && e.node.children.isEmpty()
                        ))
            }
        // The page snapshot already owns the global traversal budget.
        // The local limit covers only positive payload, direction and native-text paths.
        val structuralEntries = listOf(body) + marks + textEntries
        val structuralNodes = Collections.newSetFromMap(IdentityHashMap<NodeSnapshot, Boolean>())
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

    internal fun digest(value: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
