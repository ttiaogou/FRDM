package com.freedom.accessibility.query

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import android.os.SystemClock
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import android.os.Bundle
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.accessibility.api.*
import java.util.Collections

internal fun matchesTargetNode(
    packageName: String?,
    windowId: Int,
    targetPackage: String,
    targetWindowId: Int
): Boolean = packageName != null && packageName == targetPackage && windowId == targetWindowId

internal fun nodeTextAllowed(
    requested: Boolean,
    password: Boolean,
    editable: Boolean
): Boolean = requested && !password && !editable

/** A missing actual value is not guessed empty; a platform-confirmed hint is not a draft. */
internal fun editorActualText(
    showingHint: Boolean,
    text: CharSequence?
): String? = if (showingHint) "" else text?.toString()?.takeIf { it.length <= 2000 }

private const val VISUALIZATION_MARKER = "FRDM physical gesture visualization"

/** The dedicated own-app root proves identity even if the platform omits the window title.
 * A title alone, a foreign or absent root, or an interactive window can never grant an exception. */
internal fun verifiedGestureVisualization(
    windowId: Int,
    windowType: Int,
    active: Boolean,
    focused: Boolean,
    rootWindowId: Int?,
    rootOwner: WindowObstruction.Owner,
    markerMatches: Boolean,
    rootInteractive: Boolean
): Boolean =
    windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
        !active && !focused &&
        rootWindowId == windowId &&
        rootOwner == WindowObstruction.Owner.SELF &&
        markerMatches && !rootInteractive

/** Display capture may include foreign windows; only isolated window fault evidence
 * can omit the action obstruction rule. Business captures retain their existing guard. */
internal fun requiresUnobstructedCapture(sdk: Int, purpose: CapturePurpose): Boolean =
    sdk < 34 || purpose != CapturePurpose.FAULT_EVIDENCE

/** Only this directory reads platform windows/nodes. Each invocation uses a fresh bounded read. */
internal class WindowQuery(
    private val service: AccessibilityService,
    private val targetPackage: String,
    private val isCurrent: () -> Boolean
) {
    companion object {
        private const val MAX_WINDOWS = 64
    }

    private data class WindowStamp(
        val id: Int,
        val type: Int,
        val layer: Int,
        val bounds: ScreenBounds,
        val active: Boolean,
        val focused: Boolean
    )

    private fun bounds(rect: Rect) = ScreenBounds(rect.left, rect.top, rect.right, rect.bottom)

    private fun stamp(window: AccessibilityWindowInfo): WindowStamp {
        val rect = Rect().also { window.getBoundsInScreen(it) }
        return WindowStamp(window.id, window.type, window.layer, bounds(rect), window.isActive, window.isFocused)
    }

    private fun snapshot(stamp: WindowStamp) =
        WindowSnapshot(stamp.id, targetPackage, stamp.type, stamp.bounds, stamp.active, stamp.focused)

    private fun packageOf(window: AccessibilityWindowInfo): String? {
        val root = window.root ?: return null
        return try {
            root.packageName?.toString()
        } finally {
            root.recycle()
        }
    }

    private inline fun <T> withWindows(block: (List<AccessibilityWindowInfo>) -> T): T {
        val values = service.windows
        return try {
            block(values)
        } finally {
            values.forEach { it.recycle() }
        }
    }

    /**
     * The platform has no atomic window+tree snapshot. Check topology and selected target
     * packages again, in addition to the caller's connection/configuration/window revision.
     * This single bounded recheck is allowed after the soft traversal time budget expires.
     */
    private fun verify(
        before: List<WindowStamp>,
        total: Int,
        selected: List<Int>
    ): Boolean {
        if (!isCurrent()) return false
        return withWindows { list ->
            if (list.size != total || list.take(MAX_WINDOWS).map(::stamp) != before) return@withWindows false
            selected.all { id ->
                isCurrent() &&
                    list
                        .take(MAX_WINDOWS)
                        .firstOrNull { it.id == id }
                        ?.let { packageOf(it) == targetPackage } == true
            } &&
                isCurrent()
        }
    }

    fun activeWindow(purpose: CapturePurpose = CapturePurpose.BUSINESS): AccessibilityReadResult<WindowSnapshot> {
        val budget = ReadBudget()
        return withWindows { list ->
            val prefix = list.take(MAX_WINDOWS)
            val before = prefix.map(::stamp)
            val window = prefix.firstOrNull { it.isActive }
                ?: return@withWindows AccessibilityReadResult.Rejected(
                    if (list.size > MAX_WINDOWS) ReadRejection.BUDGET_EXCEEDED else ReadRejection.NO_WINDOW
                )
            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val pkg = packageOf(window)
            if (pkg == null) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.WINDOW_PACKAGE_UNKNOWN)
            if (pkg != targetPackage) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
            val value = snapshot(stamp(window))
            if (purpose == CapturePurpose.BUSINESS && !verify(before, list.size, listOf(value.windowId)))
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            budget.result(value)
        }
    }

    /** Verify actual window topology and action region, never business page identity. */
    fun validateActionWindow(
        expected: WindowSnapshot,
        area: ScreenBounds,
        allowVisualization: Boolean = true
    ): AccessibilityReadResult<Unit> =
        validateWindow(expected, area, checkObstructions = true, allowVisualization = allowVisualization)

    private fun validateWindow(
        expected: WindowSnapshot,
        area: ScreenBounds,
        checkObstructions: Boolean,
        allowVisualization: Boolean,
        faultEvidence: Boolean = false
    ): AccessibilityReadResult<Unit> {
        val budget = ReadBudget()

        fun contains(
            outer: ScreenBounds,
            inner: ScreenBounds
        ) = inner.left < inner.right &&
            inner.top < inner.bottom &&
            inner.left >= outer.left &&
            inner.top >= outer.top &&
            inner.right <= outer.right &&
            inner.bottom <= outer.bottom

        fun intersects(
            a: ScreenBounds,
            b: ScreenBounds
        ) = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
        return withWindows { list ->
            if (list.size > MAX_WINDOWS) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.BUDGET_EXCEEDED)
            val before = list.map(::stamp)
            val target = list.firstOrNull { it.id == expected.windowId && (faultEvidence || it.isActive) }
                ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val current = stamp(target)
            fun matches(value: WindowStamp) = if (faultEvidence)
                value.id == expected.windowId && value.type == expected.type && value.bounds == expected.bounds
            else snapshot(value) == expected
            if (!isCurrent() ||
                packageOf(target) != targetPackage ||
                expected.packageName != targetPackage ||
                !matches(current) ||
                !contains(current.bounds, area)
            )
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            for (other in if (checkObstructions) list else emptyList()) {
                if (!budget.timeAvailable() || !isCurrent())
                    return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
                val otherStamp = stamp(other)
                if (otherStamp.layer <= current.layer || !intersects(otherStamp.bounds, area)) continue
                // Inspect only the candidate accessibility overlay root. Never copy foreign text.
                // The sole TrailView uses an explicit identity marker and immutable NOT_TOUCHABLE
                // and NOT_FOCUSABLE layout flags; other overlays cannot qualify by title alone.
                val root = if (faultEvidence || otherStamp.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)
                    other.root else null
                val owner: WindowObstruction.Owner
                val markerMatches: Boolean
                val visualization: Boolean
                val scopedOverlay: Boolean
                try {
                    val pkg = root?.packageName?.toString()
                    owner = when (pkg) {
                        null -> WindowObstruction.Owner.UNKNOWN
                        service.packageName -> WindowObstruction.Owner.SELF
                        else -> WindowObstruction.Owner.OTHER
                    }
                    scopedOverlay = root?.windowId == otherStamp.id &&
                        (pkg == service.packageName || pkg == targetPackage)
                    markerMatches = owner == WindowObstruction.Owner.SELF &&
                        root?.contentDescription?.toString() == VISUALIZATION_MARKER
                    visualization = verifiedGestureVisualization(
                        otherStamp.id, otherStamp.type, otherStamp.active, otherStamp.focused,
                        root?.windowId, owner, markerMatches,
                        root == null || root.isClickable || root.isLongClickable || root.isFocusable || root.isEditable
                    )
                } finally {
                    root?.recycle()
                }
                // The observer does not perform an action. Its own overlay pixels are in
                // the authorized application scope; foreign/unknown overlapping pixels are not.
                if (!(faultEvidence && scopedOverlay) &&
                    (!visualization || !allowVisualization)) {
                    if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
                    return@withWindows AccessibilityReadResult.Rejected(
                        ReadRejection.NOT_TARGET,
                        WindowObstruction(
                            otherStamp.id, otherStamp.type, otherStamp.layer, otherStamp.bounds, area,
                            owner, other.title?.toString() == VISUALIZATION_MARKER, markerMatches, visualization
                        )
                    )
                }
            }
            val verified = if (!faultEvidence) verify(before, list.size, listOf(expected.windowId))
            else isCurrent()
            if (!verified) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            budget.result(Unit)
        }
    }

    private class ScreenshotCallbackFailure(val code: Int) : RuntimeException()

    /** The only platform screenshot site. No persistence and no display image escapes on API 30–33.
     * A caller supplies the requested target region and the appropriate platform guard. */
    fun captureWindow(
        expected: WindowSnapshot,
        region: ScreenBounds,
        purpose: CapturePurpose,
        stillOwned: () -> Boolean
    ): AccessibilityReadResult<WindowImage> {
        fun fail(reason: ReadRejection, stage: CaptureStage, code: Int? = null) =
            AccessibilityReadResult.Rejected(reason, captureStage = stage, screenshotErrorCode = code)

        fun current() = isCurrent() && stillOwned()
        if (Build.VERSION.SDK_INT < 30) return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.PLATFORM_UNSUPPORTED)
        if (!current()) return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
        val checkObstructions = requiresUnobstructedCapture(Build.VERSION.SDK_INT, purpose)
        fun validate() = validateWindow(expected, region, checkObstructions, allowVisualization = false,
            faultEvidence = purpose == CapturePurpose.FAULT_EVIDENCE)
        val validation = validate()
        if (validation !is AccessibilityReadResult.Success)
            return (validation as? AccessibilityReadResult.Rejected)?.copy(captureStage = CaptureStage.PRE_CAPTURE)
                ?: fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
        val displayMetrics = if (Build.VERSION.SDK_INT < 34) {
            val display = service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                ?: return fail(ReadRejection.NO_WINDOW, CaptureStage.PRE_CAPTURE)
            DisplayMetrics().also { display.getRealMetrics(it) }
        } else null
        val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
        val executor = Executor { it.run() }
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                if (!future.complete(result)) result.hardwareBuffer.close()
            }

            override fun onFailure(errorCode: Int) {
                future.completeExceptionally(ScreenshotCallbackFailure(errorCode))
            }
        }
        val requestedAt = SystemClock.uptimeMillis()
        val shot = try {
            if (!current()) return fail(ReadRejection.STALE, CaptureStage.PRE_CAPTURE)
            if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(expected.windowId, executor, callback)
            else service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, callback)
            future.get(2, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            Thread.currentThread().interrupt()
            return fail(ReadRejection.STALE, CaptureStage.PLATFORM_REQUEST)
        } catch (error: Exception) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            val callbackFailure = (error as? java.util.concurrent.ExecutionException)?.cause as? ScreenshotCallbackFailure
            val stage = when {
                callbackFailure != null -> CaptureStage.PLATFORM_CALLBACK
                error is java.util.concurrent.TimeoutException -> CaptureStage.PLATFORM_TIMEOUT
                else -> CaptureStage.PLATFORM_REQUEST
            }
            return fail(ReadRejection.PLATFORM_ERROR, stage, callbackFailure?.code)
        }
        val buffer = shot.hardwareBuffer
        try {
            if (!current() || shot.timestamp < requestedAt || shot.timestamp > SystemClock.uptimeMillis())
                return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
            val w = buffer.width
            val h = buffer.height
            if (w !in 8..12000 || h !in 8..12000 || w.toLong() * h > 16_777_216L)
                return fail(ReadRejection.BUDGET_EXCEEDED, CaptureStage.FRAME_VALIDATION)
            val sourceBounds = if (displayMetrics == null) expected.bounds else {
                // The display fallback is admitted only with exact default-display coordinates.
                if (w != displayMetrics.widthPixels || h != displayMetrics.heightPixels)
                    return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
                ScreenBounds(0, 0, w, h)
            }
            if (region.left < sourceBounds.left ||
                region.top < sourceBounds.top ||
                region.right > sourceBounds.right ||
                region.bottom > sourceBounds.bottom ||
                sourceBounds.left >= sourceBounds.right ||
                sourceBounds.top >= sourceBounds.bottom
            )
                return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
            val sx = w.toDouble() / (sourceBounds.right.toLong() - sourceBounds.left)
            val sy = h.toDouble() / (sourceBounds.bottom.toLong() - sourceBounds.top)
            val x = kotlin.math
                .floor((region.left.toLong() - sourceBounds.left) * sx)
                .toInt()
                .coerceIn(0, w)
            val y = kotlin.math
                .floor((region.top.toLong() - sourceBounds.top) * sy)
                .toInt()
                .coerceIn(0, h)
            val right = kotlin.math
                .ceil((region.right.toLong() - sourceBounds.left) * sx)
                .toInt()
                .coerceIn(0, w)
            val bottom = kotlin.math
                .ceil((region.bottom.toLong() - sourceBounds.top) * sy)
                .toInt()
                .coerceIn(0, h)
            if (right - x < 8 || bottom - y < 8) return fail(ReadRejection.STALE, CaptureStage.FRAME_VALIDATION)
            val hardware = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace) ?: return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
            try {
                // Copy only the requested rectangle out of the platform buffer.
                val crop = Bitmap.createBitmap(hardware, x, y, right - x, bottom - y)
                try {
                    val detached = crop.copy(Bitmap.Config.ARGB_8888, false)
                        ?: return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
                    var published = false
                    try {
                        if (!current()) return fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                        if (purpose == CapturePurpose.BUSINESS || checkObstructions) {
                            val post = validate()
                            if (post !is AccessibilityReadResult.Success)
                                return if (purpose == CapturePurpose.FAULT_EVIDENCE && post is AccessibilityReadResult.Rejected)
                                    post.copy(captureStage = CaptureStage.POST_CAPTURE)
                                else fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                        }
                        if (!current()) return fail(ReadRejection.STALE, CaptureStage.POST_CAPTURE)
                        val result = AccessibilityReadResult.Success(WindowImage(detached, region, sourceBounds, w, h, x, y))
                        published = true
                        return result
                    } finally {
                        if (!published) detached.recycle()
                    }
                } finally {
                    if (crop !== hardware) crop.recycle()
                }
            } finally {
                hardware.recycle()
            }
        } catch (_: RuntimeException) {
            return fail(ReadRejection.PLATFORM_ERROR, CaptureStage.IMAGE_CONVERSION)
        } finally {
            buffer.close()
        }
    }

    fun targetWindows(purpose: CapturePurpose = CapturePurpose.BUSINESS): AccessibilityReadResult<List<WindowSnapshot>> {
        val budget = ReadBudget()
        return withWindows { list ->
            val prefix = list.take(MAX_WINDOWS)
            val before = prefix.map(::stamp)
            val result = ArrayList<WindowSnapshot>()
            if (list.size > MAX_WINDOWS) budget.mark(ReadRejection.BUDGET_EXCEEDED)
            for (window in prefix) {
                if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
                if (!budget.timeAvailable()) break
                val pkg = packageOf(window)
                if (pkg == null) budget.mark(ReadRejection.WINDOW_PACKAGE_UNKNOWN)
                else if (pkg == targetPackage) result += snapshot(stamp(window))
            }
            if (purpose == CapturePurpose.BUSINESS && !verify(before, list.size, result.map { it.windowId }))
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            budget.result(Collections.unmodifiableList(ArrayList(result)))
        }
    }

    fun nodeSnapshot(
        windowId: Int,
        includeText: Boolean,
        purpose: CapturePurpose = CapturePurpose.BUSINESS
    ): AccessibilityReadResult<NodeSnapshot> {
        val budget = ReadBudget.fullTree()
        return withWindows { list ->
            val prefix = list.take(MAX_WINDOWS)
            val before = prefix.map(::stamp)
            val window = prefix.firstOrNull { it.id == windowId }
                ?: return@withWindows AccessibilityReadResult.Rejected(
                    if (list.size > MAX_WINDOWS) ReadRejection.BUDGET_EXCEEDED else ReadRejection.NO_WINDOW
                )
            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val root = window.root ?: return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NODE_UNAVAILABLE)
            val value = try {
                val pkg = root.packageName?.toString()
                if (pkg == null) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.WINDOW_PACKAGE_UNKNOWN)
                if (pkg != targetPackage) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET)
                if (!matchesTargetNode(pkg, root.windowId, targetPackage, windowId))
                    return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
                if (!budget.visit(0)) return@withWindows AccessibilityReadResult.Rejected(checkNotNull(budget.reason))
                copyNode(root, windowId, includeText, 0, budget)
            } finally {
                root.recycle()
            }
            if (purpose == CapturePurpose.BUSINESS && !verify(before, list.size, listOf(windowId)))
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            budget.result(value)
        }
    }

    /** Only the explicitly selected editor is read; ordinary snapshots never expose editable text. */
    fun accessEditor(
        window: WindowSnapshot,
        target: EditorTarget,
        operation: EditorOperation,
        guard: EditorDispatchGuard
    ): EditorOutcome {
        fun reject(reason: EditorOutcome.Reason) = EditorOutcome.Rejected(reason)
        if (Build.VERSION.SDK_INT < 26 || target.viewId.isBlank() || target.className.isBlank())
            return reject(EditorOutcome.Reason.UNAVAILABLE)
        if (operation is EditorOperation.Replace &&
            (
                operation.replacement.length > 2000 ||
                    operation.expected.length >= operation.replacement.length ||
                    !operation.replacement.startsWith(operation.expected)
            )
        )
            return reject(EditorOutcome.Reason.NOT_WRITTEN)
        if (validateActionWindow(window, target.bounds) !is AccessibilityReadResult.Success)
            return reject(EditorOutcome.Reason.TARGET_LOST)
        val budget = ReadBudget()
        return withWindows { windows ->
            if (windows.size > MAX_WINDOWS) return@withWindows reject(EditorOutcome.Reason.UNAVAILABLE)
            val before = windows.map(::stamp)
            val selected = windows.singleOrNull { it.id == window.windowId && it.isActive }
                ?: return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
            if (!isCurrent() || snapshot(stamp(selected)) != window)
                return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
            val root = selected.root ?: return@withWindows reject(EditorOutcome.Reason.UNAVAILABLE)
            try {
                if (!matchesTargetNode(root.packageName?.toString(), root.windowId, targetPackage, window.windowId))
                    return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
                // Platform lookup returns live objects local to this invocation. Never retain them.
                val matches = root.findAccessibilityNodeInfosByViewId(target.viewId)
                try {
                    if (matches.size != 1 || !budget.timeAvailable() || !isCurrent())
                        return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
                    val node = matches.single()

                    fun valid(): Boolean {
                        val rect = Rect().also { node.getBoundsInScreen(it) }
                        return matchesTargetNode(node.packageName?.toString(), node.windowId, targetPackage, window.windowId) &&
                            node.viewIdResourceName == target.viewId &&
                            node.className?.toString() == target.className &&
                            bounds(rect) == target.bounds &&
                            node.isVisibleToUser &&
                            node.isEnabled &&
                            node.isEditable &&
                            !node.isPassword
                    }

                    fun safeAncestors(): Boolean {
                        // Reject foreign, password, or nested editable ancestry; fail closed on a broken chain.
                        var parent = node.parent
                        var depth = 0
                        while (parent != null) {
                            val current = parent
                            try {
                                if (++depth > 32 ||
                                    !budget.timeAvailable() ||
                                    !isCurrent() ||
                                    !matchesTargetNode(
                                        current.packageName?.toString(), current.windowId,
                                        targetPackage, window.windowId
                                    ) ||
                                    current.isPassword ||
                                    current.isEditable
                                )
                                    return false
                                if (current == root) return true
                                parent = current.parent
                            } finally {
                                current.recycle()
                            }
                        }
                        return node == root
                    }
                    if (!valid() ||
                        !safeAncestors() ||
                        !verify(before, windows.size, listOf(window.windowId)) ||
                        !budget.timeAvailable() ||
                        !isCurrent()
                    )
                        return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
                    // Final refresh, exact compare, and platform action execute inside runtime's authority lock.
                    guard.execute {
                        if (!isCurrent() ||
                            !node.refresh() ||
                            !valid() ||
                            !safeAncestors() ||
                            !budget.timeAvailable() ||
                            !isCurrent()
                        )
                            reject(EditorOutcome.Reason.TARGET_LOST)
                        else {
                            val actual = editorActualText(
                                node.isShowingHintText,
                                if (node.isShowingHintText) null else node.text
                            )
                            if (actual == null)
                                reject(EditorOutcome.Reason.UNAVAILABLE)
                            else when (operation) {
                                EditorOperation.Read -> EditorOutcome.Text(actual)
                                is EditorOperation.Replace -> when {
                                    actual != operation.expected -> reject(EditorOutcome.Reason.CONTENT_CONFLICT)
                                    !isCurrent() -> reject(EditorOutcome.Reason.TARGET_LOST)
                                    else -> {
                                        val arguments = Bundle().apply {
                                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, operation.replacement)
                                        }
                                        // False or an exception is not proof that the remote view is unchanged.
                                        try {
                                            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
                                                EditorOutcome.Accepted else EditorOutcome.Unknown
                                        } catch (_: RuntimeException) {
                                            EditorOutcome.Unknown
                                        }
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    matches.forEach { it.recycle() }
                }
            } finally {
                root.recycle()
            }
        }
    }

    private fun copyNode(
        node: AccessibilityNodeInfo,
        windowId: Int,
        includeText: Boolean,
        depth: Int,
        budget: ReadBudget
    ): NodeSnapshot {
        val issuesBefore = budget.issueCount
        val rect = Rect().also { node.getBoundsInScreen(it) }
        // Never read password or editable input text; the restriction also flows to descendants.
        val textAllowed = nodeTextAllowed(includeText, node.isPassword, node.isEditable)
        val name = budget.field(node.className)
        val viewId = budget.field(node.viewIdResourceName)
        val text = if (textAllowed) budget.field(node.text) else null
        val description = if (textAllowed) budget.field(node.contentDescription) else null
        val visible = node.isVisibleToUser
        val clickable = node.isClickable
        val children = ArrayList<NodeSnapshot>()
        for (index in 0 until node.childCount) {
            if (!isCurrent()) {
                budget.mark(ReadRejection.STALE)
                break
            }
            if (!budget.visit(depth + 1)) break
            val child = node.getChild(index)
            if (child == null) {
                budget.mark(ReadRejection.NODE_UNAVAILABLE)
                continue
            }
            try {
                // Embedded/cross-package descendants are never copied into the target tree.
                if (!matchesTargetNode(child.packageName?.toString(), child.windowId, targetPackage, windowId)) {
                    budget.mark(ReadRejection.NOT_TARGET)
                } else if (isCurrent()) {
                    children += copyNode(child, windowId, textAllowed, depth + 1, budget)
                } else {
                    budget.mark(ReadRejection.STALE)
                }
            } finally {
                child.recycle()
            }
        }
        budget.timeAvailable()
        return NodeSnapshot(
            name, viewId, text, description, bounds(rect), visible, clickable,
            children, budget.issueCount != issuesBefore, node.isEditable, node.isEnabled, node.isPassword,
            node.isLongClickable, node.isScrollable, node.isSelected,
            node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.id },
            node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.id },
            node.isFocusable,
            node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK.id }
        )
    }
}
