package com.freedom.business.nearbybrowse

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.runtime.api.OperationLease
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.PublicRuntime
import com.freedom.runtime.api.RuntimeActionReceipt
import com.freedom.runtime.api.RuntimeBusiness
import com.freedom.transactions.navigation.ComponentReturn
import com.freedom.transactions.navigation.createComponentReturn

fun createNearbyBrowseBusiness(runtime: PublicRuntime): RuntimeBusiness = NearbyBrowseBusiness(runtime)

/** Nearby owns the list and delegates component closure to the existing navigation transaction. */
internal class NearbyBrowseBusiness(private val runtime: PublicRuntime) : RuntimeBusiness {
    override val id = "nearby-browse"
    override val needsPageText = true

    private var owner: OperationLease? = null
    @Volatile private var closing: ComponentReturn? = null

    override fun admissionRejection(page: PageSnapshot): String? =
        if (NearbyPage.matches(page)) null else "NEARBY_HOME_UNCONFIRMED"

    override fun onActionResult(receipt: RuntimeActionReceipt) {
        closing?.onActionResult(receipt)
    }

    override fun execute(lease: OperationLease): Long? {
        if (lease.businessId != id || !runtime.isCurrent(lease) || Thread.currentThread().isInterrupted) return null
        if (owner !== lease) {
            owner = lease
            closing = null
        }
        val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value ?: return null
        if (!runtime.isPageCurrent(lease, page) || !NearbyPage.matches(page)) return null
        if (closing == null && NearbyPage.advertisement(page) == null) return null
        val transaction = closing ?: createComponentReturn(runtime).also { closing = it }
        val result = transaction.returnTo(
            lease,
            sourceMatches = { NearbyPage.matches(it) && NearbyPage.advertisement(it) != null },
            destination = { NearbyPage.matches(it) && NearbyPage.advertisement(it) == null },
            control = { NearbyPage.advertisement(it)?.close }
        )
        if (result != null) closing = null
        // NB-03 consumes the fresh list only after this closure.
        return null
    }
}
