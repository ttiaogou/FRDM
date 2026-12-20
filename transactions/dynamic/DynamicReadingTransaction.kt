package com.freedom.transactions.dynamic

import com.freedom.transactions.page.usable
import com.freedom.transactions.page.walkNodes
import com.freedom.transactions.page.overlappingControls
import com.freedom.transactions.page.interactionControl
import java.util.Collections
import java.util.IdentityHashMap
import com.freedom.transactions.page.NodeUnavailable
import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.protectedText
import com.freedom.transactions.page.MOMO
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.valid
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.id
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.HorizontalPagingDirection
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.*
import com.freedom.reading.ContentRichness
import com.freedom.reading.ImageDirection
import com.freedom.reading.Richness
import com.freedom.reading.ReadingContent
import com.freedom.reading.ReadingPolicy
import com.freedom.transactions.screenshot.captureNative
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import kotlin.random.Random

/** Native home-list geometry shared by the actual swipe and detail-entry consumers. */
private fun homeList(page: AccessibilityNodeInfo, owned: MutableSet<AccessibilityNodeInfo>): Triple<AccessibilityNodeInfo, Rect, List<Rect>>? {
    val window = activeBounds(page) ?: return null
    fun find(id: String, scope: AccessibilityNodeInfo = page): List<AccessibilityNodeInfo> =
        scope.findAccessibilityNodeInfosByViewId("$MOMO:id/$id").also { owned.addAll(it) }.filter {
            it.packageName?.toString() == MOMO && it.windowId == page.windowId
        }
    val home = find("home_page_layout").singleOrNull { it.kind("ViewGroup") } ?: return null
    val pager = find("pagertabcontent", home).singleOrNull { it.kind("ViewPager") } ?: return null
    val visible = pager.bounds.intersection(window) ?: return null
    val bar = find("appbar_id").singleOrNull { it.visibleRegion() }
    val bottom = find("maintab_bottom_container").singleOrNull { it.visibleRegion() }
    val listSpace = visible.intersection(Rect(visible.left, bar?.bounds?.bottom ?: visible.top,
        visible.right, bottom?.bounds?.top ?: visible.bottom)) ?: return null
    val list = walkNodes(pager, { it }, { !it.protectedText() && !it.kind("EditText") && !it.kind("RecyclerView") }, { it.childCount }) { parent, index ->
        (parent.getChild(index) ?: throw NodeUnavailable()).also {
            owned.add(it)
            if (it.packageName?.toString() != MOMO || it.windowId != page.windowId) throw NodeUnavailable()
        }
    }.singleOrNull { it.kind("RecyclerView") && it.visibleRegion() && it.bounds.intersection(listSpace) != null } ?: return null
    val viewport = list.bounds.intersection(listSpace) ?: return null
    val outside = overlappingControls(page, list, viewport) ?: return null
    return Triple(list, viewport, outside)
}

@Suppress("DEPRECATION")
fun dynamicHomeScrollRegion(page: AccessibilityNodeInfo): Rect? {
    val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    return try {
        val (list, viewport, outside) = homeList(page, owned) ?: return null
        if (!list.isEnabled) return null
        outside.fold(listOf(viewport)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
            .maxByOrNull { it.width().toLong() * it.height() }
    } catch (_: NodeUnavailable) { null }
    finally { owned.forEach { if (it !== page) it.recycle() } }
}

/** Select and calculate one actual card's entry regions, without a cross-visit card credential. */
@Suppress("DEPRECATION")
private fun dynamicHomeEntryRegions(page: AccessibilityNodeInfo, random: Random): List<Rect>? {
    val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    return try {
        val (list, viewport, outside) = homeList(page, owned) ?: return null
        for (index in (0 until list.childCount).shuffled(random)) {
            val row = list.getChild(index) ?: continue
            try {
                if (row.packageName?.toString() != MOMO || row.windowId != page.windowId ||
                    !row.isVisibleToUser || !row.isEnabled) continue
                val bounds = row.bounds.intersection(viewport) ?: continue
                val regions = dynamicContentRegions(row).mapNotNull { it.intersection(bounds) }
                    .flatMap { region -> outside.fold(listOf(region)) { areas, cut -> areas.flatMap { it.subtract(cut) } } }
                    .filter { it.width() > 2 && it.height() > 2 }.distinct()
                if (regions.isNotEmpty()) return regions
            } finally { if (row !== page && row !== list) row.recycle() }
        }
        null
    } catch (_: NodeUnavailable) { null }
    finally { owned.forEach { if (it !== page) it.recycle() } }
}

/** Actual content controls of one dynamic card; shared by home and personal dynamic entry. */
@Suppress("DEPRECATION")
internal fun dynamicContentRegions(row: AccessibilityNodeInfo): List<Rect> {
    if (!row.kind("FrameLayout")) return emptyList()
    val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    fun child(parent: AccessibilityNodeInfo, index: Int): AccessibilityNodeInfo =
        (parent.getChild(index) ?: throw NodeUnavailable()).also {
            owned.add(it)
            if (it.packageName?.toString() != row.packageName?.toString() || it.windowId != row.windowId) throw NodeUnavailable()
        }
    fun AccessibilityNodeInfo.children() = (0 until childCount).map { child(this, it) }
    fun AccessibilityNodeInfo.nodes() = walkNodes(this, { it }, { true }, { it.childCount }, child = ::child)
    fun interactions(n: AccessibilityNodeInfo): Boolean = n.kind("ViewGroup") && n.children().any { wrapper ->
        if (!wrapper.kind("FrameLayout")) false else {
            var labeled = 0
            var imageOnly = false
            for (action in wrapper.children()) {
                var image = false
                var text = false
                for (node in action.nodes()) {
                    image = image || node.kind("ImageView")
                    text = text || node.kind("TextView")
                    if (image && text) break
                }
                if (image && text) labeled++
                if (image && !text) imageOnly = true
            }
            labeled >= 2 && imageOnly
        }
    }
    return try {
        val body = row.nodes().firstNotNullOfOrNull { n ->
            if (!n.kind("ViewGroup")) null else n.children().let { children ->
                children.getOrNull(1)?.takeIf { children.size >= 3 && children.drop(2).any(::interactions) }
            }
        } ?: return emptyList()
        if (!body.kind("ViewGroup") || !body.usable()) return emptyList()
        val direct = body.children()
        val targets = body.nodes().filter { n ->
            n !== body && n.usable() && n.isClickable && !n.isEditable && !n.isPassword &&
                ((n in direct && (n.kind("View") || n.kind("TextView"))) ||
                    ((n.kind("FrameLayout") || n.kind("ViewGroup")) &&
                        n.children().any { it.kind("ImageView") || it.kind("TextureView") || it.kind("SurfaceView") }))
        }.toList()
        targets.flatMap { target ->
            val region = target.bounds.intersection(body.bounds) ?: return@flatMap emptyList()
            val blocked = target.nodes().drop(1).filter { it.visibleRegion() && it.interactionControl() && it !in targets }
            blocked.fold(listOf(region)) { areas, node -> areas.flatMap { it.subtract(node.bounds) } }
        }
    } catch (_: NodeUnavailable) { emptyList() }
    finally { owned.forEach { if (it !== row) it.recycle() } }
}

/** A direct caller supplies target locators and its real stop condition, not page samples. */
interface DynamicDetailTransaction {
    data class Result(val status: Status, val returnedToParent: Boolean, val reason: String? = null) {
        enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    }
    fun execute(departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)? = null): Result?
}

fun createDynamicDetailTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    ocr: com.freedom.ocr.OcrRecognition?,
    sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    // null = no entry target for this visit; empty = temporarily unavailable, await native change.
    locateRegions: (AccessibilityNodeInfo) -> List<Rect>? = { dynamicHomeEntryRegions(it, Random.Default) },


    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): DynamicDetailTransaction = DynamicReadingTransaction(service, gestureTool, DynamicText(ocr), sourceMatches, locateRegions, currentChange = currentChange, awaitChange = awaitChange)

/** One detail visit. Physical action ownership stays in the gesture tool. */
internal class DynamicReadingTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val text: DynamicText,
    private val sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    private val locateRegions: (AccessibilityNodeInfo) -> List<Rect>?,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val navigationPause: (Long) -> Unit = { Thread.sleep(it) },


    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : DynamicDetailTransaction {

    private data class Turn(val direction: ImageDirection? = null)
    private var entered: ReadingKind? = null
    private var phase: ReadingKind? = null
    private var started = 0L
    private var deadline = 0L
    private var readingSince = 0L
    private var readingInterval = 0L
    private var actions = emptyList<Turn>()
    private var index = 0
    private var commentWanted = false
    private var commentAttempted = false
    private var failureReason: String? = null
    private data class Auxiliary(
        val future: FutureTask<Pair<Int?, Int?>>,
        val content: ReadingContent,
        val initial: ContentRichness
    )
    private var auxiliary: Auxiliary? = null

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(): AccessibilityNodeInfo? {
        if (interrupted()) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (interrupted()) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    private fun scopeLeft(returned: Boolean): DynamicDetailTransaction.Result {
        report("DYNAMIC_SCOPE_LEFT", "NORMAL")
        return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, returned, "DYNAMIC_SCOPE_LEFT")
    }

    private fun awaitPage(after: Long, reason: String, departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?, accept: (Boolean, ReadingSurface?) -> Boolean): DynamicDetailTransaction.Result? {
        roots.forEach { it.recycle() }
        roots.clear()
        var boundary = after
        while (!interrupted()) {
            val observed = currentChange()
            val page = readRoot()
            try {
                if (page != null) {
                    if (page.packageName?.toString()?.let { it != MOMO } == true) return scopeLeft(false)
                    if (activeBounds(page) != null) {
                        val atSource = sourceMatches(page)
                        val surface = if (atSource) null else DynamicReadingPage.read(page)
                        if (accept(atSource, surface)) return null
                        if (atSource) {
                            if (entered != null) return scopeLeft(true)
                        } else {
                            if (surface != null && entered != null && !owns(surface)) return scopeLeft(false)
                            if (!owns(surface) && (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)) return scopeLeft(false)
                        }
                    }
                }
            } finally {
                roots.forEach { it.recycle() }
                roots.clear()
            }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            RuntimeLog.normal("动态详情", "节点等待", reason)
            if (!awaitChange(boundary, null)) {
                if (interrupted()) throw InterruptedException()
                return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "WAIT_ENDED")
            }
            boundary = currentChange()
        }
        return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
    }

    private fun report(reason: String, nature: String) {
        if (nature == "FAULT") RuntimeLog.fault("动态详情", "事务结果", reason, service)
        else RuntimeLog.normal("动态详情", "事务结果", reason)
    }

    private fun owns(surface: ReadingSurface?) =
        surface != null && when (entered) {
            ReadingKind.IMAGE -> surface.kind == ReadingKind.IMAGE || surface.kind == ReadingKind.IMAGE_COMMENTS
            else -> surface.kind == entered
        }

    override fun execute(departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?): DynamicDetailTransaction.Result? {
        try {
            if (interrupted()) {
                RuntimeLog.normal("动态详情", "事务结果", "INTERRUPTED")
                return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
            }
            while (true) {
                val boundary = currentChange()
                val delay = try { advance(boundary, departureConfirmed) { result -> if (result != null) return result; return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.UNKNOWN, false, failureReason ?: "DYNAMIC_EXECUTION_UNCONFIRMED") } } finally {
                    roots.forEach { it.recycle() }
                    roots.clear()
                }
                if (interrupted()) return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
                if (delay == null) {
                    val reason = failureReason ?: "DYNAMIC_EXECUTION_UNCONFIRMED"
                    if (failureReason == null) report(reason, "FAULT")
                    return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.UNKNOWN, false, reason)
                }
                if (delay > 0L) navigationPause(delay)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            RuntimeLog.normal("动态详情", "事务结果", "INTERRUPTED")
            return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
        } finally {
            retireAuxiliary()
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private inline fun advance(boundary: Long, noinline departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?, done: (DynamicDetailTransaction.Result?) -> Nothing): Long? {
        if (auxiliary != null && clock() >= deadline) retireAuxiliary()
        val page = readRoot() ?: return waitForNodes(boundary, "ROOT_UNAVAILABLE", done)
        if (page.packageName?.toString()?.let { it != MOMO } == true) done(scopeLeft(false))
        if (activeBounds(page) == null) return waitForNodes(boundary, "ACTIVE_BOUNDS_UNAVAILABLE", done)
        val atSource = sourceMatches(page)
        val observed = if (atSource) null else DynamicReadingPage.read(page)
        if (entered == null) {
            if (!atSource) {
                if (observed != null || selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true) done(scopeLeft(false))
                return waitForNodes(boundary, "SOURCE_UNCONFIRMED", done)
            }
            val regions = locateRegions(page)
            if (regions == null) {
                report("ENTRY_TARGET_UNAVAILABLE", "NORMAL")
                done(DynamicDetailTransaction.Result(
                    DynamicDetailTransaction.Result.Status.COMPLETED, true, "ENTRY_TARGET_UNAVAILABLE"))
            }
            if (regions.isEmpty()) return waitForNodes(boundary, "ENTRY_REGION_UNAVAILABLE", done)
            RuntimeLog.normal("动态详情", "入口目标", "内容区域已识别")
            return enter(page, regions.random(random), departureConfirmed, done)
        }
        if (atSource) {
            done(scopeLeft(true))
        }
        if (observed == null || !owns(observed)) {
            if (observed != null || selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true) done(scopeLeft(false))
            return waitForNodes(boundary, "DETAIL_SURFACE_UNCONFIRMED", done)
        }
        val surface = observed
        if (surface.kind == ReadingKind.VIDEO) {
            if (surface.close == null) return waitForNodes(boundary, "RETURN_CONTROL_UNAVAILABLE", done)
            done(finish(page, surface.close, departureConfirmed))
        }
        if (surface.kind == ReadingKind.IMAGE && (surface.images == null || surface.images <= 0)) {
            if (surface.close == null) return waitForNodes(boundary, "RETURN_CONTROL_UNAVAILABLE", done)
            RuntimeLog.normal("动态详情", "阅读阶段结束", "IMAGE_COUNT_UNKNOWN")
            done(finish(page, surface.close, departureConfirmed))
        }
        if (phase == ReadingKind.IMAGE_COMMENTS && surface.kind == ReadingKind.IMAGE) {
            if (surface.close == null) return waitForNodes(boundary, "RETURN_CONTROL_UNAVAILABLE", done)
            done(finish(page, surface.close, departureConfirmed))
        }
        if (phase == null || (phase == ReadingKind.IMAGE && surface.kind == ReadingKind.IMAGE_COMMENTS)) {
            retireAuxiliary()
            if (!plan(page, surface)) return null
        }
        var now = clock()
        if (now < deadline) consumeAuxiliary(surface, now)
        now = clock()
        val remaining = minOf(readingInterval - (now - readingSince), deadline - now)
        if (remaining > 0L) {
            RuntimeLog.normal("动态详情", "阅读停留", "kind=$phase; completed=$index; planned=${actions.size}; elapsedMs=${now - started}; remainingMs=$remaining")
            return remaining
        }

        var next = if (surface.bottom) null else actions.getOrNull(index)
        var boundaryDirection: ImageDirection? = null
        if (next?.direction != null) {
            val pos = surface.position
            val left = next.direction == ImageDirection.LEFT
            // Only a known boundary stops the planned direction.
            if (surface.images == 1 || (pos != null &&
                    (pos.total == 1 || (left && pos.current == pos.total) || (!left && pos.current == 1)))) {
                boundaryDirection = next.direction
                next = null
            }
        }
        if (next == null) {
            retireAuxiliary()
            val comment = surface.commentControl
            if (phase == ReadingKind.IMAGE && commentWanted && !commentAttempted && comment != null) {
                if (boundaryDirection != null) RuntimeLog.normal("动态详情", "图片边界", "position=${surface.position}; images=${surface.images}; direction=$boundaryDirection; completed=$index; planned=${actions.size}")
                RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$phase; completed=$index; planned=${actions.size}; bottom=${surface.bottom}; elapsedMs=${now - started}; budgetMs=${deadline - started}")
                commentAttempted = true
                return enterComments(page, comment, departureConfirmed, done)
            }
            if (surface.close == null) return waitForNodes(boundary, "RETURN_CONTROL_UNAVAILABLE", done)
            if (boundaryDirection != null) RuntimeLog.normal("动态详情", "图片边界", "position=${surface.position}; images=${surface.images}; direction=$boundaryDirection; completed=$index; planned=${actions.size}")
            RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$phase; completed=$index; planned=${actions.size}; bottom=${surface.bottom}; elapsedMs=${now - started}; budgetMs=${deadline - started}")
            done(finish(page, surface.close, departureConfirmed))
        }
        val viewport = surface.viewport ?: return waitForNodes(boundary, "READING_VIEWPORT_UNAVAILABLE", done)
        // The next content interval includes the actual gesture and its return delay.
        readingSince = clock()
        readingInterval = (deadline - readingSince).coerceAtLeast(0L) / (actions.size - index)
        if (next.direction != null) {
            val direction = if (next.direction == ImageDirection.LEFT)
                HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
            return swipeImage(page, viewport, direction)
        }
        return swipeVertical(page, viewport)
    }

    private inline fun waitForNodes(boundary: Long, reason: String, done: (DynamicDetailTransaction.Result?) -> Nothing): Long {
        roots.forEach { it.recycle() }
        roots.clear()
        RuntimeLog.normal("动态详情", "节点等待", reason)
        if (!awaitChange(boundary, null)) {
            if (interrupted()) throw InterruptedException()
            done(DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "WAIT_ENDED"))
        }
        return 0L
    }

    private fun plan(page: AccessibilityNodeInfo, surface: ReadingSurface): Boolean {
        val native = DynamicText.nativeCounts(surface.body, surface.comments)
        val content = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
        val richness = ReadingPolicy.assess(content)
        if (interrupted()) return false
        val start = clock()
        started = start
        phase = surface.kind
        RuntimeLog.normal("动态详情", "阅读事实", "kind=${surface.kind}; body=${native.first}; comments=${native.second}; images=${surface.images}; commentCount=${surface.commentCount}; likes=${surface.likes}")
        index = 0
        val position = surface.position
        if (surface.kind == ReadingKind.IMAGE) {
            commentWanted = richness.readComments
            val plan = ReadingPolicy.imagePlan(surface.images, position, random) ?: return false
            deadline = start + plan.totalMs
            actions = List(plan.targetImages - 1) { Turn(plan.direction) }
        } else {
            val plan = ReadingPolicy.verticalPlan(richness, random)
            deadline = start + plan.totalMs
            actions = List(plan.swipeCount) { Turn() }
        }
        readingSince = start
        readingInterval = (deadline - start) / (actions.size + 1)
        RuntimeLog.normal("动态详情", "阅读计划", "kind=$phase; budgetMs=${deadline - start}; planned=${actions.size}; direction=${actions.firstOrNull()?.direction}; position=$position")
        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
        val upper = ReadingPolicy.assess(content.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second))
        val knownImage = surface.kind == ReadingKind.IMAGE
        val useful = if (knownImage) richness.readComments != upper.readComments
            else richness.tier == Richness.RICH && upper.tier == Richness.VERY_RICH
        if (useful) {
            auxiliary = startAuxiliary(page, surface, native, deadline)
                ?.let { Auxiliary(it, content, richness) }
        }
        return true
    }

    private fun retireAuxiliary() {
        val task = auxiliary ?: return
        auxiliary = null
        // Interrupt only the caller wait. The OCR host retains physical ownership
        // until its actual exit; never join or await the auxiliary worker.
        task.future.cancel(true)
    }

    private fun consumeAuxiliary(surface: ReadingSurface, now: Long) {
        val task = auxiliary ?: return
        if (!task.future.isDone) return
        auxiliary = null
        val counts = try {
            // Only a completed optional result is ever consumed; no OCR wait.
            task.future.get()
        } catch (_: CancellationException) {
            return
        } catch (_: ExecutionException) {
            report("DYNAMIC_OCR_UNEXPECTED_EXCEPTION", "FAULT")
            return
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        if (interrupted() || clock() >= deadline) return
        RuntimeLog.normal("动态详情", "OCR采集结果", "body=${counts.first}; comments=${counts.second}")
        val richness = ReadingPolicy.assess(task.content.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
        if (phase == ReadingKind.IMAGE) commentWanted = commentWanted || richness.readComments
        if (richness.tier <= task.initial.tier || phase == ReadingKind.IMAGE) return
        val elapsed = (clock() - started).coerceAtLeast(now - started)
        val total = deadline - started
        if (elapsed >= total) return
        val plan = ReadingPolicy.extendVerticalPlan(
            richness, total, elapsed, index, actions.size - index, random
        )
        deadline = started + plan.totalMs
        actions = actions.take(index) + if (surface.bottom) emptyList() else List(plan.swipeCount) { Turn() }
        readingInterval = (deadline - readingSince).coerceAtLeast(0L) / (actions.size - index + 1)
        RuntimeLog.normal("动态详情", "阅读计划补充", "budgetMs=${deadline - started}; completed=$index; planned=${actions.size}; elapsedMs=${now - started}")
    }

    /** The existing optional worker is owned by this actual detail task. It reads one
     * real image only when the current plan can benefit, then passes pixels to OCR.
     * No native node survives this asynchronous request. */
    @Suppress("DEPRECATION")
    private fun startAuxiliary(

        page: AccessibilityNodeInfo,
        surface: ReadingSurface,
        native: Pair<Int?, Int?>,
        originalDeadline: Long
    ): FutureTask<Pair<Int?, Int?>>? {
        fun reportFailure(reason: String) = report(reason,
            if (reason == "DYNAMIC_OCR_REQUEST_CANCELLED" || reason == "DYNAMIC_OCR_BUSY_DEFERRED")
                "NORMAL" else "FAULT")
        if (clock() >= originalDeadline || interrupted()) return null
        if (!text.available) {
            reportFailure("DYNAMIC_OCR_UNAVAILABLE")
            return null
        }
        if (Build.VERSION.SDK_INT < 30) {
            reportFailure("DYNAMIC_CAPTURE_UNAVAILABLE")
            return null
        }
        val windowId = page.windowId
        val windowBounds = activeBounds(page) ?: return null
        fun current() = !interrupted() && clock() < originalDeadline
        fun matchesContent(): Boolean {
            if (!current()) return false
            val root = service.rootInActiveWindow ?: return false
            return try {
                if (root.windowId != windowId || activeBounds(root) != windowBounds) false
                else {
                    val actual = DynamicReadingPage.read(root)
                    actual != null && actual.kind == surface.kind && actual.position == surface.position &&
                        actual.body == surface.body && actual.comments == surface.comments &&
                        actual.progress == surface.progress
                }
            } finally { root.recycle() }
        }
        val task = FutureTask<Pair<Int?, Int?>> {
            if (!matchesContent()) return@FutureTask native
            captureNative(service, windowId, windowBounds, ::matchesContent,
                { minOf(2_000L, (originalDeadline - clock()).coerceAtLeast(0L)) },
                { _, _ -> native }, { native }, {
                    if (current()) reportFailure("DYNAMIC_CAPTURE_PLATFORM_ERROR")
                    native
                }
            ) { bitmap, source, _ ->
                text.count(bitmap, source, surface.body, surface.comments,
                    SystemClock.elapsedRealtime() + (originalDeadline - clock()).coerceAtLeast(0L),
                    native, ::current)
            }
        }
        return try {
            auxiliaryWorker.execute(task)
            task
        } catch (_: RejectedExecutionException) {
            reportFailure("DYNAMIC_OCR_BUSY_DEFERRED")
            null
        }
    }

    private fun swipeVertical(page: AccessibilityNodeInfo, viewport: Rect): Long? {
        val coordinates = gestureTool.coordinates() ?: return pageUnconfirmed("DYNAMIC_VERTICAL_COORDINATES_UNAVAILABLE")
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(rect(viewport), VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-vertical")
        val status = gestureTool.submitDirect(service, page, request)
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_VERTICAL_" + status.name
            return null
        }
        index++
        RuntimeLog.normal("动态详情", "动作推进", "direction=UP; completed=$index; planned=${actions.size}; actionElapsedMs=${clock() - readingSince}; elapsedMs=${clock() - started}")
        return 0L
    }

    private inline fun enter(page: AccessibilityNodeInfo, region: Rect, noinline departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?, done: (DynamicDetailTransaction.Result?) -> Nothing): Long? {
        val boundary = currentChange()
        val status = gestureTool.tap(service, page, region)
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_ENTRY_" + status.name
            return null
        }
        awaitPage(boundary, "DETAIL_ENTRY_UNCONFIRMED", departureConfirmed) { _, surface ->
                val kind = surface?.kind
                if (kind == null || kind == ReadingKind.IMAGE_COMMENTS) false
                else { entered = kind; true }
            }?.let { done(it) }
        return 0L
    }

    private fun swipeImage(page: AccessibilityNodeInfo, viewport: Rect,
                           direction: HorizontalPagingDirection): Long? {
        val coordinates = gestureTool.coordinates() ?: return pageUnconfirmed("DYNAMIC_IMAGE_COORDINATES_UNAVAILABLE")
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.HorizontalPagingSwipe(rect(viewport), direction),
            GestureExecutionContext(coordinates), "dynamic-horizontal")
        val status = gestureTool.submitDirect(service, page, request)
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_HORIZONTAL_" + status.name
            return null
        }
        index++
        RuntimeLog.normal("动态详情", "动作推进", "direction=$direction; completed=$index; planned=${actions.size}; actionElapsedMs=${clock() - readingSince}; elapsedMs=${clock() - started}")
        return 0L
    }

    private inline fun enterComments(page: AccessibilityNodeInfo, target: Rect, noinline departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?, done: (DynamicDetailTransaction.Result?) -> Nothing): Long? {
        val boundary = currentChange()
        val status = gestureTool.tap(service, page, target)
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_COMMENT_ENTRY_" + status.name
            return null
        }
        awaitPage(boundary, "COMMENT_ENTRY_UNCONFIRMED", departureConfirmed) { _, surface ->
                surface?.kind == ReadingKind.IMAGE_COMMENTS
            }?.let { done(it) }
        return 0L
    }

    private fun finish(page: AccessibilityNodeInfo, target: Rect, departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?): DynamicDetailTransaction.Result? {
        retireAuxiliary()
        if (interrupted()) throw InterruptedException()
        val boundary = currentChange()
        val status = gestureTool.tap(service, page, target)
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_RETURN_" + status.name
            return null
        }
        awaitPage(boundary, "SOURCE_RETURN_UNCONFIRMED", departureConfirmed) { atSource, _ -> atSource }?.let { return it }
        val reason = failureReason
        val resultStatus = when {
            failureReason != null -> DynamicDetailTransaction.Result.Status.FAILED
            else -> DynamicDetailTransaction.Result.Status.COMPLETED
        }
        if (interrupted()) return null
        RuntimeLog.normal("动态详情", "事务结果", "DETAIL_RETURN_CONFIRMED")
        return DynamicDetailTransaction.Result(resultStatus, true, reason)
    }

    private fun pageUnconfirmed(code: String): Long? {
        failureReason = code
        report(code, "FAULT")
        return null
    }

    private fun rect(b: Rect) = ScreenRect(b.left, b.top, b.right, b.bottom)

    private companion object {
        // Original bounded no-queue optional reading worker. It owns no other business.
        val auxiliaryWorker = ThreadPoolExecutor(
            0, 1, 0L, TimeUnit.MILLISECONDS, SynchronousQueue(),
            { task -> Thread(task, "Freedom-DynamicText").apply { isDaemon = true } }
        )
    }
}
