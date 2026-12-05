package com.freedom.data

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.application.ports.DisplayLogExportSnapshot
import android.content.Context
import com.freedom.core.accessibility.overlay.FloatingButtonPosition
import com.freedom.core.logging.RunLogBudgetPolicy
import com.freedom.core.logging.RunLogCategory
import org.json.JSONArray

/** Local-only storage for monitor state, recent events and the latest node snapshot. */
object MonitorStore {

    const val DEFAULT_TARGET = "com.immomo.momo"
    const val MAX_NODES_PER_SCAN = 3000
    const val MAX_DISPLAY_NODES = 140

    private const val PREFS = "freedom_monitor_store"
    private const val KEY_TARGET = "target_package"
    private const val KEY_RUNNING = "monitor_running"
    private const val LEGACY_ACTIVE_RUN_MODE = "active_run_mode"
    private const val KEY_LOGS = "event_logs"
    private const val KEY_APP = "current_app"
    private const val KEY_PAGE = "current_page"
    private const val KEY_NODES = "latest_nodes"
    private const val KEY_NODE_COUNT = "latest_node_count"
    private const val KEY_NODE_TRUNCATED = "latest_node_truncated"
    private const val KEY_KEEP_ALIVE = "keep_alive_enabled"
    private const val KEY_BOOT_CHECK = "boot_check_enabled"
    private const val KEY_BOOT_RECOVERY_PENDING = "boot_recovery_pending"
    private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
    private const val KEY_FLOATING_LOG = "floating_log_enabled"
    private const val KEY_FLOATING_BUTTON_RIGHT_EDGE = "floating_button_right_edge"
    private const val KEY_FLOATING_BUTTON_Y_FRACTION = "floating_button_y_fraction"
    private const val KEY_OVERLAY_WIDTH_DP = "overlay_width_dp"
    private const val KEY_OVERLAY_HEIGHT_DP = "overlay_height_dp"
    private const val MAX_LOGS = 300
    private const val MAX_LOG_CHARS_PER_ENTRY = 5_000
    // UI projection only. New runtime logs have exactly one durable owner (diagnostics).
    private val displayLogs = ArrayDeque<String>()
    private var displayLogBytes = 0L
    private var displayLogsInitialized = false
    private var displayLogSequence = 0L
    private var legacyImportedThrough = 0L
    @Volatile private var runStateInitializationStarted = false
    @Volatile private var runStateStartupReady = false
    @Volatile private var restoredRunReady = true
    @Volatile private var runStartTransactionPending = false
    @Volatile private var runStopFailClosed = false

    data class Snapshot(
        val app: String,
        val page: String,
        val nodes: List<String>,
        val visitedCount: Int,
        val truncated: Boolean
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun targetPackage(context: Context): String =
        prefs(context).getString(KEY_TARGET, DEFAULT_TARGET) ?: DEFAULT_TARGET

    @Synchronized
    fun setTargetPackage(context: Context, value: String) {
        prefs(context).edit().putString(KEY_TARGET, value.trim()).apply()
    }

    /** Upgrade-only cleanup; the persisted run authorization is never changed here. */
    @Synchronized
    internal fun removeObsoleteRunMode(context: Context) {
        val store = prefs(context)
        if (store.contains(LEGACY_ACTIVE_RUN_MODE)) {
            store.edit().remove(LEGACY_ACTIVE_RUN_MODE).commit()
        }
    }

    /** Persisted user intent: whether monitoring should resume after a system rebind. */
    fun isRunning(context: Context): Boolean {
        // Do not block accessibility observation on the authorization transaction's disk I/O.
        // The volatile gates stay closed until diagnostics recovery/startup has completed and
        // until a new start has both durable authorization and an active diagnostic run.
        if (!runStateStartupReady || !restoredRunReady || runStartTransactionPending || runStopFailClosed) {
            return false
        }
        return prefs(context).getBoolean(KEY_RUNNING, false)
    }

    internal fun persistedRunRequest(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RUNNING, false)

    @Synchronized
    internal fun beginRunStateStartup() {
        runStateInitializationStarted = true
        runStateStartupReady = false
        restoredRunReady = false
        runStopFailClosed = true
    }

    @Synchronized
    internal fun failRunStateStartup() {
        runStateStartupReady = false
        restoredRunReady = false
        runStopFailClosed = true
    }

    @Synchronized
    internal fun completeRunStateStartup(context: Context, initialized: Boolean, resumedRunReady: Boolean) {
        val persisted = persistedRunRequest(context)
        restoredRunReady = !persisted || resumedRunReady
        runStopFailClosed = false
        runStateStartupReady = initialized
    }

    @Synchronized
    fun setRunning(context: Context, running: Boolean): Boolean {
        if (!running) runStopFailClosed = true
        if (running && (!runStateInitializationStarted || !runStateStartupReady)) return false
        val store = prefs(context)
        val wasRunning = store.getBoolean(KEY_RUNNING, false)
        // The user command prepares prior diagnostic finalization before entering
        // this synchronized state owner. Do not publish a start that would block
        // while the prior writer is trying to acquire the display-log lock.
        if (running && !wasRunning) {
            check(RunDiagnosticsManager.get(context).isReadyForRunStart()) {
                "上一次运行诊断仍在封存"
            }
            runStartTransactionPending = true
        }
        // Persist only user authorization; a page route is never restored from preferences.
        val committed = runCatching {
            store.edit().putBoolean(KEY_RUNNING, running).remove(LEGACY_ACTIVE_RUN_MODE).commit()
        }.getOrDefault(false)
        if (!committed) {
            // SharedPreferences updates its process cache before commit() reports disk success.
            // Keep the in-process dispatch gate revoked after a failed stop, and prevent a failed
            // start from being observed as authorization. apply() here only restores that
            // fail-closed process view; it is not reported as durable persistence.
            store.edit().putBoolean(KEY_RUNNING, if (running) wasRunning else false).apply()
        }
        if (running && !wasRunning) {
            if (!committed) {
                runStartTransactionPending = false
                return false
            }
            try {
                RunDiagnosticsManager.get(context).beginRun(mode = "PAGE_OBSERVATION")
                restoredRunReady = true
                runStopFailClosed = false
            } catch (failure: Exception) {
                // A run cannot be authorized if its diagnostic owner could not open the run.
                // Revoke the in-memory gate immediately and only report persistence if rollback
                // itself was durably committed.
                store.edit().putBoolean(KEY_RUNNING, false).apply()
                val rolledBack = runCatching {
                    store.edit().putBoolean(KEY_RUNNING, false).remove(LEGACY_ACTIVE_RUN_MODE).commit()
                }.getOrDefault(false)
                if (!rolledBack) throw IllegalStateException(
                    "运行诊断启动失败且运行授权回滚未能持久化；本进程保持撤权，异常退出后旧磁盘授权可能恢复", failure
                )
                throw failure
            } finally {
                runStartTransactionPending = false
            }
        } else if (!running && wasRunning) {
            // Stop cleanup must run even when the preference commit failed. A false in-memory
            // value closes isRunning()-based dispatch for this process; the return value still
            // reports that disk durability was not confirmed.
            runCatching {
                RunDiagnosticsManager.get(context).finishRun(
                    result = "STOPPED",
                    reason = "运行请求被清除；具体停止原因由任务结束前的关联日志补充"
                )
            }
        }
        if (!running && committed) {
            restoredRunReady = true
            runStopFailClosed = false
        }
        return committed
    }

    @Synchronized
    fun isKeepAliveEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KEEP_ALIVE, true)

    @Synchronized
    fun setKeepAliveEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_KEEP_ALIVE, enabled).apply()
    }

    @Synchronized
    fun isBootCheckEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BOOT_CHECK, true)

    @Synchronized
    fun setBootCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BOOT_CHECK, enabled).apply()
    }

    /** A boot receiver records this until the system-bound AccessibilityService confirms recovery. */
    @Synchronized
    fun isBootRecoveryPending(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BOOT_RECOVERY_PENDING, false)

    @Synchronized
    fun setBootRecoveryPending(context: Context, pending: Boolean) {
        prefs(context).edit().putBoolean(KEY_BOOT_RECOVERY_PENDING, pending).commit()
    }

    @Synchronized
    fun isOverlayEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_OVERLAY_ENABLED, false)

    @Synchronized
    fun setOverlayEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_OVERLAY_ENABLED, enabled).apply()
    }

    @Synchronized
    fun isFloatingLogEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FLOATING_LOG, false)

    @Synchronized
    fun setFloatingLogEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING_LOG, enabled).apply()
    }

    @Synchronized
    fun floatingButtonPosition(context: Context): FloatingButtonPosition {
        val preferences = prefs(context)
        return FloatingButtonPosition(
            rightEdge = preferences.getBoolean(KEY_FLOATING_BUTTON_RIGHT_EDGE, true),
            yFraction = preferences.getFloat(
                KEY_FLOATING_BUTTON_Y_FRACTION,
                FloatingButtonPosition.DEFAULT_Y_FRACTION
            )
        )
    }

    @Synchronized
    fun setFloatingButtonPosition(context: Context, position: FloatingButtonPosition) {
        prefs(context).edit()
            .putBoolean(KEY_FLOATING_BUTTON_RIGHT_EDGE, position.rightEdge)
            .putFloat(KEY_FLOATING_BUTTON_Y_FRACTION, position.normalizedYFraction)
            .apply()
    }

    @Synchronized
    fun overlayWidthDp(context: Context): Int =
        prefs(context).getInt(KEY_OVERLAY_WIDTH_DP, 0)

    @Synchronized
    fun setOverlayWidthDp(context: Context, widthDp: Int) {
        prefs(context).edit().putInt(KEY_OVERLAY_WIDTH_DP, widthDp.coerceAtLeast(220)).apply()
    }

    @Synchronized
    fun overlayHeightDp(context: Context): Int =
        prefs(context).getInt(KEY_OVERLAY_HEIGHT_DP, 0)

    @Synchronized
    fun setOverlayHeightDp(context: Context, heightDp: Int) {
        prefs(context).edit().putInt(KEY_OVERLAY_HEIGHT_DP, heightDp.coerceAtLeast(200)).apply()
    }

    /** Import the previous display-only history once; do not rewrite or discard old evidence. */
    private fun initializeDisplayLogs(context: Context) {
        if (displayLogsInitialized) return
        displayLogsInitialized = true
        val legacy = runCatching { JSONArray(prefs(context).getString(KEY_LOGS, "[]")) }
            .getOrElse { JSONArray() }
        for (index in 0 until legacy.length()) {
            appendDisplayLog(legacy.optString(index))
        }
        legacyImportedThrough = displayLogSequence
    }

    private fun appendDisplayLog(line: String) {
        if (line.isBlank()) return
        val boundedLine = RunLogBudgetPolicy.truncateUtf8(
            RunLogBudgetPolicy.redactSensitivePayload(line).take(MAX_LOG_CHARS_PER_ENTRY),
            RunLogBudgetPolicy.MAX_MONITOR_ENTRY_BYTES
        )
        displayLogSequence++
        displayLogs.addLast(boundedLine)
        displayLogBytes += RunLogBudgetPolicy.utf8Size(boundedLine).toLong()
        while (displayLogs.size > MAX_LOGS || displayLogBytes > RunLogBudgetPolicy.MAX_MONITOR_TOTAL_BYTES) {
            displayLogBytes -= RunLogBudgetPolicy.utf8Size(displayLogs.removeFirst()).toLong()
        }
    }

    @Synchronized
    fun addLog(context: Context, line: String, input: RunDiagnosticInput? = null) {
        val diagnostics = RunDiagnosticsManager.get(context)
        if (input == null) diagnostics.recordLog(line) else diagnostics.recordInput(input)
        addDisplayLog(context, line)
    }

    /** Same display buffer and export watermark, without creating a business diagnostic event. */
    @Synchronized
    fun addDisplayLog(context: Context, line: String) {
        initializeDisplayLogs(context)
        appendDisplayLog(line)
    }

    @Synchronized
    internal fun displayResourceUsage(): Pair<Int, Long> = displayLogs.size to displayLogBytes

    @Synchronized
    fun logs(context: Context): List<String> {
        initializeDisplayLogs(context)
        return displayLogs.toList()
    }

    @Synchronized
    fun snapshotDisplayLogsForExport(context: Context): DisplayLogExportSnapshot {
        initializeDisplayLogs(context)
        return DisplayLogExportSnapshot(displayLogs.toList(), displayLogSequence)
    }

    @Synchronized
    fun clearExportedDisplayLogs(context: Context, snapshot: DisplayLogExportSnapshot): Boolean {
        initializeDisplayLogs(context)
        val through = snapshot.throughSequence ?: return false
        if (through > displayLogSequence || through < 0L) return false
        if (through >= legacyImportedThrough && !prefs(context).edit().remove(KEY_LOGS).commit()) return false
        while (displayLogs.isNotEmpty() && displayLogSequence - displayLogs.size + 1L <= through) {
            displayLogBytes -= RunLogBudgetPolicy.utf8Size(displayLogs.removeFirst()).toLong()
        }
        return true
    }

    @Synchronized
    fun clearLogs(context: Context) {
        RunDiagnosticsManager.get(context).recordStructured(
            eventType = "monitor_history_cleared",
            category = RunLogCategory.LIFECYCLE,
            component = "MonitorStore",
            message = "用户清空了普通运行日志展示历史；任务诊断事件与已生成报告不受影响",
            result = "CLEARED"
        )
        displayLogsInitialized = true
        displayLogs.clear()
        displayLogBytes = 0L
        prefs(context).edit().remove(KEY_LOGS).apply()
    }

    @Synchronized
    fun updateAppPage(context: Context, app: String? = null, page: String? = null) {
        val p = prefs(context)
        val previousApp = p.getString(KEY_APP, "")
        val editor = p.edit()
        if (!app.isNullOrBlank()) {
            editor.putString(KEY_APP, app.take(100))
            if (!previousApp.isNullOrBlank() && previousApp != app) {
                editor.putString(KEY_NODES, "[]")
                    .putInt(KEY_NODE_COUNT, 0)
                    .putBoolean(KEY_NODE_TRUNCATED, false)
            }
        }
        if (!page.isNullOrBlank()) editor.putString(KEY_PAGE, page.take(160))
        editor.apply()
    }

    @Synchronized
    fun saveSnapshot(
        context: Context,
        app: String,
        page: String,
        nodes: List<String>,
        visitedCount: Int,
        truncated: Boolean
    ) {
        val array = JSONArray()
        nodes.take(MAX_DISPLAY_NODES).forEach { array.put(it) }
        prefs(context).edit()
            .putString(KEY_APP, app.take(100))
            .putString(KEY_PAGE, page.take(160))
            .putString(KEY_NODES, array.toString())
            .putInt(KEY_NODE_COUNT, visitedCount)
            .putBoolean(KEY_NODE_TRUNCATED, truncated)
            .apply()
    }

    @Synchronized
    fun snapshot(context: Context): Snapshot {
        val p = prefs(context)
        val array = runCatching {
            JSONArray(p.getString(KEY_NODES, "[]"))
        }.getOrElse {
            JSONArray()
        }
        val nodes = (0 until array.length()).mapNotNull {
            array.optString(it).takeIf(String::isNotBlank)
        }
        return Snapshot(
            app = p.getString(KEY_APP, "尚未识别") ?: "尚未识别",
            page = p.getString(KEY_PAGE, "等待页面信息") ?: "等待页面信息",
            nodes = nodes,
            visitedCount = p.getInt(KEY_NODE_COUNT, 0),
            truncated = p.getBoolean(KEY_NODE_TRUNCATED, false)
        )
    }
}
