package com.freedom.adapters.social.momo

import com.freedom.core.runtime.RunMode
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.runtime.TaskLease
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit, short-lived command capability for the existing media and text-send transactions.
 * The caller must revalidate ownership and window freshness at dispatch.
 * This is not an Activity identity or a general page/lease authorization.
 */
internal class MomoAlbumGesturePermit(
    private val transactionId: String,
    private val expectedWindow: WindowRef,
    private val currentWindow: () -> WindowRef?,
    private val ownsTransaction: () -> Boolean,
    private val commandId: String = transactionId,
    /** Reacquires the exact action-specific target; no Android node survives a read. */
    private val targetStillCurrent: () -> Boolean = { false },
    /** A request-bound media step inherits the already admitted chat's operation rights. */
    val transactionChildAction: Boolean = false,
    /** Non-null only for an already admitted text-send transaction. */
    val textSendLease: TaskLease? = null
) {
    private val faultObserved = AtomicBoolean(false)

    fun matchesWindow(candidate: WindowRef?): Boolean = candidate == expectedWindow

    fun claimTextSendFault(): Boolean =
        textSendLease != null && faultObserved.compareAndSet(false, true)

    fun permitsTextSend(mode: RunMode, packageName: String, windowId: Int, activity: String,
                        chatDetailConfirmed: Boolean): Boolean =
        textSendLease != null && transactionChildAction && chatDetailConfirmed &&
            permits(mode, packageName, windowId, activity) && confirmsCurrentTarget()

    fun confirmsCurrentTarget(): Boolean = runCatching(targetStillCurrent).getOrDefault(false)

    /** No ordinary gesture or read-only readiness probe inherits this request capability. */
    fun matchesCommand(candidate: String?): Boolean =
        commandId.isNotBlank() && candidate == commandId

    fun permits(mode: RunMode, packageName: String, windowId: Int, activity: String): Boolean =
        runCatching {
            mode == RunMode.AI_REPLY && transactionId.isNotBlank() &&
                packageName == "com.immomo.momo" && expectedWindow.packageName == packageName &&
                windowId >= 0 && expectedWindow.windowId == windowId &&
                expectedWindow.activityClass == activity &&
                ownsTransaction() && currentWindow() == expectedWindow
        }.getOrDefault(false)
}
