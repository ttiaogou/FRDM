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
object MomoMessages {
    private const val PREFIX = "com.immomo.momo:id/"
    private const val ROOT = "message_root"
    private const val CONTAINER = "message_layout_messagecontainer"
    private const val LIST = "message_chat_recycler_view"
    private const val BODY = "message_tv_layouttextview"
    private val media = mapOf(
        MessageKind.IMAGE to setOf("msg_image", "message_image", "chat_image", "photo_content", "image_content", "message_gifview"),
        MessageKind.VOICE to setOf("msg_voice", "message_voice", "voice_wave", "audio_message"),
        MessageKind.VIDEO to setOf("msg_video", "message_video", "video_content")
    )
    private const val INCOMING_AVATAR = "message_iv_avatar_container"
    private const val OUTGOING_AVATAR = "message_layout_avatarcontainer"

    class Entry(
        val node: AccessibilityNodeInfo,
        val parents: List<AccessibilityNodeInfo>
    ) {
        val id get() = resource(node)
        val trail get() = parents + node
    }

    fun resource(n: AccessibilityNodeInfo): String =
        n.viewIdResourceName
            ?.takeIf { it.startsWith(PREFIX) }
            ?.removePrefix(PREFIX)
            ?.lowercase(Locale.ROOT)
            .orEmpty()

    fun cls(
        n: AccessibilityNodeInfo,
        name: String
    ) = n.className?.toString()?.substringAfterLast('.')?.equals(name, true) == true

    fun good(b: Rect) = b.left < b.right && b.top < b.bottom

    fun contains(
        a: Rect,
        b: Rect
    ) = good(a) &&
        good(b) &&
        b.left >= a.left &&
        b.top >= a.top &&
        b.right <= a.right &&
        b.bottom <= a.bottom

    fun visible(e: Entry) =
        e.node.isVisibleToUser &&
            good(e.node.bounds) &&
            e.trail.none { it.isPassword || it.isEditable }

    private fun <T> frozen(v: List<T>): List<T> = Collections.unmodifiableList(ArrayList(v))

    /** Nodes belong to this invocation only. Find page anchors directly; inspect only message rows. */
    @Suppress("DEPRECATION")
    class ChatRead(val root: AccessibilityNodeInfo) : AutoCloseable {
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

        fun find(id: String, scope: AccessibilityNodeInfo = root): List<Entry>? {
            try {
                val found = ArrayList<Entry>()
                for (node in matches(scope, id)) {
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
                    // An unavailable descendant must not discard its readable siblings.
                    try { visit(child, parents + node) } catch (_: RuntimeException) { }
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

    internal fun outgoingSendEvidence(root: AccessibilityNodeInfo, before: Int?): MessageParser.SendEvidence =
        ChatRead(root).use { read ->
            if (before == null) return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            val list = read.find(LIST)?.singleOrNull()?.node ?: return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            val count = list.collectionInfo?.rowCount ?: return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            if (count <= before) return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            val added = read.rows(list).filter { slot ->
                slot.collectionItemInfo?.rowIndex?.let { it in before until count } == true
            }.flatMap { slot ->
                read.find(OUTGOING_AVATAR, slot).orEmpty().mapNotNull { marker ->
                    if (marker.parents.any { resource(it) == CONTAINER }) null
                    else marker.parents.lastOrNull { resource(it) == ROOT }
                }
            }.distinct()
            val row = added.singleOrNull() ?: return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            // Only this outgoing row's explicit failure indicator can adjudicate its local result.
            val icons = read.find("iv_message_status", row) ?: return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            for (icon in icons) {
                if (icon.parents.lastOrNull { resource(it) == ROOT } != row) continue
                if (!icon.node.isClickable) continue
                val box = icon.parents.lastOrNull { resource(it) == "message_status_view" }
                    ?: return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
                if (!visible(icon)) return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
                val animations = read.find("iv_message_status_svga", row) ?: return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
                val animation = animations.any { box in it.parents && visible(it) }
                if (MessageParser.nativeSendFailed(icon.node, animation)) return@use MessageParser.SendEvidence(MessageParser.SendStatus.FAILED)
                return@use MessageParser.SendEvidence(MessageParser.SendStatus.UNKNOWN)
            }
            MessageParser.SendEvidence(MessageParser.SendStatus.SUCCESS, count)
        }

    internal fun parse(root: AccessibilityNodeInfo, after: Int? = null): MessageObservation {
        val observation = MessageObservationId(root.windowId, SystemClock.elapsedRealtime())
        fun result(status: ObservationStatus, listBounds: Rect? = null,
                   rows: List<MessageRow> = emptyList(), atLatest: Boolean? = null, rowCount: Int? = null) =
            MessageObservation(observation, status, listBounds, frozen(rows), atLatest, rowCount)
        return ChatRead(root).use { read ->
            val listEvidence = read.find(LIST) ?: return@use result(ObservationStatus.TRUNCATED)
            val lists = listEvidence.map { it.node }.distinct()
            if (lists.isEmpty()) return@use result(ObservationStatus.NOT_CHAT)
            val slots = lists.flatMap(read::rows).distinct()
            val listBounds = Rect(lists.first().bounds)
            lists.drop(1).forEach { listBounds.union(it.bounds) }
            val nativeCount = try {
                lists.singleOrNull()?.collectionInfo?.rowCount?.takeIf { it >= 0 }
            } catch (_: RuntimeException) { null }
            val positions = slots.map { slot ->
                slot to try { slot.collectionItemInfo?.rowIndex?.takeIf { it >= 0 } }
                catch (_: RuntimeException) { null }
            }
            // Use native collection order directly. Unpositioned children remain readable in native traversal order.
            // No geometry-derived order or scroll-action substitute can prove the latest reply range.
            val positioned = lists.size == 1 && positions.all { it.second != null } &&
                positions.map { it.second }.distinct().size == positions.size
            val ordered = if (positioned) positions.sortedBy { it.second } else positions
            val last = ordered.lastOrNull()?.second
            // Only the actual last collection child is needed to establish the latest end.
            // Missing positions of other readable children are not an extra reply prerequisite.
            val atLatest = when {
                nativeCount == null -> null
                nativeCount == 0 && slots.isEmpty() -> true
                last == null || last >= nativeCount -> null
                else -> last == nativeCount - 1
            }
            if (after != null && (nativeCount == null || nativeCount < after))
                return@use result(ObservationStatus.TRUNCATED)
            val selected = if (after == null) ordered else ordered.filter { (_, position) ->
                position != null && position in after until checkNotNull(nativeCount)
            }
            val rows = parseSlots(selected.asSequence().map { (slot, position) -> read.row(slot) to position })
            val status = when {
                after != null && selected.map { it.second }.distinct().size != checkNotNull(nativeCount) - after -> ObservationStatus.TRUNCATED
                rows.any { it.status == RowStatus.UNRESOLVED || it.status == RowStatus.UNKNOWN_DIRECTION } -> ObservationStatus.PARTIAL
                rows.any { it.status == RowStatus.OCR_REQUIRED } -> ObservationStatus.OCR_REQUIRED
                else -> ObservationStatus.COMPLETE
            }
            result(status, listBounds, rows, atLatest, nativeCount)
        }
    }

    /** Parse the supplied native slots, not a second copy of the visible conversation. */
    private fun parseSlots(
        ordered: Sequence<Pair<List<Entry>, Int?>>
    ): List<MessageRow> {
        val rows = ArrayList<MessageRow>()
        var previous: Rect? = null
        for ((local, position) in ordered) {
            val roots = local.filter { it.id == ROOT }.distinctBy { it.node }
            for (entry in (roots + local.filter { it.id == "message_tv_timestamp" && visible(it) }).distinctBy { it.node }.sortedBy { entry ->
                if (entry.id != ROOT) entry.node.bounds.top else local.firstOrNull {
                    it.id == CONTAINER && it.parents.lastOrNull { parent -> resource(parent) == ROOT } == entry.node
                }?.node?.bounds?.top ?: entry.node.bounds.top
            }) {
                if (entry.id == "message_tv_timestamp") {
                    val text = entry.node.text?.toString()?.let { Regex("""^\s*(\d{2}-\d{2} \d{2}:\d{2})(?:\s|$)""").find(it)?.groupValues?.get(1) } ?: continue
                    rows += MessageRow(entry.node.bounds, null, null, MessageDirection.TIME,
                        DirectionEvidence.AMBIGUOUS, MessageKind.TIME, RowStatus.CONFIRMED,
                        ContentQuality.VERIFIED, text, emptyList(), text, digest(text), digest(text), null,
                        structureConfirmed = false)
                    continue
                }
                val root = entry.node
                // The common one-root slot is already scoped by ChatRead.row.
                val scoped = if (roots.size == 1) local else local.filter { entry ->
                    entry.node == root || entry.parents.lastOrNull { resource(it) == ROOT } == root
                }
                val parsed = parseRow(root, scoped, previous,
                    position?.takeIf { roots.size == 1 })
                rows += parsed
                previous = root.bounds
            }
        }
        return rows
    }

    private fun parseRow(
        row: AccessibilityNodeInfo,
        entries: List<Entry>,
        previous: Rect?,
        nativeRowIndex: Int?
    ): MessageRow {
        fun rootPath(e: Entry): List<AccessibilityNodeInfo>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            return if (nearest < 0) null else e.parents.drop(nearest + 1)
        }

        val formal = entries.filter { it.id == BODY && rootPath(it) != null }
        val mediaBodies = entries.mapNotNull { e ->
            val kind = media.entries.firstOrNull { e.id in it.value }?.key ?: return@mapNotNull null
            if (rootPath(e) == null) null else e to kind
        }
        val supplemental = if (formal.isEmpty() && mediaBodies.isEmpty()) entries.filter { e ->
            val chain = rootPath(e) ?: return@filter false
            cls(e.node, "TextView") && !e.node.isClickable && !e.node.isEditable &&
                e.node.childCount == 0 && chain.any { resource(it) == CONTAINER }
        }.singleOrNull() else null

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
                    nativeRowIndex, row.bounds, bubble, avatar, direction, timestamp,
                    previous, structure
                ).joinToString("\u001f")
            )
            return MessageRow(
                row.bounds, bubble, avatar, direction, evidence, kind, status, quality,
                raw, frozen(tokens), projection, identity, digest(raw.orEmpty()), crop, projectionStatus,
                structureConfirmed = structureConfirmed
            )
        }

        val body = formal.firstOrNull() ?: mediaBodies.firstOrNull()?.first ?: supplemental
        fun scoped(e: Entry): List<AccessibilityNodeInfo>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            if (nearest < 0 || e.parents[nearest] != row) return null
            return e.parents.drop(nearest + 1)
        }
        val ancestors = body?.let(::scoped).orEmpty()
        // Geometry belongs to crop selection only, never to sender identity.
        val bubble = body?.let { body -> ancestors
            .map { it.bounds }
            .filter {
                contains(row.bounds, it) && contains(it, body.node.bounds)
            }.minByOrNull { it.right.toLong() - it.left } ?: body.node.bounds }
        val marks = entries.filter { e ->
            e.id in setOf(INCOMING_AVATAR, OUTGOING_AVATAR) &&
                scoped(e) != null &&
                e.parents.none { resource(it) == CONTAINER }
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
        val textCarriers = formal + listOfNotNull(supplemental)
        val textEvidence = entries.filter { e ->
            textCarriers.any { carrier ->
                e.node == carrier.node || (e.parents.any { it == carrier.node } &&
                    cls(e.node, "TextView") && !e.node.isClickable && !e.node.isEditable)
            }
        }.mapNotNull { e ->
            val value = e.node.text?.toString()?.takeIf { it.isNotBlank() }
                ?: e.node.contentDescription?.toString()?.takeIf { cls(e.node, "TextView") && !e.node.isClickable && it.isNotBlank() }
            value?.let { it to e.node.bounds }
        }.distinct()
        val native = textEvidence.map { it.first }.distinct().joinToString("\n").takeIf { it.isNotBlank() }
        if (native == null) {
            val crop = body?.node?.bounds?.takeUnless { it.isEmpty }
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
            val crop = body?.node?.bounds?.takeUnless { it.isEmpty }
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

    internal fun digest(value: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
