package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import com.freedom.runtimelog.RuntimeLog
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.freedom.business.privatemessages.PrivateMessagesBusiness
import com.freedom.business.receivedgreetings.ReceivedGreetingsBusiness
import com.freedom.business.receivedgreetings.GreetingConfiguration
import com.freedom.business.nearbybrowse.NearbyBrowseBusiness
import com.freedom.business.dynamicbrowsing.DynamicBrowsingBusiness
import com.freedom.conversation.api.ConversationData
import com.freedom.input.api.TextInput
import com.freedom.ai.api.AiModelSystem
import com.freedom.ocr.OcrManager
import com.freedom.transactions.conversation.createConversationTransaction
import com.freedom.transactions.message.createMessageTransaction
import com.freedom.transactions.profile.createProfileVisitTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.gesture.api.AndroidGestureSystem
import com.freedom.gesture.api.GestureApi

/** Native service connection and event configuration. */
class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        const val DEFAULT_TARGET = "com.immomo.momo"
        private const val WECHAT_OBSERVATION_PACKAGE = "com.tencent.mm"
        private const val EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_SELECTED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_FOCUSED or AccessibilityEvent.TYPE_VIEW_CLICKED or
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED

        @Volatile
        private var nativeService: FreedomAccessibilityService? = null

        var onRunFactsChanged: (() -> Unit)? = null
        val isConnected: Boolean get() = nativeService != null
        val isRunning: Boolean get() = nativeService?.running == true
        val isTargetWindow: Boolean get() = nativeService?.targetWindow == true

        fun startBusiness(): Boolean = nativeService?.setRunning(true) == true
        fun stopBusiness() { nativeService?.setRunning(false) }

        val isWechatCaptureRunning: Boolean get() = nativeService?.wechatCaptureSessionId != null
        fun startWechatCapture(): Boolean = nativeService?.beginWechatCapture() == true
        fun stopWechatCapture() { nativeService?.endWechatCapture() }

        @Volatile
        var targetPackage: String = DEFAULT_TARGET
            private set

        fun setTargetPackage(packageName: String) {
            if (packageName == targetPackage) return
            targetPackage = packageName
            nativeService?.targetWindow = false
            onRunFactsChanged?.invoke()
        }
    }

    private val nativeChange = Object()
    // Service-instance identity and callback ordinal are observation facts only.
    private val researchEventStreamId = java.util.UUID.randomUUID().toString()
    private var researchEventSequence = 0L
    @Volatile private var wechatCaptureSessionId: String? = null
    private var changeMarker = 0L
    private var boundary = 0L
    private var connected = false
    @Volatile private var running = false
    @Volatile private var targetWindow = false
    private var executingThread: Thread? = null

    @Suppress("DEPRECATION")
    private fun beginWechatCapture(): Boolean {
        val root = rootInActiveWindow ?: return false
        val inWechat = try { root.packageName?.toString() == WECHAT_OBSERVATION_PACKAGE }
            finally { root.recycle() }
        if (!inWechat) return false
        return synchronized(nativeChange) {
            if (!connected || running || executingThread != null) return@synchronized false
            if (wechatCaptureSessionId == null) {
                wechatCaptureSessionId = java.util.UUID.randomUUID().toString()
            }
            true
        }
    }

    private fun endWechatCapture() = synchronized(nativeChange) {
        wechatCaptureSessionId = null
    }

    private fun setRunning(value: Boolean): Boolean = synchronized(nativeChange) {
        if (!connected) return false
        if (value) wechatCaptureSessionId = null
        if (running == value) return true
        running = value
        boundary = changeMarker
        if (!value) executingThread?.interrupt()
        nativeChange.notifyAll()
        true
    }

    private fun currentChange(): Long = synchronized(nativeChange) { changeMarker }

    /** A notification is not a page or action result. No nodes are held by this monitor. */
    private fun awaitChange(after: Long, timeoutMs: Long? = null): Boolean =
        awaitChange(after, timeoutMs, false)

    private fun awaitChange(after: Long, timeoutMs: Long?, stopOnDeparture: Boolean): Boolean {
        require(timeoutMs == null || timeoutMs >= 0)
        val start = android.os.SystemClock.elapsedRealtime()
        synchronized(nativeChange) {
            while (connected && running && !Thread.currentThread().isInterrupted &&
                (!stopOnDeparture || targetWindow) && changeMarker == after) {
                if (timeoutMs == null) {
                    nativeChange.wait()
                } else {
                    val remaining = timeoutMs - (android.os.SystemClock.elapsedRealtime() - start)
                    if (remaining <= 0) return false
                    nativeChange.wait(remaining)
                }
            }
            return connected && running && !Thread.currentThread().isInterrupted &&
                (!stopOnDeparture || targetWindow) && changeMarker != after
        }
    }

    private var wechatScreenshot: com.freedom.transactions.wechat.WechatScreenshot? = null
    private var businessThread: ExecutorService? = null
    private var gesture: GestureApi? = null
    private var privateMessages: PrivateMessagesBusiness? = null
    private var receivedGreetings: ReceivedGreetingsBusiness? = null
    private var nearbyBrowse: NearbyBrowseBusiness? = null
    private var dynamicBrowsing: DynamicBrowsingBusiness? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        configureEvents()
        if (nativeService === this) return
        nativeService?.disconnect()
        nativeService = this
        wechatScreenshot = com.freedom.transactions.wechat.WechatScreenshot(this)
        val gestures = AndroidGestureSystem.create(this)
        gesture = gestures
        val data = ConversationData.forProcess(this)
        val input = TextInput()
        val ai = AiModelSystem.forProcess(this)
        val ocr = OcrManager.shared(this)
        val greetings = GreetingConfiguration(this)
        privateMessages = PrivateMessagesBusiness(this, gestures, data,
            createProfile = { expected ->
                createProfileVisitTransaction(this, gestures,
                    createDetail = { createDynamicDetailTransaction(this, gestures, ocr) },
                    expectedId = expected)
            },
            createConversation = { entry -> createConversationTransaction(this, gestures, entry) },
            createMessage = { target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target)
            }, followUps = data, currentChange = ::currentChange,
            awaitChange = { after, timeout -> awaitChange(after, timeout, true) })
        receivedGreetings = ReceivedGreetingsBusiness(this, gestures, data, greetings::read,
            createProfile = { expected ->
                createProfileVisitTransaction(this, gestures,
                    createDetail = { createDynamicDetailTransaction(this, gestures, ocr) },
                    expectedId = expected)
            },
            createConversation = { entry -> createConversationTransaction(this, gestures, entry) },
            createMessage = { target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target)
            }, currentChange = ::currentChange,
            awaitChange = { after, timeout -> awaitChange(after, timeout, true) })
        nearbyBrowse = NearbyBrowseBusiness(this, gestures,
            createProfile = {
                createProfileVisitTransaction(this, gestures,
                    createDetail = {
                        createDynamicDetailTransaction(this, gestures, ocr)
                    })
            })
        dynamicBrowsing = DynamicBrowsingBusiness(this, gestures, ocr = ocr)
        synchronized(nativeChange) {
            connected = true
            boundary = changeMarker
        }
        businessThread = Executors.newSingleThreadExecutor().also { worker ->
            worker.execute {
                while (true) {
                    synchronized(nativeChange) {
                        while (connected && (!running || changeMarker == boundary)) {
                            try {
                                if (!running) nativeChange.wait()
                                else awaitChange(boundary)
                            } catch (_: InterruptedException) {
                                if (!connected) return@execute
                            }
                        }
                        if (!connected) return@execute
                        boundary = changeMarker
                        executingThread = Thread.currentThread()
                    }
                    try {
                        if (running && !Thread.currentThread().isInterrupted) privateMessages?.execute()
                        if (running && !Thread.currentThread().isInterrupted) receivedGreetings?.execute()
                        if (running && !Thread.currentThread().isInterrupted) nearbyBrowse?.execute()
                        if (running && !Thread.currentThread().isInterrupted) dynamicBrowsing?.execute()
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    } catch (failure: RuntimeException) {
                        RuntimeLog.fault("原生服务", "业务线程中断", failure.javaClass.simpleName)
                    } finally {
                        synchronized(nativeChange) {
                            executingThread = null
                            Thread.interrupted()
                        }
                    }
                }
            }
        }
        RuntimeLog.normal("原生服务", "连接", "target=$targetPackage")
        onRunFactsChanged?.invoke()
    }

    private fun configureEvents() {
        val config = serviceInfo
        config.packageNames = null
        config.eventTypes = EVENTS
        serviceInfo = config
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val received = android.os.SystemClock.elapsedRealtime()
        val windowChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val eventPackage = event.packageName?.toString()
        val captureSessionId = wechatCaptureSessionId
        // Event metadata only filters unrelated content; the active root remains authoritative.
        if (!windowChanged && eventPackage != null && eventPackage != targetPackage &&
            !(captureSessionId != null && eventPackage == WECHAT_OBSERVATION_PACKAGE)) return
        val activeRootStarted = if (captureSessionId != null) android.os.SystemClock.elapsedRealtime() else null
        val root = rootInActiveWindow
        val activeRootWindowId: Int?
        val activePackage = try {
            activeRootWindowId = if (captureSessionId != null) root?.windowId else null
            root?.packageName?.toString()
        } finally {
            @Suppress("DEPRECATION")
            root?.recycle()
        }
        val activeRootFinished = if (activeRootStarted != null) android.os.SystemClock.elapsedRealtime() else null
        val belongsToTarget = activePackage == targetPackage
        val changed = targetWindow != belongsToTarget
        synchronized(nativeChange) {
            if (!connected) return
            targetWindow = belongsToTarget
            if (running && belongsToTarget) {
                changeMarker++
                nativeChange.notifyAll()
            } else if (running && changed) {
                nativeChange.notifyAll()
            }
        }
        if (changed || windowChanged) onRunFactsChanged?.invoke()
        var snapshotEventId: String? = null
        var wechatListBounds: android.graphics.Rect? = null
        var wechatListFacts: com.freedom.transactions.wechat.WechatScreenshot.ListFacts? = null
        // Window transitions and missing package facts are evidence, not content authorization.
        if (captureSessionId != null && captureSessionId == wechatCaptureSessionId && (windowChanged ||
                eventPackage == WECHAT_OBSERVATION_PACKAGE ||
                (eventPackage == null && (activePackage == WECHAT_OBSERVATION_PACKAGE || activePackage == null)))) {
            try {
                val eventSequence = ++researchEventSequence
                val eventId = "$researchEventStreamId:$eventSequence"
                val facts = org.json.JSONObject()
                    .put("captureSessionId", captureSessionId)
                    .put("eventId", eventId)
                    .put("eventStreamId", researchEventStreamId)
                    .put("eventSequence", eventSequence)
                    .put("eventType", event.eventType)
                    .put("eventTime", event.eventTime)
                    .put("receivedElapsedRealtime", received)
                    .put("packageName", eventPackage ?: org.json.JSONObject.NULL)
                    .put("eventWindowId", event.windowId)
                    .put("activePackage", activePackage ?: org.json.JSONObject.NULL)
                    .put("activeRootWindowId", activeRootWindowId ?: org.json.JSONObject.NULL)
                    .put("activeRootCaptureStartedElapsedRealtime", activeRootStarted)
                    .put("activeRootCaptureMs", if (activeRootFinished != null && activeRootStarted != null)
                        activeRootFinished - activeRootStarted else org.json.JSONObject.NULL)
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    facts.put("windowChanges", event.windowChanges)
                }
                val captureRecordAttributes =
                    (eventPackage == WECHAT_OBSERVATION_PACKAGE || eventPackage == null) &&
                    (activePackage == WECHAT_OBSERVATION_PACKAGE || activePackage == null)
                facts.put("recordAttributesCaptured", captureRecordAttributes)
                if (captureRecordAttributes) {
                    val attributes = nativeRecordFacts(event, eventPackage == WECHAT_OBSERVATION_PACKAGE && activePackage == WECHAT_OBSERVATION_PACKAGE)
                    val keys = attributes.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        facts.put(key, attributes.get(key))
                    }
                    facts.put("action", event.action)
                        .put("movementGranularity", event.movementGranularity)
                        .put("contentChangeTypes", event.contentChangeTypes)
                        .put("recordCount", event.recordCount)
                    val records = org.json.JSONArray()
                    for (index in 0 until event.recordCount) {
                        val record = event.getRecord(index)
                        records.put(nativeRecordFacts(record, eventPackage == WECHAT_OBSERVATION_PACKAGE && activePackage == WECHAT_OBSERVATION_PACKAGE)
                            .put("index", index)
                            .put("source", nativeSourceFacts(record)))
                    }
                    facts.put("records", records)
                }
                if (captureRecordAttributes) {
                    facts.put("source", nativeSourceFacts(event))
                } else {
                    facts.put("source", org.json.JSONObject().put("status", "NOT_REQUESTED"))
                }
                if (windowChanged) {
                    facts.put("windowFacts", nativeWindowFacts())
                }
                if (captureRecordAttributes && (windowChanged ||
                        event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                        event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                        event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
                        event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                        event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED)) {
                    facts.put("inputFocus", nativeRelatedNodeFacts {
                        findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
                    })
                    facts.put("accessibilityFocus", nativeRelatedNodeFacts {
                        findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                    })
                }
                facts.put("factsCaptureFinishedElapsedRealtime", android.os.SystemClock.elapsedRealtime())
                RuntimeLog.nativeEvent(facts.toString())
                if (activePackage == WECHAT_OBSERVATION_PACKAGE) {
                    snapshotEventId = eventId
                    val node = facts.optJSONObject("source")?.optJSONObject("node")
                    if (node?.optString("className") == "androidx.recyclerview.widget.RecyclerView" &&
                        node.optString("viewIdResourceName") == "com.tencent.mm:id/bp0" &&
                        node.optInt("windowId", -1) == activeRootWindowId) {
                        wechatListFacts = com.freedom.transactions.wechat.WechatScreenshot.ListFacts(
                            event.eventType, event.contentChangeTypes, event.itemCount, event.fromIndex, event.toIndex)
                        val rect = node.optJSONArray("boundsInScreen")
                        if (rect != null && rect.length() == 4) {
                            wechatListBounds = android.graphics.Rect(rect.getInt(0), rect.getInt(1),
                                rect.getInt(2), rect.getInt(3)).takeUnless { it.isEmpty }
                        }
                    }
                }
            } catch (failure: Exception) {
                RuntimeLog.nativeEvent(org.json.JSONObject().put("captureSessionId", captureSessionId)
                    .put("eventSequence", researchEventSequence).put("errorType", failure.javaClass.name).toString())
            }
        }
        if (activePackage == WECHAT_OBSERVATION_PACKAGE) {
            if (captureSessionId != null && captureSessionId == wechatCaptureSessionId && snapshotEventId != null) {
                RuntimeLog.snapshot(this, activePackage, event, received, snapshotEventId)
                if (eventPackage == WECHAT_OBSERVATION_PACKAGE && activeRootWindowId != null &&
                    (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                        event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
                        event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)) {
                    wechatScreenshot?.capture(captureSessionId, snapshotEventId, activeRootWindowId, received, wechatListBounds, wechatListFacts) {
                        wechatCaptureSessionId == captureSessionId
                    }
                }
            }
        } else if (activePackage != null && belongsToTarget) {
            RuntimeLog.snapshot(this, activePackage, event, received)
        }
    }

    // Capture public record facts from the authorized test window; omit password text.
    private fun nativeRecordFacts(record: android.view.accessibility.AccessibilityRecord, includeText: Boolean): org.json.JSONObject {
        val facts = org.json.JSONObject()
            .put("className", record.className?.toString() ?: org.json.JSONObject.NULL)
            .put("checked", record.isChecked)
            .put("enabled", record.isEnabled)
            .put("password", record.isPassword)
            .put("fullScreen", record.isFullScreen)
            .put("scrollable", record.isScrollable)
            .put("itemCount", record.itemCount)
            .put("currentItemIndex", record.currentItemIndex)
            .put("fromIndex", record.fromIndex)
            .put("toIndex", record.toIndex)
            .put("scrollX", record.scrollX)
            .put("scrollY", record.scrollY)
            .put("maxScrollX", record.maxScrollX)
            .put("maxScrollY", record.maxScrollY)
            .put("addedCount", record.addedCount)
            .put("removedCount", record.removedCount)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            facts.put("scrollDeltaX", record.scrollDeltaX)
            facts.put("scrollDeltaY", record.scrollDeltaY)
        }
        if (includeText && !record.isPassword) {
            facts.put("text", org.json.JSONArray(record.text.map { it?.toString() }))
                .put("beforeText", record.beforeText?.toString() ?: org.json.JSONObject.NULL)
                .put("contentDescription", record.contentDescription?.toString() ?: org.json.JSONObject.NULL)
        }
        return facts
    }

    @Suppress("DEPRECATION")
    private fun nativeSourceFacts(record: android.view.accessibility.AccessibilityRecord): org.json.JSONObject {
        val started = android.os.SystemClock.elapsedRealtime()
        val result = org.json.JSONObject().put("captureStartedElapsedRealtime", started)
        try {
            val source = record.source
            if (source == null) return result.put("status", "NULL")
                .put("node", org.json.JSONObject.NULL)
            try {
                val packageName = source.packageName?.toString()
                result.put("packageName", packageName ?: org.json.JSONObject.NULL)
                    .put("windowId", source.windowId)
                if (packageName != WECHAT_OBSERVATION_PACKAGE) {
                    return result.put("status", "PACKAGE_UNCONFIRMED")
                }
                val node = nativeNodeFacts(source, packageName)
                result.put("node", node)
                result.put("parent", nativeRelatedNodeFacts { source.parent })
                val children = org.json.JSONArray()
                val childCount = node.getInt("childCount")
                for (index in 0 until childCount) {
                    children.put(nativeRelatedNodeFacts { source.getChild(index) }
                        .put("index", index))
                }
                result.put("children", children)
                return result.put("status", "CAPTURED")
            } finally {
                source.recycle()
            }
        } catch (failure: Exception) {
            return result.put("status", "FAILED")
                .put("errorType", failure.javaClass.name)
        } finally {
            result.put("captureMs", android.os.SystemClock.elapsedRealtime() - started)
        }
    }

    private fun nativeNodeFacts(node: android.view.accessibility.AccessibilityNodeInfo, packageName: String): org.json.JSONObject {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        val actions = org.json.JSONArray()
        for (action in node.actionList) actions.put(action.id)
        return org.json.JSONObject()
            .put("packageName", packageName)
            .put("windowId", node.windowId)
            .put("className", node.className?.toString() ?: org.json.JSONObject.NULL)
            .put("viewIdResourceName", node.viewIdResourceName ?: org.json.JSONObject.NULL)
            .put("boundsInScreen", org.json.JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom))
            .put("password", node.isPassword)
            .put("text", if (node.isPassword) org.json.JSONObject.NULL else node.text?.toString() ?: org.json.JSONObject.NULL)
            .put("contentDescription", if (node.isPassword) org.json.JSONObject.NULL else node.contentDescription?.toString() ?: org.json.JSONObject.NULL)
            .put("clickable", node.isClickable)
            .put("longClickable", node.isLongClickable)
            .put("scrollable", node.isScrollable)
            .put("enabled", node.isEnabled)
            .put("visibleToUser", node.isVisibleToUser)
            .put("editable", node.isEditable)
            .put("focused", node.isFocused)
            .put("focusable", node.isFocusable)
            .put("accessibilityFocused", node.isAccessibilityFocused)
            .put("selected", node.isSelected)
            .put("checkable", node.isCheckable)
            .put("checked", node.isChecked)
            .put("childCount", node.childCount)
            .put("actions", actions)
    }

    @Suppress("DEPRECATION")
    private fun nativeRelatedNodeFacts(acquire: () -> android.view.accessibility.AccessibilityNodeInfo?): org.json.JSONObject {
        val started = android.os.SystemClock.elapsedRealtime()
        val result = org.json.JSONObject().put("captureStartedElapsedRealtime", started)
        try {
            val node = acquire() ?: return result.put("status", "NULL")
                .put("node", org.json.JSONObject.NULL)
            try {
                val packageName = node.packageName?.toString()
                result.put("packageName", packageName ?: org.json.JSONObject.NULL)
                    .put("windowId", node.windowId)
                if (packageName != WECHAT_OBSERVATION_PACKAGE) {
                    return result.put("status", "PACKAGE_UNCONFIRMED")
                }
                val facts = nativeNodeFacts(node, packageName)
                result.put("node", facts)
                return result.put("status", "CAPTURED")
            } finally {
                node.recycle()
            }
        } catch (failure: Exception) {
            return result.put("status", "FAILED")
                .put("errorType", failure.javaClass.name)
        } finally {
            result.put("captureMs", android.os.SystemClock.elapsedRealtime() - started)
        }
    }

    @Suppress("DEPRECATION")
    private fun nativeWindowFacts(): org.json.JSONObject {
        val started = android.os.SystemClock.elapsedRealtime()
        val result = org.json.JSONObject().put("captureStartedElapsedRealtime", started)
        val entries = org.json.JSONArray()
        result.put("windows", entries)
        try {
            val nativeWindows = windows
            try {
                result.put("windowCount", nativeWindows.size)
                for ((index, window) in nativeWindows.withIndex()) {
                    val entry = org.json.JSONObject().put("index", index)
                    entries.put(entry)
                    try {
                        val bounds = android.graphics.Rect()
                        window.getBoundsInScreen(bounds)
                        entry.put("id", window.id)
                            .put("type", window.type)
                            .put("layer", window.layer)
                            .put("boundsInScreen", org.json.JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom))
                            .put("active", window.isActive)
                            .put("focused", window.isFocused)
                            .put("accessibilityFocused", window.isAccessibilityFocused)
                        if (android.os.Build.VERSION.SDK_INT >= 30) {
                            entry.put("displayId", window.displayId)
                        } else {
                            entry.put("displayId", org.json.JSONObject.NULL)
                        }
                        entry.put("root", nativeRelatedNodeFacts { window.root })
                        entry.put("status", "CAPTURED")
                    } catch (failure: Exception) {
                        entry.put("status", "FAILED").put("errorType", failure.javaClass.name)
                    }
                }
            } finally {
                nativeWindows.forEach { it.recycle() }
            }
            result.put("status", "CAPTURED")
        } catch (failure: Exception) {
            result.put("status", "FAILED").put("errorType", failure.javaClass.name)
        } finally {
            result.put("captureMs", android.os.SystemClock.elapsedRealtime() - started)
        }
        return result
    }

    override fun onInterrupt() {
        // Interrupt is not evidence of an unbind or revoked permission.
    }

    private fun disconnect() {
        synchronized(nativeChange) {
            connected = false
            wechatCaptureSessionId = null
            running = false
            targetWindow = false
            executingThread?.interrupt()
            nativeChange.notifyAll()
        }
        if (nativeService === this) {
            nativeService = null
            onRunFactsChanged?.invoke()
            RuntimeLog.normal("原生服务", "断开", "原生服务连接已解除")
        }
        wechatScreenshot?.close()
        wechatScreenshot = null
        businessThread?.shutdownNow()
        businessThread = null
        privateMessages = null
        receivedGreetings = null
        nearbyBrowse = null
        dynamicBrowsing = null
        gesture?.close()
        gesture = null
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }
}
