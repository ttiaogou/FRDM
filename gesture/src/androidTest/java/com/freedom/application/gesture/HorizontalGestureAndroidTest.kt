package com.freedom.application.gesture

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import com.freedom.adapters.accessibility.android.AndroidGestureDispatcher
import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.GestureDispatchGuard
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.hypot
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Only installed in the temporary emulator test APK, never the production application. */
class PagingProbeService : AccessibilityService() {
    companion object {
        @Volatile var connected: PagingProbeService? = null
            private set
    }

    override fun onServiceConnected() {
        // Only observe the test APK's own fixture; no third-party page acquisition.
        serviceInfo = serviceInfo.apply {
            packageNames = arrayOf(packageName)
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        connected = this
        Log.i("GestureAB", "SERVICE,connected,package=$packageName,flags=${serviceInfo.flags}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    fun activeWindowPackage(): String? {
        val root = rootInActiveWindow ?: return null
        return try { root.packageName?.toString() }
        finally { root.recycle() }
    }

    fun fixtureIsForeground(packageName: String): Boolean =
        activeWindowPackage() == packageName
}

data class ProbeTouch(val action: Int, val timeMs: Long, val x: Float, val y: Float)
data class ProbePageEvent(val kind: String, val timeMs: Long, val scrollX: Int,
    val page: Int, val state: Int, val contact: Boolean)
data class ProbeTrial(val actualPage: Int, val touches: List<ProbeTouch>,
    val pageEvents: List<ProbePageEvent>, val startScrollX: Int, val releaseScrollX: Int?,
    val width: Int)

class PagingProbeActivity : Activity() {
    lateinit var pager: ViewPager
        private set
    @Volatile var focused = false
        private set
    @Volatile var resumed = false
        private set
    @Volatile var scrollState = ViewPager.SCROLL_STATE_IDLE
        private set
    private val touches = mutableListOf<ProbeTouch>()
    private var recording = false
    private val pageEvents = mutableListOf<ProbePageEvent>()
    private var contact = false
    private var startScrollX = 0
    private var releaseScrollX: Int? = null

    private fun recordPage(kind: String) {
        if (recording) pageEvents += ProbePageEvent(kind, SystemClock.uptimeMillis(),
            pager.scrollX, pager.currentItem, scrollState, contact)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 27) setTurnScreenOn(true)
        pager = ViewPager(this).apply {
            id = View.generateViewId()
            adapter = object : PagerAdapter() {
                override fun getCount() = 5
                override fun isViewFromObject(view: View, item: Any) = view === item
                override fun instantiateItem(container: ViewGroup, position: Int): Any {
                    val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE, Color.CYAN, Color.MAGENTA)
                    val page = TextView(container.context).apply {
                        text = "Probe page ${position + 1}"
                        gravity = android.view.Gravity.CENTER
                        textSize = 24f
                        setBackgroundColor(colors[position])
                    }
                    container.addView(page)
                    return page
                }
                override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
                    container.removeView(item as View)
                }
            }
            addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
                override fun onPageScrollStateChanged(state: Int) {
                    scrollState = state
                    recordPage("STATE")
                }
                override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {
                    recordPage("SCROLL")
                }
                override fun onPageSelected(position: Int) { recordPage("SELECT") }
            })
            setCurrentItem(2, false)
        }
        setContentView(pager)
    }

    override fun onResume() { super.onResume(); resumed = true }
    override fun onPause() { resumed = false; super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (recording) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) contact = true
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                releaseScrollX = pager.scrollX
                recordPage("RELEASE")
                contact = false
            }
            for (i in 0 until event.historySize) {
                touches += ProbeTouch(MotionEvent.ACTION_MOVE, event.getHistoricalEventTime(i),
                    event.getHistoricalX(i), event.getHistoricalY(i))
            }
            touches += ProbeTouch(event.actionMasked, event.eventTime, event.x, event.y)
        }
        return super.dispatchTouchEvent(event)
    }

    fun beginTrial() {
        recording = false
        pager.setCurrentItem(2, false)
        touches.clear()
        pageEvents.clear()
        contact = false
        startScrollX = pager.scrollX
        releaseScrollX = null
        recording = true
        recordPage("START")
    }

    fun endTrial(): ProbeTrial {
        recordPage("END")
        recording = false
        return ProbeTrial(pager.currentItem, touches.toList(), pageEvents.toList(),
            startScrollX, releaseScrollX, pager.width)
    }

    @Suppress("DEPRECATION")
    internal fun geometry(): Pair<DisplayMetricsSnapshot, ScreenRect> {
        val real = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(real)
        val location = IntArray(2)
        pager.getLocationOnScreen(location)
        return DisplayMetricsSnapshot(real.widthPixels, real.heightPixels, real.density,
            windowManager.defaultDisplay.displayId) to ScreenRect(
            location[0], location[1], location[0] + pager.width, location[1] + pager.height)
    }
}

@RunWith(AndroidJUnit4::class)
class HorizontalGestureAndroidTest {
    private val tag = "GestureAB"
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            .executeShellCommand(command)).bufferedReader().use { it.readText().trim() }

    private fun await(label: String, timeoutMs: Long, predicate: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (!predicate() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(30)
        assertTrue(label, predicate())
    }

    private fun awaitFixture(page: PagingProbeActivity, service: PagingProbeService, timeoutMs: Long) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        var previous: String? = null
        do {
            val active = service.activeWindowPackage()
            val state = "resumed=${page.resumed},focused=${page.focused},active=$active,expected=${page.packageName},scroll=${page.scrollState}"
            if (state != previous) {
                Log.i(tag, "FOREGROUND,$state")
                previous = state
            }
            if (page.resumed && page.focused && active == page.packageName &&
                page.scrollState == ViewPager.SCROLL_STATE_IDLE) return
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < end)
        Log.e(tag, "FOREGROUND_BLOCKED,$previous")
        Log.i(tag, "WINDOW_DIAGNOSTIC," + shell("dumpsys window").lineSequence()
            .filter { it.contains("mCurrentFocus=") || it.contains("mFocusedApp=") || it.contains("mShowingLockscreen=") }
            .joinToString(" | "))
        fail("fixture is not foreground: $previous")
    }

    private fun <T> onMain(block: () -> T): T {
        val value = AtomicReference<T>()
        instrumentation.runOnMainSync { value.set(block()) }
        return value.get()
    }

    @Test fun pairedHorizontalDispatchOnAndroid() = runProbe("AB")

    @Test fun controlledHorizontalPagingOnAndroid() = runProbe("C")

    @Test fun phasedHorizontalPagingOnAndroid() = runProbe("D")

    // Keep exactly the same three cubic contours and continuation boundaries.
    // The experimental profile controls segment-average horizontal speed, not continuous acceleration.
    private fun phasedSpecs(base: GestureSpec): List<Pair<String, GestureSpec>> {
        val commands = listOf(base.commands) + base.additionalStrokes.map { it.commands }
        val original = listOf(base.durationMs) + base.additionalStrokes.map { it.durationMs }
        assertEquals(3, commands.size)
        val dx = commands.map { segment ->
            abs((segment.last() as GesturePathCommand.CubicTo).end.x -
                (segment.first() as GesturePathCommand.MoveTo).point.x).toDouble()
        }
        require(dx.all { it > 0 })
        fun variant(total: Long, phased: Boolean): GestureSpec {
            val weights = if (phased) dx.zip(listOf(0.70, 1.40, 1.20)).map { (d, v) -> d / v }
                else original.map { it.toDouble() }
            val first = (total * weights[0] / weights.sum()).roundToLong()
            val secondEnd = (total * (weights[0] + weights[1]) / weights.sum()).roundToLong()
            val times = listOf(first, secondEnd - first, total - secondEnd)
            require(times.all { it > 0 })
            val speeds = dx.zip(times).map { (d, t) -> d * 1000 / t }
            if (phased) {
                assertTrue("Planned phase averages must accelerate then decelerate",
                    speeds[0] < speeds[1] && speeds[2] < speeds[1] && speeds[2] > speeds[0])
            }
            val result = base.copy(durationMs = times[0], additionalStrokes = listOf(
                base.additionalStrokes[0].copy(durationMs = times[1], startDelayMs = times[0]),
                base.additionalStrokes[1].copy(durationMs = times[2], startDelayMs = secondEnd)))
            assertEquals(base.trajectoryBounds(), result.trajectoryBounds())
            return result
        }
        return listOf("D01_BASE" to base, "D02_550" to variant(550, false),
            "D02_800" to variant(800, false), "D03_550" to variant(550, true),
            "D03_800" to variant(800, true))
    }

    /** Experimental inputs only. The production compiler, validator and dispatcher are unchanged. */
    private fun controlledSpecs(base: GestureSpec): List<Pair<String, GestureSpec>> {
        val original = listOf(base.durationMs) + base.additionalStrokes.map { it.durationMs }
        assertEquals(3, original.size)
        val origin = (base.commands.first() as GesturePathCommand.MoveTo).point
        fun scaled(commands: List<GesturePathCommand>, factor: Float): List<GesturePathCommand> {
            fun point(p: GesturePoint) = GesturePoint(origin.x + (p.x - origin.x) * factor, p.y)
            return commands.map { c ->
                when (c) {
                    is GesturePathCommand.MoveTo -> GesturePathCommand.MoveTo(point(c.point))
                    is GesturePathCommand.CubicTo -> GesturePathCommand.CubicTo(
                        point(c.control1), point(c.control2), point(c.end))
                    is GesturePathCommand.LineTo -> GesturePathCommand.LineTo(point(c.point))
                }
            }
        }
        fun variant(total: Long, factor: Float = 1f, terminalShare: Double? = null): GestureSpec {
            val last = terminalShare?.let { (total * it).roundToLong() }
                ?: (total.toDouble() * original[2] / original.sum()).roundToLong()
            val first = ((total - last).toDouble() * original[0] / (original[0] + original[1])).roundToLong()
            val middle = total - first - last
            require(listOf(first, middle, last).all { it > 0L })
            val result = base.copy(commands = scaled(base.commands, factor), durationMs = first,
                additionalStrokes = listOf(
                    base.additionalStrokes[0].copy(commands = scaled(base.additionalStrokes[0].commands, factor),
                        durationMs = middle, startDelayMs = first),
                    base.additionalStrokes[1].copy(commands = scaled(base.additionalStrokes[1].commands, factor),
                        durationMs = last, startDelayMs = first + middle)))
            val bounds = result.trajectoryBounds()
            val allowed = base.trajectoryBounds()
            assertTrue("Fixture experiment must stay inside original safe envelope",
                bounds.left >= allowed.left && bounds.top >= allowed.top &&
                    bounds.right <= allowed.right && bounds.bottom <= allowed.bottom)
            return result
        }
        return buildList {
            for (percent in listOf(55, 75, 90, 100)) add("C01_$percent" to variant(800, percent / 100f))
            for (ms in listOf(350L, 550L, 800L, 1100L)) add("C02_$ms" to variant(ms))
            for (percent in listOf(20, 33, 50)) add("C03_$percent" to variant(800, terminalShare = percent / 100.0))
        }
    }

    private fun runProbe(mode: String) {
        // This fixture never operates a real third-party application or a real user device.
        assertTrue("Emulator-only probe", Build.HARDWARE.contains("ranchu") ||
            Build.HARDWARE.contains("goldfish") || Build.MODEL.contains("sdk_gphone"))
        val context = instrumentation.context
        // Verify the actual installed test APK, not just the Gradle declaration.
        val installedTargetSdk = context.applicationInfo.targetSdkVersion
        Log.i(tag, "TEST_APK_SDK,package=${context.packageName},targetSdk=$installedTargetSdk")
        assertEquals("Installed test APK must target Android 15", 35, installedTargetSdk)
        val component = ComponentName(context, PagingProbeService::class.java).flattenToString()
        val previousServices = shell("settings get secure enabled_accessibility_services")
        val previousEnabled = shell("settings get secure accessibility_enabled")
        assertTrue("Fresh emulator must not contain another enabled accessibility service",
            previousServices == "null" || previousServices.isBlank() || previousServices == component)
        var activity: PagingProbeActivity? = null
        try {
            shell("settings put secure enabled_accessibility_services $component")
            shell("settings put secure accessibility_enabled 1")
            await("test accessibility service did not connect", 15_000) { PagingProbeService.connected != null }
            val service = requireNotNull(PagingProbeService.connected)
            // UiAutomation must not suppress the fixture's accessibility service.
            // Wake and dismiss the disposable emulator's lock screen before launching.
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            Log.i(tag, "LAUNCH,context=${context.packageName},target=${instrumentation.targetContext.packageName}")
            val page = instrumentation.startActivitySync(Intent(context, PagingProbeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as PagingProbeActivity
            activity = page
            awaitFixture(page, service, 15_000)
            val (metrics, viewport) = onMain { page.geometry() }
            assertTrue(viewport.width > 600 && viewport.height > 500)
            val validator = GesturePolicyValidator { metrics }
            Log.i(tag, "HEADER,group,seed,direction,planned_ms,submission,receipt,dispatch_to_receipt_ms,touch_ms,max_sample_gap_ms,max_stationary_gap_ms,down_count,up_count,cancel_count,expected_page,actual_page,flipped,dispatch_times_ms,planned_dx_px,planned_terminal_ms,actual_dx_px,terminal_speed_px_s,terminal_window_ms,peak_contact_scroll_px,release_scroll_px,pager_width,selected_expected,response,planned_segment_ms,planned_segment_dx_px,observed_inner_segment_speed_px_s")
            Log.i(tag, "GEOMETRY,width=${metrics.widthPixels},height=${metrics.heightPixels},density=${metrics.density},viewport=$viewport")
            AndroidGestureDispatcher(service).use { adapter ->
                for (direction in HorizontalPagingDirection.entries) {
                    repeat(if (mode == "C") 10 else 25) { seed ->
                        val request = GestureIntentRequest("probe-$direction-$seed",
                            GestureIntent.HorizontalPagingSwipe(viewport, direction),
                            GestureExecutionContext(metrics.toGestureCoordinateContext()))
                        val validated = validator.validateRequest(request) as GestureRequestValidationResult.Accepted
                        val policy = requireNotNull(GesturePolicyManager(DefaultGesturePolicySettingsProvider, Random(seed)).select(request))
                        val a = (GestureCommandCompiler({ metrics }, Random(seed))
                            .compile(validated.request, policy) as GestureCommandCompilationResult.Compiled).command
                        assertNull("Production A geometry is not approved", validator.validate(a))
                        val split = a.gesture
                        assertEquals(2, split.additionalStrokes.size)
                        // B is strictly an experimental adapter input: its single stroke is
                        // intentionally NOT a production-approved motion profile.
                        val duration = split.durationMs + split.additionalStrokes.sumOf { it.durationMs }
                        val whole = GestureSpec(split.commands + split.additionalStrokes.flatMap { it.commands.drop(1) }, duration)
                        assertEquals(split.trajectoryBounds(), whole.trajectoryBounds())
                        val groups = when (mode) {
                            "C" -> controlledSpecs(split).shuffled(Random(2026 + direction.ordinal * 1000 + seed))
                            "D" -> phasedSpecs(split).shuffled(Random(2027 + direction.ordinal * 1000 + seed))
                            else -> if (seed % 2 == 0) listOf("A" to split, "B" to whole)
                                else listOf("B" to whole, "A" to split)
                        }
                        for ((group, spec) in groups) {
                            onMain { page.beginTrial() }
                            awaitFixture(page, service, 3_000)
                            val terminal = AtomicReference<GestureCompletion?>()
                            val receiptTime = AtomicReference<Long>()
                            val done = CountDownLatch(1)
                            val dispatchTimes = java.util.concurrent.CopyOnWriteArrayList<Long>()
                            val submit = adapter.dispatchGesture(spec, GestureResultListener {
                                receiptTime.set(SystemClock.uptimeMillis())
                                terminal.set(it)
                                done.countDown()
                            }, "$group-$direction-$seed", GestureDispatchGuard { index, action ->
                                // Test-only safety boundary: exact fixture must stay in foreground,
                                // all experimental geometry stays inside the approved base envelope.
                                if (!page.focused || !page.resumed || !service.fixtureIsForeground(page.packageName) ||
                                    index != dispatchTimes.size) {
                                    Log.w(tag, "GUARD_DENIED,$group,$direction,$seed,$index,resumed=${page.resumed},focused=${page.focused},active=${service.activeWindowPackage()}")
                                    false
                                }
                                else {
                                    val at = SystemClock.uptimeMillis()
                                    action().also { if (it) dispatchTimes.add(at) }
                                }
                            }) { }
                            val received = submit == GestureSubmission.ACCEPTED && done.await(6, TimeUnit.SECONDS)
                            if (received) {
                                await("fixture never settled after receipt", 5_000) {
                                    page.scrollState == ViewPager.SCROLL_STATE_IDLE
                                }
                                instrumentation.waitForIdleSync()
                            }
                            val trial = onMain { page.endTrial() }
                            val actual = trial.actualPage
                            val trace = trial.touches
                            val expected = if (direction == HorizontalPagingDirection.LEFT) 3 else 1
                            val first = trace.firstOrNull { it.action == MotionEvent.ACTION_DOWN }
                            val last = trace.lastOrNull { it.action == MotionEvent.ACTION_UP || it.action == MotionEvent.ACTION_CANCEL }
                            val downCount = trace.count { it.action == MotionEvent.ACTION_DOWN }
                            val upCount = trace.count { it.action == MotionEvent.ACTION_UP }
                            val cancelCount = trace.count { it.action == MotionEvent.ACTION_CANCEL }
                            val maxGap = trace.zipWithNext().maxOfOrNull { (x, y) -> y.timeMs - x.timeMs } ?: -1L
                            val stationaryGap = trace.zipWithNext().filter { (x, y) ->
                                hypot((y.x - x.x).toDouble(), (y.y - x.y).toDouble()) < 1.0
                            }.maxOfOrNull { (x, y) -> y.timeMs - x.timeMs } ?: 0L
                            val actualMs = if (received && dispatchTimes.isNotEmpty()) receiptTime.get() - dispatchTimes.first() else -1L
                            val touchMs = if (first != null && last != null) last.timeMs - first.timeMs else -1L
                            val plannedDuration = spec.durationMs + spec.additionalStrokes.sumOf { it.durationMs }
                            val start = (spec.commands.first() as GesturePathCommand.MoveTo).point
                            val finalCommands = spec.additionalStrokes.lastOrNull()?.commands ?: spec.commands
                            val end = (finalCommands.last() as GesturePathCommand.CubicTo).end
                            val terminalDuration = spec.additionalStrokes.lastOrNull()?.durationMs ?: spec.durationMs
                            val actualDx = if (first != null && last != null) abs(last.x - first.x) else -1f
                            val prior = last?.let { up ->
                                trace.lastOrNull { it.action == MotionEvent.ACTION_MOVE && it.timeMs <= up.timeMs - 80 }
                            }
                            val speedWindow = if (prior != null && last != null) last.timeMs - prior.timeMs else -1L
                            val speed = if (prior != null && last != null && speedWindow > 0L)
                                abs(last.x - prior.x) * 1000f / speedWindow else -1f
                            val peakDrag = trial.pageEvents.filter { it.contact }
                                .maxOfOrNull { abs(it.scrollX - trial.startScrollX) } ?: 0
                            val release = trial.releaseScrollX?.let { abs(it - trial.startScrollX) } ?: -1
                            val selected = trial.pageEvents.any { it.kind == "SELECT" && it.page == expected }
                            val response = when {
                                terminal.get() != GestureCompletion.COMPLETED || downCount != 1 || upCount != 1 || cancelCount != 0 -> "INVALID_TOUCH"
                                actual == expected -> "FLIPPED"
                                selected -> "SELECTED_THEN_CHANGED"
                                actual != 2 -> "OTHER_PAGE"
                                peakDrag > 0 || release > 0 -> "DRAG_RETURNED"
                                else -> "NO_DRAG"
                            }
                            val segmentCommands = listOf(spec.commands) + spec.additionalStrokes.map { it.commands }
                            val segmentTimes = listOf(spec.durationMs) + spec.additionalStrokes.map { it.durationMs }
                            val segmentDx = segmentCommands.map { commands ->
                                abs((commands.last() as GesturePathCommand.CubicTo).end.x -
                                    (commands.first() as GesturePathCommand.MoveTo).point.x)
                            }
                            // Estimate movement inside each spatial segment, excluding its join regions.
                            // These are sampled speeds, not exact platform fling velocity.
                            val innerSpeeds = segmentCommands.map { commands ->
                                val x0 = (commands.first() as GesturePathCommand.MoveTo).point.x
                                val x1 = (commands.last() as GesturePathCommand.CubicTo).end.x
                                val inner = trace.filter { sample ->
                                    val fraction = (sample.x - x0) / (x1 - x0)
                                    fraction in 0.10f..0.90f && sample.action == MotionEvent.ACTION_MOVE
                                }
                                if (inner.size >= 2 && inner.last().timeMs > inner.first().timeMs)
                                    abs(inner.last().x - inner.first().x) * 1000f /
                                        (inner.last().timeMs - inner.first().timeMs)
                                else -1f
                            }
                            Log.i(tag, listOf("RESULT", group, seed, direction, plannedDuration, submit,
                                terminal.get()?.name ?: "UNKNOWN", actualMs, touchMs, maxGap, stationaryGap,
                                downCount, upCount, cancelCount, expected, actual, actual == expected,
                                dispatchTimes.joinToString(";"), abs(end.x - start.x), terminalDuration,
                                actualDx, speed, speedWindow, peakDrag, release, trial.width, selected, response,
                                segmentTimes.joinToString(";"), segmentDx.joinToString(";"),
                                innerSpeeds.joinToString(";")).joinToString(","))
                            trial.pageEvents.forEach { event ->
                                Log.i(tag, "PAGE,$group,$seed,$direction,${event.kind},${event.timeMs},${event.scrollX},${event.page},${event.state},${event.contact}")
                            }
                            trace.forEach { touch ->
                                Log.i(tag, "TOUCH,$group,$seed,$direction,${touch.action},${touch.timeMs},${touch.x},${touch.y}")
                            }
                            assertTrue("No trustworthy terminal receipt; stop instead of overlapping another gesture", received)
                            if (terminal.get() == GestureCompletion.COMPLETED) {
                                assertEquals("accepted dispatch count", 1 + spec.additionalStrokes.size, dispatchTimes.size)
                            }
                        }
                    }
                }
            }
            Log.i(tag, "COMPLETE,${when (mode) { "C" -> 220; "D" -> 250; else -> 100 }}")
        } finally {
            activity?.let { page -> onMain { page.finish() } }
            if (previousServices == "null") shell("settings delete secure enabled_accessibility_services")
            else shell("settings put secure enabled_accessibility_services '$previousServices'")
            if (previousEnabled == "null") shell("settings delete secure accessibility_enabled")
            else shell("settings put secure accessibility_enabled '$previousEnabled'")
        }
    }
}
