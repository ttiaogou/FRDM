package com.freedom.adapters.social.momo.shared.sample

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.logging.NodeTreeCapturePriority

/** Shared archive operations scoped to the existing sample store and monitor. */
internal interface MomoSampleStorePort {
    fun registerRunScopedRecorder(resetForNewRun: () -> Unit, sampleCount: () -> Int)
    fun <T> withActiveRun(block: (MomoSampleRunScope) -> T): T
    fun recordNodeTree(snapshot: AccessibilityTreeSnapshot, priority: NodeTreeCapturePriority): Boolean
}
