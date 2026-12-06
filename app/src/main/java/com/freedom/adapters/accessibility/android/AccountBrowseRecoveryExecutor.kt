package com.freedom.adapters.accessibility.android

import com.freedom.features.accountbrowse.ports.BrowsePageEvidence

/** Stateless recovery identity policy. It never owns retry counters or Feature session state. */
internal class AccountBrowseRecoveryExecutor {
    fun isRetainedObstructionEvidence(page: BrowsePageEvidence): Boolean =
        page.obstructionEvidence != null

    fun isConfirmedDetailPage(page: BrowsePageEvidence): Boolean =
        page.pageKind.isDynamicContent &&
            page.confidence >= 80 && !isRetainedObstructionEvidence(page)
}
