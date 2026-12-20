package com.freedom.transactions.dynamic

import com.freedom.transactions.page.PageTree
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
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.*
import com.freedom.reading.ContentRichness
import com.freedom.reading.Richness
import com.freedom.reading.ReadingContent
import com.freedom.reading.ReadingPolicy
import com.freedom.transactions.screenshot.captureNative
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import kotlin.random.Random

/** Select and calculate one actual card's entry regions, without a cross-visit card credential. */
@Suppress("DEPRECATION")
private fun dynamicEntryRegions(page: AccessibilityNodeInfo, random: Random): List<Rect>? {
    val window = activeBounds(page) ?: return emptyList()
    val tree = PageTree.read(page) ?: return emptyList()
    val owned = Collections.newSetFromMap(IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    var selected: List<Rect>? = null
    var count = 0
    return try {
        val nodes = walkNodes(page, { it }, { !it.protectedText() && it.isVisibleToUser },
            { it.childCount }) { parent, index ->
            (parent.getChild(index) ?: throw NodeUnavailable()).also {
                owned.add(it)
                if (it.packageName?.toString() != MOMO || it.windowId != page.windowId) throw NodeUnavailable()
            }
        }
        for (node in nodes) {
            if (!node.kind("FrameLayout") || !node.usable() || node.protectedText()) continue
            val parents = tree.ancestry(node) ?: return emptyList()
            val viewport = parents.fold(node.bounds.intersection(window)) { region, parent ->
                region?.intersection(parent.bounds)
            } ?: continue
            val regions = dynamicContentRegions(node).mapNotNull { it.intersection(viewport) }
            if (regions.isEmpty()) continue
            val outside = overlappingControls(page, node, viewport) ?: return emptyList()
            val safe = regions.flatMap { region ->
                outside.fold(listOf(region)) { areas, cut -> areas.flatMap { it.subtract(cut) } }
            }.filter { it.width() > 2 && it.height() > 2 }.distinct()
            if (safe.isNotEmpty() && random.nextInt(++count) == 0) selected = safe
        }
        selected
    } catch (_: NodeUnavailable) { emptyList() }
    finally { tree.close(); owned.forEach { if (it !== page) it.recycle() } }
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
    locateRegions: (AccessibilityNodeInfo) -> List<Rect>? = { dynamicEntryRegions(it, Random.Default) },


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

    override fun execute(departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?): DynamicDetailTransaction.Result {
        var entered: ReadingKind? = null
        var started = 0L
        var deadline = 0L
        var since = 0L
        var interval = 0L
        var planned = 0
        var completed = 0
        var facts: ReadingContent? = null
        var initial: ContentRichness? = null
        var future: FutureTask<Pair<Int?, Int?>>? = null
        fun retire() { future?.cancel(true); future = null }
        try {
            while (!Thread.currentThread().isInterrupted) {
                if (future != null && clock() >= deadline) retire()
                val boundary = currentChange()
                val page = service.rootInActiveWindow
                var released = false
                fun release() { if (!released) { page?.recycle(); released = true } }
                fun waitFor(reason: String): Boolean {
                    release()
                    return waitDetailChange(awaitChange, boundary, reason)
                }
                try {
                    if (page == null) {
                        if (!waitFor("ROOT_UNAVAILABLE")) return detailCancelled("WAIT_ENDED")
                        continue
                    }
                    if (page.packageName?.toString()?.let { it != MOMO } == true) return detailScopeLeft(false)
                    if (activeBounds(page) == null) {
                        if (!waitFor("ACTIVE_BOUNDS_UNAVAILABLE")) return detailCancelled("WAIT_ENDED")
                        continue
                    }
                    if (entered == null) {
                        val regions = locateRegions(page)
                        if (regions == null) {
                            RuntimeLog.normal("动态详情", "事务结果", "ENTRY_TARGET_UNAVAILABLE")
                            return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, true, "ENTRY_TARGET_UNAVAILABLE")
                        }
                        if (regions.isEmpty()) {
                            if (!waitFor("ENTRY_REGION_UNAVAILABLE")) return detailCancelled("WAIT_ENDED")
                            continue
                        }
                        RuntimeLog.normal("动态详情", "入口目标", "内容区域已识别")
                        val before = currentChange()
                        val status = gestureTool.tap(service, page, regions.random(random))
                        if (status != GestureStatus.COMPLETED) return detailUnknown("DYNAMIC_ENTRY_" + status.name)
                        release()
                        awaitDetailPage(service, sourceMatches, null, departureConfirmed, currentChange, awaitChange,
                            before, "DETAIL_ENTRY_UNCONFIRMED") { _, actual ->
                            val kind = actual?.kind
                            if (kind == null || kind == ReadingKind.IMAGE_COMMENTS) false
                            else { entered = kind; true }
                        }?.let { return it }
                        if (entered == ReadingKind.IMAGE)
                            return executeImageDetail(service, gestureTool, text, sourceMatches, departureConfirmed,
                                clock, random, navigationPause, currentChange, awaitChange)
                        continue
                    }
                    if (sourceMatches(page)) return detailScopeLeft(true)
                    val surface = DynamicReadingPage.read(page)
                    if (surface == null || surface.kind != entered) {
                        if (surface != null || selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)
                            return detailScopeLeft(false)
                        if (!waitFor("DETAIL_SURFACE_UNCONFIRMED")) return detailCancelled("WAIT_ENDED")
                        continue
                    }
                    if (surface.kind != ReadingKind.VIDEO && facts == null) {
                        val native = DynamicText.nativeCounts(surface.body, surface.comments)
                        val content = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
                        val richness = ReadingPolicy.assess(content)
                        if (Thread.currentThread().isInterrupted) return detailCancelled("INTERRUPTED")
                        facts = content
                        initial = richness
                        started = clock()
                        val plan = ReadingPolicy.verticalPlan(richness, random)
                        deadline = started + plan.totalMs
                        planned = plan.swipeCount
                        since = started
                        interval = (deadline - started) / (planned + 1)
                        RuntimeLog.normal("动态详情", "阅读事实", "kind=${surface.kind}; body=${native.first}; comments=${native.second}; images=${surface.images}; commentCount=${surface.commentCount}; likes=${surface.likes}")
                        RuntimeLog.normal("动态详情", "阅读计划", "kind=$entered; budgetMs=${deadline - started}; planned=$planned")
                        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
                        val upper = ReadingPolicy.assess(content.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second))
                        if (richness.tier == Richness.RICH && upper.tier == Richness.VERY_RICH)
                            future = startDetailAuxiliary(service, text, clock, page, surface, native, deadline)
                    }
                    val task = future
                    val now = clock()
                    if (task != null && task.isDone && now < deadline) {
                        future = null
                        val counts = completedDetailCounts(service, clock, deadline, task)
                        val content = facts
                        val original = initial
                        if (counts != null && content != null && original != null) {
                            val richness = ReadingPolicy.assess(content.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
                            val elapsed = (clock() - started).coerceAtLeast(now - started)
                            if (richness.tier > original.tier && elapsed < deadline - started) {
                                val plan = ReadingPolicy.extendVerticalPlan(richness, deadline - started, elapsed, completed, planned - completed, random)
                                deadline = started + plan.totalMs
                                planned = completed + if (surface.bottom) 0 else plan.swipeCount
                                interval = (deadline - since).coerceAtLeast(0L) / (planned - completed + 1)
                                RuntimeLog.normal("动态详情", "阅读计划补充", "budgetMs=${deadline - started}; completed=$completed; planned=$planned; elapsedMs=${now - started}")
                            }
                        }
                    }
                    if (Thread.currentThread().isInterrupted) return detailCancelled("INTERRUPTED")
                    val actualNow = clock()
                    val remaining = minOf(interval - (actualNow - since), deadline - actualNow)
                    if (surface.kind != ReadingKind.VIDEO && remaining > 0L) {
                        RuntimeLog.normal("动态详情", "阅读停留", "kind=$entered; completed=$completed; planned=$planned; elapsedMs=${actualNow - started}; remainingMs=$remaining")
                        release()
                        navigationPause(remaining)
                        continue
                    }
                    if (surface.kind == ReadingKind.VIDEO || surface.bottom || completed >= planned) {
                        retire()
                        val close = surface.close
                        if (close == null) {
                            if (!waitFor("RETURN_CONTROL_UNAVAILABLE")) return detailCancelled("WAIT_ENDED")
                            continue
                        }
                        if (surface.kind != ReadingKind.VIDEO)
                            RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$entered; completed=$completed; planned=$planned; bottom=${surface.bottom}; elapsedMs=${actualNow - started}; budgetMs=${deadline - started}")
                        return finishDetail(service, gestureTool, page, close, sourceMatches, entered, departureConfirmed,
                            currentChange, awaitChange, ::release)
                    }
                    val viewport = surface.viewport
                    if (viewport == null) {
                        if (!waitFor("READING_VIEWPORT_UNAVAILABLE")) return detailCancelled("WAIT_ENDED")
                        continue
                    }
                    since = clock()
                    interval = (deadline - since).coerceAtLeast(0L) / (planned - completed)
                    val status = swipeDetailVertical(service, gestureTool, page, viewport)
                    if (status == null) {
                        RuntimeLog.fault("动态详情", "事务结果", "DYNAMIC_VERTICAL_COORDINATES_UNAVAILABLE", service)
                        return detailUnknown("DYNAMIC_VERTICAL_COORDINATES_UNAVAILABLE")
                    }
                    if (status != GestureStatus.COMPLETED) return detailUnknown("DYNAMIC_VERTICAL_" + status.name)
                    completed++
                    RuntimeLog.normal("动态详情", "动作推进", "direction=UP; completed=$completed; planned=$planned; actionElapsedMs=${clock() - since}; elapsedMs=${clock() - started}")
                } finally { release() }
            }
            return detailCancelled("INTERRUPTED")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            RuntimeLog.normal("动态详情", "事务结果", "INTERRUPTED")
            return detailCancelled("INTERRUPTED")
        } finally { retire() }
    }
}

internal fun detailCancelled(reason: String) =
    DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, reason)

internal fun detailUnknown(reason: String) =
    DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.UNKNOWN, false, reason)

internal fun waitDetailChange(awaitChange: (Long, Long?) -> Boolean, boundary: Long, reason: String): Boolean {
    RuntimeLog.normal("动态详情", "节点等待", reason)
    val changed = awaitChange(boundary, null)
    if (!changed && Thread.currentThread().isInterrupted) throw InterruptedException()
    return changed
}

internal fun detailOwns(entered: ReadingKind?, surface: ReadingSurface?) =
    surface != null && (surface.kind == entered ||
        (entered == ReadingKind.IMAGE && surface.kind == ReadingKind.IMAGE_COMMENTS))

internal fun detailScopeLeft(returned: Boolean): DynamicDetailTransaction.Result {
    RuntimeLog.normal("动态详情", "事务结果", "DYNAMIC_SCOPE_LEFT")
    return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, returned, "DYNAMIC_SCOPE_LEFT")
}

// Existing native-event wait and source confirmation, shared without task state.
internal fun awaitDetailPage(
    service: AccessibilityService,
    sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    entered: ReadingKind?,
    departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean,
    after: Long,
    reason: String,
    accept: (Boolean, ReadingSurface?) -> Boolean
): DynamicDetailTransaction.Result? {
    var boundary = after
    while (!Thread.currentThread().isInterrupted) {
        val observed = currentChange()
        val page = service.rootInActiveWindow
        try {
            if (page != null) {
                if (page.packageName?.toString()?.let { it != MOMO } == true) return detailScopeLeft(false)
                if (activeBounds(page) != null) {
                    val atSource = sourceMatches(page)
                    val surface = if (atSource) null else DynamicReadingPage.read(page)
                    if (accept(atSource, surface)) return null
                    if (atSource) {
                        if (entered != null) return detailScopeLeft(true)
                    } else {
                        if (surface != null && entered != null && !detailOwns(entered, surface)) return detailScopeLeft(false)
                        if (!detailOwns(entered, surface) && (selectedMainTab(page) != null || departureConfirmed?.invoke(page) == true)) return detailScopeLeft(false)
                    }
                }
            }
        } finally { page?.recycle() }
        if (observed != boundary) {
            boundary = observed
            continue
        }
        if (!waitDetailChange(awaitChange, boundary, reason)) return detailCancelled("WAIT_ENDED")
        boundary = currentChange()
    }
    return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
}

internal fun finishDetail(
    service: AccessibilityService,
    gestureTool: GestureApi,
    page: AccessibilityNodeInfo,
    target: Rect,
    sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    entered: ReadingKind?,
    departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean,
    releasePage: () -> Unit
): DynamicDetailTransaction.Result {
    if (Thread.currentThread().isInterrupted) throw InterruptedException()
    val boundary = currentChange()
    val status = gestureTool.tap(service, page, target)
    if (status != GestureStatus.COMPLETED)
        return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.UNKNOWN, false, "DYNAMIC_RETURN_" + status.name)
    releasePage()
    awaitDetailPage(service, sourceMatches, entered, departureConfirmed, currentChange, awaitChange,
        boundary, "SOURCE_RETURN_UNCONFIRMED") { atSource, _ -> atSource }?.let { return it }
    if (Thread.currentThread().isInterrupted) throw InterruptedException()
    RuntimeLog.normal("动态详情", "事务结果", "DETAIL_RETURN_CONFIRMED")
    return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.COMPLETED, true)
}

internal fun completedDetailCounts(service: AccessibilityService, clock: () -> Long, deadline: Long,
                                   future: FutureTask<Pair<Int?, Int?>>): Pair<Int?, Int?>? {
    if (!future.isDone) return null
    val counts = try { future.get() }
    catch (_: CancellationException) { return null }
    catch (_: ExecutionException) {
        RuntimeLog.fault("动态详情", "事务结果", "DYNAMIC_OCR_UNEXPECTED_EXCEPTION", service)
        return null
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        return null
    }
    if (Thread.currentThread().isInterrupted || clock() >= deadline) return null
    RuntimeLog.normal("动态详情", "OCR采集结果", "body=${counts.first}; comments=${counts.second}")
    return counts
}

/** The existing optional worker is owned by this actual detail task. It reads one
 * real image only when the current plan can benefit, then passes pixels to OCR.
 * No native node survives this asynchronous request. */
@Suppress("DEPRECATION")
internal fun startDetailAuxiliary(
    service: AccessibilityService,
    text: DynamicText,
    clock: () -> Long,
    page: AccessibilityNodeInfo,
    surface: ReadingSurface,
    native: Pair<Int?, Int?>,
    originalDeadline: Long
): FutureTask<Pair<Int?, Int?>>? {
    fun reportFailure(reason: String) {
        if (reason == "DYNAMIC_OCR_REQUEST_CANCELLED" || reason == "DYNAMIC_OCR_BUSY_DEFERRED")
            RuntimeLog.normal("动态详情", "事务结果", reason)
        else RuntimeLog.fault("动态详情", "事务结果", reason, service)
    }
    if (clock() >= originalDeadline || Thread.currentThread().isInterrupted) return null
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
    fun current() = !Thread.currentThread().isInterrupted && clock() < originalDeadline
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


private val auxiliaryWorker = ThreadPoolExecutor(
    0, 1, 0L, TimeUnit.MILLISECONDS, SynchronousQueue(),
    { task -> Thread(task, "Freedom-DynamicText").apply { isDaemon = true } }
)


internal fun swipeDetailVertical(service: AccessibilityService, gestureTool: GestureApi,
                                 page: AccessibilityNodeInfo, viewport: Rect): GestureStatus? {
    val coordinates = gestureTool.coordinates() ?: return null
    val request = GestureIntentRequest(UUID.randomUUID().toString(),
        GestureIntent.VerticalSwipe(ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom), VerticalSwipeDirection.UP, 520L),
        GestureExecutionContext(coordinates), "dynamic-vertical")
    return gestureTool.submitDirect(service, page, request)
}
