package com.freedom.features.nearbybrowse

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef

const val NEARBY_BROWSE_TASK = "NEARBY_BROWSE"

sealed interface NearbyPage {
    data class ListPage(val viewport: ScreenRect, val userTargets: List<ScreenRect>) : NearbyPage
    data class Profile(val count: Int?, val tab: ScreenRect?, val selected: Boolean) : NearbyPage
    data class Dynamic(val viewport: ScreenRect, val atBottom: Boolean) : NearbyPage
}

data class NearbyObservation(val window: WindowRef, val page: NearbyPage)

fun interface NearbyBrowsePort {
    /** Null denotes an incomplete, conflicting, stale or unavailable observation. */
    fun observe(): NearbyObservation?
}

class NearbyBrowseRuntime(private val port: NearbyBrowsePort) {
    private var run: Long? = null
    private var observed: NearbyObservation? = null

    fun start(generation: Long) {
        if (run == generation) return
        observed = null
        run = generation
    }

    fun observe(generation: Long) {
        if (run != generation) return
        val snapshot = port.observe()
        if (run == generation) observed = snapshot
    }

    fun stop() {
        run = null
        observed = null
    }

    fun diagnostics(): String = when (observed?.page) {
        is NearbyPage.ListPage -> "NEARBY_LIST"
        is NearbyPage.Profile -> "NEARBY_PROFILE"
        is NearbyPage.Dynamic -> "NEARBY_DYNAMIC"
        null -> "NEARBY_OBSERVATION_PENDING"
    }
}
