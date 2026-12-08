package com.freedom.gesture.api

import android.accessibilityservice.AccessibilityService
import android.view.Surface
import android.view.WindowManager
import com.freedom.adapters.accessibility.android.AndroidGestureDispatcher
import com.freedom.adapters.accessibility.android.AndroidGestureVisualizer
import com.freedom.application.gesture.*
import com.freedom.core.accessibility.api.DisplayMetricsSnapshot
import com.freedom.core.accessibility.gesture.*
import java.util.WeakHashMap

/** Bind once to a connected service. The owner supplies current execution authorization. */
object AndroidGestureSystem {
    private val bound = WeakHashMap<AccessibilityService, Boolean>()

    @Suppress("DEPRECATION")
    fun displaySnapshot(service: AccessibilityService): GestureCoordinateContext {
        val manager = service.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
        val display = manager.defaultDisplay
        val metrics = android.util.DisplayMetrics()
        display.getRealMetrics(metrics)
        val rotation = when (display.rotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> error("unknown display rotation")
        }
        return GestureCoordinateContext(
            display.displayId, metrics.widthPixels, metrics.heightPixels,
            metrics.density, rotation
        )
    }

    /** No autonomous operation; only submit() can initiate a gesture. */
    @Synchronized
    fun create(
        service: AccessibilityService,
        guard: GestureRequestGuard,
        settings: GestureDynamicsSettings = GestureDynamicsSettings(),
        curveSettings: CurvedSwipePolicySettings = CurvedSwipePolicySettings(
            curveOffsetRatio = 0.012f, microPerturbationFrequencyHz = 10f
        )
    ): GestureApi {
        check(!bound.containsKey(service)) { "one gesture engine per service lifetime" }
        val provider = object : GesturePolicySettingsProvider {
            override fun loadCurvedSwipeSettings() = curveSettings

            override fun loadDynamicsSettings() = settings
        }
        val engine = GestureEngine(
            metrics = {
                displaySnapshot(service).let {
                    DisplayMetricsSnapshot(it.widthPixels, it.heightPixels, it.density, it.displayId, it.rotationDegrees)
                }
            },
            platform = AndroidGestureDispatcher(service),
            visualizer = AndroidGestureVisualizer(service),
            authorization = guard,
            settings = provider
        )
        bound[service] = true
        return object : GestureApi by engine {
            private var closed = false

            override fun coordinates(): GestureCoordinateContext? = runCatching { displaySnapshot(service) }.getOrNull()

            override fun close() {
                synchronized(AndroidGestureSystem) {
                    if (!closed) {
                        closed = true
                        engine.close()
                        bound.remove(service)
                    }
                }
            }
        }
    }
}
