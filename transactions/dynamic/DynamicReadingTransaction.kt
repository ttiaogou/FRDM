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

    private var entered: ReadingKind? = null
    private var started = 0L
    private var deadline = 0L
    private var readingSince = 0L
    private var readingInterval = 0L
    private var planned: Int? = null
    private var index = 0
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

    private fun releaseRoots() {
        roots.forEach { it.recycle() }
        roots.clear()
    }

    private fun awaitPage(after: Long, reason: String, departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?, accept: (Boolean, ReadingSurface?) -> Boolean): DynamicDetailTransaction.Result? {
        releaseRoots()
        return awaitDetailPage(service, sourceMatches, entered, departureConfirmed, currentChange, awaitChange, after, reason, accept)
    }

    private fun report(reason: String, nature: String) {
        if (nature == "FAULT") RuntimeLog.fault("动态详情", "事务结果", reason, service)
        else RuntimeLog.normal("动态详情", "事务结果", reason)
    }

    private fun owns(surface: ReadingSurface?) = detailOwns(entered, surface)

    override fun execute(departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?): DynamicDetailTransaction.Result? {
        try {
            if (interrupted()) {
                RuntimeLog.normal("动态详情", "事务结果", "INTERRUPTED")
                return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
            }
            while (true) {
                if (entered == ReadingKind.IMAGE) {
                    releaseRoots()
                    return executeImageDetail(service, gestureTool, text, sourceMatches, departureConfirmed,
                        clock, random, navigationPause, currentChange, awaitChange)
                }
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
        if (entered == null) {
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
        val atSource = sourceMatches(page)
        val observed = if (atSource) null else DynamicReadingPage.read(page)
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
        if (planned == null && !plan(page, surface)) return null
        var now = clock()
        if (now < deadline) consumeAuxiliary(surface, now)
        now = clock()
        val count = planned ?: return null
        val remaining = minOf(readingInterval - (now - readingSince), deadline - now)
        if (remaining > 0L) {
            RuntimeLog.normal("动态详情", "阅读停留", "kind=$entered; completed=$index; planned=$count; elapsedMs=${now - started}; remainingMs=$remaining")
            return remaining
        }
        if (surface.bottom || index >= count) {
            retireAuxiliary()
            if (surface.close == null) return waitForNodes(boundary, "RETURN_CONTROL_UNAVAILABLE", done)
            RuntimeLog.normal("动态详情", "阅读阶段结束", "kind=$entered; completed=$index; planned=$count; bottom=${surface.bottom}; elapsedMs=${now - started}; budgetMs=${deadline - started}")
            done(finish(page, surface.close, departureConfirmed))
        }
        val viewport = surface.viewport ?: return waitForNodes(boundary, "READING_VIEWPORT_UNAVAILABLE", done)
        readingSince = clock()
        readingInterval = (deadline - readingSince).coerceAtLeast(0L) / (count - index)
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
        RuntimeLog.normal("动态详情", "阅读事实", "kind=${surface.kind}; body=${native.first}; comments=${native.second}; images=${surface.images}; commentCount=${surface.commentCount}; likes=${surface.likes}")
        index = 0
        val plan = ReadingPolicy.verticalPlan(richness, random)
        deadline = start + plan.totalMs
        planned = plan.swipeCount
        readingSince = start
        readingInterval = (deadline - start) / (plan.swipeCount + 1)
        RuntimeLog.normal("动态详情", "阅读计划", "kind=$entered; budgetMs=${deadline - start}; planned=${plan.swipeCount}")
        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
        val upper = ReadingPolicy.assess(content.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second))
        if (richness.tier == Richness.RICH && upper.tier == Richness.VERY_RICH) {
            auxiliary = startDetailAuxiliary(service, text, clock, page, surface, native, deadline)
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
        val counts = completedDetailCounts(service, clock, deadline, task.future) ?: return
        val richness = ReadingPolicy.assess(task.content.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
        if (richness.tier <= task.initial.tier) return
        val elapsed = (clock() - started).coerceAtLeast(now - started)
        val total = deadline - started
        if (elapsed >= total) return
        val count = planned ?: return
        val plan = ReadingPolicy.extendVerticalPlan(richness, total, elapsed, index, count - index, random)
        deadline = started + plan.totalMs
        planned = index + if (surface.bottom) 0 else plan.swipeCount
        readingInterval = (deadline - readingSince).coerceAtLeast(0L) / ((planned ?: index) - index + 1)
        RuntimeLog.normal("动态详情", "阅读计划补充", "budgetMs=${deadline - started}; completed=$index; planned=$planned; elapsedMs=${now - started}")
    }

    private fun swipeVertical(page: AccessibilityNodeInfo, viewport: Rect): Long? {
        val status = swipeDetailVertical(service, gestureTool, page, viewport)
            ?: return pageUnconfirmed("DYNAMIC_VERTICAL_COORDINATES_UNAVAILABLE")
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_VERTICAL_" + status.name
            return null
        }
        index++
        RuntimeLog.normal("动态详情", "动作推进", "direction=UP; completed=$index; planned=$planned; actionElapsedMs=${clock() - readingSince}; elapsedMs=${clock() - started}")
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

    private fun finish(page: AccessibilityNodeInfo, target: Rect, departureConfirmed: ((AccessibilityNodeInfo) -> Boolean)?): DynamicDetailTransaction.Result {
        retireAuxiliary()
        return finishDetail(service, gestureTool, page, target, sourceMatches, entered, departureConfirmed, currentChange, awaitChange, ::releaseRoots)
    }

    private fun pageUnconfirmed(code: String): Long? {
        failureReason = code
        report(code, "FAULT")
        return null
    }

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
        RuntimeLog.normal("动态详情", "节点等待", reason)
        if (!awaitChange(boundary, null)) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "WAIT_ENDED")
        }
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
