package com.freedom.transactions.dynamic

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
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
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.reading.ContentRichness
import com.freedom.reading.ImageDirection
import com.freedom.reading.Richness
import com.freedom.reading.ReadingContent
import com.freedom.reading.ReadingPolicy
import com.freedom.reading.TimedSwipe
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.navigation.Navigation
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/** A direct caller supplies target locators and its real stop condition, not page samples. */
interface DynamicDetailTransaction {
    data class Result(val status: Status, val returnedToParent: Boolean, val reason: String? = null) {
        enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    }
    /** A local next-step interval is not a completed visit. */
    data class Step(val nextDelayMillis: Long?, val result: Result? = null)
    data class Fact(val transactionId: String, val reason: String, val nature: String, val actionId: String? = null)
    fun execute(live: () -> Boolean): Step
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
    observe: ((DynamicDetailTransaction.Fact) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    diagnosticRoundScope: String? = null
): DynamicDetailTransaction = DynamicReadingTransaction(service, gestureTool, DynamicText(ocr), sourceMatches, locateRegions, observation = observation, observationOrigin = observationOrigin, observe = observe, observeAction = observeAction, diagnosticRoundScope = diagnosticRoundScope)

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
    private val observe: ((DynamicDetailTransaction.Fact) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null,
    diagnosticRoundScope: String? = null
) : DynamicDetailTransaction {
    private val id = "dynamic-detail-" + UUID.randomUUID()
    private val diagnosticScope = diagnosticRoundScope?.let { "$it/$id" } ?: id
    private val running = AtomicBoolean(false)
    private var completed: DynamicDetailTransaction.Result? = null

    private enum class Kind { ENTRY, VERTICAL, HORIZONTAL, COMMENTS }
    private class Pending(
        val id: String, val kind: Kind,
        val before: ReadingSurface?, val expectedImage: Int?,
        // Only original comment-entry evidence. Losing it does not change the reading/return flow.
        var commentSourceWindow: Int? = null
    ) {
        val action = ActionStep()
        var stableAt: Long? = null
    }
    private data class Turn(val timing: TimedSwipe, val direction: ImageDirection? = null)
    private val actionConsumer = TransactionAction(service, gestureTool, origin = { id }, observeAction = observeAction, observation = observation, observationOrigin = observationOrigin)
    private val nav = Navigation(service, actionConsumer, navigationPause, observation = observation, observationOrigin = { observationOrigin?.copy(transactionId = id) })
    private val back = ActionStep()
    @Volatile private var pending: Pending? = null
    @Volatile private var entered: ReadingKind? = null
    private var phase: ReadingKind? = null
    private var started = 0L
    private var deadline = 0L
    private var actions = emptyList<Turn>()
    private var awaitingImagePosition = false
    private var index = 0
    private var commentWanted = false
    private var commentAttempted = false
    private var returnRequested = false
    private var failureReason: String? = null
    private var unconfirmedReason: String? = null
    private data class Auxiliary(
        val future: FutureTask<Pair<Int?, Int?>>,
        val content: ReadingContent,
        val initial: ContentRichness
    )
    private var auxiliary: Auxiliary? = null

    private fun retirePending() {
        val previous = pending ?: return
        pending = null
        actionConsumer.retire(previous.action)
    }

    private fun active(live: () -> Boolean) = !Thread.currentThread().isInterrupted && live()

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun activeBounds(page: AccessibilityNodeInfo): Rect? {
        if (page.packageName?.toString() != "com.immomo.momo") return null
        val window = page.window ?: return null
        return try {
            if (!window.isActive || window.id != page.windowId) null
            else Rect().also { window.getBoundsInScreen(it) }.takeIf { !it.isEmpty }
        } finally { window.recycle() }
    }

    @Suppress("DEPRECATION")
    private fun readRoot(live: () -> Boolean): AccessibilityNodeInfo? {
        if (!active(live)) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!active(live) || activeBounds(root) == null) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    private fun report(reason: String, nature: String, actionId: String? = null) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                reason, nature == "FAULT", actionId), occurredAtNanos = System.nanoTime())
        } }
        observe?.let { sink -> runCatching { sink(DynamicDetailTransaction.Fact(id, reason, nature, actionId)) } }
    }

    private fun owns(surface: ReadingSurface?) =
        surface != null && when (entered) {
            ReadingKind.IMAGE -> surface.kind == ReadingKind.IMAGE || surface.kind == ReadingKind.IMAGE_COMMENTS
            else -> surface.kind == entered
        }

    override fun execute(live: () -> Boolean): DynamicDetailTransaction.Step {
        if (!running.compareAndSet(false, true)) return DynamicDetailTransaction.Step(null)
        try {
            completed?.let { return DynamicDetailTransaction.Step(null, it) }
            if (!active(live)) {
                retirePending()
                actionConsumer.retire(back)
                retireAuxiliary()
                observation?.let { archive -> runCatching {
                    archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                        "STOPPED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
                } }
                return DynamicDetailTransaction.Step(null,
                    DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "STOPPED")
                        .also { completed = it })
            }
            while (true) {
                var plannedDelay: Long? = null
                val previousPending = pending
                val previousIndex = index
                val delay = advance(live) { interval -> plannedDelay = interval; interval }
                val progressed = pending?.let { it !== previousPending && it.action.status != null &&
                    it.action.status != GestureStatus.NOT_DISPATCHED && actionConsumer.isDrained() } == true ||
                    (pending == null && index > previousIndex && delay == 0L)
                if (completed == null && progressed) {
                    roots.forEach { it.recycle() }
                    roots.clear()
                    continue
                }
                val wait = plannedDelay
                if (completed != null || wait == null) return DynamicDetailTransaction.Step(delay, completed)
                roots.forEach { it.recycle() }
                roots.clear()
                if (!active(live)) return DynamicDetailTransaction.Step(null)
                navigationPause(wait)
                if (!active(live)) return DynamicDetailTransaction.Step(null)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            retirePending()
            actionConsumer.retire(back)
            retireAuxiliary()
            observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                    "INTERRUPTED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
            } }
            return DynamicDetailTransaction.Step(null,
                DynamicDetailTransaction.Result(DynamicDetailTransaction.Result.Status.CANCELLED, false, "INTERRUPTED")
                    .also { completed = it })
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
            running.set(false)
        }
    }

    private fun advance(live: () -> Boolean, plannedWait: (Long) -> Long): Long? {
        if (auxiliary != null && clock() >= deadline) retireAuxiliary()
        // An unresolved physical action is resumed on actual result/release facts.
        if (pending != null && !actionConsumer.isDrained()) return null
        if (pending?.action?.let { it.status == null } == true) return null
        val page = readRoot(live) ?: return null
        val atSource = sourceMatches(page)
        val observed = if (atSource) null else DynamicReadingPage.read(page)
        pending?.let { p ->
            val status = p.action.status ?: return null
            when (p.kind) {
                Kind.ENTRY -> when {
                    status == GestureStatus.NOT_DISPATCHED && atSource && locateRegions(page) != null -> retirePending()
                    status != GestureStatus.NOT_DISPATCHED && observed != null &&
                        observed.kind != ReadingKind.IMAGE_COMMENTS -> {
                        entered = observed.kind
                        retirePending()
                    }
                    atSource -> {
                        if (!stable(p)) return null
                        val regions = locateRegions(page)
                        // The source page is confirmed after the action settled. Missing
                        // old target geometry cannot prevent returning the local failure.
                        failureReason = when {
                            regions == null -> "DYNAMIC_ENTRY_TARGET_CHANGED"
                            regions.isEmpty() -> "DYNAMIC_ENTRY_TARGET_UNAVAILABLE_AFTER_ACTION"
                            else -> "DYNAMIC_ENTRY_${status.name}_NO_PROGRESS"
                        }
                        if (regions?.isNotEmpty() == true) report("DYNAMIC_ENTRY_NO_PROGRESS",
                            if (status == GestureStatus.CANCELLED) "NORMAL" else "FAULT")
                        retirePending()
                        returnRequested = true
                    }
                    else -> return pageUnconfirmed("DYNAMIC_ENTRY_UNCONFIRMED")
                }
                Kind.VERTICAL, Kind.HORIZONTAL -> {
                    if (atSource) {
                        retirePending()
                        val reason = "DYNAMIC_${p.kind.name}_UNEXPECTED_SOURCE"
                        failureReason = reason
                        if (status == GestureStatus.COMPLETED) report(reason, "FAULT", p.id)
                        returnRequested = true
                    } else {
                        val surface = observed?.takeIf(::owns)
                            ?: return pageUnconfirmed("DYNAMIC_READING_PHASE_CHANGED")
                        if (!surface.readingEvidenceComplete || surface.kind != phase ||
                            (p.kind == Kind.HORIZONTAL && surface.position == null)
                        ) {
                            // Missing local progress evidence is not a failed page identity.
                            if (clock() < deadline) return plannedWait(deadline - clock())
                            if (status != GestureStatus.NOT_DISPATCHED)
                                unconfirmedReason = unconfirmedReason ?: "DYNAMIC_${p.kind.name}_RESULT_UNCONFIRMED"
                            retirePending()
                            returnRequested = true
                            return finish(live, existing = page)
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) {
                            // No physical action consumed this scheduled opportunity.
                            // The direct caller will revisit this same step on actual facts.
                            retirePending()
                            return null
                        }
                        val progressed = if (p.kind == Kind.HORIZONTAL)
                            surface.position?.current == p.expectedImage && surface.position?.total == p.before?.position?.total
                        else surface.progress != p.before?.progress
                        if (!progressed && (p.kind == Kind.HORIZONTAL || !surface.bottom)) {
                            val settled = clock() < deadline
                            if (settled && !stable(p)) return null
                            val unchanged = if (p.kind == Kind.HORIZONTAL)
                                surface.position == p.before?.position
                            else surface.progress == p.before?.progress
                            if (settled && status == GestureStatus.COMPLETED && unchanged) {
                                val reason = "DYNAMIC_${p.kind.name}_NO_PROGRESS"
                                failureReason = failureReason ?: reason
                                report(reason, "FAULT", actionId = p.id)
                            } else {
                                // Missing or unexpected progress is not a confirmed fault,
                                // but cannot be promoted to a successful detail result.
                                unconfirmedReason = unconfirmedReason ?: "DYNAMIC_${p.kind.name}_RESULT_UNCONFIRMED"
                            }
                        }
                        // A changed image outside the intended adjacent turn is not a
                        // confirmed reading progression. Do not risk revisiting images.
                        if (p.kind == Kind.HORIZONTAL && !progressed && surface.position != p.before?.position) {
                            index = actions.size
                        } else {
                            // A dispatched or unresolved action occupies its time slot, not
                            // a successful page turn. Never replay it to make up missing progress.
                            index++
                        }
                        retirePending()
                    }
                }
                Kind.COMMENTS -> when {
                    observed?.kind == ReadingKind.IMAGE_COMMENTS -> {
                        retirePending()
                        if (observed.readingEvidenceComplete && status != GestureStatus.NOT_DISPATCHED &&
                            (observed.position == null || p.before?.position == null || observed.position == p.before.position)
                        ) {
                            phase = null
                        } else {
                            // The owned surface is confirmed, but the requested comment
                            // entry is not. Do not read it or wait on the old image index.
                            failureReason = "DYNAMIC_COMMENT_ENTRY_UNCONFIRMED"
                            returnRequested = true
                        }
                    }
                    observed?.kind == ReadingKind.IMAGE -> {
                        if (page.windowId != p.commentSourceWindow || observed.position != p.before?.position)
                            p.commentSourceWindow = null
                        if (status != GestureStatus.NOT_DISPATCHED && !stable(p)) return null
                        if (status == GestureStatus.COMPLETED && p.commentSourceWindow != null) {
                            val reason = "DYNAMIC_COMMENT_ENTRY_NO_PROGRESS"
                            failureReason = failureReason ?: reason
                            report(reason, "FAULT")
                        } else if (status != GestureStatus.NOT_DISPATCHED) {
                            unconfirmedReason = unconfirmedReason ?: "DYNAMIC_COMMENT_ENTRY_RESULT_UNCONFIRMED"
                        }
                        retirePending()
                        returnRequested = true
                    }
                    atSource -> {
                        retirePending()
                        failureReason = "DYNAMIC_COMMENT_UNEXPECTED_SOURCE"
                        if (status == GestureStatus.COMPLETED) report("DYNAMIC_COMMENT_UNEXPECTED_SOURCE", "FAULT", p.id)
                        returnRequested = true
                    }
                    else -> {
                        p.commentSourceWindow = null
                        return pageUnconfirmed("DYNAMIC_COMMENT_ENTRY_UNCONFIRMED")
                    }
                }
            }
        }
        if (returnRequested) return finish(live, existing = page)
        if (entered == null) {
            if (!atSource) return null
            var source = page
            var confirmedParent: AccessibilityNodeInfo? = null
            var regions = locateRegions(source)
            if (regions?.isEmpty() == true) {
                // Re-observe the confirmed parent before treating a temporarily
                // unavailable local target as an unperformed visit.
                source = nav.confirmed({ active(live) }, source, sourceMatches).owned() ?: return null
                confirmedParent = source
                regions = locateRegions(source)
            }
            if (regions.isNullOrEmpty()) {
                failureReason = if (regions == null) "DYNAMIC_ENTRY_TARGET_CHANGED"
                    else "DYNAMIC_ENTRY_TARGET_UNAVAILABLE"
                returnRequested = true
                return finish(live, confirmedParent)
            }
            return submit(live, source, Kind.ENTRY, tap(regions.random(random)), null)
        }
        if (atSource) {
            failureReason = "DYNAMIC_DETAIL_UNEXPECTED_SOURCE"
            returnRequested = true
            return finish(live, existing = page)
        }
        val surface = observed?.takeIf(::owns) ?: return pageUnconfirmed("DYNAMIC_DETAIL_UNCONFIRMED")
        if (surface.kind == ReadingKind.VIDEO) {
            returnRequested = true
            return finish(live, existing = page)
        }
        if (!surface.readingEvidenceComplete) {
            // Before preparation, missing content cannot create a reading plan.
            // Once the existing interval is running, its expiry is independent
            // of content completeness. The verified close still needs a live page.
            if (phase == null) return pageUnconfirmed("DYNAMIC_READING_EVIDENCE_UNAVAILABLE")
            val remaining = deadline - clock()
            if (remaining > 0) return plannedWait(remaining)
            returnRequested = true
            return finish(live, existing = page)
        }
        if (phase == null) {
            if (!plan(live, page, surface)) return null
            // The initial plan is independent of the optional worker.
            // Every action still requires current target evidence.
            if (activeBounds(page) == null) return null
        }
        var now = clock()
        if (phase != surface.kind) {
            retireAuxiliary()
            if (now < deadline) return plannedWait(deadline - now)
            returnRequested = true
            return finish(live, existing = page)
        }
        if (surface.bottom) index = actions.size
        // Expire superseded slots before any update so none can be replayed.
        while (index + 1 < actions.size && now >= started + actions[index + 1].timing.startOffsetMs) index++
        if (now < deadline) consumeAuxiliary(live, surface, now)
        now = clock()
        if (now >= deadline) {
            retireAuxiliary()
            val comment = surface.commentControl
            if (phase == ReadingKind.IMAGE && commentWanted && !commentAttempted && comment != null) {
                commentAttempted = true
                return submit(live, page, Kind.COMMENTS, tap(comment), surface)
            }
            returnRequested = true
            return finish(live, existing = page)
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
        val next = actions.getOrNull(index) ?: return if (awaitingImagePosition || auxiliary != null)
            minOf(250L, deadline - now) else plannedWait(deadline - now)
        val due = started + next.timing.startOffsetMs
        if (now < due) return if (auxiliary != null) minOf(250L, due - now) else plannedWait(due - now)
        val viewport = surface.viewport
        if (deadline - now < next.timing.durationMs) {
            index++
            return 0L
        }
        if (viewport == null) return null
        if (next.direction != null) {
            val pos = surface.position ?: return null
            if (pos.total == 1) return if (auxiliary != null) minOf(250L, deadline - now)
                else plannedWait(deadline - now)
            // Keep the planned direction, but bind the adjacent target to the live
            // image index. Crossing the terminal image can open another page.
            val left = next.direction == ImageDirection.LEFT
            if ((left && pos.current == pos.total) || (!left && pos.current == 1)) {
                index = actions.size
                return if (auxiliary != null) minOf(250L, deadline - now)
                    else plannedWait(deadline - now)
            }
            val expected = pos.current + if (left) 1 else -1
            val direction = if (left) HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
            return submit(live, page, Kind.HORIZONTAL, GestureIntent.HorizontalPagingSwipe(rect(viewport), direction), surface, expected)
        }
        return submit(live, page, Kind.VERTICAL, GestureIntent.VerticalSwipe(rect(viewport), VerticalSwipeDirection.UP, 520L), surface)
    }

    private fun plan(live: () -> Boolean, page: AccessibilityNodeInfo, surface: ReadingSurface): Boolean {
        val native = DynamicText.nativeCounts(surface.body, surface.comments)
        val content = ReadingContent(native.first, native.second, surface.images, surface.commentCount, surface.likes)
        val richness = ReadingPolicy.assess(content)
        if (!active(live)) return false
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
            val originalDeadline = deadline
            val task = startAuxiliary(live, page, surface, native, originalDeadline) { reason ->
                report(reason,
                    if (reason in setOf("DYNAMIC_OCR_REQUEST_CANCELLED", "DYNAMIC_OCR_BUSY_DEFERRED"))
                        "NORMAL" else "FAULT")
            }
            if (task != null) auxiliary = Auxiliary(task, content, richness)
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

    private fun consumeAuxiliary(live: () -> Boolean, surface: ReadingSurface, now: Long) {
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
        if (!active(live) || clock() >= deadline) return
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

    /** This is local no-progress evidence after actual drain; each advance reads a new root. */
    private fun stable(p: Pending): Boolean {
        val now = clock()
        val first = p.stableAt
        if (first == null) {
            p.stableAt = now
            return false
        }
        return now - first >= 500L
    }

    /** The existing optional worker is owned by this actual detail task. It reads one
     * real image only when the current plan can benefit, then passes pixels to OCR.
     * No native node survives this asynchronous request. */
    @Suppress("DEPRECATION")
    private fun startAuxiliary(
        live: () -> Boolean,
        page: AccessibilityNodeInfo,
        surface: ReadingSurface,
        native: Pair<Int?, Int?>,
        originalDeadline: Long,
        onFailure: (String) -> Unit
    ): FutureTask<Pair<Int?, Int?>>? {
        if (clock() >= originalDeadline || !active(live)) return null
        if (!text.available) {
            onFailure("DYNAMIC_OCR_UNAVAILABLE")
            return null
        }
        if (Build.VERSION.SDK_INT < 30) {
            onFailure("DYNAMIC_CAPTURE_UNAVAILABLE")
            return null
        }
        val windowId = page.windowId
        val windowBounds = activeBounds(page) ?: return null
        val isolated = Build.VERSION.SDK_INT >= 34
        val correlation = id + "-" + UUID.randomUUID()
        fun current() = active(live) && clock() < originalDeadline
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
            val display = if (isolated) null else
                service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                    ?.let { DisplayMetrics().also(it::getRealMetrics) }
            if (!isolated && display == null) return@FutureTask native
            val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
            val callback = object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    if (!future.complete(result)) result.hardwareBuffer.close()
                }
                override fun onFailure(errorCode: Int) {
                    future.completeExceptionally(IllegalStateException("SCREENSHOT_" + errorCode))
                }
            }
            val requestedAt = SystemClock.uptimeMillis()
            val shot = try {
                if (!current()) return@FutureTask native
                if (isolated) service.takeScreenshotOfWindow(windowId, Executor { it.run() }, callback)
                else service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() }, callback)
                future.get(minOf(2_000L, (originalDeadline - clock()).coerceAtLeast(1L)), TimeUnit.MILLISECONDS)
            } catch (failure: Exception) {
                if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
                if (failure is InterruptedException) Thread.currentThread().interrupt()
                if (current()) onFailure("DYNAMIC_CAPTURE_PLATFORM_ERROR")
                return@FutureTask native
            }
            val buffer = shot.hardwareBuffer
            try {
                if (!current() || shot.timestamp < requestedAt || shot.timestamp > SystemClock.uptimeMillis() ||
                    buffer.width !in 8..12000 || buffer.height !in 8..12000 ||
                    buffer.width.toLong() * buffer.height > 16_777_216L || !matchesContent()) return@FutureTask native
                val source = if (isolated) windowBounds else {
                    val metrics = display ?: return@FutureTask native
                    if (buffer.width != metrics.widthPixels || buffer.height != metrics.heightPixels) return@FutureTask native
                    Rect(0, 0, buffer.width, buffer.height)
                }
                val bitmap = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace) ?: return@FutureTask native
                try {
                    // On Android 11–13 only display crops are available; their bounds
                    // remain display-relative and are not represented as isolated pixels.
                    text.count(bitmap, source, surface.body, surface.comments,
                        SystemClock.elapsedRealtime() + (originalDeadline - clock()).coerceAtLeast(0L),
                        native, ::current, correlation, { diagnosticScope }) { if (current()) onFailure(it) }
                } finally { bitmap.recycle() }
            } finally { buffer.close() }
        }
        return try {
            auxiliaryWorker.execute(task)
            task
        } catch (_: RejectedExecutionException) {
            onFailure("DYNAMIC_OCR_BUSY_DEFERRED")
            null
        }
    }

    private fun submit(live: () -> Boolean, page: AccessibilityNodeInfo, kind: Kind, intent: GestureIntent,
                       before: ReadingSurface?, expected: Int? = null): Long? {
        if (!active(live) || activeBounds(page) == null) return null
        val coordinates = gestureTool.coordinates() ?: return null
        if ((kind == Kind.VERTICAL || kind == Kind.HORIZONTAL) &&
            deadline - clock() < (actions.getOrNull(index)?.timing?.durationMs ?: Long.MAX_VALUE)) {
            index++
            return 0L
        }
        val request = GestureIntentRequest(UUID.randomUUID().toString(), intent,
            GestureExecutionContext(coordinates), "dynamic-" + kind.name.lowercase())
        val step = Pending(request.id, kind, before, expected,
            page.windowId.takeIf { kind == Kind.COMMENTS && before?.position != null })
        pending = step
        val entryRegion = (intent as? GestureIntent.Tap)?.targetBounds?.let {
            Rect(it.left, it.top, it.right, it.bottom)
        }
        val submitted = actionConsumer.submit({ active(live) }, page, request, step.action) { fresh ->
            if (kind == Kind.ENTRY) {
                if (sourceMatches(fresh)) locateRegions(fresh)?.singleOrNull { it == entryRegion } else null
            } else {
                val surface = if (sourceMatches(fresh)) null else DynamicReadingPage.read(fresh)
                val current = surface?.takeIf {
                    it.kind == before?.kind
                }
                when (kind) {
                    Kind.VERTICAL -> current?.takeUnless { it.bottom }?.viewport
                    Kind.HORIZONTAL -> current?.takeIf { it.position != null && it.position == before?.position }?.viewport
                    Kind.COMMENTS -> current?.takeIf { it.position == before?.position }?.commentControl
                    Kind.ENTRY -> null
                }
            }
        }
        // A direct refusal without a tool receipt did not consume the reading slot.
        // A receipt (including NOT_DISPATCHED) follows the existing result-page path.
        if (submitted == GestureStatus.NOT_DISPATCHED && step.action.receipt == null) {
            retirePending()
            if (kind == Kind.COMMENTS) returnRequested = true
            return null
        }
        return null
    }

    private fun finish(live: () -> Boolean, confirmedParent: AccessibilityNodeInfo? = null,
                       existing: AccessibilityNodeInfo? = null): Long? {
        retireAuxiliary()
        if (!active(live)) return null
        // The navigation owner may release a root between its two observations.
        // Never retain that native object as a key for later return decisions.
        val page = confirmedParent ?: nav.returnToComponent({ active(live) }, back,
            side = { fresh ->
                if (sourceMatches(fresh)) true
                else if (DynamicReadingPage.read(fresh)?.let(::owns) == true) false
                else null
            },
            control = { fresh -> DynamicReadingPage.read(fresh)?.takeIf(::owns)?.close },
            existing = existing).owned() ?: return null
        if (activeBounds(page) == null) return null
        val reason = failureReason ?: unconfirmedReason
        val status = when {
            failureReason != null -> DynamicDetailTransaction.Result.Status.FAILED
            unconfirmedReason != null -> DynamicDetailTransaction.Result.Status.UNKNOWN
            else -> DynamicDetailTransaction.Result.Status.COMPLETED
        }
        if (!actionConsumer.isDrained() || !active(live)) return null
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.dynamic", observationOrigin, id,
                "DETAIL_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                .copy(attributes = mapOf("visit_status" to status.name) +
                    (reason?.let { mapOf("visit_reason" to it) } ?: emptyMap())),
                occurredAtNanos = System.nanoTime())
        } }
        completed = DynamicDetailTransaction.Result(status, true, reason)
        return null
    }

    private fun pageUnconfirmed(code: String): Long? {
        report(code, "NORMAL")
        return null
    }

    private fun rect(b: Rect) = ScreenRect(b.left, b.top, b.right, b.bottom)
    private fun tap(b: Rect) = GestureIntent.Tap(rect(b), rect(b), 90L)

    private companion object {
        // Original bounded no-queue optional reading worker. It owns no other business.
        val auxiliaryWorker = ThreadPoolExecutor(
            0, 1, 0L, TimeUnit.MILLISECONDS, SynchronousQueue(),
            { task -> Thread(task, "Freedom-DynamicText").apply { isDaemon = true } }
        )
    }
}
