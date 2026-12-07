package com.freedom.adapters.social.momo.receivedgreetings

import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListRow
import com.freedom.adapters.social.momo.shared.profile.MomoIdentityTapTarget
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.query.NodeTreeIndex

internal object MomoReceivedGreetingsRowNavigationDiagnostics {
    /** Contains geometry and node-path evidence only; no display name, greeting text or platform ID. */
    fun describe(
        tree: AccessibilityTreeSnapshot,
        row: MomoSayHiListRow,
        target: MomoIdentityTapTarget,
        reason: String,
        formatter: (ScreenRect) -> String
    ): String {
        val index = NodeTreeIndex(tree)
        val rowNode = index.nodeAt(NodePath(row.rowPath))
        val targetNode = index.nodeAt(target.path)
        val localTargetId = targetNode?.viewId.orEmpty().substringAfterLast('/')
        val ageMs = (System.currentTimeMillis() - tree.capturedAtEpochMs).coerceAtLeast(0L)
        return "rowPath=${row.rowPath};namePath=${row.namePath?.childIndices};" +
            "targetPath=${target.path.childIndices};windowId=${tree.window.windowId};" +
            "windowGeneration=${tree.window.generation};activity=${tree.window.activityClass};" +
            "snapshotAgeMs=$ageMs;capturedAtEpochMs=${tree.capturedAtEpochMs};truncated=${tree.truncated};" +
            "rowBounds=${formatter(row.bounds)};rowNodeBounds=${rowNode?.bounds?.let(formatter) ?: "MISSING"};" +
            "targetBounds=${formatter(target.targetBounds)};preferredBounds=${formatter(target.preferredBounds)};" +
            "excludedBounds=${target.excludedBounds.joinToString(",") { formatter(it) }};" +
            "targetNodeId=$localTargetId;targetNodeBounds=${targetNode?.bounds?.let(formatter) ?: "MISSING"};" +
            "targetVisible=${targetNode?.visible};targetEnabled=${targetNode?.enabled};" +
            "targetClickable=${targetNode?.clickable};reasonCode=$reason"
    }

}
