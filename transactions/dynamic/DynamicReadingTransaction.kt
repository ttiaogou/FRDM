package com.freedom.transactions.dynamic

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import com.freedom.transactions.page.activeBounds
import com.freedom.transactions.page.valid
import com.freedom.transactions.page.intersection
import com.freedom.transactions.page.subtract
import com.freedom.transactions.page.kind
import com.freedom.transactions.page.bounds
import com.freedom.transactions.page.visibleRegion
import com.freedom.transactions.page.usable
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
import com.freedom.reading.TimedSwipe
import com.freedom.transactions.screenshot.captureNative
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import kotlin.random.Random

/** A direct caller supplies target locators and its real stop condition, not page samples. */
interface DynamicDetailTransaction {
    data class Result(val status: Status, val returnedToParent: Boolean, val reason: String? = null) {
        enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    }
    fun execute(): Result?
}

fun createDynamicDetailTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    ocr: com.freedom.ocr.OcrRecognition?,
    sourceMatches: (AccessibilityNodeInfo, Rect) -> Boolean,
    // null = target changed; empty = current target temporarily unavailable.
    locateRegions: (AccessibilityNodeInfo) -> List<Rect>?,


    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): DynamicDetailTransaction = DynamicReadingTransaction(service, gestureTool, DynamicText(ocr), sourceMatches, locateRegions, currentChange = currentChange, awaitChange = awaitChange)

/** One detail visit. Physical action ownership stays in the gesture tool. */
internal class DynamicReadingTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val text: DynamicText,
    private val sourceMatches: (AccessibilityNodeInfo, Rect) -> Boolean,
    private val locateRegions: (AccessibilityNodeInfo) -> List<Rect>?,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val navigationPause: (Long) -> Unit = { Thread.sleep(it) },


    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : DynamicDetailTransaction {

    private data class Turn(val timing: TimedSwipe, val direction: ImageDirection? = null)
    private var entered: ReadingKind? = null
    private var phase: ReadingKind? = null
    private var started = 0L
    private var deadline = 0L
    private var actions = emptyList<Turn>()
    private var awaitingImagePosition = false
    private var index = 0
    private var previousImagePosition: com.freedom.reading.ImagePosition? = null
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
            if (interrupted() || root.packageName?.toString() != "com.immomo.momo") return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    private fun awaitPage(after: Long, accept: (AccessibilityNodeInfo, Rect) -> Boolean): Boolean {
        roots.forEach { it.recycle() }
        roots.clear()
        var boundary = after
        while (!interrupted()) {
            val observed = currentChange()
            val page = readRoot()
            try {
                if (page != null) {
                    val w = activeBounds(page)
                    if (w != null && accept(page, w)) return true
                }
            } finally {
                roots.forEach { it.recycle() }
                roots.clear()
            }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) return false
            boundary = currentChange()
        }
        return false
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

    override fun execute(): DynamicDetailTransaction.Result? {
        try {
            if (interrupted()) {
                RuntimeLog.normal("动态详情", "事务结果", "INTERRUPTED")
                return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
            }
            while (true) {
                val delay = try { advance { result -> if (result != null) return result; return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.UNKNOWN, false, failureReason ?: "DYNAMIC_EXECUTION_UNCONFIRMED") } } finally {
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

    private inline fun advance(done: (DynamicDetailTransaction.Result?) -> Nothing): Long? {
        if (auxiliary != null && clock() >= deadline) retireAuxiliary()
        // Use the existing reading interval before consuming the next image position.
        if (phase == ReadingKind.IMAGE && previousImagePosition != null) {
            val due = actions.getOrNull(index + 1)?.let { started + it.timing.startOffsetMs } ?: deadline
            val remaining = minOf(due, deadline) - clock()
            if (remaining > 0) return remaining
        }
        val page = readRoot() ?: return pageUnconfirmed("DYNAMIC_ROOT_UNAVAILABLE")
        val w = activeBounds(page) ?: return pageUnconfirmed("DYNAMIC_ROOT_UNAVAILABLE")
        val imageReading = phase == ReadingKind.IMAGE
        val atSource = !imageReading && sourceMatches(page, w)
        if (entered == null) {
            if (!atSource) return null
            val regions = locateRegions(page)
            if (regions.isNullOrEmpty()) {
                failureReason = if (regions == null) "DYNAMIC_ENTRY_TARGET_CHANGED"
                    else "DYNAMIC_ENTRY_TARGET_UNAVAILABLE"
                report(checkNotNull(failureReason), "FAULT")
                done(finish(page, w, if (imageReading) null else atSource))
            }
            RuntimeLog.normal("动态详情", "入口目标", "内容区域已识别")
            return enter(page, regions.random(random))
        }
        if (atSource) {
            failureReason = "DYNAMIC_DETAIL_UNEXPECTED_SOURCE"
            report("DYNAMIC_DETAIL_UNEXPECTED_SOURCE", "FAULT")
            done(finish(page, w, if (imageReading) null else atSource))
        }
        val initial = if (phase == null) DynamicReadingPage.read(page, w)?.takeIf(::owns)
            ?: return pageUnconfirmed("DYNAMIC_DETAIL_UNCONFIRMED") else null
        if (initial?.kind == ReadingKind.VIDEO) done(finish(page, w, if (imageReading) null else atSource))
        if (initial != null && !plan(page, initial)) return null
        val kind = phase ?: return pageUnconfirmed("DYNAMIC_DETAIL_UNCONFIRMED")
        val position = if (initial != null) initial.position else if (kind == ReadingKind.IMAGE)
            DynamicReadingPage.imagePosition(page) else null
        val motion = if (initial != null) VerticalMotion(initial.viewport, initial.bottom)
            else if (kind == ReadingKind.ORDINARY || kind == ReadingKind.IMAGE_COMMENTS)
                DynamicReadingPage.verticalMotion(page, w, kind)
                    ?: return pageUnconfirmed("DYNAMIC_DETAIL_UNCONFIRMED")
            else VerticalMotion(null, false)
        previousImagePosition?.let { previous ->
            val current = position ?: return pageUnconfirmed("DYNAMIC_IMAGE_POSITION_UNAVAILABLE")
            if (current.total != previous.total)
                return pageUnconfirmed("DYNAMIC_IMAGE_TOTAL_CHANGED")
            if (current.current == previous.current)
                return pageUnconfirmed("DYNAMIC_IMAGE_POSITION_UNCHANGED")
            previousImagePosition = null
            index++
        }
        var now = clock()
        if (motion.bottom) index = actions.size
        // Expire superseded slots before any update so none can be replayed.
        while (index + 1 < actions.size && now >= started + actions[index + 1].timing.startOffsetMs) index++
        if (now < deadline) consumeAuxiliary(position, motion.bottom, now)
        now = clock()
        if (now >= deadline) {
            retireAuxiliary()
            val comment = if (phase == ReadingKind.IMAGE && commentWanted && !commentAttempted)
                DynamicReadingPage.imageComment(page, w)
            else null
            if (phase == ReadingKind.IMAGE && commentWanted && !commentAttempted && comment != null) {
                commentAttempted = true
                return enterComments(page, comment)
            }
            done(finish(page, w, if (imageReading) null else atSource))
        }
        // If the index was absent at plan creation, use the existing image
        // algorithm when it returns, without extending the approved interval.
        if (awaitingImagePosition && position != null) {
            val offset = now - started
            actions = ReadingPolicy.imagePlan(position, 2_400L, random).turns
                .map { Turn(it.timing.copy(startOffsetMs = it.timing.startOffsetMs + offset), it.direction) }
                .filter { started + it.timing.startOffsetMs + it.timing.durationMs <= deadline }
            awaitingImagePosition = false
        }
        val next = actions.getOrNull(index) ?: return deadline - now
        val due = started + next.timing.startOffsetMs
        if (now < due) return due - now
        if (deadline - now < next.timing.durationMs) {
            // All turns in this detail plan have the same duration.
            index = actions.size
            return deadline - now
        }
        if (next.direction != null) {
            val pos = position ?: return pageUnconfirmed("DYNAMIC_IMAGE_POSITION_UNAVAILABLE")
            if (pos.total == 1) return deadline - now
            // Keep the planned direction, but bind the adjacent target to the live
            // image index. Crossing the terminal image can open another page.
            val left = next.direction == ImageDirection.LEFT
            if ((left && pos.current == pos.total) || (!left && pos.current == 1)) {
                index = actions.size
                return deadline - now
            }
            val direction = if (left) HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
            val viewport = DynamicReadingPage.imageViewport(page, w)
                ?: return pageUnconfirmed("DYNAMIC_IMAGE_VIEWPORT_UNAVAILABLE")
            return swipeImage(page, viewport, direction, pos.current, pos.total)
        }
        val viewport = motion.viewport
        if (viewport == null) {
            if (phase != ReadingKind.ORDINARY) return null
            index = actions.size
            return deadline - now
        }
        return swipeVertical(page, kind, viewport)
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
        awaitingImagePosition = surface.kind == ReadingKind.IMAGE && position == null
        if (surface.kind == ReadingKind.IMAGE && position != null) {
            commentWanted = richness.readComments
            val plan = ReadingPolicy.imagePlan(position, 2_400L, random)
            deadline = start + plan.totalMs
            actions = plan.turns.map { Turn(it.timing, it.direction) }
        } else {
            val plan = ReadingPolicy.verticalPlan(richness, 1_800L, random)
            deadline = start + plan.totalMs
            actions = if (surface.kind == ReadingKind.IMAGE) emptyList() else plan.swipes.map { Turn(it) }
            if (surface.kind == ReadingKind.IMAGE) commentWanted = richness.readComments
        }
        val maximum = DynamicText.maximumCounts(surface.body, surface.comments, native)
        val upper = ReadingPolicy.assess(content.copy(bodyCharacters = maximum.first, commentCharacters = maximum.second))
        val knownImage = surface.kind == ReadingKind.IMAGE && position != null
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

    private fun consumeAuxiliary(position: com.freedom.reading.ImagePosition?, bottom: Boolean, now: Long) {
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
        if (richness.tier <= task.initial.tier ||
            (phase == ReadingKind.IMAGE && (!awaitingImagePosition || position != null))) return
        val elapsed = (clock() - started).coerceAtLeast(now - started)
        val total = deadline - started
        if (elapsed >= total) return
        val plan = ReadingPolicy.extendVerticalPlan(
            richness, total, elapsed, index, actions.size - index, 1_800L, random
        )
        deadline = started + plan.totalMs
        actions = if (phase == ReadingKind.IMAGE || bottom) emptyList() else plan.swipes.map { Turn(it) }
        index = 0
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
                    val actual = DynamicReadingPage.read(root, windowBounds)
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

    private fun swipeVertical(page: AccessibilityNodeInfo, kind: ReadingKind, viewport: Rect): Long? {
        val coordinates = gestureTool.coordinates() ?: return null
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(rect(viewport), VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-vertical")
        val status = gestureTool.submitDirect(service, page, request) { fresh ->
            activeBounds(fresh)?.let { DynamicReadingPage.verticalMotion(fresh, it, kind) }
                ?.takeIf { !it.bottom }?.viewport
        }
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_VERTICAL_" + status.name
            report(checkNotNull(failureReason), "FAULT")
            return null
        }
        index++
        return 0L
    }

    private fun enter(page: AccessibilityNodeInfo, region: Rect): Long? {
        val boundary = currentChange()
        val status = gestureTool.tap(service, page, region) { fresh ->
            if (activeBounds(fresh)?.let { sourceMatches(fresh, it) } == true) locateRegions(fresh)?.singleOrNull { it == region } else null
        }
        if (status != GestureStatus.COMPLETED)
            return pageUnconfirmed("DYNAMIC_ENTRY_" + status.name)
        if (!awaitPage(boundary) { fresh, bounds ->
                val kind = if (sourceMatches(fresh, bounds)) null else DynamicReadingPage.read(fresh, bounds)?.kind
                if (kind == null || kind == ReadingKind.IMAGE_COMMENTS) false
                else { entered = kind; true }
            }) throw InterruptedException()
        return 0L
    }

    private fun swipeImage(page: AccessibilityNodeInfo, viewport: Rect,
                           direction: HorizontalPagingDirection, current: Int, total: Int): Long? {
        val coordinates = gestureTool.coordinates() ?: return pageUnconfirmed("DYNAMIC_IMAGE_COORDINATES_UNAVAILABLE")
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.HorizontalPagingSwipe(rect(viewport), direction),
            GestureExecutionContext(coordinates), "dynamic-horizontal")
        val status = gestureTool.submitDirect(service, page, request) { fresh ->
            if (DynamicReadingPage.imagePosition(fresh) == com.freedom.reading.ImagePosition(current, total))
                activeBounds(fresh)?.let { DynamicReadingPage.imageViewport(fresh, it) }
            else null
        }
        if (status != GestureStatus.COMPLETED)
            return pageUnconfirmed("DYNAMIC_HORIZONTAL_" + status.name)
        previousImagePosition = com.freedom.reading.ImagePosition(current, total)
        return 0L
    }

    private fun enterComments(page: AccessibilityNodeInfo, target: Rect): Long? {
        val boundary = currentChange()
        val status = gestureTool.tap(service, page, target) { fresh ->
            activeBounds(fresh)?.let { DynamicReadingPage.imageComment(fresh, it) }
        }
        if (status != GestureStatus.COMPLETED)
            return pageUnconfirmed("DYNAMIC_COMMENT_ENTRY_" + status.name)
        if (!awaitPage(boundary) { fresh, bounds ->
                DynamicReadingPage.read(fresh, bounds)?.kind == ReadingKind.IMAGE_COMMENTS
            }) throw InterruptedException()
        phase = null
        return 0L
    }

    private fun closeTarget(root: AccessibilityNodeInfo, w: Rect): Rect? {
        return when (phase ?: entered) {
            ReadingKind.IMAGE, ReadingKind.IMAGE_COMMENTS -> DynamicReadingPage.imageClose(root, w)
            ReadingKind.ORDINARY -> DynamicReadingPage.ordinaryClose(root, w)
            ReadingKind.VIDEO -> DynamicReadingPage.videoClose(root, w)
            null -> DynamicReadingPage.read(root, w)?.takeIf(::owns)?.close
        }
    }

    private fun finish(current: AccessibilityNodeInfo, w: Rect, atSource: Boolean?): DynamicDetailTransaction.Result? {
        retireAuxiliary()
        if (interrupted()) throw InterruptedException()
        if (!(atSource ?: sourceMatches(current, w))) {
            val target = closeTarget(current, w) ?: run {
                return run { pageUnconfirmed("DYNAMIC_RETURN_CONTROL_UNAVAILABLE"); null }
            }
            val boundary = currentChange()
            val status = gestureTool.tap(service, current, target) { fresh ->
                activeBounds(fresh)?.let { closeTarget(fresh, it) }
            }
            if (status != GestureStatus.COMPLETED) {
                return run { pageUnconfirmed("DYNAMIC_RETURN_ACTION_UNCONFIRMED"); null }
            }
            if (!awaitPage(boundary) { fresh, bounds -> sourceMatches(fresh, bounds) }) throw InterruptedException()
        }
        val reason = failureReason
        val status = when {
            failureReason != null -> DynamicDetailTransaction.Result.Status.FAILED
            else -> DynamicDetailTransaction.Result.Status.COMPLETED
        }
        if (interrupted()) return null
        RuntimeLog.normal("动态详情", "事务结果", "DETAIL_RETURN_CONFIRMED")
        return DynamicDetailTransaction.Result(status, true, reason)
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
