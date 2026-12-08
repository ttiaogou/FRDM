package com.freedom.runtime.control

import com.freedom.accessibility.api.*
import com.freedom.gesture.api.*
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.runtime.api.*
import java.util.UUID
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One runtime page supply, independent of business identity. */
class PublicRuntimeImpl(
    private val accessibility: AccessibilityClient,
    private val gestures: GestureApi? = null,
    private val dispatchGuard: GestureDispatchGuard = GestureDispatchGuard { false }
) : PublicRuntime {
    private val lock = Any()
    private val businesses = LinkedHashMap<String, RuntimeBusiness>()
    private val observers = LinkedHashSet<PageObserver>()
    private val worker = ScheduledThreadPoolExecutor(1).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private val capturing = AtomicBoolean()
    private var generation = 0L
    private var running = false
    private var closed = false
    private var page: PageSnapshot? = null
    private var version = 0L
    private var evidenceEpoch = 0L
    private var platform: AccessibilityStatus? = null
    // The root lease and this stack are one operation slot; only the leaf may act.
    private var lease: OperationLease? = null
    private data class ChildFrame(
        val authorization: ChildAuthorization,
        val transaction: RuntimeTransaction,
        val onResult: (ChildAuthorization, ChildResult) -> Unit
    )
    private val children = ArrayList<ChildFrame>()
    private var returning: ChildFrame? = null
    private val admissionEvaluating = AtomicBoolean()
    // One unresolved action blocks handoff; the physical queue remains owned by gesture.
    private class PendingAction(val authorization: OperationAuthorization, val id: String)
    private var pendingAction: PendingAction? = null
    private var subscription: AutoCloseable? = null
    private var subscriptionEpoch = 0L
    private var pending: ScheduledFuture<*>? = null
    private var scheduleEpoch = 0L
    private var retry = 0
    private var lastUnavailable: ReadRejection? = null
    private val retryDelays = longArrayOf(500, 1000, 2000, 5000, 10000, 30000)

    override fun start(): RuntimeGeneration = synchronized(lock) {
        check(!closed) { "Runtime is closed" }
        if (!running) {
            running = true
            generation++
            invalidateLocked()
            clearOwnershipLocked()
            platform = null
            retry = 0
            lastUnavailable = null
            scheduleLocked(0)
        }
        RuntimeGeneration(generation)
    }

    override fun stop() = synchronized(lock) {
        running = false
        generation++
        invalidateLocked()
        clearOwnershipLocked()
        platform = null
        scheduleEpoch++
        pending?.cancel(false)
        pending = null
        unsubscribeLocked()
    }

    override fun isRunning() = synchronized(lock) { running }

    override fun register(business: RuntimeBusiness): Boolean = synchronized(lock) {
        if (closed || business.id.isBlank() || businesses.containsKey(business.id) || businesses.size >= 32) false
        else {
            businesses[business.id] = business
            invalidateLocked()
            scheduleLocked(0)
            true
        }
    }

    override fun unregister(id: String): Boolean = synchronized(lock) {
        val removed = businesses.remove(id) != null
        if (lease?.businessId == id) clearOwnershipLocked()
        if (removed) {
            invalidateLocked()
            scheduleLocked(0)
        }
        removed
    }

    override fun subscribe(observer: PageObserver): AutoCloseable = synchronized(lock) {
        check(!closed && (observer in observers || observers.size < 32)) { "Page observer unavailable" }
        observers += observer
        invalidateLocked()
        scheduleLocked(0)
        AutoCloseable { synchronized(lock) { observers.remove(observer) } }
    }

    private fun clearOwnershipLocked() {
        lease = null
        children.clear()
        returning = null
        // Do not pretend an already submitted physical action has settled.
    }

    private fun currentAuthorizationLocked(): OperationAuthorization? =
        if (returning != null) null else children.lastOrNull()?.authorization ?: lease

    private fun invalidateLocked() {
        evidenceEpoch++
        page = null
    }

    private fun unsubscribeLocked() {
        subscriptionEpoch++
        subscription?.close()
        subscription = null
    }

    private fun currentRun(expected: RuntimeGeneration) = running && generation == expected.value

    private fun AccessibilityStatus.rejection(): ReadRejection? = when {
        authorization == AccessibilityAuthorization.UNKNOWN -> ReadRejection.AUTHORIZATION_UNKNOWN
        authorization != AccessibilityAuthorization.GRANTED -> ReadRejection.NOT_AUTHORIZED
        !bound -> ReadRejection.DISCONNECTED
        !initialized -> ReadRejection.INITIALIZING
        target == null -> ReadRejection.NOT_CONFIGURED
        !configurationApplied -> ReadRejection.CONFIGURATION_PENDING
        else -> null
    }

    private fun AccessibilityStatus.scope() = copy(windowRevision = 0L)

    /** Platform scope changes revoke old evidence/lease, ordinary page changes do not. */
    private fun reconcileLocked(now: AccessibilityStatus) {
        val previous = platform
        if (previous?.scope() != now.scope() || now.rejection() != null) {
            if (previous != now || subscription != null || lease != null) {
                invalidateLocked()
                clearOwnershipLocked()
                unsubscribeLocked()
            }
        } else if (previous.windowRevision != now.windowRevision) {
            invalidateLocked()
        }
        platform = now
    }

    /** At most one scheduled recheck; bursts cannot accumulate a queue of tree reads. */
    private fun scheduleLocked(delay: Long) {
        if (!running || closed) return
        if (pending?.let { !it.isDone && it.getDelay(TimeUnit.MILLISECONDS) <= delay } == true) return
        pending?.cancel(false)
        val ticket = ++scheduleEpoch
        pending = worker.schedule({
            val expected = synchronized(lock) {
                if (!running || ticket != scheduleEpoch) null
                else { pending = null; RuntimeGeneration(generation) }
            }
            expected?.let(::tick)
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun tick(expected: RuntimeGeneration) {
        val reason = try {
            val now = accessibility.status()
            synchronized(lock) {
                if (!currentRun(expected)) return
                reconcileLocked(now)
            }
            val unavailable = now.rejection() ?: ensureSubscription(expected, now)
            if (unavailable != null) {
                reportUnavailable(expected, unavailable)
                unavailable
            } else if (synchronized(lock) { currentRun(expected) && page == null }) {
                when (val result = refreshPage(expected)) {
                    is AccessibilityReadResult.Success -> null
                    is AccessibilityReadResult.Partial -> result.reason
                    is AccessibilityReadResult.Rejected -> result.reason
                }
            } else null // healthy: inspect status only, never poll the entire tree
        } catch (_: RuntimeException) {
            synchronized(lock) {
                if (!currentRun(expected)) return
                invalidateLocked()
                clearOwnershipLocked()
                unsubscribeLocked()
                platform = null
            }
            reportUnavailable(expected, ReadRejection.PLATFORM_ERROR)
            ReadRejection.PLATFORM_ERROR
        }
        synchronized(lock) {
            if (!currentRun(expected)) return
            if (reason == null) {
                retry = 0
                scheduleLocked(1000)
            } else {
                val delay = retryDelays[retry]
                if (retry < retryDelays.lastIndex) retry++
                scheduleLocked(delay)
            }
        }
    }

    private fun ensureSubscription(expected: RuntimeGeneration, now: AccessibilityStatus): ReadRejection? {
        val ticket = synchronized(lock) {
            if (!currentRun(expected) || platform?.scope() != now.scope()) return ReadRejection.STALE
            if (subscription != null) return null
            ++subscriptionEpoch
        }
        val result = accessibility.subscribe(object : AccessibilityObserver {
            override fun onEvent(event: NormalizedAccessibilityEvent) = synchronized(lock) {
                if (!currentRun(expected) || ticket != subscriptionEpoch ||
                    event.connectionGeneration != now.connectionGeneration ||
                    event.configurationGeneration != now.configurationGeneration) return@synchronized
                invalidateLocked()
                retry = 0
                scheduleLocked(100)
            }
        })
        return synchronized(lock) {
            when (result) {
                is AccessibilityReadResult.Success -> {
                    if (!currentRun(expected) || ticket != subscriptionEpoch || platform?.scope() != now.scope()) {
                        result.value.close()
                        ReadRejection.STALE
                    } else {
                        subscription = result.value
                        null
                    }
                }
                is AccessibilityReadResult.Partial -> { result.value.close(); result.reason }
                is AccessibilityReadResult.Rejected -> result.reason
            }
        }
    }

    override fun refreshPage(): AccessibilityReadResult<PageSnapshot> {
        val expected = synchronized(lock) {
            if (!running) return AccessibilityReadResult.Rejected(ReadRejection.DISCONNECTED)
            RuntimeGeneration(generation)
        }
        return refreshPage(expected)
    }

    private fun refreshPage(expected: RuntimeGeneration): AccessibilityReadResult<PageSnapshot> {
        if (!capturing.compareAndSet(false, true)) return AccessibilityReadResult.Rejected(ReadRejection.BUSY)
        try {
            val before = accessibility.status()
            val capture = synchronized(lock) {
                if (!currentRun(expected)) return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                reconcileLocked(before)
                invalidateLocked()
                Triple(evidenceEpoch, recipientsLocked().any { it.needsPageText }, subscription != null)
            }
            fun reject(reason: ReadRejection): AccessibilityReadResult.Rejected {
                reportUnavailable(expected, reason, capture.first)
                return AccessibilityReadResult.Rejected(reason)
            }
            before.rejection()?.let { return reject(it) }
            if (!capture.third) return reject(ReadRejection.BUSY)
            val window = when (val read = accessibility.activeWindow()) {
                is AccessibilityReadResult.Success -> read.value
                is AccessibilityReadResult.Partial -> return reject(read.reason)
                is AccessibilityReadResult.Rejected -> return reject(read.reason)
            }
            if (window.packageName != before.target?.packageName || !window.isActive)
                return reject(ReadRejection.NOT_TARGET)
            val nodeRead = accessibility.nodeSnapshot(window.windowId, capture.second)
            val nodes = when (nodeRead) {
                is AccessibilityReadResult.Success -> nodeRead.value
                is AccessibilityReadResult.Partial -> nodeRead.value
                is AccessibilityReadResult.Rejected -> return reject(nodeRead.reason)
            }
            val partial = (nodeRead as? AccessibilityReadResult.Partial)?.reason
                ?: ReadRejection.BUDGET_EXCEEDED.takeIf { nodes.truncated }
            val afterWindow = accessibility.activeWindow()
            val after = accessibility.status()
            if (after != before || afterWindow !is AccessibilityReadResult.Success || afterWindow.value != window) {
                synchronized(lock) { if (currentRun(expected)) reconcileLocked(after) }
                return reject(ReadRejection.STALE)
            }
            val next = synchronized(lock) {
                if (!currentRun(expected) || evidenceEpoch != capture.first || platform != before)
                    return AccessibilityReadResult.Rejected(ReadRejection.STALE)
                PageSnapshot(++version, expected, before.connectionGeneration, before.configurationGeneration,
                    window, System.nanoTime() / 1_000_000L, nodes, before.windowRevision, partial).also {
                    if (partial == null) {
                        page = it
                        lastUnavailable = null
                    }
                }
            }
            if (partial != null) {
                reportUnavailable(expected, partial, capture.first)
                return AccessibilityReadResult.Partial(next, partial)
            }
            publish(next)
            return AccessibilityReadResult.Success(next)
        } catch (_: RuntimeException) {
            // Only this capture owns the read slot. Never clear a replacement run's evidence.
            reportUnavailable(expected, ReadRejection.PLATFORM_ERROR)
            return AccessibilityReadResult.Rejected(ReadRejection.PLATFORM_ERROR)
        } finally {
            capturing.set(false)
        }
    }

    private fun recipientsLocked(): List<RuntimeTransaction> = when {
        returning != null -> emptyList()
        children.isNotEmpty() -> listOf(children.last().transaction)
        lease != null -> listOfNotNull(businesses[lease!!.businessId])
        else -> businesses.values.toList()
    }

    private fun isRecipientLocked(transaction: RuntimeTransaction): Boolean =
        recipientsLocked().any { it === transaction }

    private fun publish(next: PageSnapshot) {
        val recipients = synchronized(lock) { observers.toList() to recipientsLocked() }
        recipients.first.forEach { observer ->
            if (synchronized(lock) { page === next && observer in observers })
                runCatching { observer.onPage(next) }
        }
        recipients.second.forEach { business ->
            if (synchronized(lock) { page === next && isRecipientLocked(business) })
                runCatching { business.onPage(next) }
        }
    }

    private fun reportUnavailable(expected: RuntimeGeneration, reason: ReadRejection, epoch: Long? = null) {
        val recipients = synchronized(lock) {
            if (!currentRun(expected) || (epoch != null && evidenceEpoch != epoch)) return
            page = null
            if (lastUnavailable == reason) return
            lastUnavailable = reason
            observers.toList() to recipientsLocked()
        }
        recipients.first.forEach { observer ->
            if (synchronized(lock) { currentRun(expected) && page == null && observer in observers })
                runCatching { observer.onUnavailable(reason) }
        }
        recipients.second.forEach { business ->
            if (synchronized(lock) { currentRun(expected) && page == null && isRecipientLocked(business) })
                runCatching { business.onPageUnavailable(reason) }
        }
    }

    /** Evaluate every registered main business against the same evidence. No first-wins priority. */
    override fun requestAdmission(id: String): Admission {
        if (!admissionEvaluating.compareAndSet(false, true))
            return Admission.Rejected(Admission.Reason.CONFLICT)
        try {
            val now = accessibility.status()
            val (currentPage, candidates) = synchronized(lock) {
                if (!running) return Admission.Rejected(Admission.Reason.NOT_RUNNING)
                reconcileLocked(now)
                val currentPage = page ?: run { scheduleLocked(0); return Admission.Rejected(Admission.Reason.NO_PAGE) }
                if (lease != null || pendingAction != null) return Admission.Rejected(Admission.Reason.CONFLICT)
                if (businesses[id] == null) return Admission.Rejected(Admission.Reason.BUSINESS_REJECTED)
                currentPage to businesses.values.toList()
            }
            // User business code never runs under the authority lock.
            val matching = try { candidates.filter { it.canAdmit(currentPage) } }
                catch (_: Exception) { return Admission.Rejected(Admission.Reason.BUSINESS_REJECTED) }
            val fresh = accessibility.status()
            return synchronized(lock) {
                if (!currentRun(currentPage.generation)) return Admission.Rejected(Admission.Reason.STALE)
                reconcileLocked(fresh)
                if (page !== currentPage || candidates.size != businesses.size ||
                    candidates.any { businesses[it.id] !== it }) {
                    scheduleLocked(0)
                    return Admission.Rejected(Admission.Reason.STALE)
                }
                if (lease != null || pendingAction != null || matching.size > 1)
                    return Admission.Rejected(Admission.Reason.CONFLICT)
                if (matching.singleOrNull()?.id != id)
                    return Admission.Rejected(Admission.Reason.BUSINESS_REJECTED)
                val next = OperationLease(id, currentPage.generation, UUID.randomUUID().toString())
                lease = next
                Admission.Granted(next)
            }
        } finally { admissionEvaluating.set(false) }
    }

    override fun isCurrent(authorization: OperationAuthorization): Boolean {
        val now = accessibility.status()
        return synchronized(lock) {
            if (!running) return false
            reconcileLocked(now)
            currentAuthorizationLocked() === authorization
        }
    }

    override fun authorizeChild(parent: OperationAuthorization, pageVersion: Long,
                                child: RuntimeTransaction,
                                onResult: (ChildAuthorization, ChildResult) -> Unit): ChildAuthorization? {
        val now = accessibility.status()
        return synchronized(lock) {
            if (!running) return null
            reconcileLocked(now)
            if (currentAuthorizationLocked() !== parent || pendingAction != null ||
                page?.version != pageVersion || child is RuntimeBusiness ||
                child.id.isBlank() || child.id == parent.businessId ||
                children.any { it.transaction === child || it.transaction.id == child.id } ||
                children.size >= 32) return null
            val authorization = ChildAuthorization(parent.token, child.id, parent.generation,
                parent.businessId, UUID.randomUUID().toString())
            children.add(ChildFrame(authorization, child, onResult))
            invalidateLocked()
            lastUnavailable = null
            scheduleLocked(0)
            authorization
        }
    }

    override fun completeChild(child: ChildAuthorization, pageVersion: Long, result: ChildResult): Boolean {
        val now = accessibility.status()
        val frame = synchronized(lock) {
            if (!running) return false
            reconcileLocked(now)
            if (currentAuthorizationLocked() !== child || pendingAction != null ||
                (result.returnedToParent && page?.version != pageVersion)) return false
            children.last().also { returning = it }
        }
        // No execution is allowed during result consumption. Callback failure is explicit:
        // the child remains the owner, and the parent is not prematurely resumed.
        val consumed = runCatching { frame.onResult(child, result) }.isSuccess
        val fresh = accessibility.status()
        return synchronized(lock) {
            if (!running || generation != child.generation.value) return false
            reconcileLocked(fresh)
            if (returning !== frame || children.lastOrNull() !== frame) return false
            returning = null
            if (consumed) children.removeAt(children.lastIndex)
            invalidateLocked()
            lastUnavailable = null
            scheduleLocked(0)
            consumed
        }
    }

    override fun release(lease: OperationLease): Boolean {
        val now = accessibility.status()
        return synchronized(lock) {
            if (!running) return false
            reconcileLocked(now)
            if (currentAuthorizationLocked() !== lease || pendingAction != null) return false
            clearOwnershipLocked()
            invalidateLocked()
            lastUnavailable = null
            scheduleLocked(0)
            true
        }
    }

    override fun submitAction(authorization: OperationAuthorization, pageVersion: Long,
                              request: GestureIntentRequest): ActionResult {
        val now = accessibility.status()
        val (api, reservation) = synchronized(lock) {
            if (!running) return ActionResult.Rejected(ActionResult.Reason.NOT_RUNNING)
            reconcileLocked(now)
            if (lease == null || lease?.businessId != authorization.businessId ||
                authorization.generation.value != generation)
                return ActionResult.Rejected(ActionResult.Reason.INVALID_LEASE)
            if (currentAuthorizationLocked() !== authorization)
                return ActionResult.Rejected(ActionResult.Reason.NOT_CURRENT_OWNER)
            if (pendingAction != null) return ActionResult.Rejected(ActionResult.Reason.ACTION_PENDING)
            if (page?.version != pageVersion) {
                scheduleLocked(0)
                return ActionResult.Rejected(ActionResult.Reason.STALE_PAGE)
            }
            val api = gestures ?: return ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
            val reservation = PendingAction(authorization, request.id)
            pendingAction = reservation
            api to reservation
        }
        // Never hold the runtime lock while entering the physical engine. R3 will bind the
        // exact request to the final platform guard; an unconnected runtime defaults to denial.
        val accepted = try {
            dispatchGuard.dispatchIfAllowed {
                api.submit(request) { result ->
                    synchronized(lock) {
                        if (pendingAction === reservation && result.id == reservation.id) {
                            if (result.status != GestureStatus.UNKNOWN) pendingAction = null
                            if (running && currentAuthorizationLocked() === reservation.authorization) {
                                invalidateLocked()
                                scheduleLocked(0)
                            }
                        }
                    }
                    onActionResult(result)
                }
            }
        } catch (_: RuntimeException) {
            // Cannot prove that the platform did not accept; keep the unresolved barrier.
            return ActionResult.Rejected(ActionResult.Reason.ACTION_PENDING)
        }
        if (!accepted) synchronized(lock) { if (pendingAction === reservation) pendingAction = null }
        return if (accepted) ActionResult.Submitted(request.id) else ActionResult.Rejected(ActionResult.Reason.NOT_AVAILABLE)
    }

    // Actual receipt delivery and dispatch authorization are explicitly reserved for R3.
    override fun onActionResult(result: GestureResult) = Unit

    override fun close() {
        synchronized(lock) {
            if (closed) return
            stop()
            closed = true
            observers.clear()
            businesses.clear()
            worker.shutdownNow()
        }
        gestures?.close()
    }
}
