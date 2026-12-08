package com.freedom.message.momo

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.message.api.*
import com.freedom.runtime.api.PageSnapshot
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.regex.Pattern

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
    private val ignored = setOf("message_tv_timestamp", "message_tv_noticemessage", "tv_show", "rd_tv_show",
        "tv_tips", "tv_desc", "tv_loading_tips")
    private val outgoing = setOf("msg_right", "message_right", "right_message", "send_msg", "sent_msg",
        "outgoing", "sender", "mine", "self", "message_layout_leftcontainer")
    private val incoming = setOf("msg_left", "message_left", "left_message", "receive_msg", "received_msg",
        "incoming", "receiver", "other", "message_layout_rightcontainer")
    private val media = mapOf(
        MessageKind.IMAGE to setOf("msg_image", "message_image", "chat_image", "photo_content", "image_content", "message_gifview"),
        MessageKind.VOICE to setOf("msg_voice", "message_voice", "voice_wave", "audio_message"),
        MessageKind.VIDEO to setOf("msg_video", "message_video", "video_content"),
        MessageKind.CARD to setOf("msg_card", "message_card", "share_card", "link_card", "profile_card"),
        MessageKind.DYNAMIC to setOf("card_view", "dynamic", "feed", "publish_dynamic"),
        MessageKind.INTERACTIVE to setOf("cardcontainer", "game_content")
    )
    private val cardLike = media.getValue(MessageKind.CARD) + media.getValue(MessageKind.DYNAMIC) +
        media.getValue(MessageKind.INTERACTIVE) + setOf("message_btn_ai_chat", "message_btn_game_together",
        "message_btn_gift_or_loc", "message_btn_gotoaudio", "message_btn_openemotes",
        "message_btn_selectpic", "message_open_emotes_view")
    private val uiLabels = setOf("是否关注对方", "关注后可以订阅对方动态", "通过随机匹配向你打招呼",
        "来自在线推荐", "关注", "已关注", "取消关注", "发送", "语音", "图片", "更多", "表情",
        "拍摄", "按住说话", "通过敲敲向你打招呼")
    private val uiSeparators = Regex("[\\s\\p{Punct}，。！？、：；（）【】《》“”‘’·…]+")
    private val clock = Regex("^(?:[01]?\\d|2[0-3]):[0-5]\\d$")
    private val date = Regex("^(?:今天|昨天|前天|星期[一二三四五六日天]|周[一二三四五六日天]|\\d{1,2}月\\d{1,2}日|\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2})$")
    private val graphemes = Pattern.compile("\\X")

    private class Entry(val node: NodeSnapshot, val parents: List<NodeSnapshot>) {
        val id get() = resource(node)
        val trail get() = parents + node
    }
    private class Scan(val entries: List<Entry>, val complete: Boolean)
    private fun resource(n: NodeSnapshot): String =
        n.viewId?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.lowercase(Locale.ROOT).orEmpty()
    private fun cls(n: NodeSnapshot, name: String) =
        n.className?.substringAfterLast('.')?.equals(name, true) == true
    private fun good(b: ScreenBounds) = b.left < b.right && b.top < b.bottom
    private fun contains(a: ScreenBounds, b: ScreenBounds) = good(a) && good(b) &&
        b.left >= a.left && b.top >= a.top && b.right <= a.right && b.bottom <= a.bottom
    private fun overlaps(a: ScreenBounds, b: ScreenBounds) = good(a) && good(b) &&
        a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
    private fun visible(e: Entry) = e.node.visibleToUser && good(e.node.bounds) &&
        e.trail.none { it.password || it.editable }
    private fun <T> frozen(v: List<T>): List<T> = Collections.unmodifiableList(ArrayList(v))

    private fun scan(root: NodeSnapshot, limit: Int): Scan {
        val output = ArrayList<Entry>()
        var complete = true
        fun visit(node: NodeSnapshot, parents: List<NodeSnapshot>) {
            if (output.size >= limit || parents.size >= 32) { complete = false; return }
            output += Entry(node, parents)
            if (node.truncated) complete = false
            for (child in node.children) {
                if (output.size >= limit) { complete = false; break }
                visit(child, parents + node)
            }
        }
        visit(root, emptyList())
        return Scan(output, complete)
    }

    fun parse(page: PageSnapshot): MessageObservation {
        val observation = MessageObservationId(page.generation.value, page.version, page.connectionGeneration,
            page.configurationGeneration, page.window.windowId, page.windowRevision, page.capturedAtMillis)
        fun result(candidate: Boolean, status: ObservationStatus, bounds: ScreenBounds? = null,
                   rows: List<MessageRow> = emptyList()) =
            MessageObservation(observation, candidate, status, bounds, frozen(rows))
        if (page.window.packageName != "com.immomo.momo" || !page.window.isActive || !good(page.window.bounds))
            return result(false, ObservationStatus.NOT_CHAT)
        val all = scan(page.nodes, 512)
        if (!all.complete || page.partialReason != null) return result(false, ObservationStatus.TRUNCATED)
        val seen = all.entries.filter { it.node.visibleToUser && contains(page.window.bounds, it.node.bounds) }
        fun has(id: String) = seen.any { it.id == id }
        val listEvidence = all.entries.filter { it.id == LIST && it.node.visibleToUser }
        val lists = seen.filter { it.id == LIST && it.node.className == "androidx.recyclerview.widget.RecyclerView" }
        val anyList = listEvidence.isNotEmpty()
        val bottomEditor = has("paper_single_chat_bottom_container") && seen.any {
            it.id == "message_layout_editor_text" && it.parents.any { n -> resource(n) == GALLERY }
        } && (has(EDITOR) || has("message_btn_openemotes"))
        val candidate = (has("chat_user_name") && has(EDITOR)) ||
            (has("chat_toolbar_avatar") && anyList) || (anyList && has(GALLERY)) || bottomEditor
        if (!candidate) return result(false, ObservationStatus.NOT_CHAT)
        if (lists.size != 1 || listEvidence.size != 1)
            return result(true, ObservationStatus.NO_UNIQUE_LIST)
        val list = lists.single().node
        val slots = list.children.withIndex().filter { it.value.visibleToUser }
        if (slots.size > 48) return result(true, ObservationStatus.TRUNCATED, list.bounds)
        val ordered = slots.sortedWith(compareBy<IndexedValue<NodeSnapshot>> { it.value.bounds.top }
            .thenBy { it.value.bounds.bottom }.thenBy { it.index })
        val rows = ArrayList<MessageRow>()
        var previous: ScreenBounds? = null
        var ocrCount = 0
        for ((index, node) in ordered) {
            val row = parseRow(index, node, list.bounds, previous, ocrCount < 20)
            rows += row
            if (row.ocrRegion != null) ocrCount++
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

    private fun parseRow(index: Int, row: NodeSnapshot, list: ScreenBounds, previous: ScreenBounds?,
                         allowOcr: Boolean): MessageRow {
        val scanned = scan(row, 64)
        val entries = scanned.entries
        val timestamp = entries.filter { it.id == "message_tv_timestamp" && visible(it) }
            .singleOrNull()?.node?.text?.takeIf { it.length <= 80 }
        val structure = entries.joinToString(";") { it.parents.size.toString() + ":" + it.id + ":" + it.node.className.orEmpty() }
        fun build(kind: MessageKind, status: RowStatus, quality: ContentQuality,
                  direction: MessageDirection = MessageDirection.UNKNOWN,
                  evidence: DirectionEvidence = DirectionEvidence.AMBIGUOUS,
                  bubble: ScreenBounds? = null, avatar: ScreenBounds? = null, raw: String? = null,
                  tokens: List<MessageToken> = emptyList(), projection: String? = null,
                  crop: ScreenBounds? = null): MessageRow {
            // Text and following rows are excluded from the visual identity. Geometry is provisional.
            val identity = digest(listOf(index, row.bounds, bubble, avatar, direction, timestamp,
                previous, structure).joinToString("\u001f"))
            return MessageRow(index, row.bounds, bubble, avatar, direction, evidence, kind, status, quality,
                raw, frozen(tokens), projection, timestamp, identity, digest(raw.orEmpty()), crop)
        }
        fun unresolved() = build(MessageKind.UNKNOWN, RowStatus.UNRESOLVED, ContentQuality.AMBIGUOUS)
        if (!scanned.complete || !contains(list, row.bounds)) return unresolved()
        val roots = entries.filter { it.id == ROOT }
        val hasBodyAnchor = entries.any { it.id in bodies || it.id == CONTENT || it.id == CONTAINER }
        val notice = entries.filter { it.id == "message_tv_noticemessage" && visible(it) }
        if (roots.isEmpty() && !hasBodyAnchor) {
            if (notice.size == 1) return build(MessageKind.SYSTEM, RowStatus.CONFIRMED, ContentQuality.NOT_TEXT,
                raw = notice.single().node.text)
            if (notice.size > 1) return unresolved()
            val labels = entries.filter { visible(it) && it.node.children.isEmpty() &&
                !it.node.text.isNullOrBlank() }
            if (labels.isNotEmpty() && labels.all { it.id in ignored || auxiliary(it.node.text.orEmpty()) })
                return build(MessageKind.UNKNOWN, RowStatus.AUXILIARY, ContentQuality.NOT_TEXT)
            return unresolved()
        }
        val root = roots.singleOrNull()?.node?.takeIf { cls(it, "RelativeLayout") &&
            it.visibleToUser && contains(row.bounds, it.bounds) } ?: return unresolved()
        fun scoped(e: Entry): List<NodeSnapshot>? {
            val nearest = e.parents.indexOfLast { resource(it) == ROOT }
            if (nearest < 0 || e.parents[nearest] !== root) return null
            return e.parents.drop(nearest + 1)
        }
        fun bodyBranch(e: Entry): List<NodeSnapshot>? {
            val parents = scoped(e) ?: return null
            val ids = parents.map(::resource)
            if (CONTENT !in ids || ids.any { it in ignored } ||
                !visible(e) || !contains(root.bounds, e.node.bounds)) return null
            return parents
        }
        val formal = entries.filter { e ->
            e.id in bodies && bodyBranch(e)?.none { resource(it) in cardLike || resource(it) in bodies } == true
        }
        val mediaBodies = entries.mapNotNull { e ->
            val parents = bodyBranch(e) ?: return@mapNotNull null
            val ids = parents.map(::resource)
            if (ids.indexOf(CONTAINER) <= ids.indexOf(CONTENT) || ids.any { it in cardLike })
                return@mapNotNull null
            val kind = media.entries.singleOrNull { e.id in it.value }?.key ?: return@mapNotNull null
            e to kind
        }
        if (notice.isNotEmpty() && (formal.isNotEmpty() || mediaBodies.isNotEmpty())) return unresolved()
        if (notice.size == 1) return build(MessageKind.SYSTEM, RowStatus.CONFIRMED, ContentQuality.NOT_TEXT,
            raw = notice.single().node.text)
        if (notice.size > 1 || formal.size + mediaBodies.size > 1) return unresolved()
        // Missing-ID OCR fallback: exactly one leaf at the end of the established payload chain.
        // A nonformal label is never admitted as native conversation text.
        val supplemental = if (formal.isEmpty() && mediaBodies.isEmpty()) entries.filter { e ->
            val chain = bodyBranch(e) ?: return@filter false
            val ids = chain.map(::resource)
            !e.node.clickable && cls(e.node, "TextView") && e.node.children.isEmpty() &&
                e.id !in ignored && e.id !in bodies && ids.size >= 3 &&
                ids[0] == CONTENT && ids[1] in setOf("message_layout_leftcontainer", "message_layout_rightcontainer") &&
                ids[2] == CONTAINER && chain.drop(2).all { it.children.size == 1 && !it.clickable && !it.editable } &&
                chain.drop(3).all { resource(it).isEmpty() &&
                    (cls(it, "LinearLayout") || cls(it, "RelativeLayout") || cls(it, "FrameLayout")) }
        }.singleOrNull() else null
        val body = formal.singleOrNull() ?: mediaBodies.singleOrNull()?.first ?: supplemental ?: return unresolved()
        val ancestors = bodyBranch(body) ?: return unresolved()
        val bubble = ancestors.map { it.bounds }.filter {
            contains(root.bounds, it) && contains(it, body.node.bounds) && reliableBubble(it, list)
        }.minByOrNull { it.right.toLong() - it.left }
            ?: body.node.bounds.takeIf { reliableBubble(it, list) }
        val marks = entries.filter { e ->
            scoped(e) != null && e.id in setOf("message_iv_avatar_container", "message_layout_avatarcontainer") &&
                cls(e.node, "RelativeLayout")
        }
        val avatar = marks.singleOrNull()?.takeIf { visible(it) && contains(root.bounds, it.node.bounds) }?.node?.bounds
            ?: entries.filter { e -> scoped(e) != null && visible(e) && contains(root.bounds, e.node.bounds) &&
                cls(e.node, "ImageView") && e.id.contains("avatar") &&
                e.parents.none { resource(it) == CONTAINER } }.singleOrNull()?.node?.bounds
        val (direction, evidence) = direction(body, root, marks, bubble, avatar, list)
        val success = if (direction == MessageDirection.UNKNOWN) RowStatus.UNKNOWN_DIRECTION else RowStatus.CONFIRMED
        mediaBodies.singleOrNull()?.let { (entry, kind) ->
            val nestedKinds = entries.filter { candidate ->
                visible(candidate) && entry.node in candidate.parents && contains(entry.node.bounds, candidate.node.bounds)
            }.mapNotNull { candidate ->
                listOf(MessageKind.DYNAMIC, MessageKind.INTERACTIVE).singleOrNull { candidate.id in media.getValue(it) }
            }.distinct()
            val classifications = (nestedKinds + listOf(kind).filter { it == MessageKind.DYNAMIC || it == MessageKind.INTERACTIVE }).distinct()
            if (classifications.size > 1) return unresolved()
            return build(if (kind == MessageKind.CARD) classifications.singleOrNull() ?: kind else kind,
                success, ContentQuality.NOT_TEXT, direction, evidence, bubble, avatar)
        }
        if (supplemental != null && evidence != DirectionEvidence.SAME_ROOT_AVATAR) return unresolved()
        // Read the formal container or its proven noninteractive descendant, never a sibling label.
        val textEvidence = if (supplemental != null) emptyList() else entries.filter { e ->
            (e.node === body.node || body.node in e.parents) &&
                bodyBranch(e)?.none { resource(it) in cardLike } == true && e.id !in ignored &&
                (e.node === body.node || (!e.node.clickable && cls(e.node, "TextView") && e.node.children.isEmpty()))
        }.mapNotNull { e ->
            val value = e.node.text?.takeIf { it.isNotBlank() }
                ?: e.node.contentDescription?.takeIf { cls(e.node, "TextView") && !e.node.clickable && it.isNotBlank() }
            value?.let { it to e.node.bounds }
        }.distinct()
        val native = textEvidence.singleOrNull()?.first
        if (native == null) {
            val crop = if (allowOcr && direction != MessageDirection.UNKNOWN && bubble != null)
                cropRegion(body.node.bounds, root.bounds, bubble) else null
            return build(MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                if (textEvidence.size > 1) ContentQuality.AMBIGUOUS else ContentQuality.UNEXPOSED,
                direction, evidence, bubble, avatar, crop = crop)
        }
        if (native.length > 4000) return unresolved()
        val tokens = tokenize(native)
        if (tokens.isEmpty() || tokens.any { it.kind == TokenKind.PLACEHOLDER }) {
            val crop = if (allowOcr && direction != MessageDirection.UNKNOWN && bubble != null)
                cropRegion(body.node.bounds, root.bounds, bubble) else null
            return build(MessageKind.UNKNOWN, if (crop != null) RowStatus.OCR_REQUIRED else RowStatus.UNRESOLVED,
                ContentQuality.AMBIGUOUS, direction, evidence, bubble, avatar, native, tokens, crop = crop)
        }
        val projection = tokens.filter { it.kind == TokenKind.TEXT }.joinToString("") { it.value }
        val kind = if (projection.isBlank() && tokens.any { it.kind == TokenKind.EMOJI }) MessageKind.EMOJI else MessageKind.TEXT
        return build(kind, success, ContentQuality.VERIFIED, direction, evidence, bubble, avatar, native, tokens,
            projection.takeIf { kind == MessageKind.TEXT && direction != MessageDirection.UNKNOWN && it.isNotBlank() })
    }

    private fun reliableBubble(b: ScreenBounds, list: ScreenBounds): Boolean {
        if (!contains(list, b)) return false
        val ratio = (b.right.toLong() - b.left).toDouble() / (list.right.toLong() - list.left)
        return ratio >= 0.035 && ratio < 0.90
    }
    private fun center(b: ScreenBounds, list: ScreenBounds): Double =
        ((b.left.toLong() + b.right) / 2.0 - list.left) / (list.right.toLong() - list.left)
    private fun direction(body: Entry, root: NodeSnapshot, marks: List<Entry>, bubble: ScreenBounds?,
                          avatar: ScreenBounds?, list: ScreenBounds): Pair<MessageDirection, DirectionEvidence> {
        val unknown = MessageDirection.UNKNOWN to DirectionEvidence.AMBIGUOUS
        val scoped = body.trail.dropWhile { it !== root }.map(::resource)
        val out = scoped.any { name -> outgoing.any { name.contains(it) } }
        val inc = scoped.any { name -> incoming.any { name.contains(it) } }
        if (out && inc || marks.size > 1) return unknown
        val ancestor = when { out -> MessageDirection.OUTGOING; inc -> MessageDirection.INCOMING; else -> null }
        if (marks.size == 1) {
            val mark = if (marks.single().id == "message_iv_avatar_container") MessageDirection.INCOMING
                else MessageDirection.OUTGOING
            if (ancestor != null && ancestor != mark) return unknown
            return mark to DirectionEvidence.SAME_ROOT_AVATAR
        }
        if (ancestor != null) return ancestor to DirectionEvidence.ANCESTOR
        if (bubble == null || !reliableBubble(bubble, list)) return unknown
        val ratio = center(bubble, list)
        val geometric = when {
            ratio <= 0.43 -> MessageDirection.INCOMING
            ratio >= 0.57 -> MessageDirection.OUTGOING
            else -> MessageDirection.UNKNOWN
        }
        if (avatar == null) return if (geometric == MessageDirection.UNKNOWN) unknown else geometric to DirectionEvidence.BUBBLE
        if (!contains(list, avatar)) return unknown
        val a = center(avatar, list)
        val ad = when { a < 0.5 -> MessageDirection.INCOMING; a > 0.5 -> MessageDirection.OUTGOING
            else -> MessageDirection.UNKNOWN }
        return if (ad != MessageDirection.UNKNOWN && (geometric == MessageDirection.UNKNOWN || geometric == ad))
            ad to DirectionEvidence.BUBBLE_AND_AVATAR else unknown
    }

    private fun auxiliary(value: String): Boolean {
        val normalized = uiSeparators.replace(value.trim().lowercase(Locale.ROOT), "")
        return normalized in uiLabels || clock.matches(value.trim()) || date.matches(value.trim())
    }
    private fun cropRegion(body: ScreenBounds, root: ScreenBounds, bubble: ScreenBounds): ScreenBounds? {
        if (!contains(root, body) || !contains(bubble, body)) return null
        val crop = ScreenBounds(
            maxOf(root.left.toLong(), bubble.left.toLong(), body.left.toLong() - 8).toInt(),
            maxOf(root.top.toLong(), bubble.top.toLong(), body.top.toLong() - 8).toInt(),
            minOf(root.right.toLong(), bubble.right.toLong(), body.right.toLong() + 8).toInt(),
            minOf(root.bottom.toLong(), bubble.bottom.toLong(), body.bottom.toLong() + 8).toInt())
        return crop.takeIf { it.right.toLong() - it.left >= 8 && it.bottom.toLong() - it.top >= 8 }
    }
    internal fun tokenize(value: String): List<MessageToken> {
        val matcher = graphemes.matcher(value)
        val tokens = ArrayList<MessageToken>()
        while (matcher.find()) {
            val cluster = matcher.group()
            val cps = cluster.codePoints().toArray()
            val pictograph = cps.any { it in 0x1F000..0x1FAFF || it in 0x2600..0x27BF || it in 0x2300..0x23FF }
            val keycap = cps.lastOrNull() == 0x20E3 && cps.firstOrNull()?.let {
                it in 0x30..0x39 || it == 0x23 || it == 0x2A } == true
            val uncertain = cps.any { it == 0xFFFD || it == 0xFFFC || it in 0xD800..0xDFFF ||
                Character.getType(it) == Character.PRIVATE_USE.toInt() }
            val kind = when {
                uncertain -> TokenKind.PLACEHOLDER
                keycap || pictograph -> TokenKind.EMOJI
                cps.any { it == 0x20E3 || it == 0x200D || it == 0xFE0F } -> TokenKind.PLACEHOLDER
                else -> TokenKind.TEXT
            }
            tokens += MessageToken(kind, cluster)
        }
        return tokens.takeIf { it.joinToString("") { t -> t.value } == value }.orEmpty()
    }
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
