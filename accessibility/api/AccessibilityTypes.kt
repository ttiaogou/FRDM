package com.freedom.accessibility.api

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import com.freedom.accessibility.service.FreedomAccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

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
    val windowRevision: Long? = null
)

/** Detached screen coordinates; unlike IntArray, cannot be modified by callers. */
data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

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
    actionIds: List<Int> = emptyList()
) {
    val children: List<NodeSnapshot> = Collections.unmodifiableList(ArrayList(children))
    val actionIds: List<Int> = Collections.unmodifiableList(ArrayList(actionIds))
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
        val reason: ReadRejection
    ) : AccessibilityReadResult<T>

    data class Rejected(
        val reason: ReadRejection,
        val obstruction: WindowObstruction? = null,
        val captureStage: CaptureStage? = null,
        val screenshotErrorCode: Int? = null,
        val queryStage: String? = null
    ) : AccessibilityReadResult<Nothing>
}

/** Fixed diagnostic codes, never business admission or permission. */
internal enum class QueryOperation { ACTIVE_WINDOW, TARGET_WINDOWS, NODE_SNAPSHOT, ACTION_WINDOW, EDITOR }
internal enum class QueryStage { ADMISSION, PRE_READ_SCOPE, WINDOW_SELECTION, ROOT_IDENTITY, TREE_TRAVERSAL, WINDOW_RECHECK, POST_READ_SCOPE, PLATFORM_CALL, QUERY }

/** Read-only fault evidence is distinct from the existing business image contract. */
enum class CapturePurpose { BUSINESS, FAULT_EVIDENCE }

enum class CaptureStage {
    FAULT_SCOPE, TARGET_WINDOW, READ_ADMISSION, PRE_CAPTURE,
    PLATFORM_UNSUPPORTED, PLATFORM_REQUEST, PLATFORM_CALLBACK, PLATFORM_TIMEOUT,
    FRAME_VALIDATION, IMAGE_CONVERSION, POST_CAPTURE, PRIVACY_SCOPE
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

enum class ReadRejection { NOT_AUTHORIZED, AUTHORIZATION_UNKNOWN, NOT_CONFIGURED, INITIALIZING, CONFIGURATION_PENDING, NOT_TARGET, NO_WINDOW, DISCONNECTED, STALE, BUDGET_EXCEEDED, PLATFORM_ERROR, BUSY, CALLER_THREAD, SUBSCRIBER_LIMIT, WINDOW_PACKAGE_UNKNOWN, NODE_UNAVAILABLE, BUDGET_TIME, BUDGET_NODES, BUDGET_DEPTH, BUDGET_FIELD }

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
        val reason: Reason
    ) : EditorOutcome

    enum class Reason { TARGET_LOST, CONTENT_CONFLICT, NOT_WRITTEN, CANCELLED, BUSY, UNAVAILABLE }
}

/** Only the runtime may supply the final authority guard. It executes the operation
 * synchronously while holding the existing current-operation lock. */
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
    val maskedAreaCount: Int = 0,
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
     * screenshot window-scope checks and the shared platform screenshot channel each have a bounded slot. */
    fun activeWindow(purpose: CapturePurpose = CapturePurpose.BUSINESS): AccessibilityReadResult<WindowSnapshot>

    fun targetWindows(purpose: CapturePurpose = CapturePurpose.BUSINESS): AccessibilityReadResult<List<WindowSnapshot>>

    fun nodeSnapshot(
        windowId: Int,
        includeText: Boolean = false
    ): AccessibilityReadResult<NodeSnapshot>

    /** Bounded off-main check of current action-window topology. */
    fun validateActionWindow(
        expected: WindowSnapshot,
        area: ScreenBounds
    ): AccessibilityReadResult<Unit> = AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)

    /** Internal platform access for the runtime's authorized editor operation only. */
    fun accessEditor(
        window: WindowSnapshot,
        target: EditorTarget,
        operation: EditorOperation,
        guard: EditorDispatchGuard
    ): EditorOutcome = EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE)

    /** Only the current runtime may request a bounded target-window image. */
    fun captureWindow(
        expected: WindowSnapshot,
        expectedStatus: AccessibilityStatus,
        region: ScreenBounds,
        purpose: CapturePurpose = CapturePurpose.BUSINESS,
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
    QUERY_PARTIAL
}

data class AccessibilityDiagnostic(
    val kind: AccessibilityDiagnosticKind,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val reason: ReadRejection? = null,
    val count: Long = 1,
    val eventStats: EventDeliveryStats? = null,
    val queryOperation: String? = null,
    val queryStage: String? = null
) {
    // The service emits this fact at its actual configuration exception boundary.
    // Query outcomes remain diagnostic; runtime owns its page-supply fault report.
    val faultConfirmed: Boolean get() = kind == AccessibilityDiagnosticKind.CONFIGURATION_FAILED
}

/** Fault-point platform evidence; neither business permission nor capture policy. */
data class AccessibilityFaultContext(
    val status: AccessibilityStatus?,
    val expectedWindow: WindowSnapshot?,
    val occurredAtNanos: Long,
    val pageVersion: Long?
)

data class AccessibilityFaultScreenshot(
    val window: WindowSnapshot?,
    val screenshot: AccessibilityReadResult<WindowImage>,
    val pageVersion: Long? = null,
    val captureDelayMillis: Long? = null,
    val capturedRevision: Long? = null,
    val finishedRevision: Long? = null
)

/** Fault reads need the actual platform permission, connection and configured target,
 * not the historical page revision, topology or interrupt counter. */
internal fun AccessibilityStatus.sameCaptureScope(expected: AccessibilityStatus, purpose: CapturePurpose): Boolean =
    if (purpose == CapturePurpose.BUSINESS) this == expected
    else copy(interruptCount = expected.interruptCount, windowRevision = expected.windowRevision,
        windowTopologyRevision = expected.windowTopologyRevision) == expected

/** The observer reads the currently configured target. Historical page identity is
 * retained only when actually proven; a later page is identified as later evidence. */
fun AccessibilityClient.readFaultScreenshot(
    context: AccessibilityFaultContext,
    screenshotExecutor: Executor
): AccessibilityFaultScreenshot {
    fun missing(reason: ReadRejection, stage: CaptureStage = CaptureStage.FAULT_SCOPE) =
        AccessibilityFaultScreenshot(null, AccessibilityReadResult.Rejected(reason, captureStage = stage))
    val scope = context.status ?: return missing(ReadRejection.STALE)
    fun current() = status().sameCaptureScope(scope, CapturePurpose.FAULT_EVIDENCE)
    val rejection = when {
        scope.authorization == AccessibilityAuthorization.UNKNOWN -> ReadRejection.AUTHORIZATION_UNKNOWN
        scope.authorization != AccessibilityAuthorization.GRANTED -> ReadRejection.NOT_AUTHORIZED
        !scope.bound -> ReadRejection.DISCONNECTED
        !scope.initialized -> ReadRejection.INITIALIZING
        scope.target == null -> ReadRejection.NOT_CONFIGURED
        !scope.configurationApplied -> ReadRejection.CONFIGURATION_PENDING
        else -> null
    }
    if (rejection != null) return missing(rejection)
    if (!current()) return missing(ReadRejection.STALE)
    val expected = context.expectedWindow
    val purpose = CapturePurpose.FAULT_EVIDENCE
    val active = activeWindow(purpose)
    val window = when (active) {
        is AccessibilityReadResult.Success -> active.value
        is AccessibilityReadResult.Partial -> active.value
        is AccessibilityReadResult.Rejected -> {
            if (expected == null || active.reason !in setOf(ReadRejection.NOT_TARGET, ReadRejection.NO_WINDOW, ReadRejection.WINDOW_PACKAGE_UNKNOWN))
                return missing(active.reason, CaptureStage.TARGET_WINDOW)
            val windows = targetWindows(purpose)
            val candidates = when (windows) {
                is AccessibilityReadResult.Success -> windows.value
                is AccessibilityReadResult.Partial -> windows.value
                is AccessibilityReadResult.Rejected -> return missing(windows.reason, CaptureStage.TARGET_WINDOW)
            }
            candidates.singleOrNull { it.windowId == expected.windowId && it.packageName == scope.target?.packageName }
                ?: return missing(ReadRejection.NO_WINDOW, CaptureStage.TARGET_WINDOW)
        }
    }
    if (window.packageName != scope.target?.packageName || !current())
        return missing(ReadRejection.STALE, CaptureStage.TARGET_WINDOW)
    val started = status()
    val delay = ((System.nanoTime() - context.occurredAtNanos) / 1_000_000L).coerceAtLeast(0)
    // Only the screenshot is acquired. Node evidence comes from already completed normal reads.
    val screenshot = CompletableFuture<AccessibilityReadResult<WindowImage>>()
    try {
        screenshotExecutor.execute {
            val result = try {
                captureWindow(window, scope, window.bounds, purpose, ::current)
            } catch (_: RuntimeException) {
                AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR,
                    captureStage = CaptureStage.PLATFORM_REQUEST)
            }
            if (!screenshot.complete(result)) {
                when (result) {
                    is AccessibilityReadResult.Success -> result.value.close()
                    is AccessibilityReadResult.Partial -> result.value.close()
                    is AccessibilityReadResult.Rejected -> Unit
                }
            }
        }
    } catch (_: RejectedExecutionException) {
        screenshot.complete(AccessibilityReadResult.Rejected(ReadRejection.BUSY,
            captureStage = CaptureStage.READ_ADMISSION))
    }
    // Native callback wait is bounded by the screenshot reader; also bound the join.
    // A late detached bitmap is released by its producer rather than replacing evidence.
    fun finishMissing(reason: ReadRejection, stage: CaptureStage): AccessibilityReadResult<WindowImage> {
        val missing = AccessibilityReadResult.Rejected(reason, captureStage = stage)
        return if (screenshot.complete(missing)) missing else screenshot.getNow(missing)
    }
    val image = try {
        screenshot.get(4, TimeUnit.SECONDS)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        finishMissing(ReadRejection.STALE, CaptureStage.PLATFORM_REQUEST)
    } catch (_: TimeoutException) {
        finishMissing(ReadRejection.PLATFORM_ERROR, CaptureStage.PLATFORM_TIMEOUT)
    }
    val finished = status()
    val exactPage = context.pageVersion?.takeIf {
        expected?.windowId == window.windowId && scope.windowRevision == started.windowRevision &&
            started.windowRevision == finished.windowRevision && current()
    }
    return AccessibilityFaultScreenshot(window, image, exactPage, delay,
        started.windowRevision, finished.windowRevision)
}

/** Obtain the single platform contract even before the system connects the service. */
object AccessibilityAccess {
    /** The process host installs the existing nonblocking observation submission adapter once. */
    fun installDiagnosticSink(sink: (AccessibilityDiagnostic) -> Unit) = FreedomAccessibilityService.installDiagnosticSink(sink)

    /** Composition-only resource hook, separate from the business client. */
    fun installGestureHost(factory: (AccessibilityService, Long) -> AutoCloseable) = FreedomAccessibilityService.installGestureHost(factory)

    fun client(context: Context): AccessibilityClient = FreedomAccessibilityService.createClient(context.applicationContext)

    fun controls(context: Context): AccessibilityControl = FreedomAccessibilityService.createControls(context.applicationContext)
}
