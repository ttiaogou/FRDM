package com.freedom.adapters.social.momo.receivedgreetings.sample

import com.freedom.adapters.social.momo.shared.sample.MomoSampleRunScope
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.logging.NodeTreeCapturePriority

/** Shared archive operations used by the greeting sample recorder, without exposing the store. */
internal interface MomoReceivedGreetingsSampleStorePort {
    fun registerRunScopedRecorder(resetForNewRun: () -> Unit, sampleCount: () -> Int)
    fun <T> withActiveRun(block: (MomoSampleRunScope) -> T): T
    fun recordNodeTree(snapshot: AccessibilityTreeSnapshot, priority: NodeTreeCapturePriority): Boolean
}
