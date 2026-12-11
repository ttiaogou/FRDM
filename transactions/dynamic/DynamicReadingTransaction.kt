package com.freedom.transactions.dynamic

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.HorizontalPagingDirection
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.reading.ImageDirection
import com.freedom.reading.ReadingContent
import com.freedom.reading.ReadingPolicy
import com.freedom.reading.TimedSwipe
import com.freedom.runtime.api.ActionResult
import com.freedom.runtime.api.ChildAuthorization
import com.freedom.runtime.api.ChildResult
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeFactKind
import com.freedom.runtime.api.RuntimeFactOutcome
import com.freedom.runtime.api.RuntimeTransaction
import com.freedom.transactions.navigation.ActionStep
import com.freedom.transactions.navigation.Navigation
import java.util.UUID
import kotlin.random.Random

/** Only the caller's current list and target evidence are supplied; detail work is autonomous. */
interface DynamicDetailTransaction : RuntimeTransaction {
    fun execute(auth: ChildAuthorization): Long?
}

fun createDynamicDetailTransaction(
    runtime: PublicRuntime,
    capture: com.freedom.runtime.api.CaptureRuntime?,
    ocr: com.freedom.ocr.OcrRecognition?,
    sourceMatches: (PageSnapshot) -> Boolean,
    // null = target changed; empty = current target temporarily unavailable.
    locateRegions: (PageSnapshot) -> List<ScreenBounds>?
): DynamicDetailTransaction = DynamicReadingTransaction(runtime, DynamicText(capture, ocr), sourceMatches, locateRegions)

/** One authorized visit; the runtime owns scheduling and physical action exclusivity. */
internal class DynamicReadingTransaction(
    private val runtime: PublicRuntime,
    private val text: DynamicText,
    private val sourceMatches: (PageSnapshot) -> Boolean,
    private val locateRegions: (PageSnapshot) -> List<ScreenBounds>?,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default
) : DynamicDetailTransaction {
    override val id = "dynamic-detail-" + UUID.randomUUID()
    override val needsPageText = true

    private enum class Kind { ENTRY, VERTICAL, HORIZONTAL, COMMENTS }
    private class Pending(
        val owner: ChildAuthorization, val version: Long, val id: String, val kind: Kind,
        val before: ReadingSurface?, val expectedImage: Int?,
        // Only original comment-entry evidence. Losing it does not change the reading/return flow.
        var commentSourceWindow: com.freedom.accessibility.api.WindowSnapshot? = null
    ) {
        @Volatile var status: GestureStatus? = null
        var stableAt: Long? = null
        var stableVersion = 0L
    }
    private data class Turn(val timing: TimedSwipe, val direction: ImageDirection? = null)
    private val nav = Navigation(runtime)
    private val back = ActionStep()
    @Volatile private var pending: Pending? = null
    private var owner: ChildAuthorization? = null
    private var entered: ReadingKind? = null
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
    // Test-only manual arrival. The parent issues this child on a verified feed.
    private var calibrationEntryAllowed = true
    private var calibrationWindow: com.freedom.accessibility.api.WindowSnapshot? = null
    private val calibrationValid = IntArray(5)
    private val calibrationSuccess = IntArray(5)
    private val calibrationInvalid = IntArray(5)
    private var calibrationDirection = HorizontalPagingDirection.LEFT
    private var calibrationNextAt = 0L
    private var calibrationWaitUntil = 0L
    private var calibrationAbort = false

    private fun calibrationSummary(completed: Boolean): String =
        (if (completed) "CAL_DONE" else "CAL_INCOMPLETE") +
            calibrationValid.indices.joinToString("") { band ->
                "_B${band}_${calibrationValid[band]}_${calibrationSuccess[band]}_${calibrationInvalid[band]}"
            }

    private fun calibrationBand(): Int = calibrationValid.indexOfFirst { it < 20 }

    private fun endCalibrationSample(auth: ChildAuthorization, step: Pending,
                                     outcome: RuntimeFactOutcome, reason: String) {
        runtime.reportWaitFact(auth, step.id, RuntimeFactKind.WAIT_ENDED, reason,
            outcome = outcome, actionId = step.id)
        pending = null
        calibrationNextAt = clock() + random.nextLong(600L, 901L)
    }

    private fun invalidateCalibrationSample(auth: ChildAuthorization, step: Pending, band: Int,
                                            reason: String, notDispatched: Boolean = false) {
        calibrationInvalid[band]++
        endCalibrationSample(auth, step, RuntimeFactOutcome.UNKNOWN,
            "CAL_B${band}_INVALID_${reason}_V${calibrationValid[band]}_S${calibrationSuccess[band]}_I${calibrationInvalid[band]}")
        // A proven non-dispatch consumes no valid sample. The next invocation
        // recognizes the live browser and submits a new trial via the normal runtime.
        // Other uncertain physical outcomes remain terminal; bound invalid attempts per band.
        calibrationAbort = !notDispatched || calibrationInvalid[band] >= 20
    }

    private fun finishCalibration(auth: ChildAuthorization, page: PageSnapshot?): Long? {
        if (!active(auth)) return null
        if (calibrationAbort) {
            return if (runtime.completeChild(auth, page?.version ?: 0L,
                    ChildResult(ChildResult.Status.FAILED, page?.let(sourceMatches) == true,
                        calibrationSummary(false)))) 1L else null
        }
        val returned = nav.returnToComponent(auth, back,
            sourceMatches = { calibrationWindow == it.window && DynamicReadingPage.read(it)?.kind == ReadingKind.IMAGE },
            destination = sourceMatches,
            control = { DynamicReadingPage.read(it)?.takeIf { surface -> surface.kind == ReadingKind.IMAGE }?.close })
            ?: return null
        if (!runtime.isPageCurrent(auth, returned)) return null
        return if (runtime.completeChild(auth, returned.version,
                ChildResult(ChildResult.Status.COMPLETED, true, calibrationSummary(true)))) 1L else null
    }

    private fun executeCalibration(auth: ChildAuthorization, page: PageSnapshot,
                                   atSource: Boolean, observed: ReadingSurface?): Long? {
        if (calibrationAbort || calibrationBand() < 0) return finishCalibration(auth, page)
        val band = calibrationBand()
        val surface = calibrationSurface(page, atSource, observed)
        val step = pending
        if (step != null) {
            val status = step.status
            if (status != null && status != GestureStatus.COMPLETED) {
                invalidateCalibrationSample(auth, step, band, status.name,
                    notDispatched = status == GestureStatus.NOT_DISPATCHED)
                return if (calibrationAbort) finishCalibration(auth, page) else null
            }
            if (clock() >= calibrationWaitUntil) {
                invalidateCalibrationSample(auth, step, band, "EVIDENCE_TIMEOUT")
                return finishCalibration(auth, page)
            }
            if (status != GestureStatus.COMPLETED || page.version <= step.version) return 250L
            val before = step.before?.position
            val after = surface?.position
            if (atSource || !calibrationEntryAllowed || (before != null && after != null && before.total != after.total)) {
                invalidateCalibrationSample(auth, step, band, "PAGE_CHANGED")
                return finishCalibration(auth, page)
            }
            if (before == null || after == null) return 250L
            val progressed = after.current == step.expectedImage
            if (!progressed && after != before) {
                invalidateCalibrationSample(auth, step, band, "UNEXPECTED_INDEX")
                return finishCalibration(auth, page)
            }
            if (!progressed && !stable(step, page)) return 250L
            calibrationValid[band]++
            if (progressed) calibrationSuccess[band]++
            endCalibrationSample(auth, step,
                if (progressed) RuntimeFactOutcome.SUCCESS else RuntimeFactOutcome.FAILURE,
                "CAL_B${band}_FROM${before.current}_TO${after.current}_V${calibrationValid[band]}_S${calibrationSuccess[band]}_I${calibrationInvalid[band]}")
            if (calibrationBand() < 0) return finishCalibration(auth, page)
            return (calibrationNextAt - clock()).coerceAtLeast(1L)
        }
        val position = surface?.position ?: return 500L
        val viewport = surface.viewport ?: return 500L
        if (clock() < calibrationNextAt) return calibrationNextAt - clock()
        if (position.current == position.total) calibrationDirection = HorizontalPagingDirection.RIGHT
        if (position.current == 1) calibrationDirection = HorizontalPagingDirection.LEFT
        if (!active(auth) || !runtime.isPageCurrent(auth, page)) return null
        val coordinates = runtime.gestureCoordinates(auth, page) ?: return null
        val expected = position.current + if (calibrationDirection == HorizontalPagingDirection.LEFT) 1 else -1
        val request = GestureIntentRequest(UUID.randomUUID().toString(),
            GestureIntent.HorizontalPagingSwipe(rect(viewport), calibrationDirection, band),
            GestureExecutionContext(coordinates), "horizontal-calibration")
        val next = Pending(auth, page.version, request.id, Kind.HORIZONTAL, surface, expected)
        pending = next
        calibrationWaitUntil = clock() + 8_000L
        runtime.reportWaitFact(auth, next.id, RuntimeFactKind.WAIT_STARTED,
            "CAL_B${band}_FROM${position.current}_EXPECT${expected}",
            waitObject = "CALIBRATION_PAGE_RESULT", waitLimitMs = 8_000L,
            outcome = RuntimeFactOutcome.UNKNOWN, actionId = next.id)
        return when (val submitted = runtime.submitAction(auth, page.version, request)) {
            is ActionResult.Submitted -> 250L
            is ActionResult.Rejected -> {
                val transient = submitted.reason in setOf(ActionResult.Reason.STALE_PAGE,
                    ActionResult.Reason.NOT_AVAILABLE, ActionResult.Reason.ACTION_PENDING)
                invalidateCalibrationSample(auth, next, band, submitted.reason.name,
                    notDispatched = transient)
                if (calibrationAbort) finishCalibration(auth, page) else null
            }
        }
    }

    override fun onActionResult(receipt: RuntimeActionReceipt) {
        pending?.let {
            if (receipt.authorization === it.owner && receipt.pageVersion == it.version && receipt.result.id == it.id)
                it.status = receipt.result.status
        }
        nav.receipt(receipt)
    }

    private fun active(auth: ChildAuthorization) =
        !Thread.currentThread().isInterrupted && auth.owner == id &&
            runtime.isCurrent(auth)

    private fun owns(surface: ReadingSurface?) =
        surface != null && when (entered) {
            ReadingKind.IMAGE -> surface.kind == ReadingKind.IMAGE || surface.kind == ReadingKind.IMAGE_COMMENTS
            else -> surface.kind == entered
        }

    private fun calibrationSurface(
        page: PageSnapshot,
        atSource: Boolean,
        observed: ReadingSurface?
    ): ReadingSurface? {
        if (atSource) {
            calibrationEntryAllowed = true
            calibrationWindow = null
            return null
        }
        if (!calibrationEntryAllowed) return null
        if (observed != null && observed.kind != ReadingKind.IMAGE) {
            // Wrong destination: wait for a confirmed return to the feed.
            calibrationEntryAllowed = false
            calibrationWindow = null
            return null
        }
        val surface = observed ?: return null
        // Layout expansion within the same active image-browser window does not
        // change the selected window identity. Each command still binds fresh bounds.
        if (calibrationWindow?.let {
                it.windowId != page.window.windowId ||
                    it.packageName != page.window.packageName || it.type != page.window.type
            } == true) {
            calibrationEntryAllowed = false
            calibrationWindow = null
            return null
        }
        if ((surface.position?.total ?: 0) < 2 || surface.viewport == null) return null
        calibrationWindow = page.window
        return surface
    }

    override fun execute(auth: ChildAuthorization): Long? {
        if (!active(auth) || (owner != null && owner !== auth)) return null
        val firstInvocation = owner == null
        owner = auth
        val page = ((if (firstInvocation) runtime.currentPage(auth) else null)
            ?: (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value)
            ?.takeIf { runtime.isPageCurrent(auth, it) }
        if (page == null) {
            if (auth.scopedRun) {
                val step = pending
                if (step?.status == GestureStatus.NOT_DISPATCHED) {
                    invalidateCalibrationSample(auth, step, calibrationBand(), "NOT_DISPATCHED",
                        notDispatched = true)
                } else if (step != null && clock() >= calibrationWaitUntil) {
                    invalidateCalibrationSample(auth, step, calibrationBand(), "EVIDENCE_TIMEOUT")
                }
                if (calibrationAbort) return finishCalibration(auth, null)
            }
            return null
        }
        val atSource = sourceMatches(page)
        val observed = if (atSource) null else DynamicReadingPage.read(page)
        if (auth.scopedRun) return executeCalibration(auth, page, atSource, observed)
        pending?.let { p ->
            val status = p.status ?: return null
            if (page.version <= p.version) return null
            when (p.kind) {
                Kind.ENTRY -> when {
                    status == GestureStatus.NOT_DISPATCHED && atSource && locateRegions(page) != null -> pending = null
                    status != GestureStatus.NOT_DISPATCHED && observed != null &&
                        observed.kind != ReadingKind.IMAGE_COMMENTS && !atSource -> {
                        entered = observed.kind
                        pending = null
                    }
                    atSource -> {
                        val regions = locateRegions(page)
                        if (!stable(p, page)) return 500L
                        // The source page is confirmed after the action settled. Missing
                        // old target geometry cannot prevent returning the local failure.
                        failureReason = when {
                            regions == null -> "DYNAMIC_ENTRY_TARGET_CHANGED"
                            regions.isEmpty() -> "DYNAMIC_ENTRY_TARGET_UNAVAILABLE_AFTER_ACTION"
                            else -> "DYNAMIC_ENTRY_${status.name}_NO_PROGRESS"
                        }
                        if (regions?.isNotEmpty() == true) runtime.reportPageFact(auth, "DYNAMIC_ENTRY_NO_PROGRESS",
                            faultConfirmed = status == GestureStatus.COMPLETED)
                        pending = null
                        returnRequested = true
                    }
                    else -> return pageUnconfirmed(auth, "DYNAMIC_ENTRY_UNCONFIRMED")
                }
                Kind.VERTICAL, Kind.HORIZONTAL -> {
                    if (atSource) {
                        pending = null
                        failureReason = "DYNAMIC_${p.kind.name}_UNEXPECTED_SOURCE"
                        returnRequested = true
                    } else {
                        val surface = observed?.takeIf(::owns)
                            ?: return pageUnconfirmed(auth, "DYNAMIC_READING_PHASE_CHANGED")
                        if (surface.kind != phase || (p.kind == Kind.HORIZONTAL && surface.position == null)) {
                            // Missing local progress evidence is not a failed page identity.
                            if (clock() < deadline) return 250L
                            pending = null
                            returnRequested = true
                            return finish(auth)
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) {
                            // No physical action consumed this scheduled opportunity.
                            // Let the existing runtime recheck/backoff drive the next step.
                            pending = null
                            return null
                        }
                        val progressed = if (p.kind == Kind.HORIZONTAL)
                            surface.position?.current == p.expectedImage && surface.position?.total == p.before?.position?.total
                        else surface.progress != p.before?.progress
                        if (!progressed && clock() < deadline && !surface.bottom) {
                            if (!stable(p, page)) return 250L
                            if (status == GestureStatus.COMPLETED) {
                                val unchanged = if (p.kind == Kind.HORIZONTAL)
                                    surface.position == p.before?.position
                                else surface.progress == p.before?.progress
                                if (unchanged) runtime.reportPageFact(auth,
                                    "DYNAMIC_${p.kind.name}_NO_PROGRESS", faultConfirmed = true)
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
                        pending = null
                    }
                }
                Kind.COMMENTS -> when {
                    observed?.kind == ReadingKind.IMAGE_COMMENTS -> {
                        pending = null
                        if (status != GestureStatus.NOT_DISPATCHED &&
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
                        if (page.window != p.commentSourceWindow || observed.position != p.before?.position)
                            p.commentSourceWindow = null
                        if (status != GestureStatus.NOT_DISPATCHED && !stable(p, page)) return 500L
                        if (status == GestureStatus.COMPLETED && p.commentSourceWindow != null)
                            runtime.reportPageFact(auth, "DYNAMIC_COMMENT_ENTRY_NO_PROGRESS", faultConfirmed = true)
                        pending = null
                        returnRequested = true
                    }
                    atSource -> {
                        pending = null
                        failureReason = "DYNAMIC_COMMENT_UNEXPECTED_SOURCE"
                        returnRequested = true
                    }
                    else -> {
                        p.commentSourceWindow = null
                        return pageUnconfirmed(auth, "DYNAMIC_COMMENT_ENTRY_UNCONFIRMED")
                    }
                }
            }
        }
        if (returnRequested) return finish(auth)
        if (entered == null) {
            if (!atSource) return null
            var source = page
            var regions = locateRegions(source)
            if (regions?.isEmpty() == true) {
                // Re-observe the confirmed parent before treating a temporarily
                // unavailable local target as an unperformed visit.
                source = nav.confirmed(auth, source, sourceMatches) ?: return null
                regions = locateRegions(source)
            }
            if (regions.isNullOrEmpty()) {
                failureReason = if (regions == null) "DYNAMIC_ENTRY_TARGET_CHANGED"
                    else "DYNAMIC_ENTRY_TARGET_UNAVAILABLE"
                returnRequested = true
                return finish(auth)
            }
            return submit(auth, source, Kind.ENTRY, tap(regions.random(random)), null)
        }
        if (atSource) {
            failureReason = "DYNAMIC_DETAIL_UNEXPECTED_SOURCE"
            returnRequested = true
            return finish(auth)
        }
        val surface = observed?.takeIf(::owns) ?: return pageUnconfirmed(auth, "DYNAMIC_DETAIL_UNCONFIRMED")
        if (surface.kind == ReadingKind.VIDEO) {
            returnRequested = true
            return finish(auth)
        }
        if (phase == null) {
            if (!plan(auth, page, surface)) return null
            // Preparation consumes detached facts. Subsequent page-dependent steps
            // still require a current owned surface, not the pre-OCR page.
            if (!runtime.isPageCurrent(auth, page)) return null
        }
        val now = clock()
        if (phase != surface.kind) {
            if (now < deadline) return 250L
            returnRequested = true
            return finish(auth)
        }
        if (surface.bottom) index = actions.size
        if (now >= deadline) {
            val comment = surface.commentControl
            if (phase == ReadingKind.IMAGE && commentWanted && !commentAttempted && comment != null) {
                commentAttempted = true
                return submit(auth, page, Kind.COMMENTS, tap(comment), surface)
            }
            returnRequested = true
            return finish(auth)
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
        // Expire superseded time slots instead of catching up missed gestures.
        while (index + 1 < actions.size && now >= started + actions[index + 1].timing.startOffsetMs) index++
        val next = actions.getOrNull(index) ?: return if (awaitingImagePosition)
            minOf(250L, deadline - now) else (deadline - now).coerceAtLeast(1L)
        val due = started + next.timing.startOffsetMs
        if (now < due) return (due - now).coerceAtLeast(1L)
        val viewport = surface.viewport
        if (deadline - now < next.timing.durationMs) {
            index++
            return 1L
        }
        if (viewport == null) return minOf(250L, deadline - now)
        if (next.direction != null) {
            val pos = surface.position ?: return minOf(250L, deadline - now)
            if (pos.total == 1) return (deadline - now).coerceAtLeast(1L)
            // Keep the planned direction, but bind the adjacent target to the live
            // image index. Crossing the terminal image can open another page.
            val left = next.direction == ImageDirection.LEFT
            if ((left && pos.current == pos.total) || (!left && pos.current == 1)) {
                index = actions.size
                return (deadline - now).coerceAtLeast(1L)
            }
            val expected = pos.current + if (left) 1 else -1
            val direction = if (left) HorizontalPagingDirection.LEFT else HorizontalPagingDirection.RIGHT
            return submit(auth, page, Kind.HORIZONTAL, GestureIntent.HorizontalPagingSwipe(rect(viewport), direction), surface, expected)
        }
        return submit(auth, page, Kind.VERTICAL, GestureIntent.VerticalSwipe(rect(viewport), VerticalSwipeDirection.UP, 520L), surface)
    }

    private fun plan(auth: ChildAuthorization, page: PageSnapshot, surface: ReadingSurface): Boolean {
        val (body, comments) = text.count(auth, page, surface.body, surface.comments) { reason ->
            runtime.reportPageFact(auth, reason, faultConfirmed = false)
        }
        if (!active(auth)) return false
        // The approved reading interval starts after content preparation, not before OCR.
        val start = clock()
        val richness = ReadingPolicy.assess(ReadingContent(body, comments, surface.images, surface.commentCount, surface.likes))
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
        return true
    }

    private fun stable(p: Pending, page: PageSnapshot): Boolean {
        val first = p.stableAt
        if (first == null) {
            p.stableAt = page.capturedAtMillis
            p.stableVersion = page.version
            return false
        }
        return page.version > p.stableVersion && page.capturedAtMillis - first >= 500L
    }

    private fun submit(auth: ChildAuthorization, page: PageSnapshot, kind: Kind, intent: GestureIntent,
                       before: ReadingSurface?, expected: Int? = null): Long? {
        if (!active(auth) || !runtime.isPageCurrent(auth, page)) return null
        val coordinates = runtime.gestureCoordinates(auth, page) ?: return null
        if ((kind == Kind.VERTICAL || kind == Kind.HORIZONTAL) &&
            deadline - clock() < (actions.getOrNull(index)?.timing?.durationMs ?: Long.MAX_VALUE)) {
            index++
            return 1L
        }
        val request = GestureIntentRequest(UUID.randomUUID().toString(), intent,
            GestureExecutionContext(coordinates), "dynamic-" + kind.name.lowercase())
        val step = Pending(auth, page.version, request.id, kind, before, expected,
            page.window.takeIf { kind == Kind.COMMENTS && before?.position != null })
        pending = step
        return when (val submitted = runtime.submitAction(auth, page.version, request)) {
            is ActionResult.Submitted -> 250L
            is ActionResult.Rejected -> {
                if (submitted.reason == ActionResult.Reason.ACTION_PENDING) {
                    if (step.status == null) step.status = GestureStatus.UNKNOWN
                } else {
                    pending = null
                    if (kind == Kind.COMMENTS) returnRequested = true
                }
                null
            }
        }
    }

    private fun finish(auth: ChildAuthorization): Long? {
        if (!active(auth)) return null
        val page = nav.returnToComponent(auth, back,
            sourceMatches = { !sourceMatches(it) && owns(DynamicReadingPage.read(it)) },
            destination = sourceMatches,
            control = { DynamicReadingPage.read(it)?.takeIf(::owns)?.close }) ?: return null
        if (!runtime.isPageCurrent(auth, page)) return null
        val reason = failureReason
        val status = if (reason == null) ChildResult.Status.COMPLETED else ChildResult.Status.FAILED
        return if (runtime.completeChild(auth, page.version, ChildResult(status, true, reason))) 500L else null
    }

    private fun pageUnconfirmed(auth: ChildAuthorization, code: String): Long? {
        runtime.reportPageFact(auth, code, faultConfirmed = false)
        return null
    }

    private fun rect(b: ScreenBounds) = ScreenRect(b.left, b.top, b.right, b.bottom)
    private fun tap(b: ScreenBounds) = GestureIntent.Tap(rect(b), rect(b), 90L)
}
