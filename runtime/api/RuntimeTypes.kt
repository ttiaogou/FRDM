package com.freedom.runtime.api

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityFaultContext
import com.freedom.accessibility.api.NormalizedAccessibilityEvent
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.accessibility.api.WindowObstruction
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowImage
import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.gesture.api.GestureResult
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import java.security.MessageDigest

data class RuntimeGeneration(
    val value: Long
) {
    init {
        require(value > 0)
    }
}

data class PageSnapshot(
    val version: Long,
    val generation: RuntimeGeneration,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val window: WindowSnapshot,
    val capturedAtMillis: Long,
    val nodes: NodeSnapshot,
    /** Global content revision observed before the node query, not a local node identity. */
    val windowRevision: Long,
    /** Primary read limitation; temporal and structural limitations may coexist. */
    val partialReason: ReadRejection? = null,
    /** Revision observed at the runtime's final capture check, after the window recheck.
     * Equality with windowRevision does not prove atomic sampling or local completeness. */
    val windowRevisionAfterCapture: Long? = null,
    /** Revision at the most recent delivery check for this returned observation.
     * Null means unrecorded; neither equality nor topology alone grants current-use authority. */
    val windowRevisionAtDeliveryCheck: Long? = windowRevisionAfterCapture,
    /** Original read limitation stage, not a new currentness or authorization condition. */
    val queryStage: String? = null
) {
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

/** A transaction owns its page interpretation, not the runtime's operation slot. */
interface RuntimeTransaction {
    val id: String

    /** Explicit opt-in to necessary text on the user-authorized target; never logged here. */
    val needsPageText: Boolean get() = false

    /** Positive scoped page evidence for the already authorized leaf, never
     * main admission or action permission. Called outside the authority lock;
     * reuse the transaction's read-only source/destination predicates. A false
     * result means unconfirmed, not that a competing page has been excluded. */
    fun confirmsScopedPage(page: PageSnapshot): Boolean = false

    fun onPageUnavailable(reason: ReadRejection) = Unit

    fun onPage(snapshot: PageSnapshot) = Unit

    fun onActionResult(receipt: RuntimeActionReceipt) = Unit

    fun onActionChannelReleased(actionId: String) = Unit
}

/** Only registered main businesses participate in admission. */
interface RuntimeBusiness : RuntimeTransaction {
    companion object {
        const val ADMISSION_EVIDENCE_UNKNOWN = "ADMISSION_EVIDENCE_UNKNOWN"
    }

    /** Null means eligible; ADMISSION_IDLE means a matching page without work.
     * ADMISSION_EVIDENCE_UNKNOWN means the required entrance evidence cannot decide
     * membership, not that the page belongs elsewhere. Other fixed rejection codes
     * retain their existing meaning for complete page evidence. A caller must not
     * use a missing fact in partial evidence as proof of non-membership. */
    fun admissionRejection(page: PageSnapshot): String?

    /** Production businesses execute on admission; passive fixtures are retained for controlled tests. */
    val automatic: Boolean get() = true

    /** A bounded invocation under the root lease. The business requests its next normal wake delay;
     * null uses the common recovery/recheck cadence. A child retains its own leaf write authority. */
    fun execute(lease: OperationLease): Long?

    /** Optional outcome of a finished round when the existing main-page handoff occurs.
     * The owner may commit its already prepared round closure on the confirmed destination.
     * The destination is an unpublished read-only candidate, not a page usable with the old lease.
     * Check isDestinationCurrent before committing. No UI actions, admission, scheduling or
     * ownership changes. Called outside the runtime lock; a failed durable commit must not
     * block handoff. The runtime rechecks current evidence before release and publication. */
    fun roundOutcomeOnHandoff(
        lease: OperationLease,
        destination: PageSnapshot,
        isDestinationCurrent: () -> Boolean
    ): RuntimeRoundOutcome? = null
}

sealed interface Admission {
    data class Granted(
        val lease: OperationLease
    ) : Admission

    data class Rejected(
        val reason: Reason
    ) : Admission

    enum class Reason { NOT_RUNNING, NO_PAGE, CONFLICT, BUSINESS_REJECTED, EVIDENCE_UNKNOWN, CALLBACK_FAILED, STALE }
}

/** A capability is valid only as the exact issued instance, in its current slot. */
sealed interface OperationAuthorization {
    val businessId: String
    val generation: RuntimeGeneration
    val token: String
    val rootTaskId: String
    val diagnosticScope: String get() = "$businessId/${generation.value}/$rootTaskId"
    /** Detached root plus actual leaf identity for source-owned wait facts. */
    val diagnosticWaitScope: String get() = "$diagnosticScope/${requireNotNull(diagnosticId(token))}"
}

internal fun diagnosticId(value: String?): String? = value?.let {
    MessageDigest.getInstance("SHA-256").digest(it.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }
}

data class OperationLease internal constructor(
    override val businessId: String,
    override val generation: RuntimeGeneration,
    override val token: String
) : OperationAuthorization {
    override val rootTaskId = requireNotNull(diagnosticId(token))
    // A copied capability never inherits the original issued object's fact provenance.
    internal var factIssuer: Any? = null
}

data class ChildAuthorization internal constructor(
    val parentToken: String,
    val owner: String,
    override val generation: RuntimeGeneration,
    override val businessId: String,
    override val token: String,
    override val rootTaskId: String
) : OperationAuthorization {
    internal var factIssuer: Any? = null
}

/** Business-owned outcome. Runtime never infers that a child has returned or completed. */
data class ChildResult(
    val status: Status,
    val returnedToParent: Boolean,
    val reason: String? = null
) {
    enum class Status { COMPLETED, FAILED, CANCELLED, UNKNOWN }

    init {
        require(status != Status.COMPLETED || returnedToParent)
    }
}

/** Actual engine receipt tied to the original operation and submitted page, not a business result. */
data class RuntimeActionReceipt(
    val authorization: OperationAuthorization,
    val pageVersion: Long,
    val result: GestureResult
)

sealed interface ActionResult {
    data class Submitted(
        val actionId: String
    ) : ActionResult

    /** The runtime reserved this request but the engine submission did not return a definite result. */
    data class SubmissionUnknown(val actionId: String) : ActionResult

    /** This request was not accepted. No receipt is expected for it. */
    data class Rejected(
        val reason: Reason
    ) : ActionResult

    enum class Reason { NOT_RUNNING, INVALID_LEASE, STALE_PAGE, NOT_CURRENT_OWNER, NOT_AVAILABLE, ACTION_CHANNEL_BUSY }
}

data class RuntimeEvent(
    val generation: RuntimeGeneration,
    val page: PageSnapshot?,
    val source: NormalizedAccessibilityEvent? = null
)

/** Non-sensitive facts for the process host's existing observation sink.
 * Identifiers are diagnostic correlations, never credentials or live authorization objects. */
enum class RuntimeFactKind {
    STARTED,
    STOPPED,
    PLATFORM_CHANGED,
    UNKNOWN_EVENT,
    PAGE_AVAILABLE,
    PAGE_SNAPSHOT,
    PAGE_UNAVAILABLE,
    ADMISSION,
    OWNERSHIP_RELEASED,
    CHILD_AUTHORIZED,
    CHILD_RESULT_CONSUMED,
    CHILD_RESULT_REJECTED,
    ACTION_REQUESTED,
    ACTION_SUBMISSION,
    ACTION_DISPATCHED,
    ACTION_SEGMENT_DISPATCHED,
    ACTION_SEGMENT_RESULT,
    ACTION_POINTER_RELEASE_DISPATCHED,
    ACTION_POINTER_RELEASE_RESULT,
    ACTION_RECEIPT_WAIT_STARTED,
    WAIT_STARTED,
    WAIT_ENDED,
    EXECUTION_STARTED,
    EXECUTION_ENDED,
    ACTION_GUARD_DENIED,
    ACTION_RESULT,
    ACTION_CHANNEL_RELEASED,
    ACTION_CANCEL_REQUESTED,
    CALLBACK_FAILED,
    PAGE_ISSUE,
    PAGE_FAULT
}

enum class RuntimeFactOutcome { SUCCESS, FAILURE, CANCELLED, UNKNOWN }

/** Source-owned event nature; independent of the operation outcome. */
enum class RuntimeFactNature { NORMAL, UNKNOWN, ANOMALY, FAULT }

/** The business reports its own round result; a plain release does not imply completion. */
enum class RuntimeRoundOutcome { COMPLETE, DEFERRED }

data class RuntimeFact(
    val kind: RuntimeFactKind,
    val outcome: RuntimeFactOutcome,
    val generation: Long,
    val reason: String?,
    val taskId: String?,
    val transactionId: String?,
    val actionId: String?,
    val pageVersion: Long?,
    val windowId: Int?,
    val connectionGeneration: Long?,
    val configurationGeneration: Long?,
    val windowRevision: Long?,
    /** Optional historical platform facts and trigger time, never capture approval. */
    val faultContext: AccessibilityFaultContext? = null,
    val businessId: String? = null,
    val roundOutcome: RuntimeRoundOutcome? = null,
    val obstruction: WindowObstruction? = null,
    val parentTransactionId: String? = null,
    val childResultStatus: ChildResult.Status? = null,
    /** The responsibility owner's event classification, independent of the outcome. */
    val nature: RuntimeFactNature = RuntimeFactNature.NORMAL,
    /** The detached result of a completed normal read; never a new query capability. */
    val pageSnapshot: PageSnapshot? = null,
    val waitRequestId: String? = null,
    val waitObject: String? = null,
    val waitLimitMs: Long? = null,
    /** The existing ingress explicitly reported an invalidation-only event. */
    val unknownEvent: NormalizedAccessibilityEvent? = null,
    /** Requested intent, not a claim about the actual generated trajectory. */
    val gestureKind: String? = null,
    val gestureDirection: String? = null,
    val gestureBounds: ScreenBounds? = null,
    val gestureDurationMs: Long? = null,
    val gestureStatus: com.freedom.gesture.api.GestureStatus? = null,
    val gestureReason: String? = null,
    val generatedGestureStart: Pair<Float, Float>? = null,
    val generatedGestureEnd: Pair<Float, Float>? = null,
    /** Actual read limitation stage and its runtime read boundary, not inferred causes. */
    val queryStage: String? = null,
    val pageReadBoundary: String? = null,
    val gestureSegment: com.freedom.gesture.api.GestureSegmentFact? = null
) {
    val faultConfirmed: Boolean get() = nature == RuntimeFactNature.FAULT
}

/** User-facing run intent only. No business registration or action authority. */
interface RuntimeControl {
    fun start(): RuntimeGeneration
    fun stop()
    fun isRunning(): Boolean
}

/** Current evidence for the authorized consumer, not action-channel availability.
 * A reservation alone does not change page facts; an unresolved physical mutation
 * still prevents a claim of current evidence. Actual operations check their own channel. */
interface PageEvidence {
    fun isPageCurrent(authorization: OperationAuthorization, evidence: PageSnapshot): Boolean
}

/** Evidence demand, not permission to bypass the runtime's observation slot. */
sealed interface PageDemand {
    object Existing : PageDemand
    object Current : PageDemand
    data class Independent(val afterVersion: Long? = null, val notBeforeMillis: Long? = null) : PageDemand
}

/** Preserve the original result where the caller needs its rejection or partial reason. */
fun pageOrNull(result: AccessibilityReadResult<PageSnapshot>): PageSnapshot? = when (result) {
    is AccessibilityReadResult.Success -> result.value
    is AccessibilityReadResult.Partial -> result.value
    is AccessibilityReadResult.Rejected -> null
}

/** One authorized evidence supply. Physical observation remains owned by runtime. */
interface PageAccess : PageEvidence {
    fun requestPage(authorization: OperationAuthorization, demand: PageDemand = PageDemand.Current): AccessibilityReadResult<PageSnapshot>
    fun isCurrent(authorization: OperationAuthorization): Boolean
}

/** The independent text input receives no gesture, admission or transaction control. */
interface EditorRuntime : PageAccess {
    fun operateEditor(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        target: EditorTarget,
        operation: EditorOperation
    ): EditorOutcome
}

/** Authorized read-only image access. The implementation owns source rejection facts;
 * consumers must not report a returned rejection as a separate page anomaly. */
interface CaptureRuntime : PageEvidence {
    fun capturePage(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        region: ScreenBounds
    ): AccessibilityReadResult<WindowImage>
}

/** The admitted business and its children use the same single operation authority.
 * No caller can start/stop the run, register a business or access a platform editor or camera. */
interface PublicRuntime : PageAccess {
    fun authorizeChild(
        parent: OperationAuthorization,
        pageVersion: Long,
        child: RuntimeTransaction,
        onResult: (ChildAuthorization, ChildResult) -> Unit
    ): ChildAuthorization?

    fun completeChild(
        child: ChildAuthorization,
        pageVersion: Long,
        result: ChildResult
    ): Boolean

    fun release(lease: OperationLease, roundOutcome: RuntimeRoundOutcome? = null): Boolean

    /** The owner re-locates this exact target on detached fresh evidence, without
     * accessing runtime operations, waiting, storing data or changing business state.
     * A null or different region cannot authorize the already generated command.
     * A send additionally supplies the draft to re-read through the existing editor channel. */
    fun submitAction(
        authorization: OperationAuthorization,
        pageVersion: Long,
        request: GestureIntentRequest,
        expectedDraft: Pair<EditorTarget, String>? = null,
        locateTarget: (PageSnapshot) -> ScreenBounds?
    ): ActionResult

    /** One root-owned closing route: tap, then a fresh target-bound double tap on the
     * declared destination. No independent lease, child, or general write authority there.
     * The runtime commits the handoff only after both actual receipts and destination evidence. */
    fun submitClosingNavigation(
        lease: OperationLease,
        pageVersion: Long,
        request: GestureIntentRequest,
        destinationBusinessId: String,
        locateTarget: (PageSnapshot) -> ScreenBounds?,
        locateContinuation: (PageSnapshot) -> ScreenBounds?
    ): ActionResult = ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)

    /** The calling transaction owns the reported fact; a missing page condition is not itself a fault. */
    fun reportPageFact(
        authorization: OperationAuthorization,
        reason: String,
        nature: RuntimeFactNature,
        actionId: String? = null
    )

    /** Source-owned waiting facts only. Suppliers describe already obtained facts,
     * without reading or changing operation authority or performing I/O. */
    fun reportWaitFact(
        authorization: OperationAuthorization,
        waitId: () -> String,
        kind: RuntimeFactKind,
        result: () -> Pair<String, RuntimeFactOutcome>,
        waitObject: String? = null,
        waitLimitMs: Long? = null,
        actionId: String? = null
    )

    fun gestureCoordinates(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): GestureCoordinateContext?
}
