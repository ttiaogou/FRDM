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
        private const val EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_SELECTED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED

        @Volatile
        private var nativeService: FreedomAccessibilityService? = null

        val isConnected: Boolean get() = nativeService != null

        // Test branch only: one explicit foreground request, no armed future-page task.
        fun requestInputComparison(onFinished: (Boolean) -> Unit): Boolean =
            nativeService?.submitInputComparison(onFinished) == true

        fun requestNodeSnapshot(completed: (Boolean) -> Unit) {
            val service = nativeService
            if (service == null) completed(false)
            else RuntimeLog.snapshotNodes(service, completed)
        }

        @Volatile
        var targetPackage: String = DEFAULT_TARGET
            private set

        fun setTargetPackage(packageName: String) {
            if (packageName == targetPackage) return
            nativeService?.applyTarget(packageName)
            targetPackage = packageName
        }
    }

    private val nativeChange = Object()
    private var changeMarker = 0L
    private var connected = false
    private var comparisonRunning = false

    private fun submitInputComparison(onFinished: (Boolean) -> Unit): Boolean = synchronized(nativeChange) {
        val worker = businessThread ?: return@synchronized false
        if (!connected || comparisonRunning || targetPackage != DEFAULT_TARGET) return@synchronized false
        comparisonRunning = true
        try {
            worker.execute {
                var admitted = false
                try {
                    RuntimeLog.normal("输入对照测试", "开始", "T08-R1; EVENT_DRIVEN_TRAVERSAL")
                    admitted = true
                    var boundary = currentChange()
                    do {
                        privateMessages?.execute()
                        receivedGreetings?.execute()
                        if (!awaitChange(boundary)) break
                        boundary = currentChange()
                    } while (!Thread.currentThread().isInterrupted)
                    RuntimeLog.normal("输入对照测试", "结束", "T08-R1; BUSINESS_LOOP_RETURNED")
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (failure: RuntimeException) {
                    RuntimeLog.fault("输入对照测试", "执行结果", failure.javaClass.simpleName, this)
                } finally {
                    synchronized(nativeChange) { comparisonRunning = false }
                    onFinished(admitted)
                }
            }
            true
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            comparisonRunning = false
            false
        }
    }

    private fun currentChange(): Long = synchronized(nativeChange) { changeMarker }

    /** A notification is not a page or action result. No nodes are held by this monitor. */
    private fun awaitChange(after: Long, timeoutMs: Long? = null): Boolean {
        require(timeoutMs == null || timeoutMs >= 0)
        val start = android.os.SystemClock.elapsedRealtime()
        synchronized(nativeChange) {
            while (connected && changeMarker == after) {
                if (timeoutMs == null) {
                    nativeChange.wait()
                } else {
                    val remaining = timeoutMs - (android.os.SystemClock.elapsedRealtime() - start)
                    if (remaining <= 0) return false
                    nativeChange.wait(remaining)
                }
            }
            return connected && changeMarker != after
        }
    }

    private var businessThread: ExecutorService? = null
    private var gesture: GestureApi? = null
    private var privateMessages: PrivateMessagesBusiness? = null
    private var receivedGreetings: ReceivedGreetingsBusiness? = null
    private var nearbyBrowse: NearbyBrowseBusiness? = null
    private var dynamicBrowsing: DynamicBrowsingBusiness? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        applyTarget(targetPackage)
        if (nativeService === this) return
        nativeService?.disconnect()
        nativeService = this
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
                    createDetail = { regions -> createDynamicDetailTransaction(this, gestures, ocr, regions) },
                    expectedId = expected)
            },
            createConversation = { entry -> createConversationTransaction(this, gestures, entry) },
            createMessage = { target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target)
            }, followUps = data)
        receivedGreetings = ReceivedGreetingsBusiness(this, gestures, data, greetings::read,
            createProfile = { expected ->
                createProfileVisitTransaction(this, gestures,
                    createDetail = { regions -> createDynamicDetailTransaction(this, gestures, ocr, regions) },
                    expectedId = expected)
            },
            createConversation = { entry -> createConversationTransaction(this, gestures, entry) },
            createMessage = { target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target)
            }, currentChange = ::currentChange, awaitChange = ::awaitChange)
        nearbyBrowse = NearbyBrowseBusiness(this, gestures,
            createProfile = {
                createProfileVisitTransaction(this, gestures,
                    createDetail = { regions ->
                        createDynamicDetailTransaction(this, gestures, ocr, regions)
                    })
            })
        dynamicBrowsing = DynamicBrowsingBusiness(this, gestures,
            currentChange = ::currentChange, awaitChange = ::awaitChange, ocr = ocr)
        businessThread = Executors.newSingleThreadExecutor()
        synchronized(nativeChange) { connected = true }
        // No automatic business submission in this test build. The overlay submits one task.
        RuntimeLog.normal("原生服务", "连接", "target=$targetPackage")
    }

    private fun applyTarget(packageName: String) {
        val config = serviceInfo
        config.packageNames = arrayOf(packageName)
        config.eventTypes = EVENTS
        serviceInfo = config
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() != targetPackage) return
            synchronized(nativeChange) {
                if (connected) {
                    changeMarker++
                    nativeChange.notifyAll()
                }
            }
        } finally {
            @Suppress("DEPRECATION")
            root.recycle()
        }
    }

    override fun onInterrupt() {
        // Interrupt is not evidence of an unbind or revoked permission.
    }

    private fun disconnect() {
        synchronized(nativeChange) {
            connected = false
            nativeChange.notifyAll()
        }
        if (nativeService === this) {
            nativeService = null
            RuntimeLog.normal("原生服务", "断开", "原生服务连接已解除")
        }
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
