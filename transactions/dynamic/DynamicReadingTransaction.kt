package com.freedom.transactions.dynamic

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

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
import com.freedom.gesture.api.ActionStep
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
    sourceMatches: (AccessibilityNodeInfo) -> Boolean,
    // null = target changed; empty = current target temporarily unavailable.
    locateRegions: (AccessibilityNodeInfo) -> List<Rect>?,
    observation: Observation? = null,
    observationOrigin: RoundOrigin? = null,
    diagnosticRoundScope: String? = null,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): DynamicDetailTransaction = DynamicReadingTransaction(service, gestureTool, DynamicText(ocr), sourceMatches, locateRegions, observation = observation, observationOrigin = observationOrigin, diagnosticRoundScope = diagnosticRoundScope, currentChange = currentChange, awaitChange = awaitChange)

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
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null,
    diagnosticRoundScope: String? = null,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : DynamicDetailTransaction {
    private val id = "dynamic-detail-" + UUID.randomUUID()
    private val diagnosticScope = diagnosticRoundScope?.let { "$it/$id" } ?: id

    private data class Turn(val timing: TimedSwipe, val direction: ImageDirection? = null)
    private var entered: ReadingKind? = null
    private var phase: ReadingKind? = null
    private var started = 0L
    private var deadline = 0L
    private var actions = emptyList<Turn>()
    private var awaitingImagePosition = false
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
            if (interrupted() || activeBounds(root) == null) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    private fun awaitPage(after: Long, accept: (AccessibilityNodeInfo) -> Boolean): Boolean {
        roots.forEach { it.recycle() }
        roots.clear()
        var boundary = after
        while (!interrupted()) {
            val observed = currentChange()
            val page = readRoot()
            try {
                if (page != null && accept(page)) return true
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

    private fun report(reason: String, nature: String, actionId: String? = null) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                reason, nature == "FAULT", actionId), occurredAtNanos = System.nanoTime())
        } }
    }

    private fun owns(surface: ReadingSurface?) =
        surface != null && when (entered) {
            ReadingKind.IMAGE -> surface.kind == ReadingKind.IMAGE || surface.kind == ReadingKind.IMAGE_COMMENTS
            else -> surface.kind == entered
        }

    override fun execute(): DynamicDetailTransaction.Result? {
        try {
            if (interrupted()) {
                observation?.let { archive -> runCatching {
                    archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                        "INTERRUPTED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
                } }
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
            observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                    "INTERRUPTED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
            } }
            return DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
        } finally {
            retireAuxiliary()
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private inline fun advance(done: (DynamicDetailTransaction.Result?) -> Nothing): Long? {
        if (auxiliary != null && clock() >= deadline) retireAuxiliary()
        val page = readRoot() ?: return pageUnconfirmed("DYNAMIC_ROOT_UNAVAILABLE")
        val atSource = sourceMatches(page)
        val observed = if (atSource) null else DynamicReadingPage.read(page)
        if (entered == null) {
            if (!atSource) return null
            val regions = locateRegions(page)
            if (regions.isNullOrEmpty()) {
                failureReason = if (regions == null) "DYNAMIC_ENTRY_TARGET_CHANGED"
                    else "DYNAMIC_ENTRY_TARGET_UNAVAILABLE"
                report(checkNotNull(failureReason), "FAULT")
                done(finish(existing = page))
            }
            return enter(page, regions.random(random))
        }
        if (atSource) {
            failureReason = "DYNAMIC_DETAIL_UNEXPECTED_SOURCE"
            report("DYNAMIC_DETAIL_UNEXPECTED_SOURCE", "FAULT")
            done(finish(existing = page))
        }
        val surface = observed?.takeIf(::owns) ?: return pageUnconfirmed("DYNAMIC_DETAIL_UNCONFIRMED")
        if (surface.kind == ReadingKind.VIDEO) {
            done(finish(existing = page))
        }
        if (!surface.readingEvidenceComplete && (phase == null || surface.kind == ReadingKind.IMAGE)) {
            // Before preparation, missing content cannot create a reading plan.
            // Once the existing interval is running, its expiry is independent
            // of content completeness. The verified close still needs a live page.
            if (phase == null) return pageUnconfirmed("DYNAMIC_READING_EVIDENCE_UNAVAILABLE")
            val remaining = deadline - clock()
            if (remaining > 0) return remaining
            report("DYNAMIC_READING_EVIDENCE_UNAVAILABLE", "FAULT")
            done(finish(existing = page))
        }
        if (phase == null && !plan(page, surface)) return null
        var now = clock()
        if (phase != surface.kind) {
            retireAuxiliary()
            if (now < deadline) return deadline - now
            done(finish(existing = page))
        }
        if (surface.bottom) index = actions.size
        // Expire superseded slots before any update so none can be replayed.
        while (index + 1 < actions.size && now >= started + actions[index + 1].timing.startOffsetMs) index++
        if (now < deadline) consumeAuxiliary(surface, now)
        now = clock()
        if (now >= deadline) {
            retireAuxiliary()
            val comment = surface.commentControl
            if (phase == ReadingKind.IMAGE && commentWanted && !commentAttempted && comment != null) {
                commentAttempted = true
                return enterComments(page, comment)
            }
            done(finish(existing = page))
        }
        // If the index was absent at plan creation, use the existing image
        // algorithm when it returns, without extending the approved interval.
        if (awaitingImagePosition && surface.position != null) {
            val offset = now - started
            actions = ReadingPolicy.imagePlan(surface.position, 2_400L, random).turns
                .map { Turn(it.timing.copy(startOffsetMs = it.timing.startOffsetMs + offset), it.direction) }
                .filter { started + it.timing.startOffsetMs + it.timing.durationMs <= deadline }
            awaitingImagePosition = false
        }
        val next = actions.getOrNull(index) ?: return deadline - now
        val due = started + next.timing.startOffsetMs
        if (now < due) return due - now
        val viewport = surface.viewport
        if (deadline - now < next.timing.durationMs) {
            // All turns in this detail plan have the same duration.
            index = actions.size
            return deadline - now
        }
        if (viewport == null) {
            if (phase != ReadingKind.ORDINARY) return null
            index = actions.size
            return deadline - now
        }
        if (next.direction != null) {
            val pos = surface.position ?: return null
            if (pos.total == 1) return deadline - now
            // Keep the planned direction, but bind the adjacent target to the live
            // image index. Crossing the terminal image can open another page.
            val left = next.direction == ImageDirection.LEFT
            if ((left && pos.current == pos.total) || (!left && pos.current == 1)) {
                index = actions.size
                return deadline - now
            }
            val direction = if (left) HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
            return swipeImage(page, viewport, direction, pos.current, pos.total)
        }
        return swipeVertical(page, surface, viewport)
    }

    private fun plan(page: AccessibilityNodeInfo, surface: ReadingSurface): Boolean {
        val native = DynamicText.nativeCounts(surface.body, surface.comments)
        val content = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
        val richness = ReadingPolicy.assess(content)
        if (interrupted()) return false
        val start = clock()
        started = start
        phase = surface.kind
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
        val richness = ReadingPolicy.assess(task.content.copy(bodyCharacters = counts.first, commentCharacters = counts.second))
        if (phase == ReadingKind.IMAGE) commentWanted = commentWanted || richness.readComments
        if (richness.tier <= task.initial.tier ||
            (phase == ReadingKind.IMAGE && (!awaitingImagePosition || surface.position != null))) return
        val elapsed = (clock() - started).coerceAtLeast(now - started)
        val total = deadline - started
        if (elapsed >= total) return
        val plan = ReadingPolicy.extendVerticalPlan(
            richness, total, elapsed, index, actions.size - index, 1_800L, random
        )
        deadline = started + plan.totalMs
        actions = if (phase == ReadingKind.IMAGE || surface.bottom) emptyList() else plan.swipes.map { Turn(it) }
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
        val correlation = id + "-" + UUID.randomUUID()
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
                    native, ::current, correlation, { diagnosticScope }) { if (current()) reportFailure(it) }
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

    private fun swipeVertical(page: AccessibilityNodeInfo, surface: ReadingSurface, viewport: Rect): Long? {
        val coordinates = gestureTool.coordinates() ?: return null
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.VerticalSwipe(rect(viewport), VerticalSwipeDirection.UP, 520L),
            GestureExecutionContext(coordinates), "dynamic-vertical")
        val status = gestureTool.submitDirect(service, page, request, ActionStep()) { fresh ->
            if (sourceMatches(fresh)) null else DynamicReadingPage.read(fresh)
                ?.takeIf { it.kind == surface.kind && !it.bottom }?.viewport
        }
        if (status != GestureStatus.COMPLETED) {
            failureReason = "DYNAMIC_VERTICAL_" + status.name
            report(checkNotNull(failureReason), "FAULT", request.id)
            return null
        }
        index++
        return 0L
    }

    private fun enter(page: AccessibilityNodeInfo, region: Rect): Long? {
        val boundary = currentChange()
        val step = ActionStep()
        val status = try {
            gestureTool.tap(service, page, region, step) { fresh ->
                if (sourceMatches(fresh)) locateRegions(fresh)?.singleOrNull { it == region } else null
            }
        } catch (e: InterruptedException) {
            gestureTool.retire(step)
            throw e
        }
        if (status != GestureStatus.COMPLETED)
            return pageUnconfirmed("DYNAMIC_ENTRY_" + status.name)
        if (!awaitPage(boundary) { fresh ->
                val kind = if (sourceMatches(fresh)) null else DynamicReadingPage.read(fresh)?.kind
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
        val step = ActionStep()
        val status = try {
            gestureTool.submitDirect(service, page, request, step) { fresh ->
                DynamicReadingPage.read(fresh)?.takeIf {
                    it.kind == ReadingKind.IMAGE && it.position?.current == current && it.position?.total == total
                }?.viewport
            }
        } catch (e: InterruptedException) {
            gestureTool.retire(step)
            throw e
        }
        if (status != GestureStatus.COMPLETED)
            return pageUnconfirmed("DYNAMIC_HORIZONTAL_" + status.name)
        index++
        return 0L
    }

    private fun enterComments(page: AccessibilityNodeInfo, target: Rect): Long? {
        val boundary = currentChange()
        val step = ActionStep()
        val status = try {
            gestureTool.tap(service, page, target, step) { fresh ->
                DynamicReadingPage.read(fresh)?.takeIf { it.kind == ReadingKind.IMAGE }?.commentControl
            }
        } catch (e: InterruptedException) {
            gestureTool.retire(step)
            throw e
        }
        if (status != GestureStatus.COMPLETED)
            return pageUnconfirmed("DYNAMIC_COMMENT_ENTRY_" + status.name)
        if (!awaitPage(boundary) { fresh ->
                DynamicReadingPage.read(fresh)?.kind == ReadingKind.IMAGE_COMMENTS
            }) throw InterruptedException()
        phase = null
        return 0L
    }

    private fun finish(confirmedParent: AccessibilityNodeInfo? = null,
                       existing: AccessibilityNodeInfo? = null): DynamicDetailTransaction.Result? {
        retireAuxiliary()
        if (interrupted()) throw InterruptedException()
        val current = confirmedParent ?: existing ?: readRoot() ?: return run { pageUnconfirmed("DYNAMIC_RETURN_ROOT_UNAVAILABLE"); null }
        if (activeBounds(current) == null) return run { pageUnconfirmed("DYNAMIC_RETURN_ROOT_UNAVAILABLE"); null }
        if (!sourceMatches(current)) {
            val target = DynamicReadingPage.read(current)?.takeIf(::owns)?.close ?: run {
                return run { pageUnconfirmed("DYNAMIC_RETURN_CONTROL_UNAVAILABLE"); null }
            }
            val boundary = currentChange()
            val step = ActionStep()
            val status = try {
                gestureTool.tap(service, current, target, step) { fresh ->
                    DynamicReadingPage.read(fresh)?.takeIf(::owns)?.close
                }
            } catch (interrupted: InterruptedException) {
                gestureTool.retire(step)
                throw interrupted
            }
            if (status != GestureStatus.COMPLETED) {
                return run { pageUnconfirmed("DYNAMIC_RETURN_ACTION_UNCONFIRMED"); null }
            }
            if (!awaitPage(boundary, sourceMatches)) throw InterruptedException()
        }
        val reason = failureReason
        val status = when {
            failureReason != null -> DynamicDetailTransaction.Result.Status.FAILED
            else -> DynamicDetailTransaction.Result.Status.COMPLETED
        }
        if (interrupted()) return null
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                "DETAIL_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                .copy(attributes = mapOf("visit_status" to status.name) +
                    (reason?.let { mapOf("visit_reason" to it) } ?: emptyMap())),
                occurredAtNanos = System.nanoTime())
        } }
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
