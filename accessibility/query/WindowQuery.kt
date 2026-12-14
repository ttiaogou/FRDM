package com.freedom.accessibility.query

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.freedom.accessibility.api.*
import com.freedom.accessibility.capture.captureNodeTree
import com.freedom.accessibility.screenshot.captureScreenshot

internal fun matchesTargetNode(
    packageName: String?,
    windowId: Int,
    targetPackage: String,
    targetWindowId: Int
): Boolean = packageName != null && packageName == targetPackage && windowId == targetWindowId

/** A single-window read depends on its own observed identity and geometry, not
 * the relative layer or stamp of an unrelated window. */
internal fun matchesReadWindow(
    expected: WindowSnapshot,
    actual: WindowSnapshot,
    rootPackage: String?,
    rootWindowId: Int
): Boolean = actual == expected &&
    matchesTargetNode(rootPackage, rootWindowId, expected.packageName, expected.windowId)

/** A missing actual value is not guessed empty; a platform-confirmed hint is not a draft. */
internal fun editorActualText(
    showingHint: Boolean,
    text: CharSequence?
): String? = if (showingHint) "" else text?.toString()?.takeIf { it.length <= 2000 }

private const val MAX_WINDOWS = 64

/** Use only this read's window list. A proven active target needs no alternate
 * search; otherwise all candidates must prove a unique target. Ownership of
 * the selected root transfers only on success. */
internal fun <W, T : Any> selectFaultTarget(
    windows: List<W>,
    allowInactive: Boolean,
    budget: ReadBudget,
    isCurrent: () -> Boolean,
    isActive: (W) -> Boolean,
    acquire: (W) -> AccessibilityReadResult<T>,
    release: (T) -> Unit
): AccessibilityReadResult<T> {
    fun rejected(reason: ReadRejection, stage: QueryStage = QueryStage.WINDOW_SELECTION) =
        AccessibilityReadResult.Rejected(reason, queryStage = stage.name)

    fun unavailable(): AccessibilityReadResult.Rejected? = when {
        !isCurrent() -> rejected(ReadRejection.STALE, QueryStage.PRE_READ_SCOPE)
        !budget.timeAvailable() -> rejected(checkNotNull(budget.reason))
        else -> null
    }

    val prefix = windows.take(MAX_WINDOWS)
    val active = prefix.indexOfFirst(isActive)
    if (active < 0 && (windows.size > MAX_WINDOWS || !allowInactive))
        return rejected(if (windows.size > MAX_WINDOWS) ReadRejection.BUDGET_EXCEEDED else ReadRejection.NO_WINDOW)
    if (prefix.isEmpty()) return rejected(ReadRejection.NO_WINDOW)

    val order = if (active >= 0) sequenceOf(active) + prefix.indices.asSequence().filter { it != active }
        else prefix.indices.asSequence()
    var selected: T? = null
    try {
        for (index in order) {
            // Only a proven foreign active window permits the alternative search.
            // An unresolved candidate could itself belong to the target.
            if (index != active && windows.size > MAX_WINDOWS)
                return rejected(ReadRejection.BUDGET_EXCEEDED)
            unavailable()?.let { return it }
            when (val candidate = acquire(prefix[index])) {
                is AccessibilityReadResult.Success -> {
                    if (selected != null) {
                        try {
                            return unavailable() ?: rejected(ReadRejection.AMBIGUOUS_WINDOW)
                        } finally {
                            release(candidate.value)
                        }
                    }
                    selected = candidate.value
                    if (index == active) break
                }
                is AccessibilityReadResult.Partial -> {
                    release(candidate.value)
                    return unavailable() ?: AccessibilityReadResult.Rejected(candidate.reason,
                        queryStage = candidate.queryStage ?: QueryStage.ROOT_IDENTITY.name)
                }
                is AccessibilityReadResult.Rejected -> {
                    unavailable()?.let { return it }
                    if (candidate.reason != ReadRejection.NOT_TARGET || !allowInactive) return candidate
                }
            }
        }
        unavailable()?.let { return it }
        val target = selected ?: return rejected(ReadRejection.NOT_TARGET, QueryStage.ROOT_IDENTITY)
        selected = null
        return AccessibilityReadResult.Success(target)
    } finally {
        selected?.let(release)
    }
}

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

/** Only this directory reads platform windows/nodes. Each invocation uses a fresh bounded read. */
internal class WindowQuery(
    private val service: AccessibilityService,
    private val targetPackage: String,
    private val isCurrent: () -> Boolean
) {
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

    private fun packageOf(window: AccessibilityWindowInfo, requireWindowIdentity: Boolean = false): String? {
        val root = window.root ?: return null
        return try {
            // The fault path replaces its redundant second lookup with proof of
            // root identity in the first lookup. Do not accept a mismatched root.
            if (requireWindowIdentity && root.windowId != window.id) null
            else root.packageName?.toString()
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

    /** A single bounded recheck of the selected window and its actual root. The caller
     * still enforces connection, configuration, interrupt and content revision freshness. */
    private fun verifyReadWindow(expected: WindowSnapshot): Boolean {
        if (!isCurrent()) return false
        return withWindows { list ->
            val selected = list.take(MAX_WINDOWS).singleOrNull { it.id == expected.windowId }
                ?: return@withWindows false
            if (!isCurrent()) return@withWindows false
            val actual = snapshot(stamp(selected))
            val root = selected.root ?: return@withWindows false
            try {
                matchesReadWindow(expected, actual, root.packageName?.toString(), root.windowId) &&
                    isCurrent()
            } finally {
                root.recycle()
            }
        }
    }

    /** Full topology is relevant to actions and editors.
     * Their existing safety and completeness checks remain unchanged. */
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

    fun activeWindow(): AccessibilityReadResult<WindowSnapshot> {
        return withWindows { list ->
            val prefix = list.take(MAX_WINDOWS)
            val window = prefix.firstOrNull { it.isActive }
                ?: return@withWindows AccessibilityReadResult.Rejected(
                    if (list.size > MAX_WINDOWS) ReadRejection.BUDGET_EXCEEDED else ReadRejection.NO_WINDOW,
                    queryStage = QueryStage.WINDOW_SELECTION.name
                )
            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE,
                queryStage = QueryStage.PRE_READ_SCOPE.name)
            val pkg = packageOf(window)
            if (pkg == null) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.WINDOW_PACKAGE_UNKNOWN, queryStage = QueryStage.ROOT_IDENTITY.name)
            if (pkg != targetPackage) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.NOT_TARGET, queryStage = QueryStage.ROOT_IDENTITY.name)
            val value = snapshot(stamp(window))
            if (!verifyReadWindow(value))
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = QueryStage.WINDOW_RECHECK.name)
            AccessibilityReadResult.Success(value)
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
        // Fault screenshot validation reads a bounded window list, not a lightweight
        // business action query. Preserve the latter's original budget unchanged.
        val budget = if (faultEvidence) ReadBudget(maxNanos = 1_500_000_000L, detailed = true)
            else ReadBudget()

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
            val before = if (faultEvidence) emptyList() else list.map(::stamp)
            val target = list.firstOrNull { it.id == expected.windowId && (faultEvidence || it.isActive) }
                ?: return@withWindows AccessibilityReadResult.Rejected(
                    if (faultEvidence) ReadRejection.NO_WINDOW else ReadRejection.STALE)
            val current = stamp(target)
            fun matches(value: WindowStamp) = if (faultEvidence)
                value.id == expected.windowId && value.type == expected.type && value.bounds == expected.bounds
            else snapshot(value) == expected
            if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            val actualPackage = packageOf(target, requireWindowIdentity = faultEvidence)
            if (actualPackage != targetPackage || expected.packageName != targetPackage)
                return@withWindows AccessibilityReadResult.Rejected(
                    if (!faultEvidence) ReadRejection.STALE
                    else if (actualPackage == null) ReadRejection.WINDOW_PACKAGE_UNKNOWN
                    else ReadRejection.NOT_TARGET)
            if (!matches(current) || !contains(current.bounds, area))
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
            for (other in if (checkObstructions) list else emptyList()) {
                if (!budget.timeAvailable())
                    return@withWindows AccessibilityReadResult.Rejected(checkNotNull(budget.reason))
                if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE)
                val otherStamp = stamp(other)
                if (otherStamp.layer <= current.layer || !intersects(otherStamp.bounds, area)) continue
                // Inspect only the candidate accessibility overlay root. Never copy foreign text.
                // The sole TrailView uses an explicit identity marker and immutable NOT_TOUCHABLE
                // and NOT_FOCUSABLE layout flags; other overlays cannot qualify by title alone.
                val root = if (otherStamp.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)
                    other.root else null
                val owner: WindowObstruction.Owner
                val markerMatches: Boolean
                val visualization: Boolean
                try {
                    val pkg = root?.packageName?.toString()
                    owner = when (pkg) {
                        null -> WindowObstruction.Owner.UNKNOWN
                        service.packageName -> WindowObstruction.Owner.SELF
                        else -> WindowObstruction.Owner.OTHER
                    }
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
                if (!visualization || !allowVisualization) {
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

    /** Read root ownership only; do not traverse other applications' nodes.
     * The node reader uses the selected root in its original single traversal. */
    private fun readFaultTarget(
        list: List<AccessibilityWindowInfo>,
        budget: ReadBudget,
        allowInactive: Boolean,
        missingRoot: ReadRejection
    ): AccessibilityReadResult<Pair<WindowSnapshot, AccessibilityNodeInfo>> =
        selectFaultTarget(list, allowInactive, budget, isCurrent, { it.isActive },
            acquire = { window ->
                val expected = snapshot(stamp(window))
                fun reject(reason: ReadRejection) =
                    AccessibilityReadResult.Rejected(reason, queryStage = QueryStage.ROOT_IDENTITY.name)
                val root = window.root ?: return@selectFaultTarget reject(missingRoot)
                var retained = false
                try {
                    val pkg = root.packageName?.toString()
                    when {
                        pkg == null -> reject(ReadRejection.WINDOW_PACKAGE_UNKNOWN)
                        root.windowId != expected.windowId -> reject(ReadRejection.STALE)
                        pkg != targetPackage -> reject(ReadRejection.NOT_TARGET)
                        else -> {
                            retained = true
                            AccessibilityReadResult.Success(expected to root)
                        }
                    }
                } finally {
                    if (!retained) root.recycle()
                }
            },
            release = { it.second.recycle() })

    /** Select the current fault target within the existing screenshot operation.
     * Business capture retains its original detached-window and region contract. */
    fun captureWindow(
        expected: WindowSnapshot?,
        region: ScreenBounds?,
        purpose: CapturePurpose,
        onWindowSelected: (WindowSnapshot) -> Unit,
        stillOwned: () -> Boolean
    ): AccessibilityReadResult<WindowImage> {
        val faultEvidence = purpose == CapturePurpose.FAULT_EVIDENCE
        val selected = if (faultEvidence && expected == null && region == null) {
            val budget = ReadBudget(maxNanos = 1_500_000_000L, detailed = true)
            when (val current = withWindows { list ->
                readFaultTarget(list, budget, allowInactive = Build.VERSION.SDK_INT >= 34,
                    missingRoot = ReadRejection.WINDOW_PACKAGE_UNKNOWN)
            }) {
                is AccessibilityReadResult.Success -> try {
                    current.value.first
                } finally {
                    current.value.second.recycle()
                }
                is AccessibilityReadResult.Partial -> {
                    current.value.second.recycle()
                    return AccessibilityReadResult.Rejected(current.reason,
                        captureStage = CaptureStage.TARGET_WINDOW, queryStage = current.queryStage)
                }
                is AccessibilityReadResult.Rejected -> return current.copy(captureStage = CaptureStage.TARGET_WINDOW)
            }
        } else if (!faultEvidence && expected != null && region != null) expected
        else return AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.READ_ADMISSION)
        val area = region ?: selected.bounds
        if (faultEvidence && (area.left >= area.right || area.top >= area.bottom))
            return AccessibilityReadResult.Rejected(ReadRejection.STALE, captureStage = CaptureStage.TARGET_WINDOW)
        onWindowSelected(selected)
        // The fresh selection proves the actual target once. Business snapshots
        // still need their original pre-check; both retain the actual post-check.
        return captureScreenshot(service, selected, area, { isCurrent() && stillOwned() },
            validateBefore = !faultEvidence) {
            validateWindow(selected, area, checkObstructions = false,
                allowVisualization = false, faultEvidence = faultEvidence)
        }
    }

    fun nodeSnapshot(
        windowId: Int?,
        includeText: Boolean,
        purpose: CapturePurpose,
        onWindowSelected: ((WindowSnapshot) -> Unit)?,
        activeOnly: Boolean = false
    ): AccessibilityReadResult<NodeSnapshot> {
        val faultEvidence = purpose == CapturePurpose.FAULT_EVIDENCE
        if (if (activeOnly) faultEvidence || windowId != null else faultEvidence != (windowId == null))
            return AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = QueryStage.ADMISSION.name)
        val budget = if (faultEvidence) ReadBudget.fullTree() else ReadBudget.fullTree(maxNanos = null)
        return withWindows { list ->
            val selected = if (faultEvidence) {
                when (val target = readFaultTarget(list, budget, allowInactive = true,
                    missingRoot = ReadRejection.NODE_UNAVAILABLE)) {
                    is AccessibilityReadResult.Success -> target.value
                    is AccessibilityReadResult.Partial -> {
                        target.value.second.recycle()
                        return@withWindows AccessibilityReadResult.Rejected(target.reason,
                            queryStage = target.queryStage ?: QueryStage.ROOT_IDENTITY.name)
                    }
                    is AccessibilityReadResult.Rejected -> return@withWindows target
                }
            } else {
                val prefix = list.take(MAX_WINDOWS)
                val window = prefix.firstOrNull { if (activeOnly) it.isActive else it.id == windowId }
                    ?: return@withWindows AccessibilityReadResult.Rejected(
                        if (list.size > MAX_WINDOWS) ReadRejection.BUDGET_EXCEEDED else ReadRejection.NO_WINDOW,
                        queryStage = QueryStage.WINDOW_SELECTION.name
                    )
                if (!isCurrent()) return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE,
                    queryStage = QueryStage.PRE_READ_SCOPE.name)
                val expected = snapshot(stamp(window))
                val root = window.root ?: return@withWindows AccessibilityReadResult.Rejected(
                    ReadRejection.NODE_UNAVAILABLE, queryStage = QueryStage.ROOT_IDENTITY.name)
                expected to root
            }
            val (expected, root) = selected
            val value = try {
                if (!faultEvidence) {
                    val pkg = root.packageName?.toString()
                    if (pkg == null) return@withWindows AccessibilityReadResult.Rejected(
                        ReadRejection.WINDOW_PACKAGE_UNKNOWN, queryStage = QueryStage.ROOT_IDENTITY.name)
                    if (pkg != targetPackage) return@withWindows AccessibilityReadResult.Rejected(
                        ReadRejection.NOT_TARGET, queryStage = QueryStage.ROOT_IDENTITY.name)
                    if (!matchesTargetNode(pkg, root.windowId, targetPackage, expected.windowId))
                        return@withWindows AccessibilityReadResult.Rejected(
                            ReadRejection.STALE, queryStage = QueryStage.ROOT_IDENTITY.name)
                }
                onWindowSelected?.invoke(expected)
                // Root lookup can block. A business read must still be live before
                // starting traversal; the enclosing admission owns its time limit.
                if (!faultEvidence && !isCurrent())
                    return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE,
                        queryStage = QueryStage.TREE_TRAVERSAL.name)
                budget.visit(0)?.let {
                    return@withWindows AccessibilityReadResult.Rejected(it, queryStage = QueryStage.TREE_TRAVERSAL.name)
                }
                captureNodeTree(root, targetPackage, expected.windowId, includeText, budget, isCurrent)
            } finally {
                root.recycle()
            }
            if (!verifyReadWindow(expected)) {
                // Do not turn a safely read subset into a complete current tree.
                // The service still rejects loss of the actual authorized scope.
                if (faultEvidence && isCurrent())
                    return@withWindows AccessibilityReadResult.Partial(value, ReadRejection.STALE,
                        queryStage = QueryStage.WINDOW_RECHECK.name)
                return@withWindows AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = QueryStage.WINDOW_RECHECK.name)
            }
            // An earlier tree limitation is known. A newly detected total-budget
            // expiry here does not identify which part of the read consumed time.
            budget.result(value, if (budget.reason != null) QueryStage.TREE_TRAVERSAL else QueryStage.QUERY)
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
        when (val validation = validateActionWindow(window, target.bounds)) {
            is AccessibilityReadResult.Success -> Unit
            is AccessibilityReadResult.Partial -> return EditorOutcome.Rejected(
                EditorOutcome.Reason.UNAVAILABLE, readReason = validation.reason, queryStage = validation.queryStage
            )
            is AccessibilityReadResult.Rejected -> return EditorOutcome.Rejected(
                when {
                    validation.obstruction != null -> EditorOutcome.Reason.UNAVAILABLE
                    validation.reason in setOf(ReadRejection.NOT_TARGET, ReadRejection.NO_WINDOW) ->
                        EditorOutcome.Reason.TARGET_LOST
                    else -> EditorOutcome.Reason.UNAVAILABLE
                },
                readReason = validation.reason,
                queryStage = if (validation.obstruction != null) "EDITOR_WINDOW_OBSTRUCTION"
                    else validation.queryStage ?: "EDITOR_WINDOW_VALIDATION"
            )
        }
        val budget = ReadBudget()
        fun unavailable(stage: String, reason: ReadRejection? = budget.reason) =
            EditorOutcome.Rejected(EditorOutcome.Reason.UNAVAILABLE, readReason = reason, queryStage = stage)
        return withWindows { windows ->
            if (windows.size > MAX_WINDOWS) return@withWindows reject(EditorOutcome.Reason.UNAVAILABLE)
            val before = windows.map(::stamp)
            val selected = windows.singleOrNull { it.id == window.windowId && it.isActive }
                ?: return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
            if (!isCurrent()) return@withWindows unavailable("EDITOR_WINDOW_SCOPE", ReadRejection.STALE)
            if (snapshot(stamp(selected)) != window)
                return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
            val root = selected.root ?: return@withWindows unavailable("EDITOR_ROOT", ReadRejection.NODE_UNAVAILABLE)
            try {
                if (!matchesTargetNode(root.packageName?.toString(), root.windowId, targetPackage, window.windowId))
                    return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
                // Platform lookup returns live objects local to this invocation. Never retain them.
                val matches = root.findAccessibilityNodeInfosByViewId(target.viewId)
                try {
                    if (!budget.timeAvailable()) return@withWindows unavailable("EDITOR_LOOKUP")
                    if (!isCurrent()) return@withWindows unavailable("EDITOR_LOOKUP", ReadRejection.STALE)
                    if (matches.size != 1) return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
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

                    fun ancestorFailure(): EditorOutcome.Rejected? {
                        // Reject foreign, password, or nested editable ancestry; fail closed on a broken chain.
                        var parent = node.parent
                        var depth = 0
                        while (parent != null) {
                            val current = parent
                            try {
                                if (++depth > 32) return unavailable("EDITOR_ANCESTRY", ReadRejection.BUDGET_DEPTH)
                                if (!budget.timeAvailable()) return unavailable("EDITOR_ANCESTRY", ReadRejection.BUDGET_TIME)
                                if (!isCurrent()) return unavailable("EDITOR_ANCESTRY", ReadRejection.STALE)
                                if (!matchesTargetNode(
                                        current.packageName?.toString(), current.windowId,
                                        targetPackage, window.windowId
                                    ) || current.isPassword || current.isEditable
                                ) return reject(EditorOutcome.Reason.TARGET_LOST)
                                if (current == root) return null
                                parent = current.parent
                            } finally {
                                current.recycle()
                            }
                        }
                        return if (node == root) null else unavailable("EDITOR_ANCESTRY", ReadRejection.NODE_UNAVAILABLE)
                    }
                    if (!isCurrent()) return@withWindows unavailable("EDITOR_TARGET_SCOPE", ReadRejection.STALE)
                    if (!valid()) return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
                    ancestorFailure()?.let { return@withWindows it }
                    if (!verify(before, windows.size, listOf(window.windowId)))
                        return@withWindows unavailable("EDITOR_WINDOW_RECHECK", ReadRejection.STALE)
                    if (!budget.timeAvailable()) return@withWindows unavailable("EDITOR_TARGET_CHECK")
                    if (!isCurrent()) return@withWindows unavailable("EDITOR_TARGET_SCOPE", ReadRejection.STALE)
                    // Complete potentially blocking node refresh and ancestry checks before
                    // the final runtime admission. Revalidate the platform scope at dispatch.
                    if (!isCurrent()) return@withWindows unavailable("EDITOR_REFRESH_SCOPE", ReadRejection.STALE)
                    if (!node.refresh()) return@withWindows unavailable("EDITOR_REFRESH", ReadRejection.NODE_UNAVAILABLE)
                    if (!isCurrent()) return@withWindows unavailable("EDITOR_REFRESH_SCOPE", ReadRejection.STALE)
                    if (!valid()) return@withWindows reject(EditorOutcome.Reason.TARGET_LOST)
                    ancestorFailure()?.let { return@withWindows it }
                    if (!budget.timeAvailable()) return@withWindows unavailable("EDITOR_REFRESH")
                    if (!isCurrent()) return@withWindows unavailable("EDITOR_REFRESH_SCOPE", ReadRejection.STALE)
                    val actual = editorActualText(
                        node.isShowingHintText,
                        if (node.isShowingHintText) null else node.text
                    ) ?: return@withWindows reject(EditorOutcome.Reason.UNAVAILABLE)
                    return@withWindows when (operation) {
                        EditorOperation.Read -> guard.execute {
                            if (isCurrent()) EditorOutcome.Text(actual)
                            else unavailable("EDITOR_DISPATCH_SCOPE", ReadRejection.STALE)
                        }
                        is EditorOperation.Replace -> if (actual != operation.expected) {
                            reject(EditorOutcome.Reason.CONTENT_CONFLICT)
                        } else {
                            val arguments = Bundle().apply {
                                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, operation.replacement)
                            }
                            guard.execute {
                                if (!isCurrent()) unavailable("EDITOR_DISPATCH_SCOPE", ReadRejection.STALE)
                                else try {
                                    if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
                                        EditorOutcome.Accepted else EditorOutcome.Unknown
                                } catch (_: RuntimeException) {
                                    EditorOutcome.Unknown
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
}
