package com.freedom.runtime.api

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.NormalizedAccessibilityEvent
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.gesture.api.GestureResult
import com.freedom.core.accessibility.gesture.GestureIntentRequest

data class RuntimeGeneration(val value: Long) { init { require(value > 0) } }

data class PageSnapshot(
    val version: Long,
    val generation: RuntimeGeneration,
    val connectionGeneration: Long,
    val configurationGeneration: Long,
    val window: WindowSnapshot,
    val capturedAtMillis: Long
)

fun interface PageObserver { fun onPage(snapshot: PageSnapshot) }

interface RuntimeBusiness {
    val id: String
    fun canAdmit(page: PageSnapshot): Boolean
    fun onPage(snapshot: PageSnapshot)
}

sealed interface Admission {
    data class Granted(val lease: OperationLease) : Admission
    data class Rejected(val reason: Reason) : Admission
    enum class Reason { NOT_RUNNING, NO_PAGE, CONFLICT, BUSINESS_REJECTED, STALE }
}

data class OperationLease internal constructor(
    val businessId: String,
    val generation: RuntimeGeneration,
    val token: String
)

data class ChildAuthorization internal constructor(
    val parentToken: String,
    val owner: String,
    val generation: RuntimeGeneration
)

sealed interface ActionResult {
    data class Submitted(val actionId: String) : ActionResult
    data class Rejected(val reason: Reason) : ActionResult
    enum class Reason { NOT_RUNNING, INVALID_LEASE, STALE_PAGE, NOT_CURRENT_OWNER, NOT_AVAILABLE }
}

data class RuntimeEvent(
    val generation: RuntimeGeneration,
    val page: PageSnapshot?,
    val source: NormalizedAccessibilityEvent? = null
)

interface PublicRuntime : AutoCloseable {
    fun start(): RuntimeGeneration
    fun stop()
    fun isRunning(): Boolean
    fun register(business: RuntimeBusiness): Boolean
    fun unregister(id: String): Boolean
    fun subscribe(observer: PageObserver): AutoCloseable
    fun refreshPage(): AccessibilityReadResult<PageSnapshot>
    fun requestAdmission(id: String): Admission
    fun authorizeChild(lease: OperationLease, owner: String): ChildAuthorization?
    fun release(lease: OperationLease)
    fun submitAction(lease: OperationLease, pageVersion: Long, request: GestureIntentRequest): ActionResult
    fun onActionResult(result: GestureResult)
    override fun close()
}
