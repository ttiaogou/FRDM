package com.freedom.message.momo

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.message.api.*
import com.freedom.message.separation.ContentSeparation
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale

/** Momo-specific detached evidence only. No platform entry or retained observation state. */
internal object MomoMessages {
    private const val PREFIX = "com.immomo.momo:id/"
    private const val ROOT = "message_root"
    private const val CONTAINER = "message_layout_messagecontainer"
    private const val LIST = "message_chat_recycler_view"
    private const val GALLERY = "message_editor_gallery"
    private const val EDITOR = "message_ed_msgeditor"
    private const val BODY = "message_tv_layouttextview"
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

    /** Nodes belong to this invocation only. Find page anchors directly; inspect only message rows. */
    @Suppress("DEPRECATION")
    private class ChatRead(val root: AccessibilityNodeInfo) : AutoCloseable {
        private val owned = ArrayList<AccessibilityNodeInfo>()

        private fun sameWindow(node: AccessibilityNodeInfo) =
            node.packageName?.toString() == root.packageName?.toString() && node.windowId == root.windowId

        private fun own(node: AccessibilityNodeInfo) {
            if (node !== root) owned += node
        }

        private fun ancestry(node: AccessibilityNodeInfo, scope: AccessibilityNodeInfo): List<AccessibilityNodeInfo>? {
            if (!sameWindow(node)) return null
            val parents = ArrayList<AccessibilityNodeInfo>()
            var current = node
            while (current != scope) {
                val parent = current.parent ?: return null
                own(parent)
                if (!sameWindow(parent) || parents.any { it == parent }) return null
                parents += if (parent == scope) scope else parent
                current = parent
            }
            return parents.asReversed()
        }

        private fun matches(scope: AccessibilityNodeInfo, id: String): List<AccessibilityNodeInfo> {
            val matches = scope.findAccessibilityNodeInfosByViewId(PREFIX + id)
            matches.forEach(::own)
            return if (resource(scope) == id && matches.none { it == scope }) listOf(scope) + matches else matches
        }

        fun find(id: String): List<Entry>? {
            try {
                val found = ArrayList<Entry>()
                for (node in matches(root, id)) {
                    if (!node.isVisibleToUser) continue
                    val parents = ancestry(node, root) ?: continue
                    found += Entry(node, parents)
                }
                return found
            } catch (_: RuntimeException) { return null }
        }

        fun rows(list: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
            val rows = ArrayList<AccessibilityNodeInfo>()
            for (index in 0 until list.childCount) {
                val child = try { list.getChild(index) } catch (_: RuntimeException) { null } ?: continue
                own(child)
                if (sameWindow(child)) rows += child
            }
            return rows
        }

        fun row(row: AccessibilityNodeInfo): List<Entry> {
            val entries = ArrayList<Entry>()
            fun visit(node: AccessibilityNodeInfo, parents: List<AccessibilityNodeInfo>) {
                if (!sameWindow(node)) return
                entries += Entry(node, parents)
                for (index in 0 until node.childCount) {
                    val child = try { node.getChild(index) } catch (_: RuntimeException) { null } ?: continue
                    own(child)
                    visit(child, parents + node)
                }
            }
            try {
                if (resource(row) == ROOT) visit(row, emptyList())
                else {
                    for (node in matches(row, ROOT)) {
                        val parents = ancestry(node, row) ?: continue
                        if (parents.any { resource(it) == ROOT }) continue
                        visit(node, parents)
                    }
                    for (node in matches(row, "message_tv_timestamp")) {
                        if (entries.any { it.node == node }) continue
                        val parents = ancestry(node, row) ?: continue
                        entries += Entry(node, parents)
                    }
                }
            } catch (_: RuntimeException) { }
            return entries
        }

        override fun close() { owned.asReversed().forEach { it.recycle() } }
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

    /** Positive alternatives stop at the first complete route. Unknown anchors are not absence. */
    private fun chatCandidate(read: ChatRead, bounds: Rect, titles: List<Entry>, lists: List<Entry>): Boolean? {
        var unknown = false
        fun has(id: String, predicate: (Entry) -> Boolean = { true }): Boolean {
            val entries = read.find(id)
            if (entries == null) {
                unknown = true
                return false
            }
            return entries.any { contains(bounds, it.node.bounds) && predicate(it) }
        }
        val editor by lazy { has(EDITOR) }
        if (titles.any { contains(bounds, it.node.bounds) } && editor) return true
        if (lists.isNotEmpty() && (has("chat_toolbar_avatar") || has(GALLERY))) return true
        if (has("paper_single_chat_bottom_container") &&
            has("message_layout_editor_text") { e -> e.parents.any { resource(it) == GALLERY } } &&
            (editor || has("message_btn_openemotes"))) return true
        return if (unknown) null else false
    }

    /** Only native outgoing row identities, scoped to the current message list.
     * A missing unique ID is unknown, not an empty baseline. */
    private fun outgoingIdentity(entry: Entry): String? {
        val row = entry.parents.lastOrNull { resource(it) == ROOT } ?: return null
        if (entry.parents.none { resource(it) == LIST } ||
            entry.parents.any { resource(it) == CONTAINER }) return null
        return if (android.os.Build.VERSION.SDK_INT >= 33)
            row.uniqueId?.takeIf { it.isNotBlank() } else null
    }

    fun outgoingNodeIds(root: AccessibilityNodeInfo): Set<String>? =
        ChatRead(root).use { read ->
            val markers = read.find(OUTGOING_AVATAR) ?: return@use null
            val ids = LinkedHashSet<String>()
            for (marker in markers) {
                val id = outgoingIdentity(marker) ?: return@use null
                ids += id
            }
            ids
        }

    fun newOutgoingSendFailed(root: AccessibilityNodeInfo, before: Set<String>): Boolean =
        ChatRead(root).use { read ->
            val markers = read.find(OUTGOING_AVATAR) ?: return@use false
            val icons = read.find("iv_message_status") ?: return@use false
            val animations = read.find("iv_message_status_svga") ?: return@use false
            for (marker in markers) {
                val id = outgoingIdentity(marker) ?: continue
                if (id in before) continue
                val row = marker.parents.lastOrNull { resource(it) == ROOT } ?: continue
                for (icon in icons) {
                    if (icon.parents.lastOrNull { resource(it) == ROOT } != row) continue
                    val box = icon.parents.lastOrNull() ?: continue
                    if (resource(box) != "message_status_view" || box.childCount != 2 ||
                        !visible(icon) || !cls(icon.node, "ImageView")) continue
                    val animation = animations.any {
                        it.parents.lastOrNull() == box && visible(it) &&
                            cls(it.node, "ImageView") && !it.node.isClickable
                    }
                    if (MessageParser.nativeSendFailed(icon.node, animation)) return@use true
                }
            }
            false
        }

    fun newOutgoingNodeId(root: AccessibilityNodeInfo, before: Set<String>): String? =
        ChatRead(root).use { read ->
            val markers = read.find(OUTGOING_AVATAR) ?: return@use null
            for (marker in markers) {
                val id = outgoingIdentity(marker) ?: continue
                if (id !in before) return@use id
            }
            null
        }

    fun chatPageStructure(root: AccessibilityNodeInfo): ChatPageStructure? {
        val bounds = activeChatBounds(root) ?: return null
        return ChatRead(root).use { read ->
            val titles = read.find("chat_user_name") ?: return@use null
            val lists = read.find(LIST) ?: return@use null
            if (chatCandidate(read, bounds, titles, lists) != true) return@use null
            val title = titles.filter { visible(it) && contains(bounds, it.node.bounds) }
                .singleOrNull { cls(it.node, "TextView") }?.node
            val list = lists.filter(::visible).singleOrNull()?.node
            val atLatest = list?.let { !it.canScrollForward && (it.canScrollBackward || !it.isScrollable) } == true
            val label = title?.let {
                it.text?.toString()?.trim()?.takeIf { text -> text.isNotBlank() }
                    ?: it.contentDescription?.toString()?.trim().orEmpty()
            }
            ChatPageStructure(label, atLatest)
        }
    }

    private val AccessibilityNodeInfo.canScrollForward: Boolean
        get() = actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
    private val AccessibilityNodeInfo.canScrollBackward: Boolean
        get() = actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }

    fun parse(root: AccessibilityNodeInfo): MessageObservation {
        val observation = MessageObservationId(root.windowId, SystemClock.elapsedRealtime())
        fun result(candidate: Boolean, status: ObservationStatus, listBounds: Rect? = null,
                   rows: List<MessageRow> = emptyList()) =
            MessageObservation(observation, candidate, status, listBounds, frozen(rows))
        return ChatRead(root).use { read ->
            val listEvidence = read.find(LIST) ?: return@use result(false, ObservationStatus.TRUNCATED)
            val lists = listEvidence.map { it.node }.distinct()
            if (lists.isEmpty()) return@use result(false, ObservationStatus.NOT_CHAT)
            val slots = lists.flatMap(read::rows).distinct()
            val listBounds = Rect(lists.first().bounds)
            lists.drop(1).forEach { listBounds.union(it.bounds) }
            val ordered = slots.withIndex().sortedWith(compareBy<IndexedValue<AccessibilityNodeInfo>> { it.value.bounds.top }
                .thenBy { it.value.bounds.bottom }.thenBy { it.index })
            val rows = ArrayList<MessageRow>()
            var previous: Rect? = null
            for ((_, node) in ordered) {
                val local = read.row(node)
                val roots = local.filter { it.id == ROOT }.distinctBy { it.node }
                    .sortedWith(compareBy<Entry> { it.node.bounds.top }.thenBy { it.node.bounds.bottom })
                for (rootEntry in roots) {
                    val root = rootEntry.node
                    val scoped = local.filter { entry ->
                        entry.node == root || entry.parents.lastOrNull { resource(it) == ROOT } == root ||
                            roots.size == 1 && entry.id == "message_tv_timestamp"
                    }
                    val parsed = parseRow(rows.size, root, scoped, previous) ?: continue
                    rows += parsed
                    previous = root.bounds
                }
            }
            val status = when {
                rows.any { it.status == RowStatus.UNRESOLVED || it.status == RowStatus.UNKNOWN_DIRECTION } -> ObservationStatus.PARTIAL
                rows.any { it.status == RowStatus.OCR_REQUIRED } -> ObservationStatus.OCR_REQUIRED
                else -> ObservationStatus.COMPLETE
            }
            result(true, status, listBounds, rows)
        }
    }

    private fun parseRow(
        index: Int,
        row: AccessibilityNodeInfo,
        entries: List<Entry>,
        previous: Rect?
    ): MessageRow? {
        fun rootPath(e: Entry): List<AccessibilityNodeInfo>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            return if (nearest < 0) null else e.parents.drop(nearest + 1)
        }

        val formal = entries.filter { it.id == BODY && rootPath(it) != null }
        val mediaBodies = entries.mapNotNull { e ->
            if (rootPath(e) == null) return@mapNotNull null
            val kind = media.entries.firstOrNull { e.id in it.value }?.key ?: return@mapNotNull null
            e to kind
        }
        val supplemental = if (formal.isEmpty() && mediaBodies.isEmpty()) entries.filter { e ->
            val chain = rootPath(e) ?: return@filter false
            cls(e.node, "TextView") && !e.node.isClickable && !e.node.isEditable &&
                e.node.childCount == 0 && chain.any { resource(it) == CONTAINER }
        }.singleOrNull() else null
        val messageRoot = entries.firstOrNull { it.id == ROOT } ?: return null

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
            structureConfirmed: Boolean = true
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

        val body = formal.firstOrNull() ?: mediaBodies.firstOrNull()?.first ?: supplemental
        val root = body?.parents?.lastOrNull { resource(it) == ROOT } ?: messageRoot.node
        fun scoped(e: Entry): List<AccessibilityNodeInfo>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            if (nearest < 0 || e.parents[nearest] != root) return null
            return e.parents.drop(nearest + 1)
        }
        val ancestors = body?.let(::scoped).orEmpty()
        // Geometry belongs to crop selection only, never to sender identity.
        val bubble = body?.let { body -> ancestors
            .map { it.bounds }
            .filter {
                contains(root.bounds, it) && contains(it, body.node.bounds)
            }.minByOrNull { it.right.toLong() - it.left } ?: body.node.bounds }
        val marks = entries.filter { e ->
            scoped(e) != null &&
                e.id in setOf(INCOMING_AVATAR, OUTGOING_AVATAR) &&
                e.parents.none { resource(it) == CONTAINER }
        }
        val textEntries = entries.filter { e ->
            (formal + listOfNotNull(supplemental)).any { carrier ->
                e.node == carrier.node || (e.parents.any { it == carrier.node } &&
                    cls(e.node, "TextView") && !e.node.isClickable && !e.node.isEditable)
            }
        }
        val marker = marks.firstOrNull()?.takeIf { first -> marks.all { it.id == first.id } }
        val avatar = marker?.node?.bounds
        val direction = when (marker?.id) {
            INCOMING_AVATAR -> MessageDirection.INCOMING
            OUTGOING_AVATAR -> MessageDirection.OUTGOING
            else -> MessageDirection.UNKNOWN
        }
        val evidence = if (marker == null) DirectionEvidence.AMBIGUOUS else DirectionEvidence.SAME_ROOT_AVATAR
        val success = if (direction == MessageDirection.UNKNOWN) RowStatus.UNKNOWN_DIRECTION else RowStatus.CONFIRMED
        mediaBodies.map { it.second }.distinct().singleOrNull()?.takeIf { formal.isEmpty() && supplemental == null }?.let { kind ->
            return build(kind, success, ContentQuality.NOT_TEXT, direction, evidence, bubble, avatar)
        }
        val textEvidence = textEntries.mapNotNull { e ->
            val value = e.node.text?.toString()?.takeIf { it.isNotBlank() }
                ?: e.node.contentDescription?.toString()?.takeIf { cls(e.node, "TextView") && !e.node.isClickable && it.isNotBlank() }
            value?.let { it to e.node.bounds }
        }.distinct()
        val native = textEvidence.map { it.first }.distinct().singleOrNull()
        if (native == null) {
            val crop = if (textEvidence.size > 1) Rect(textEvidence.first().second).also { area ->
                textEvidence.drop(1).forEach { area.union(it.second) }
            }.takeIf { contains(root.bounds, it) }
                else body?.let { cropRegion(it.node.bounds, root.bounds, bubble ?: it.node.bounds) }
            return build(
                MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                if (textEvidence.size > 1) ContentQuality.AMBIGUOUS else ContentQuality.UNEXPOSED,
                direction, evidence, bubble, avatar, crop = crop, structureConfirmed = true
            )
        }
        val tokens = ContentSeparation.tokenize(native)
        val projection = ContentSeparation.textOf(tokens).takeIf { it.isNotBlank() }
        val emojiOnly = tokens.any { it.kind == TokenKind.EMOJI } &&
            tokens.filter { it.value.isNotBlank() }.all { it.kind == TokenKind.EMOJI }
        if (projection == null && !emojiOnly) {
            val crop = body?.let { cropRegion(it.node.bounds, root.bounds, bubble ?: it.node.bounds) }
            return build(
                MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                ContentQuality.AMBIGUOUS, direction, evidence, bubble, avatar, native, tokens, crop = crop,
                structureConfirmed = true
            )
        }
        val kind = if (emojiOnly) MessageKind.EMOJI else MessageKind.TEXT
        return build(
            kind, success, if (emojiOnly) ContentQuality.NOT_TEXT else ContentQuality.VERIFIED,
            direction, evidence, bubble, avatar, native, tokens,
            projection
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
