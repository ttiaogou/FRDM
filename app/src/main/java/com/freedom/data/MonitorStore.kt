package com.freedom.data

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.application.ports.DisplayLogExportSnapshot
import android.content.Context
import com.freedom.core.accessibility.overlay.FloatingButtonPosition
import com.freedom.core.logging.RunLogBudgetPolicy
import com.freedom.core.logging.RunLogCategory
import org.json.JSONArray
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Local-only storage for monitor state, recent events and the latest node snapshot. */
object MonitorStore {

    const val DEFAULT_TARGET = "com.immomo.momo"
    const val MAX_NODES_PER_SCAN = 3000
    const val MAX_DISPLAY_NODES = 140

    private const val PREFS = "freedom_monitor_store"
    private const val KEY_TARGET = "target_package"
    private const val KEY_RUNNING = "monitor_running"
    // A negative-only, process-restart revocation record owned by this same store.
    // Its presence can never grant authorization, even when the legacy preference is true.
    private const val STOP_REVOCATION_FILE = "monitor_stop_revoked"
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

    /**
     * Only used on the startup/recovery worker and within the authorization transaction.
     * A previous stop record vetoes the legacy preference; errors reading the record fail closed.
     * No file read is added to the hot-path isRunning().
     */
    internal fun persistedRunRequest(context: Context): Boolean =
        !runStopFailClosed && runCatching {
            stopRevocationFence(context).allowsRestore(prefs(context).getBoolean(KEY_RUNNING, false))
        }.getOrDefault(false)

    private fun stopRevocationFence(context: Context): StopRevocationFence =
        StopRevocationFence(context.applicationContext.filesDir.toPath().resolve(STOP_REVOCATION_FILE))

    /**
     * Atomic empty-file creation records a stop independently of the preference write.
     * The record survives process death; power-loss durability is not asserted.
     * A malformed or unreadable record must not authorize restore or be silently deleted.
     * Only a successfully authorized explicit start may clear this negative record.
     */
    internal class StopRevocationFence(private val path: Path) {
        private fun attributes(): BasicFileAttributes? = try {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            null
        }

        fun allowsRestore(persistedRunning: Boolean): Boolean =
            persistedRunning && runCatching { attributes() == null }.getOrDefault(false)

        fun recordStop(): Boolean = runCatching {
            try {
                Files.createFile(path)
                true
            } catch (_: FileAlreadyExistsException) {
                attributes()?.let { it.isRegularFile && it.size() == 0L } == true
            }
        }.getOrDefault(false)

        fun clearForExplicitStart(): Boolean = runCatching {
            val existing = attributes()
            if (existing == null) true
            else if (!existing.isRegularFile || existing.size() != 0L) false
            else {
                Files.delete(path)
                true
            }
        }.getOrDefault(false)
    }

    @Synchronized
    internal fun beginRunStateStartup() {
        runStateInitializationStarted = true
        runStateStartupReady = false
        restoredRunReady = false
        // Startup readiness already closes dispatch. Do not overwrite a stop that raced startup.
    }

    @Synchronized
    internal fun failRunStateStartup() {
        runStateStartupReady = false
        restoredRunReady = false
        runStopFailClosed = true
    }

    @Synchronized
    internal fun completeRunStateStartup(context: Context, initialized: Boolean, resumedRunReady: Boolean) {
        val rawRequested = prefs(context).getBoolean(KEY_RUNNING, false)
        val persisted = persistedRunRequest(context)
        // A vetoed raw true must not be re-exposed by the in-memory readiness gate.
        restoredRunReady = !rawRequested || (persisted && resumedRunReady)
        // Preserve any stop that arrived during initialization.
        runStateStartupReady = initialized
        if (rawRequested && !persisted) runCatching {
            addDisplayLog(context, "运行授权恢复[REVOKED_OR_UNVERIFIED]：旧磁盘授权未通过停止记录核验；不自动运行")
        }
    }

    @Synchronized
    fun setRunning(context: Context, running: Boolean): Boolean {
        if (!running) runStopFailClosed = true
        // Record revocation BEFORE touching the preference. If commit fails and this record
        // succeeds, the next process still cannot restore the old true. Either durable negative
        // result is sufficient for stop, but neither failed write may be reported as success.
        val stopRevocationRecorded = !running && runCatching {
            stopRevocationFence(context).recordStop()
        }.getOrDefault(false)
        if (running && (!runStateInitializationStarted || !runStateStartupReady)) return false
        val store = prefs(context)
        val wasRunning = store.getBoolean(KEY_RUNNING, false)
        // Raw true can survive a failed stop; only the effective gate determines a new start.
        val starting = running && !isRunning(context)
        // The user command prepares prior diagnostic finalization before entering
        // this synchronized state owner. Do not publish a start that would block
        // while the prior writer is trying to acquire the display-log lock.
        if (starting) {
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
            // apply() only restores the process view; it is not evidence of persistence.
            // A cache-update exception must not prevent stop cleanup.
            runCatching { store.edit().putBoolean(KEY_RUNNING, running && !starting && wasRunning).apply() }
        }
        if (!running && !committed) runCatching {
            addLog(context, if (stopRevocationRecorded) {
                "运行请求停止[PREFERENCE_COMMIT_FAILED_REVOCATION_RECORDED]：原授权写入失败；停止记录已建立，进程重启不会采用旧授权"
            } else {
                "运行请求停止[REVOCATION_NOT_DURABLE]：停止记录和原授权写入均未确认；本进程保持撤权，异常退出后旧磁盘授权仍可能恢复"
            })
        }
        if (starting) {
            if (!committed) {
                runStopFailClosed = true
                runStartTransactionPending = false
                return false
            }
            var diagnosticStarted = false
            try {
                RunDiagnosticsManager.get(context).beginRun(mode = "PAGE_OBSERVATION")
                diagnosticStarted = true
                check(stopRevocationFence(context).clearForExplicitStart()) {
                    "停止记录无法安全清除；本次显式启动未获得授权"
                }
                restoredRunReady = true
                runStopFailClosed = false
            } catch (failure: Exception) {
                runStopFailClosed = true
                val rollbackFence = runCatching { stopRevocationFence(context).recordStop() }.getOrDefault(false)
                runCatching { store.edit().putBoolean(KEY_RUNNING, false).apply() }
                val rolledBack = runCatching {
                    store.edit().putBoolean(KEY_RUNNING, false).remove(LEGACY_ACTIVE_RUN_MODE).commit()
                }.getOrDefault(false)
                if (diagnosticStarted) runCatching {
                    RunDiagnosticsManager.get(context).finishRun(result = "FAILED", reason = "显式启动授权未完成")
                }
                if (!rolledBack && !rollbackFence) throw IllegalStateException(
                    "运行启动失败且授权回滚、停止记录均未确认；本进程保持撤权，异常退出后旧磁盘授权可能恢复", failure
                )
                throw failure
            } finally {
                runStartTransactionPending = false
            }
        } else if (!running && wasRunning) {
            // Stop cleanup must run even when the preference commit failed. A false in-memory
            // value closes isRunning()-based dispatch for this process; the return value
            // reports whether either durable revocation path succeeded.
            runCatching {
                RunDiagnosticsManager.get(context).finishRun(
                    result = "STOPPED",
                    reason = "运行请求被清除；具体停止原因由任务结束前的关联日志补充"
                )
            }
        }
        // Only an explicit successful start can reopen the process gate. A successful stop
        // must not clear it, even if SharedPreferences still exposes the old in-memory value.
        return committed || (!running && stopRevocationRecorded)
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
