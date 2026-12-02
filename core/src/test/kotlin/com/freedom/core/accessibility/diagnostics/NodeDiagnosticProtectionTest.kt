package com.freedom.core.accessibility.diagnostics

import com.freedom.core.accessibility.api.AccessibilityActionSnapshot
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.freedom.core.accessibility.query.NodeSelector
import com.freedom.core.accessibility.query.NodeSelectorExplainer
import com.freedom.core.accessibility.query.NodeTreeIndex

class NodeDumpFormatterTest {
    private fun snapshot() = AccessibilityTreeSnapshot(
        window = WindowRef("com.example", "ChatActivity", 4),
        nodes = listOf(
            node(emptyList(), "Root", childCount = 1),
            node(listOf(0), "TextView", viewId = "message", text = "private message")
        ),
        visitedNodeCount = 2,
        truncated = false,
        requestedMaxNodes = 2,
        walkTruncated = false
    )

    @Test
    fun jsonIsHierarchicalAndOmitsTextByDefault() {
        val artifact = NodeDumpFormatter.dump(snapshot())
        assertTrue(artifact.content.contains("\"children\""))
        assertTrue(artifact.content.contains("\"path\": \"0\""))
        assertFalse(artifact.content.contains("private message"))
        assertFalse(artifact.content.contains("\"text\""))
        assertEquals(2, artifact.exportedNodeCount)
        assertFalse(artifact.truncated)
    }

    @Test
    fun textCanBeExplicitlyIncludedAndIsMarkedInManifest() {
        val artifact = NodeDumpFormatter.dump(
            snapshot(),
            NodeDumpOptions(format = NodeDumpFormat.TEXT, includeText = true)
        )
        assertTrue(artifact.content.contains("private message"))
        assertTrue(artifact.manifestJson.contains("\"includeText\": true"))
        assertTrue(artifact.manifestJson.contains("USER_OPT_IN_UNREDACTED"))
    }

    @Test
    fun xmlUsesUiAutomatorStyleHierarchyAndEscapesValues() {
        val escapedSnapshot = snapshot().copy(
            nodes = snapshot().nodes.map { if (it.path.childIndices.isEmpty()) it else it.copy(viewId = "id<&>") }
        )
        val artifact = NodeDumpFormatter.dump(
            escapedSnapshot,
            NodeDumpOptions(format = NodeDumpFormat.XML)
        )
        assertTrue(artifact.content.contains("<hierarchy"))
        assertTrue(artifact.content.contains("<node"))
        assertTrue(artifact.content.contains("id&lt;&amp;&gt;"))
        assertTrue(artifact.content.contains("</hierarchy>"))
    }

    @Test
    fun reachingTheExactExportBudgetDoesNotReportTruncation() {
        val artifact = NodeDumpFormatter.dump(snapshot(), NodeDumpOptions(maxNodes = 2))
        assertFalse(artifact.truncated)
        assertNull(artifact.stopReason)
        assertEquals(2, artifact.exportedNodeCount)
    }

    @Test
    fun actionLabelsAreOmittedUnlessTextCaptureIsExplicitlyEnabled() {
        val withAction = snapshot().copy(
            nodes = snapshot().nodes.map { node ->
                if (node.path.childIndices.isEmpty()) node
                else node.copy(actions = listOf(AccessibilityActionSnapshot(16, "private action label")))
            }
        )
        val redacted = NodeDumpFormatter.dump(withAction)
        assertFalse(redacted.content.contains("private action label"))
        val optedIn = NodeDumpFormatter.dump(withAction, NodeDumpOptions(includeText = true))
        assertTrue(optedIn.content.contains("private action label"))
    }

    @Test
    fun exportBudgetAndDepthAreReportedSeparately() {
        val budget = NodeDumpFormatter.dump(snapshot(), NodeDumpOptions(maxNodes = 1))
        assertTrue(budget.truncated)
        assertEquals("EXPORT_NODE_BUDGET", budget.stopReason)
        val depth = NodeDumpFormatter.dump(snapshot(), NodeDumpOptions(maxDepth = 0))
        assertTrue(depth.truncated)
        assertEquals("DEPTH_BUDGET", depth.stopReason)
        assertEquals(1, depth.exportedNodeCount)
    }

    private fun node(path: List<Int>, className: String, viewId: String = "", text: String? = null, childCount: Int = 0) =
        AccessibilityNodeSnapshot(
            path = NodePath(path), className = className, viewId = viewId,
            text = text, contentDescription = null, bounds = ScreenRect(0, 0, 20, 20),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = childCount
        )
}

class NodeInspectorValidationReportBuilderTest {
    private val device = NodeInspectorDeviceContext(
        targetPackage = "com.example.target",
        androidApiLevel = 35,
        manufacturer = "Example",
        model = "Device X",
        appVersionName = "1.2.3",
        accessibilityServiceEnabled = true,
        floatingWindowPermissionGranted = true,
        displayWidthPixels = 1080,
        displayHeightPixels = 2400,
        density = 3f,
        orientation = 1
    )

    private fun node(
        packageName: String = "com.example.target",
        windowId: Int = 7,
        text: String? = null,
        bounds: ScreenRect = ScreenRect(10, 20, 110, 80)
    ) = AccessibilityNodeSnapshot(
        path = NodePath(emptyList()),
        className = "android.widget.FrameLayout",
        viewId = "com.example.target:id/root",
        text = text,
        contentDescription = null,
        bounds = bounds,
        visible = true,
        enabled = true,
        checkable = false,
        checked = false,
        clickable = false,
        longClickable = false,
        scrollable = false,
        editable = false,
        selected = false,
        focused = false,
        childCount = 0,
        packageName = packageName,
        windowId = windowId
    )

    private fun snapshot(
        windowId: Int = 7,
        packageName: String = "com.example.target",
        node: AccessibilityNodeSnapshot = node(windowId = windowId),
        capturedAt: Long = 9_900L,
        truncated: Boolean = false,
        stopReason: String? = null
    ) = AccessibilityTreeSnapshot(
        window = WindowRef(packageName, "com.example.target.MainActivity", 3L, windowId),
        nodes = listOf(node),
        visitedNodeCount = 1,
        truncated = truncated,
        requestedMaxNodes = 100,
        requestedMaxDepth = 40,
        walkTruncated = truncated,
        depthTruncated = false,
        capturedAtEpochMs = capturedAt,
        windowId = windowId,
        stopReason = stopReason
    )

    @Test
    fun emptyCaptureExplainsHowToCollectAndKeepsManualAcceptanceItems() {
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL, emptyList(), device, generatedAtEpochMs = 10_000L
        )

        assertTrue(report.contains("没有可用节点快照"))
        assertTrue(report.contains("Dialog 与 PopupWindow"))
        assertTrue(report.contains("点击、滚动和输入"))
        assertTrue(report.contains("截图/OCR"))
    }

    @Test
    fun validSamePackageWindowsAreSummarizedWithoutNodeText() {
        val snapshots = listOf(
            snapshot(windowId = 7, node = node(windowId = 7, text = "private chat text")),
            snapshot(windowId = 8, node = node(windowId = 8))
        )
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL, snapshots, device, generatedAtEpochMs = 10_000L
        )

        assertTrue(report.contains("采集到的目标窗口数：2"))
        assertTrue(report.contains("Window ID=7"))
        assertTrue(report.contains("Window ID=8"))
        assertTrue(report.contains("无障碍服务系统开关：是"))
        assertFalse(report.contains("private chat text"))
        assertFalse(report.contains("com.example.target:id/root"))
    }

    @Test
    fun rootAndNodePackageMismatchesAreReportedAsErrors() {
        val badNode = node(packageName = "com.example.other", windowId = 19)
        val badSnapshot = snapshot(
            windowId = 7,
            packageName = "com.example.other",
            node = badNode
        )
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL, listOf(badSnapshot), device, generatedAtEpochMs = 10_000L
        )

        assertTrue(report.contains("rootPackageMismatch=是"))
        assertTrue(report.contains("packageMismatch=1"))
        assertTrue(report.contains("windowMismatch=1"))
        assertTrue(report.contains("根包名与当前目标包名不一致"))
    }

    @Test
    fun truncatedAndStaleSnapshotsAreClearlyMarked() {
        val oldTruncated = snapshot(
            capturedAt = 1_000L,
            truncated = true,
            stopReason = "NODE_BUDGET"
        )
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL, listOf(oldTruncated), device, generatedAtEpochMs = 200_000L
        )

        assertTrue(report.contains("截断=是"))
        assertTrue(report.contains("stopReason=NODE_BUDGET"))
        assertTrue(report.contains("快照超过 120 秒"))
        assertTrue(report.contains("不能用其证明全树唯一性"))
    }

    @Test
    fun duplicateAndUnknownWindowIdsAreReported() {
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL,
            listOf(snapshot(windowId = 7), snapshot(windowId = 7), snapshot(windowId = -1)),
            device,
            generatedAtEpochMs = 10_000L
        )

        assertTrue(report.contains("存在重复 Window ID：7"))
        assertTrue(report.contains("Window ID 不可用的窗口数：1"))
    }

    @Test
    fun missingAccessibilityAndFloatingPermissionsAreDistinguished() {
        val restrictedDevice = device.copy(
            accessibilityServiceEnabled = false,
            floatingWindowPermissionGranted = false
        )
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL, emptyList(), restrictedDevice, generatedAtEpochMs = 10_000L
        )

        assertTrue(report.contains("[错误] Freedom 无障碍服务未在系统设置中启用"))
        assertTrue(report.contains("[警告] 普通悬浮窗权限未授予"))
        assertTrue(report.contains("无障碍覆盖层的实际显示能力仍需在设备上验证"))
    }

    @Test
    fun noVisibleBoundsAndFutureCaptureTimeAreReported() {
        val report = NodeInspectorValidationReportBuilder.build(
            NodeCaptureSource.MANUAL,
            listOf(snapshot(node = node(bounds = ScreenRect(0, 0, 0, 0)), capturedAt = 20_000L)),
            device,
            generatedAtEpochMs = 10_000L
        )

        assertTrue(report.contains("时间异常"))
        assertTrue(report.contains("系统时间"))
        assertTrue(report.contains("没有可见且非空的节点边界"))
    }
}

class NodeSelectorDiagnosticsBufferTest {
    @Test
    fun exportsBoundedCountsAndPathsWithoutRawTextSelectorValues() {
        NodeSelectorDiagnosticsBuffer.clear()
        val snapshot = AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "MainActivity", 9),
            nodes = listOf(
                node(emptyList(), "Root", childCount = 1),
                node(listOf(0), "TextView", text = "private name")
            ),
            visitedNodeCount = 2,
            truncated = false
        )
        val index = NodeTreeIndex(snapshot)
        val selector = NodeSelector(textContains = "private name")
        val result = index.findUnique(selector)
        val explanation = NodeSelectorExplainer.explain(index, selector)
        NodeSelectorDiagnosticsBuffer.record(snapshot.window, "test selector", result, explanation)
        val jsonl = NodeSelectorDiagnosticsBuffer.toJsonLines()

        assertTrue(jsonl.contains("\"matchCount\":1"))
        assertTrue(jsonl.contains("\"matchedPaths\":[\"0\"]"))
        assertTrue(jsonl.contains("[REDACTED]"))
        assertFalse(jsonl.contains("private name"))
        NodeSelectorDiagnosticsBuffer.clear()
    }


    @Test
    fun exposesHowManyOlderDiagnosticsWereEvicted() {
        NodeSelectorDiagnosticsBuffer.clear()
        val snapshot = AccessibilityTreeSnapshot(
            window = WindowRef("com.example", "MainActivity", 10),
            nodes = listOf(node(emptyList(), "Root")),
            visitedNodeCount = 1,
            truncated = false
        )
        val index = NodeTreeIndex(snapshot)
        val selector = NodeSelector(className = "Root")
        val result = index.findUnique(selector)
        val explanation = NodeSelectorExplainer.explain(index, selector)
        repeat(85) {
            NodeSelectorDiagnosticsBuffer.record(snapshot.window, "bounded selector", result, explanation)
        }

        assertEquals(5L, NodeSelectorDiagnosticsBuffer.droppedCount())
        assertEquals(80, NodeSelectorDiagnosticsBuffer.snapshot().size)
        NodeSelectorDiagnosticsBuffer.clear()
        assertEquals(0L, NodeSelectorDiagnosticsBuffer.droppedCount())
    }

    private fun node(path: List<Int>, className: String, text: String? = null, childCount: Int = 0) =
        AccessibilityNodeSnapshot(
            path = NodePath(path), className = className, viewId = "",
            text = text, contentDescription = null, bounds = ScreenRect(0, 0, 10, 10),
            visible = true, enabled = true, checkable = false, checked = false,
            clickable = false, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = childCount
        )
}
