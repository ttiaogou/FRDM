package com.freedom.accessibility.api

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import com.freedom.accessibility.service.FreedomAccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong

data class AccessibilityTarget(
    val packageName: String
) {
    init {
        require(packageName.isNotBlank() && packageName == packageName.trim())
        require(packageName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")))
    }
}

enum class AccessibilityAuthorization { GRANTED, NOT_GRANTED, UNKNOWN }

data class AccessibilityStatus(
    val authorization: AccessibilityAuthorization,
    val bound: Boolean,
    val initialized: Boolean,
    val interruptCount: Long,
    val target: AccessibilityTarget?,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val configurationApplied: Boolean,
    /** Raw platform evidence revision; not a business page identity. */
    val windowRevision: Long = 0L,
    /** Window/state signals, not ordinary content events or business identity. */
    val windowTopologyRevision: Long = 0L
) {
    /** Actual platform read prerequisites only; never a business admission decision. */
    fun rejection(): ReadRejection? =
        platformReadRejection(authorization, bound, initialized, target != null, configurationApplied)

    /** Connection/configuration identity without content or topology revisions. */
    fun scope(): AccessibilityStatus = copy(windowRevision = 0L, windowTopologyRevision = 0L)
}

/** One definition shared by the live connection and its detached status fact. */
internal fun platformReadRejection(
    authorization: AccessibilityAuthorization,
    bound: Boolean,
    initialized: Boolean,
    hasTarget: Boolean,
    configurationApplied: Boolean
): ReadRejection? = when {
    authorization == AccessibilityAuthorization.UNKNOWN -> ReadRejection.AUTHORIZATION_UNKNOWN
    authorization != AccessibilityAuthorization.GRANTED -> ReadRejection.NOT_AUTHORIZED
    !bound -> ReadRejection.DISCONNECTED
    !initialized -> ReadRejection.INITIALIZING
    !hasTarget -> ReadRejection.NOT_CONFIGURED
    !configurationApplied -> ReadRejection.CONFIGURATION_PENDING
    else -> null
}

data class NormalizedAccessibilityEvent(
    val eventType: Int,
    val sourcePackage: String?,
    val windowId: Int,
    val eventTimeMillis: Long,
    val sequence: Long,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val contentChangeTypes: Int,
    val invalidationOnly: Boolean = false,
    // Source revision at normalization, not the subscriber's later delivery time.
    val windowRevision: Long? = null,
    /** Indistinguishable adjacent topology notification; delivery and revision remain unchanged. */
    val repeatedObservation: Boolean = false
)

/** Detached screen coordinates; unlike IntArray, cannot be modified by callers. */
data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    private fun hasArea() = left < right && top < bottom

    fun intersect(b: ScreenBounds): ScreenBounds? =
        ScreenBounds(maxOf(left, b.left), maxOf(top, b.top), minOf(right, b.right), minOf(bottom, b.bottom))
            .takeIf { it.hasArea() }

    fun subtract(b: ScreenBounds): List<ScreenBounds> {
        val i = intersect(b) ?: return listOf(this)
        return listOf(
            ScreenBounds(left, top, right, i.top),
            ScreenBounds(left, i.bottom, right, bottom),
            ScreenBounds(left, i.top, i.left, i.bottom),
            ScreenBounds(i.right, i.top, right, i.bottom)
        ).filter { it.hasArea() }
    }
}

data class WindowSnapshot(
    val windowId: Int,
    val packageName: String,
    val type: Int,
    val bounds: ScreenBounds,
    val isActive: Boolean,
    val isFocused: Boolean
)

class NodeSnapshot(
    val className: String?,
    val viewId: String?,
    val text: String?,
    val contentDescription: String?,
    val bounds: ScreenBounds,
    val visibleToUser: Boolean,
    val clickable: Boolean,
    children: List<NodeSnapshot>,
    val truncated: Boolean,
    val editable: Boolean = false,
    val enabled: Boolean = false,
    val password: Boolean = false,
    val longClickable: Boolean = false,
    val scrollable: Boolean = false,
    val selected: Boolean = false,
    /** Read-only platform action availability, not permission to execute a node action. */
    val canScrollForward: Boolean? = null,
    val canScrollBackward: Boolean? = null,
    /** Read-only interaction structure; not a grant of platform node actions. */
    val focusable: Boolean? = null,
    val hasClickAction: Boolean? = null,
    val originalChildCount: Int? = null,
    val indexInParent: Int? = null,
    val depth: Int? = null,
    val boundsInParent: ScreenBounds? = null,
    val focused: Boolean? = null,
    val accessibilityFocused: Boolean? = null,
    val checkable: Boolean? = null,
    val checked: Boolean? = null,
    val contextClickable: Boolean? = null,
    val dismissable: Boolean? = null,
    val drawingOrder: Int? = null,
    val importantForAccessibility: Boolean? = null,
    val rowCount: Int? = null,
    val columnCount: Int? = null,
    val rowIndex: Int? = null,
    val columnIndex: Int? = null,
    val rowSpan: Int? = null,
    val columnSpan: Int? = null,
    actionIds: List<Int> = emptyList(),
    val classNameRead: FieldRead = FieldRead.UNKNOWN,
    val viewIdRead: FieldRead = FieldRead.UNKNOWN,
    val textRead: FieldRead = FieldRead.UNKNOWN,
    val contentDescriptionRead: FieldRead = FieldRead.UNKNOWN,
    childGaps: List<ChildGap> = emptyList()
) {
    /** Completeness of an individual platform field, not page freshness or subtree coverage.
     * COMPLETE includes a platform-returned null or empty value; it does not prove UI absence.
     * UNKNOWN means no field-level read evidence was supplied. */
    enum class FieldRead { COMPLETE, TRUNCATED, NOT_REQUESTED, SUPPRESSED, UNKNOWN }

    /** Actual omission of direct child slots in this sampled parent. A range
     * includes the unread suffix when traversal stops, not a claim that each
     * child was attempted. STALE means the read's current check failed, not
     * that a particular UI component disappeared. Unrecorded gaps stay unknown. */
    data class ChildGap(val firstIndex: Int, val endIndexExclusive: Int, val reason: ReadRejection) {
        init {
            require(firstIndex >= 0 && endIndexExclusive > firstIndex)
        }
    }

    /** Evidence from the consumer's existing search of its actual relevant scope.
     * Count distinct confirmed matches, not repeated references to a node.
     * Structure coverage concerns that scope only; null means unproven coverage.
     * Keep each unresolved candidate's actual fixed reason code (no page content).
     * An unresolved candidate must contribute a reason, even when its cause is unknown.
     * This describes the sampled evidence, never its currentness or operation authority. */
    class ScopeProof(
        val matchCount: Int,
        val structureCoverage: Boolean?,
        unresolvedReasons: Set<String>
    ) {
        init {
            require(matchCount >= 0)
        }

        val unresolvedReasons: Set<String> =
            Collections.unmodifiableSet(LinkedHashSet(unresolvedReasons))

        /** All relevant slots and candidate judgments are accounted for. */
        val exhaustive: Boolean
            get() = structureCoverage == true && unresolvedReasons.isEmpty()

        val exists: Boolean?
            get() = when {
                matchCount > 0 -> true
                exhaustive -> false
                else -> null
            }

        val unique: Boolean?
            get() = when {
                matchCount > 1 -> false
                exhaustive -> matchCount == 1
                else -> null
            }
    }

    val children: List<NodeSnapshot> = Collections.unmodifiableList(ArrayList(children))
    val actionIds: List<Int> = Collections.unmodifiableList(ArrayList(actionIds))
    val childGaps: List<ChildGap> = if (childGaps.isEmpty()) emptyList()
        else Collections.unmodifiableList(ArrayList(childGaps))

    /** Whether every reported direct child slot was captured in order.
     * Null means the count or index evidence was not recorded. This is only
     * structural coverage of the sampled nodes, not field or temporal completeness. */
    val directChildrenComplete: Boolean? = when {
        originalChildCount == null -> null
        this.children.size != originalChildCount -> false
        this.children.withIndex().any { (index, child) ->
            child.indexInParent != null && child.indexInParent != index
        } -> false
        this.children.any { it.indexInParent == null } -> null
        else -> true
    }

    /** Existence of an exact resource ID in this raw sampled subtree.
     * A proven match survives unrelated omissions; absence needs every relevant
     * child slot and ID field. No text or class completeness is required. */
    fun viewIdPresence(id: String): Boolean? {
        if (viewIdRead == FieldRead.COMPLETE && viewId == id) return true
        var unknown = viewIdRead != FieldRead.COMPLETE ||
            directChildrenComplete != true || childGaps.isNotEmpty()
        for (child in children) {
            when (child.viewIdPresence(id)) {
                true -> return true
                null -> unknown = true
                false -> Unit
            }
        }
        return if (unknown) null else false
    }

    /** Structural coverage of this node and its descendants. Compute bottom-up
     * from the same immutable child evidence, without another platform traversal.
     * A known missing slot takes precedence over an unrecorded child count/index. */
    val subtreeStructureComplete: Boolean? = when {
        directChildrenComplete == false || this.children.any { it.subtreeStructureComplete == false } -> false
        directChildrenComplete == null || this.children.any { it.subtreeStructureComplete == null } -> null
        else -> true
    }
}

data class PageSnapshot(
    val version: Long,
    /** Correlation with the user's work session, not a business authorization. */
    val generation: Long,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val window: WindowSnapshot,
    val capturedAtMillis: Long,
    val nodes: NodeSnapshot,
    /** Global content revision observed before the node query, not a local node identity. */
    val windowRevision: Long,
    /** Primary read limitation; temporal and structural limitations may coexist. */
    val partialReason: ReadRejection? = null,
    /** Revision observed at the final capture check, after the window recheck.
     * Equality with windowRevision does not prove atomic sampling or local completeness. */
    val windowRevisionAfterCapture: Long? = null,
    /** Revision at the most recent delivery check for this returned observation.
     * Null means unrecorded; neither equality nor topology alone grants current-use authority. */
    val windowRevisionAtDeliveryCheck: Long? = windowRevisionAfterCapture,
    /** Original read limitation stage, not a new currentness or authorization condition. */
    val queryStage: String? = null
) {
    init { require(generation > 0) }

    /** Exact sampled platform scope only. The source must separately prove
     * that this is its retained sample; this predicate never grants write access. */
    fun matchesPlatform(status: AccessibilityStatus): Boolean =
        status.rejection() == null &&
            status.connectionGeneration == connectionGeneration &&
            status.configurationGeneration == configurationGeneration &&
            status.windowRevision == windowRevision &&
            status.target?.packageName == window.packageName

    /** Only the observed content-revision interval of this detached sample.
     * False means a recorded revision differs; null means insufficient revision
     * evidence. True is not atomic sampling, local coverage, current page identity,
     * transaction ownership, or permission to write. */
    val sampledRevisionsUnchanged: Boolean?
        get() = when {
            windowRevisionAfterCapture?.let { it != windowRevision } == true ||
                windowRevisionAtDeliveryCheck?.let { it != windowRevision } == true -> false
            windowRevisionAfterCapture == null || windowRevisionAtDeliveryCheck == null -> null
            else -> true
        }
}

/** A request for actual sample age/version, never a business admission condition. */
sealed interface PageDemand {
    object Existing : PageDemand
    object Current : PageDemand
    data class Independent(val afterVersion: Long? = null, val notBeforeMillis: Long? = null) : PageDemand

    fun acceptsSample(evidence: PageSnapshot, existing: Boolean): Boolean = when (this) {
        Existing, Current -> true
        is Independent ->
            (!existing || afterVersion != null || notBeforeMillis != null) &&
                (afterVersion == null || evidence.version > afterVersion) &&
                (notBeforeMillis == null || evidence.capturedAtMillis >= notBeforeMillis)
    }
}

/** Preserve the original result where the caller needs its rejection or partial reason. */
fun pageOrNull(result: AccessibilityReadResult<PageSnapshot>): PageSnapshot? = when (result) {
    is AccessibilityReadResult.Success -> result.value
    is AccessibilityReadResult.Partial -> result.value
    is AccessibilityReadResult.Rejected -> null
}

/** Counters belong to the current process; overflow is never reported as delivery. */
data class EventDeliveryStats(
    val subscribers: Int,
    val pending: Int,
    val coalesced: Long,
    val overflowContent: Long,
    val overflowWindow: Long,
    val staleDiscarded: Long,
    val observerFailures: Long
)

sealed interface AccessibilityReadResult<out T> {
    data class Success<T>(
        val value: T
    ) : AccessibilityReadResult<T>

    data class Partial<T>(
        val value: T,
        val reason: ReadRejection,
        /** Stage where the actual read limitation was established, if known. */
        val queryStage: String? = null
    ) : AccessibilityReadResult<T>

    data class Rejected(
        val reason: ReadRejection,
        val obstruction: WindowObstruction? = null,
        val captureStage: CaptureStage? = null,
        val screenshotErrorCode: Int? = null,
        val queryStage: String? = null,
        /** Structural scope of a request refused by a still-held timed-out business slot.
         * Authorization is UNKNOWN here; runtime must match its already checked authority. */
        val queryBlockedScope: AccessibilityStatus? = null
    ) : AccessibilityReadResult<Nothing>
}

/** Fixed diagnostic codes, never business admission or permission. */
internal enum class QueryOperation { ACTIVE_WINDOW, NODE_SNAPSHOT, ACTION_WINDOW, EDITOR }
internal enum class QueryStage { ADMISSION, PRE_READ_SCOPE, WINDOW_SELECTION, ROOT_IDENTITY, TREE_TRAVERSAL, WINDOW_RECHECK, POST_READ_SCOPE, POST_READ_CONTENT, PLATFORM_CALL, QUERY, WAIT_DEADLINE, WAIT_INTERRUPTED, TIMED_OUT_SLOT_OCCUPIED }

/** Read-only fault evidence is distinct from the existing business image contract. */
enum class CapturePurpose { BUSINESS, FAULT_EVIDENCE }

enum class CaptureStage {
    FAULT_SCOPE, TARGET_WINDOW, READ_ADMISSION, PRE_CAPTURE,
    PLATFORM_UNSUPPORTED, PLATFORM_REQUEST, PLATFORM_CALLBACK, PLATFORM_TIMEOUT,
    PLATFORM_IN_FLIGHT, PLATFORM_INTERVAL,
    FRAME_VALIDATION, IMAGE_CONVERSION, POST_CAPTURE
}

/** Detached obstruction evidence, never a live window, package name or node label. */
data class WindowObstruction(
    val windowId: Int,
    val windowType: Int,
    val layer: Int,
    val bounds: ScreenBounds,
    val actionArea: ScreenBounds,
    val rootOwner: Owner,
    val visualizationTitle: Boolean,
    val visualizationMarker: Boolean,
    val verifiedVisualization: Boolean
) {
    enum class Owner { SELF, OTHER, UNKNOWN }
}

enum class ReadRejection { NOT_AUTHORIZED, AUTHORIZATION_UNKNOWN, NOT_CONFIGURED, INITIALIZING, CONFIGURATION_PENDING, NOT_TARGET, NO_WINDOW, DISCONNECTED, STALE, BUDGET_EXCEEDED, PLATFORM_ERROR, BUSY, CALLER_THREAD, SUBSCRIBER_LIMIT, WINDOW_PACKAGE_UNKNOWN, NODE_UNAVAILABLE, BUDGET_TIME, BUDGET_NODES, BUDGET_DEPTH, BUDGET_FIELD, EVIDENCE_UNKNOWN, AMBIGUOUS_WINDOW }

interface AccessibilityObserver {
    fun onEvent(event: NormalizedAccessibilityEvent)
}

/** Detached target selected from a fresh authorized page; no live node is retained. */
data class EditorTarget(
    val viewId: String,
    val className: String,
    val bounds: ScreenBounds
)

sealed interface EditorOperation {
    data object Read : EditorOperation

    class Replace(
        val expected: String,
        val replacement: String
    ) : EditorOperation
}

sealed interface EditorOutcome {
    class Text(
        val value: String
    ) : EditorOutcome

    data object Accepted : EditorOutcome

    data object Unknown : EditorOutcome

    data class Rejected(
        val reason: Reason,
        val queryBlockedScope: AccessibilityStatus? = null,
        /** Actual read limitation, independent of the input outcome classification. */
        val readReason: ReadRejection? = null,
        val queryStage: String? = null
    ) : EditorOutcome

    enum class Reason { TARGET_LOST, CONTENT_CONFLICT, NOT_WRITTEN, CANCELLED, BUSY, UNAVAILABLE }
}

/** Only the runtime supplies final admission to its existing operation channel.
 * The admitted platform call runs outside the state lock; the slot is held until it returns. */
fun interface EditorDispatchGuard {
    fun execute(operation: () -> EditorOutcome): EditorOutcome
}

/** Caller owns the detached image and must close it. Coordinates are screen-space. */
class WindowImage internal constructor(
    val bitmap: Bitmap,
    val bounds: ScreenBounds,
    val sourceBounds: ScreenBounds,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val pixelLeft: Int,
    val pixelTop: Int,
    /** False means a display-region crop that may contain other visible windows. */
    val windowIsolated: Boolean,
    val frameUptimeMillis: Long? = null
) : AutoCloseable {
    override fun close() {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

/** User settings and target selection only; no platform reads, actions or subscriptions. */
interface AccessibilityControl {
    fun status(): AccessibilityStatus

    fun setTarget(target: AccessibilityTarget?): AccessibilityStatus

    fun accessibilitySettingsComponent(): ComponentName

    fun accessibilitySettingsIntent(): Intent
}

/** Platform capability supplied only to the single runtime owner. */
interface AccessibilityClient {
    fun status(): AccessibilityStatus

    fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable>

    fun eventStats(): AccessibilityReadResult<EventDeliveryStats>

    /** Synchronous platform reads: call off the Android main thread. Business queries,
     * the shared platform screenshot channel have separate bounded slots. */
    fun activeWindow(): AccessibilityReadResult<WindowSnapshot>

    /** Business reads specify a window. Fault reads select the live authorized target
     * inside the same bounded traversal, without a preceding business query. */
    fun nodeSnapshot(
        windowId: Int?,
        includeText: Boolean = false,
        purpose: CapturePurpose = CapturePurpose.BUSINESS,
        onWindowSelected: ((WindowSnapshot) -> Unit)? = null
    ): AccessibilityReadResult<NodeSnapshot>

    /** Bounded action-lane evidence. A first dispatch requests a detached tree
     * with its normal field policy; retained-pointer continuations need topology only. */
    fun validateActionWindow(
        expected: WindowSnapshot,
        area: ScreenBounds,
        includeText: Boolean?
    ): AccessibilityReadResult<NodeSnapshot?> = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)

    /** Internal platform access for the runtime's authorized editor operation only. */
    fun accessEditor(
        window: WindowSnapshot,
        target: EditorTarget,
        operation: EditorOperation,
        guard: EditorDispatchGuard
    ): EditorOutcome = EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE)

    /** One bounded platform image request. A business request supplies its exact
     * window and region. Fault evidence selects the current configured target inside
     * the same capture operation; the optional callback reports the selected window. */
    fun captureWindow(
        expected: WindowSnapshot?,
        expectedStatus: AccessibilityStatus,
        region: ScreenBounds?,
        purpose: CapturePurpose = CapturePurpose.BUSINESS,
        onWindowSelected: ((WindowSnapshot) -> Unit)? = null,
        isCurrent: () -> Boolean
    ): AccessibilityReadResult<WindowImage> = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)

}

/** The actual detached page-read chain. No business identity, lease, admission,
 * scheduling, observation archive or action request is consulted here.
 * All platform reads use the existing bounded AccessibilityClient entry. */
class PageSampleSource(private val client: AccessibilityClient) {
    private val version = AtomicLong()
    private val readLock = Any()
    private class PhysicalRead(
        val workSession: Long,
        val includeText: Boolean,
        val scope: AccessibilityStatus,
        val owner: Thread
    ) {
        val completion = CompletableFuture<Read>()
    }
    private var physicalRead: PhysicalRead? = null

    data class Read(
        val result: AccessibilityReadResult<PageSnapshot>,
        val sampledStatus: AccessibilityStatus,
        val finishedStatus: AccessibilityStatus? = null,
        val boundary: String? = null
    )

    /** Assign identity to an actual sampled tree, including the existing independent
     * action-window proof. This does not install a page or grant operation authority. */
    fun detachedSample(
        workSession: Long,
        window: WindowSnapshot,
        nodes: NodeSnapshot,
        sampledStatus: AccessibilityStatus,
        finishedStatus: AccessibilityStatus,
        partialReason: ReadRejection?,
        queryStage: String?
    ): PageSnapshot = PageSnapshot(
        version.incrementAndGet(), workSession, sampledStatus.connectionGeneration,
        sampledStatus.configurationGeneration, window, System.nanoTime() / 1_000_000L,
        nodes, sampledStatus.windowRevision, partialReason,
        windowRevisionAfterCapture = finishedStatus.windowRevision, queryStage = queryStage
    )

    /** End the logical wait for a stopped work session, not its physical read.
     * Only the thread that actually sampled can release the slot. */
    fun stopRead(workSession: Long) = synchronized(readLock) {
        physicalRead?.takeIf { it.workSession == workSession }?.let {
            it.completion.complete(Read(AccessibilityReadResult.Rejected(ReadRejection.STALE), it.scope))
        }
        Unit
    }

    /** Actual connection/configuration/topology loss, not ordinary content changes. */
    fun platformChanged(now: AccessibilityStatus) = synchronized(readLock) {
        physicalRead?.takeIf { it.scope.copy(windowRevision = now.windowRevision) != now }?.let {
            it.completion.complete(Read(AccessibilityReadResult.Rejected(now.rejection() ?: ReadRejection.STALE), it.scope))
        }
        Unit
    }

    /** Recheck the factual delivery interval, independently of any business using it. */
    fun validateDelivery(
        result: AccessibilityReadResult<PageSnapshot>,
        sampled: AccessibilityStatus?,
        now: AccessibilityStatus
    ): AccessibilityReadResult<PageSnapshot> {
        if (result is AccessibilityReadResult.Rejected) return result
        now.rejection()?.let { return AccessibilityReadResult.Rejected(it) }
        if (sampled?.copy(windowRevision = now.windowRevision) != now)
            return AccessibilityReadResult.Rejected(ReadRejection.STALE)
        return when (result) {
            is AccessibilityReadResult.Success -> {
                val evidence = result.value
                if (evidence.matchesPlatform(now)) result
                else if (now.windowRevision > evidence.windowRevision) AccessibilityReadResult.Partial(
                    evidence.copy(partialReason = ReadRejection.STALE,
                        windowRevisionAtDeliveryCheck = now.windowRevision,
                        queryStage = "PAGE_DELIVERY_CONTENT_CHANGED"),
                    ReadRejection.STALE, queryStage = "PAGE_DELIVERY_CONTENT_CHANGED"
                )
                else AccessibilityReadResult.Rejected(ReadRejection.STALE)
            }
            is AccessibilityReadResult.Partial -> {
                if (result.value.windowRevisionAtDeliveryCheck == now.windowRevision) result
                else result.copy(value = result.value.copy(windowRevisionAtDeliveryCheck = now.windowRevision))
            }
            is AccessibilityReadResult.Rejected -> result
        }
    }

    /** Share one actual read among callers requiring the same text policy and work scope.
     * Completion covers the physical observation only, never a business callback. */
    fun read(
        workSession: Long,
        includeText: Boolean,
        before: AccessibilityStatus,
        workCurrent: () -> Boolean,
        onWindowObserved: (WindowSnapshot) -> Unit
    ): Read {
        fun failure(reason: ReadRejection, stage: String? = null) =
            Read(AccessibilityReadResult.Rejected(reason, queryStage = stage), before)
        if (!workCurrent()) return failure(ReadRejection.STALE)
        before.rejection()?.let {
            return Read(AccessibilityReadResult.Rejected(it), before, boundary = "CAPTURE_ADMISSION")
        }
        val (capture, owner) = synchronized(readLock) {
            val existing = physicalRead
            if (existing != null) {
                if (existing.owner === Thread.currentThread() || existing.workSession != workSession ||
                    existing.includeText != includeText ||
                    existing.scope.copy(windowRevision = before.windowRevision) != before)
                    return failure(ReadRejection.BUSY)
                existing to false
            } else {
                PhysicalRead(workSession, includeText, before, Thread.currentThread()).also { physicalRead = it } to true
            }
        }
        if (!owner) {
            val shared = try {
                capture.completion.get(4500L, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                return if (workCurrent()) failure(ReadRejection.BUDGET_TIME, "PAGE_CAPTURE_WAIT_DEADLINE")
                    else failure(ReadRejection.STALE)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return failure(ReadRejection.STALE)
            } catch (_: ExecutionException) {
                return failure(ReadRejection.PLATFORM_ERROR)
            }
            if (!workCurrent()) return failure(ReadRejection.STALE)
            if (shared.result is AccessibilityReadResult.Rejected) return shared
            val now = client.status()
            val delivered = validateDelivery(shared.result, shared.sampledStatus, now)
            return if (delivered === shared.result) shared else shared.copy(result = delivered, finishedStatus = now)
        }
        var result = failure(ReadRejection.PLATFORM_ERROR)
        try {
            result = sample(workSession, includeText, before, workCurrent, onWindowObserved)
        } finally {
            synchronized(readLock) {
                capture.completion.complete(result)
                physicalRead = null
            }
        }
        return capture.completion.getNow(result)
    }

    /** onWindowObserved reports a positive platform fact, never a decision.
     * workCurrent represents only the user's actual global work session. */
    private fun sample(
        workSession: Long,
        includeText: Boolean,
        before: AccessibilityStatus,
        workCurrent: () -> Boolean,
        onWindowObserved: (WindowSnapshot) -> Unit
    ): Read {
        fun reject(
            failure: AccessibilityReadResult.Rejected,
            boundary: String?,
            sampled: AccessibilityStatus = before,
            finished: AccessibilityStatus? = null
        ) = Read(failure, sampled, finished, boundary)

        fun stale(sampled: AccessibilityStatus = before) =
            reject(AccessibilityReadResult.Rejected(ReadRejection.STALE), null, sampled)

        if (!workCurrent()) return stale()
        before.rejection()?.let {
            return reject(AccessibilityReadResult.Rejected(it), "CAPTURE_ADMISSION")
        }
        val window = when (val first = client.activeWindow()) {
            is AccessibilityReadResult.Success -> first.value
            is AccessibilityReadResult.Partial -> return reject(
                AccessibilityReadResult.Rejected(first.reason, queryStage = first.queryStage), "INITIAL_WINDOW")
            is AccessibilityReadResult.Rejected -> return reject(first, "INITIAL_WINDOW")
        }
        if (window.packageName != before.target?.packageName || !window.isActive)
            return reject(AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET), "INITIAL_WINDOW")
        if (!workCurrent()) return stale()
        val sampled = client.status()
        if (sampled.copy(windowRevision = before.windowRevision) != before) return stale(sampled)
        onWindowObserved(window)
        if (!workCurrent()) return stale(sampled)

        val nodeRead = client.nodeSnapshot(window.windowId, includeText)
        val nodes = when (nodeRead) {
            is AccessibilityReadResult.Success -> nodeRead.value
            is AccessibilityReadResult.Partial -> nodeRead.value
            is AccessibilityReadResult.Rejected -> return reject(nodeRead, "NODE_SNAPSHOT", sampled)
        }
        val nodePartial = (nodeRead as? AccessibilityReadResult.Partial)?.reason
            ?: ReadRejection.EVIDENCE_UNKNOWN.takeIf { nodes.truncated }
        val nodeStage = (nodeRead as? AccessibilityReadResult.Partial)?.queryStage
            ?: "NODE_TRUNCATION_REASON_UNKNOWN".takeIf {
                nodeRead is AccessibilityReadResult.Success && nodes.truncated
            }
        if (!workCurrent()) return stale(sampled)
        val last = client.activeWindow()
        if (!workCurrent()) return stale(sampled)
        val finished = client.status()
        if (finished.copy(windowRevision = sampled.windowRevision) != sampled)
            return reject(AccessibilityReadResult.Rejected(ReadRejection.STALE), "FINAL_PAGE_CHECK", sampled, finished)

        // A failed recheck alone proves no different window. Only positive
        // disagreement withdraws prior-window evidence at its consumer.
        when (last) {
            is AccessibilityReadResult.Rejected -> return reject(last, "FINAL_PAGE_CHECK", sampled, finished)
            is AccessibilityReadResult.Partial -> {
                if (last.value != window) {
                    onWindowObserved(last.value)
                    return reject(AccessibilityReadResult.Rejected(ReadRejection.STALE), "FINAL_PAGE_CHECK", sampled, finished)
                }
                return reject(AccessibilityReadResult.Rejected(last.reason, queryStage = last.queryStage),
                    "FINAL_PAGE_CHECK", sampled, finished)
            }
            is AccessibilityReadResult.Success -> if (last.value != window) {
                onWindowObserved(last.value)
                return reject(AccessibilityReadResult.Rejected(ReadRejection.STALE), "FINAL_PAGE_CHECK", sampled, finished)
            }
        }
        val partial = nodePartial ?: ReadRejection.STALE.takeIf {
            finished.windowRevision != sampled.windowRevision
        }
        val stage = if (nodePartial != null) nodeStage
            else "PAGE_CAPTURE_CONTENT_CHANGED".takeIf { partial != null }
        val boundary = if (nodePartial != null) "NODE_SNAPSHOT"
            else "FINAL_PAGE_CHECK".takeIf { partial != null }
        val evidence = detachedSample(workSession, window, nodes, sampled, finished, partial, stage)
        val result = if (partial == null) AccessibilityReadResult.Success(evidence)
            else AccessibilityReadResult.Partial(evidence, partial, queryStage = stage)
        return Read(result, sampled, finished, boundary)
    }
}

/** Platform-only diagnostic metadata. No package names, node data, or business state. */
enum class AccessibilityDiagnosticKind {
    CONNECTED,
    CONFIGURATION_APPLIED,
    CONFIGURATION_FAILED,
    INTERRUPTED,
    DISCONNECTED,
    EVENT_OVERFLOW,
    QUERY_REJECTED,
    QUERY_PARTIAL,
    SCREENSHOT_REJECTED
}

data class AccessibilityDiagnostic(
    val kind: AccessibilityDiagnosticKind,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val reason: ReadRejection? = null,
    val count: Long = 1,
    val eventStats: EventDeliveryStats? = null,
    val capturePurpose: CapturePurpose? = null,
    val captureStage: CaptureStage? = null,
    val screenshotErrorCode: Int? = null,
    val requestedWindowId: Int? = null,
    val queryOperation: String? = null,
    val queryStage: String? = null
) {
    // The service emits this fact at its actual configuration exception boundary.
    // Query outcomes remain diagnostic; runtime owns its page-supply fault report.
    val faultConfirmed: Boolean get() = kind == AccessibilityDiagnosticKind.CONFIGURATION_FAILED
}

/** Trigger time and optional historical platform facts. None of the historical
 * fields grants or limits a current read-only capture. */
data class AccessibilityFaultContext(
    val status: AccessibilityStatus? = null,
    val priorWindow: WindowSnapshot? = null,
    val occurredAtNanos: Long,
    val pageVersion: Long? = null
)

data class AccessibilityFaultScreenshot(
    val window: WindowSnapshot?,
    val screenshot: AccessibilityReadResult<WindowImage>,
    val pageVersion: Long? = null,
    val captureStartedAtNanos: Long? = null,
    val capturedRevision: Long? = null,
    val finishedRevision: Long? = null
)

/** Fault reads need the actual platform permission, connection and configured target,
 * not the historical page revision, topology or interrupt counter. */
internal fun AccessibilityStatus.sameCaptureScope(expected: AccessibilityStatus, purpose: CapturePurpose): Boolean =
    if (purpose == CapturePurpose.BUSINESS) this == expected
    else copy(interruptCount = expected.interruptCount, windowRevision = expected.windowRevision,
        windowTopologyRevision = expected.windowTopologyRevision) == expected

/** Independent current tree evidence. A partial result contains only nodes already
 * proven to belong to the selected target; it never substitutes a historical tree. */
data class AccessibilityFaultNodes(
    val window: WindowSnapshot?,
    val nodes: AccessibilityReadResult<NodeSnapshot>,
    val capturedAtMillis: Long,
    val capturedRevision: Long,
    val finishedRevision: Long
)

fun AccessibilityClient.readFaultNodes(): AccessibilityFaultNodes {
    val started = status()
    var window: WindowSnapshot? = null
    val read = try {
        nodeSnapshot(null, includeText = true, purpose = CapturePurpose.FAULT_EVIDENCE,
            onWindowSelected = { window = it })
    } catch (_: RuntimeException) {
        AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR, queryStage = QueryStage.PLATFORM_CALL.name)
    }
    val finished = status()
    val result = when {
        read is AccessibilityReadResult.Rejected -> read
        !finished.sameCaptureScope(started, CapturePurpose.FAULT_EVIDENCE) ->
            AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = QueryStage.POST_READ_SCOPE.name)
        read is AccessibilityReadResult.Success && started.windowRevision != finished.windowRevision ->
            AccessibilityReadResult.Partial(read.value, ReadRejection.STALE,
                queryStage = QueryStage.POST_READ_CONTENT.name)
        else -> read
    }
    return AccessibilityFaultNodes(window, result, System.nanoTime() / 1_000_000L,
        started.windowRevision, finished.windowRevision)
}

/** Capture the actual current configured target through the existing platform reader.
 * Historical evidence is optional and only establishes a proven revision for masking.
 * No business operation permission, page lookup, substitute-window search or retry. */
fun AccessibilityClient.readFaultScreenshot(
    context: AccessibilityFaultContext
): AccessibilityFaultScreenshot {
    fun missing(reason: ReadRejection, stage: CaptureStage = CaptureStage.FAULT_SCOPE) =
        AccessibilityFaultScreenshot(null, AccessibilityReadResult.Rejected(reason, captureStage = stage))
    val started = status()
    val rejection = when {
        started.authorization == AccessibilityAuthorization.UNKNOWN -> ReadRejection.AUTHORIZATION_UNKNOWN
        started.authorization != AccessibilityAuthorization.GRANTED -> ReadRejection.NOT_AUTHORIZED
        !started.bound -> ReadRejection.DISCONNECTED
        !started.initialized -> ReadRejection.INITIALIZING
        started.target == null -> ReadRejection.NOT_CONFIGURED
        !started.configurationApplied -> ReadRejection.CONFIGURATION_PENDING
        else -> null
    }
    if (rejection != null) return missing(rejection)
    val purpose = CapturePurpose.FAULT_EVIDENCE
    // Target selection is part of the single capture operation, not a business
    // query or a second pre-capture request. The callback carries facts only.
    var window: WindowSnapshot? = null
    var captureStartedAtNanos = System.nanoTime()
    val captured = try {
        captureWindow(null, started, null, purpose, onWindowSelected = {
            window = it
            captureStartedAtNanos = System.nanoTime()
        }) { true }
    } catch (_: RuntimeException) {
        AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
            captureStage = CaptureStage.PLATFORM_REQUEST)
    }
    val finished = status()
    val scopeRetained = finished.sameCaptureScope(started, purpose)
    // Keep the platform privacy boundary, not business ownership.
    val image = if (scopeRetained || captured is AccessibilityReadResult.Rejected) captured else {
        when (captured) {
            is AccessibilityReadResult.Success -> captured.value.close()
            is AccessibilityReadResult.Partial -> captured.value.close()
            is AccessibilityReadResult.Rejected -> Unit
        }
        AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.POST_CAPTURE)
    }
    val exactPage = context.pageVersion?.takeIf {
        scopeRetained && window != null && context.priorWindow == window &&
            context.status?.sameCaptureScope(started, purpose) == true &&
            context.status?.windowRevision == started.windowRevision &&
            started.windowRevision == finished.windowRevision
    }
    return AccessibilityFaultScreenshot(window, image, exactPage, captureStartedAtNanos,
        started.windowRevision, finished.windowRevision)
}

/** Obtain the single platform contract even before the system connects the service. */
object AccessibilityAccess {
    /** Process-host connection presentation and optional nonblocking archive submission. */
    fun installDiagnosticSink(
        onConnectionChanged: (() -> Unit)? = null,
        sink: ((AccessibilityDiagnostic) -> Unit)? = null
    ) = FreedomAccessibilityService.installDiagnosticSink(onConnectionChanged, sink)

    /** Composition-only resource hook, separate from the business client. */
    fun installGestureHost(factory: (AccessibilityService, Long) -> AutoCloseable) = FreedomAccessibilityService.installGestureHost(factory)

    fun client(context: Context): AccessibilityClient = FreedomAccessibilityService.createClient(context.applicationContext)

    fun controls(context: Context): AccessibilityControl = FreedomAccessibilityService.createControls(context.applicationContext)
}
