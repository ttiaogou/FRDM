package com.freedom.business.nearbybrowse

import com.freedom.runtime.api.OperationLease
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeBusiness

fun createNearbyBrowseBusiness(): RuntimeBusiness = NearbyBrowseBusiness()

/** NB-01 establishes real root admission; subsequent stages supply the owned work. */
internal class NearbyBrowseBusiness : RuntimeBusiness {
    override val id = "nearby-browse"
    override val needsPageText = true

    override fun admissionRejection(page: PageSnapshot): String? =
        if (NearbyPage.matches(page)) null else "NEARBY_HOME_UNCONFIRMED"

    // This staged module performs no UI writes until its actual workflow is implemented.
    // The existing runtime retains ownership and handles observation and cross-page handoff.
    override fun execute(lease: OperationLease): Long? = null
}
