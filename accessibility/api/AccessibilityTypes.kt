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
    val hasClickAction: Boolean? = null
) {
    val children: List<NodeSnapshot> = Collections.unmodifiableList(ArrayList(children))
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
        val screenshotErrorCode: Int? = null
    ) : AccessibilityReadResult<Nothing>
}

/** Read-only fault evidence is distinct from the existing business image contract. */
enum class CapturePurpose { BUSINESS, FAULT_EVIDENCE }

enum class CaptureStage {
    FAULT_SCOPE, TARGET_WINDOW, NODE_TREE, READ_ADMISSION, PRE_CAPTURE,
    PLATFORM_UNSUPPORTED, PLATFORM_REQUEST, PLATFORM_CALLBACK, PLATFORM_TIMEOUT,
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
    val pixelTop: Int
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

    /** Synchronous platform reads: call off the Android main thread. Only one read can be in flight. */
    fun activeWindow(): AccessibilityReadResult<WindowSnapshot>

    fun targetWindows(): AccessibilityReadResult<List<WindowSnapshot>>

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
    val eventStats: EventDeliveryStats? = null
)

/** Obtain the single platform contract even before the system connects the service. */
object AccessibilityAccess {
    /** The process host installs the existing nonblocking observation submission adapter once. */
    fun installDiagnosticSink(sink: (AccessibilityDiagnostic) -> Unit) = FreedomAccessibilityService.installDiagnosticSink(sink)

    /** Composition-only resource hook, separate from the business client. */
    fun installGestureHost(factory: (AccessibilityService, Long) -> AutoCloseable) = FreedomAccessibilityService.installGestureHost(factory)

    fun client(context: Context): AccessibilityClient = FreedomAccessibilityService.createClient(context.applicationContext)

    fun controls(context: Context): AccessibilityControl = FreedomAccessibilityService.createControls(context.applicationContext)
}
