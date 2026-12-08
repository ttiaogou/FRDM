package com.freedom.runtime.control

import android.os.SystemClock
import com.freedom.accessibility.api.*
import com.freedom.gesture.api.*
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.runtime.api.*
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Public runtime ownership only. It does not identify or implement any business. */
class PublicRuntimeImpl(
    private val accessibility: AccessibilityClient,
    private val gestures: GestureApi? = null,
    private val dispatchGuard: GestureDispatchGuard = GestureDispatchGuard { it() }
) : PublicRuntime {
    private val lock = Any()
    private val businesses = LinkedHashMap<String, RuntimeBusiness>()
    private val observers = CopyOnWriteArrayList<PageObserver>()
    private var generation = 0L
    private var running = false
    private var page: PageSnapshot? = null
    private var lease: OperationLease? = null
    private var subscription: AutoCloseable? = null

    override fun start(): RuntimeGeneration = synchronized(lock) {
        if (!running) {
            running = true
            generation++
            page = null
            lease = null
            subscribeLocked()
        }
        RuntimeGeneration(generation)
    }

    override fun stop() = synchronized(lock) {
        running = false
        generation++
        page = null
        lease = null
        subscription?.close(); subscription = null
    }

    override fun isRunning() = synchronized(lock) { running }

    override fun register(business: RuntimeBusiness): Boolean = synchronized(lock) {
        if (business.id.isBlank() || businesses.containsKey(business.id)) false
        else { businesses[business.id] = business; true }
    }

    override fun unregister(id: String): Boolean = synchronized(lock) {
        val removed = businesses.remove(id) != null
        if (lease?.businessId == id) lease = null
        removed
    }

    override fun subscribe(observer: PageObserver): AutoCloseable {
        observers += observer
        return AutoCloseable { observers.remove(observer) }
    }

    override fun refreshPage(): AccessibilityReadResult<PageSnapshot> {
        val expected = synchronized(lock) {
            if (!running) return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            RuntimeGeneration(generation)
        }
        val window = when (val result = accessibility.activeWindow()) {
            is AccessibilityReadResult.Success -> result.value
            is AccessibilityReadResult.Partial -> return AccessibilityReadResult.Partial(
                value = currentPage(expected, result.value), reason = result.reason)
            is AccessibilityReadResult.Rejected -> return result
        }
        val next = synchronized(lock) {
            if (!running || generation != expected.value) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
            PageSnapshot((page?.version ?: 0) + 1, expected, accessibility.status().connectionGeneration,
                accessibility.status().configurationGeneration, window, SystemClock.uptimeMillis()).also { page = it }
        }
        observers.forEach { observer -> runCatching { observer.onPage(next) } }
        businesses.values.forEach { business -> runCatching { business.onPage(next) } }
        return AccessibilityReadResult.Success(next)
    }

    override fun requestAdmission(id: String): Admission = synchronized(lock) {
        if (!running) return Admission.Rejected(Admission.Reason.NOT_RUNNING)
        val currentPage = page ?: return Admission.Rejected(Admission.Reason.NO_PAGE)
        if (lease != null) return Admission.Rejected(Admission.Reason.CONFLICT)
        val business = businesses[id] ?: return Admission.Rejected(Admission.Reason.BUSINESS_REJECTED)
        if (!runCatching { business.canAdmit(currentPage) }.getOrDefault(false))
            return Admission.Rejected(Admission.Reason.BUSINESS_REJECTED)
        val next = OperationLease(id, RuntimeGeneration(generation), UUID.randomUUID().toString())
        lease = next
        Admission.Granted(next)
    }

    override fun authorizeChild(lease: OperationLease, owner: String): ChildAuthorization? = synchronized(lock) {
        if (this.lease == lease && running && owner.isNotBlank()) ChildAuthorization(lease.token, owner, lease.generation) else null
    }

    override fun release(lease: OperationLease) = synchronized(lock) { if (this.lease == lease) this.lease = null }

    override fun submitAction(lease: OperationLease, pageVersion: Long, request: GestureIntentRequest): ActionResult {
        synchronized(lock) {
            if (!running) return ActionResult.Rejected(ActionResult.Reason.NOT_RUNNING)
            if (this.lease != lease) return ActionResult.Rejected(ActionResult.Reason.INVALID_LEASE)
            if (page?.version != pageVersion || lease.generation.value != generation)
                return ActionResult.Rejected(ActionResult.Reason.STALE_PAGE)
            val api = gestures ?: return ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
            val accepted = dispatchGuard.dispatchIfAllowed { api.submit(request) { onActionResult(it) } }
            return if (accepted) ActionResult.Submitted(request.id) else ActionResult.Rejected(ActionResult.Reason.NOT_CURRENT_OWNER)
        }
    }

    override fun onActionResult(result: GestureResult) = Unit

    override fun close() { stop(); gestures?.close() }

    private fun subscribeLocked() {
        subscription?.close()
        subscription = when (val result = accessibility.subscribe(object : AccessibilityObserver {
            override fun onEvent(event: NormalizedAccessibilityEvent) { if (isRunning()) refreshPage() }
        })) {
            is AccessibilityReadResult.Success -> result.value
            else -> null
        }
    }

    private fun currentPage(generation: RuntimeGeneration, window: WindowSnapshot): PageSnapshot = synchronized(lock) {
        page ?: PageSnapshot(0, generation, accessibility.status().connectionGeneration,
            accessibility.status().configurationGeneration, window, SystemClock.uptimeMillis())
    }
}
