package com.freedom.runtime.api

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NormalizedAccessibilityEvent
import com.freedom.accessibility.api.WindowSnapshot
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
    val windowRevision: Long,
    val partialReason: ReadRejection? = null
)

fun interface PageObserver {
    fun onPage(snapshot: PageSnapshot)

    fun onUnavailable(reason: ReadRejection) = Unit
}

/** A transaction owns its page interpretation, not the runtime's operation slot. */
interface RuntimeTransaction {
    val id: String

    /** Explicit opt-in to necessary text on the user-authorized target; never logged here. */
    val needsPageText: Boolean get() = false

    fun onPageUnavailable(reason: ReadRejection) = Unit

    fun onPage(snapshot: PageSnapshot)

    fun onActionResult(receipt: RuntimeActionReceipt) = Unit

    fun onActionChannelReleased(actionId: String) = Unit
}

/** Only registered main businesses participate in admission. */
interface RuntimeBusiness : RuntimeTransaction {
    fun canAdmit(page: PageSnapshot): Boolean

    /** Null means eligible; a fixed diagnostic code explains a rejection without page content. */
    fun admissionRejection(page: PageSnapshot): String? =
        if (canAdmit(page)) null else "BUSINESS_REJECTED"

    /** Opt-in to runtime scheduling. Passive observers keep their original contract. */
    val automatic: Boolean get() = false

    /** One bounded step on the serial execution lane under the issued root lease. True means progress;
     * false requests the existing recheck backoff. A child retains its own leaf write authority. */
    fun runStep(lease: OperationLease): Boolean = false
}

sealed interface Admission {
    data class Granted(
        val lease: OperationLease
    ) : Admission

    data class Rejected(
        val reason: Reason
    ) : Admission

    enum class Reason { NOT_RUNNING, NO_PAGE, CONFLICT, BUSINESS_REJECTED, STALE }
}

/** A capability is valid only as the exact issued instance, in its current slot. */
sealed interface OperationAuthorization {
    val businessId: String
    val generation: RuntimeGeneration
    val token: String
    val rootTaskId: String
    val diagnosticScope: String get() = "$businessId/${generation.value}/$rootTaskId"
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
}

data class ChildAuthorization internal constructor(
    val parentToken: String,
    val owner: String,
    override val generation: RuntimeGeneration,
    override val businessId: String,
    override val token: String,
    override val rootTaskId: String
) : OperationAuthorization

/** Business-owned outcome. Runtime never infers that a child has returned or completed. */
data class ChildResult(
    val status: Status,
    val returnedToParent: Boolean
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

    data class Rejected(
        val reason: Reason
    ) : ActionResult

    enum class Reason { NOT_RUNNING, INVALID_LEASE, STALE_PAGE, NOT_CURRENT_OWNER, NOT_AVAILABLE, ACTION_PENDING }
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
    PAGE_AVAILABLE,
    PAGE_INVALIDATED,
    PAGE_UNAVAILABLE,
    ADMISSION,
    OWNERSHIP_RELEASED,
    CHILD_AUTHORIZED,
    CHILD_RESULT_CONSUMED,
    CHILD_RESULT_REJECTED,
    ACTION_REQUESTED,
    ACTION_SUBMISSION,
    ACTION_GUARD_DENIED,
    ACTION_RESULT,
    ACTION_CHANNEL_RELEASED,
    ACTION_CANCEL_REQUESTED,
    CALLBACK_FAILED,
    PAGE_FAULT
}

enum class RuntimeFactOutcome { SUCCESS, FAILURE, CANCELLED, UNKNOWN }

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
    val evidenceMissing: Boolean = false,
    /** Explicit page-fault request. The read capability is short-lived, never persisted. */
    val faultScene: (() -> RuntimeFaultScene)? = null,
    val businessId: String? = null,
    val roundOutcome: RuntimeRoundOutcome? = null
)

/** Detached, scoped diagnostic read. The consumer owns and closes any successful image. */
data class RuntimeFaultScene(
    val window: WindowSnapshot?,
    val nodes: AccessibilityReadResult<NodeSnapshot>,
    val screenshot: AccessibilityReadResult<WindowImage>,
    val pageVersion: Long? = null
)

interface PublicRuntime : AutoCloseable {
    fun start(): RuntimeGeneration

    fun stop()

    fun isRunning(): Boolean

    fun register(business: RuntimeBusiness): Boolean

    fun unregister(id: String): Boolean

    fun subscribe(observer: PageObserver): AutoCloseable

    /** Fresh bounded read; caller must be off the Android main thread. */
    fun refreshPage(): AccessibilityReadResult<PageSnapshot>

    fun requestAdmission(id: String): Admission

    /** Parent chooses the child and its target using current evidence. The child receives the same
     * root operation scope, never a second main-business lease. Only the direct parent gets the result. */
    fun authorizeChild(
        parent: OperationAuthorization,
        pageVersion: Long,
        child: RuntimeTransaction,
        onResult: (ChildAuthorization, ChildResult) -> Unit
    ): ChildAuthorization?

    /** Completion is reported by the current child; a confirmed return must use current evidence.
     * The parent callback consumes the result before the runtime restores its execution slot. */
    fun completeChild(
        child: ChildAuthorization,
        pageVersion: Long,
        result: ChildResult
    ): Boolean

    /** Ownership only, not permission to dispatch to an unconfirmed page. */
    fun isCurrent(authorization: OperationAuthorization): Boolean

    fun release(lease: OperationLease, roundOutcome: RuntimeRoundOutcome? = null): Boolean

    fun submitAction(
        authorization: OperationAuthorization,
        pageVersion: Long,
        request: GestureIntentRequest
    ): ActionResult

    /** Same authority and action exclusion as gesture; no business-specific identification here. */
    fun operateEditor(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        target: EditorTarget,
        operation: EditorOperation
    ): EditorOutcome

    /** Read-only capture bound to the exact current page and leaf authorization. Caller closes image. */
    fun capturePage(
        authorization: OperationAuthorization,
        evidence: PageSnapshot,
        region: ScreenBounds
    ): AccessibilityReadResult<WindowImage> = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)

    /** Checks original page evidence, not only continued ownership. */
    fun isPageCurrent(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): Boolean = false

    /** Producer explicitly reports a page-related failure before recovery/return; not a business decision. */
    fun reportPageFault(
        authorization: OperationAuthorization,
        reason: String
    ) = Unit

    /** Uses the existing physical host's coordinate snapshot under current page ownership. */
    fun gestureCoordinates(
        authorization: OperationAuthorization,
        evidence: PageSnapshot
    ): GestureCoordinateContext? = null

    override fun close()
}
