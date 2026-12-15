package com.freedom.accessibility.api

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import com.freedom.accessibility.service.FreedomAccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import java.util.Collections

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
)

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

/** Counters belong to the current process; overflow is never reported as delivery. */
data class EventDeliveryStats(
    val subscribers: Int,
    val pending: Int,
    /** Number of pending subscriber deliveries replaced by a newer notification. */
    val coalesced: Long,
    val overflowContent: Long,
    val overflowWindow: Long,
    val staleDiscarded: Long,
    val observerFailures: Long
)

/** Detached facts from one actual active-window tree read. No task or operation authority. */
data class PageSnapshot(
    val window: WindowSnapshot,
    val nodes: NodeSnapshot,
    val version: Long,
    val capturedAtMillis: Long,
    /** Observed request-start scope, before selecting the live tree. */
    val sampledStatus: AccessibilityStatus,
    /** Observed delivery scope after the bounded read returns. */
    val finishedStatus: AccessibilityStatus,
    val partialReason: ReadRejection? = null
) {
    /** Revision evidence is not proof of atomic sampling or complete node fields. */
    val sampledRevisionsUnchanged: Boolean get() = sampledStatus.windowRevision == finishedStatus.windowRevision

    /** Observed platform freshness only. A partial tree may still lack a required field. */
    fun isCurrent(now: AccessibilityStatus): Boolean =
        partialReason != ReadRejection.STALE && window.isActive &&
            sampledStatus == finishedStatus && finishedStatus == now &&
            now.authorization == AccessibilityAuthorization.GRANTED &&
            now.bound && now.initialized && now.configurationApplied &&
            now.target?.packageName == window.packageName
}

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
         * Authorization is UNKNOWN here; callers must not treat this as a valid read or write permission. */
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

enum class ReadRejection { NOT_AUTHORIZED, AUTHORIZATION_UNKNOWN, NOT_CONFIGURED, INITIALIZING, CONFIGURATION_PENDING, NOT_TARGET, NO_WINDOW, DISCONNECTED, STALE, BUDGET_EXCEEDED, PLATFORM_ERROR, BUSY, CALLER_THREAD, SUBSCRIBER_LIMIT, WINDOW_PACKAGE_UNKNOWN, NODE_UNAVAILABLE, BUDGET_TIME, BUDGET_NODES, BUDGET_DEPTH, BUDGET_FIELD, EVIDENCE_UNKNOWN, AMBIGUOUS_WINDOW;

    /** Existing local tree limitation classification; never alone proves a usable page. */
    fun isLocalTreeLimitation(): Boolean = when (this) {
        BUDGET_EXCEEDED, BUDGET_NODES, BUDGET_DEPTH, BUDGET_FIELD,
        BUDGET_TIME, NODE_UNAVAILABLE, NOT_TARGET -> true
        else -> false
    }
}

interface AccessibilityObserver {
    fun onEvent(event: NormalizedAccessibilityEvent)
}

/** Passive current-page facts; unavailable/partial evidence retains its actual meaning.
 * Delivery is off-main. Consumers must still check currentness at use. */
fun interface PageFactObserver {
    fun onFact(result: AccessibilityReadResult<PageSnapshot>)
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

/** The actual editor caller supplies its final current-target check.
 * The platform call runs outside the state lock; the physical slot is held until it returns. */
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

/** Direct platform capability shared by independent callers; no business authority. */
interface AccessibilityClient {
    fun status(): AccessibilityStatus

    fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable>

    /** First sample and subsequent changes, without consumer-initiated collection.
     * Closing ends this subscription; no historical page is replayed. */
    fun subscribePageFacts(observer: PageFactObserver): AccessibilityReadResult<AutoCloseable> =
        AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)

    /** Express a need for a newer actual fact. No synchronous read or result;
     * the existing source supplies it to subscribers, coalescing overlapping demand. */
    fun requirePageFact(afterVersion: Long, notBeforeMillis: Long = -1L)

    /** Consume the same supplied fact on a worker. Independent evidence additionally
     * requires a sample captured no earlier than this call, not a dispatch-time tree. */
    fun receivePageFact(afterVersion: Long = -1L, independent: Boolean = false): AccessibilityReadResult<PageSnapshot>

    fun eventStats(): AccessibilityReadResult<EventDeliveryStats>

    /** Synchronous platform reads: call off the Android main thread. Business queries,
     * the shared platform screenshot channel have separate bounded slots. */
    fun activeWindow(): AccessibilityReadResult<WindowSnapshot>

    /** One fresh active target tree, off-main, using the existing bounded query lane.
     * Consumers may share this detached result; no business admission or event is required. */
    fun readPage(includeText: Boolean = false): AccessibilityReadResult<PageSnapshot>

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

    /** Platform editor operation; the caller supplies the actual target and dispatch guard. */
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
