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
import com.freedom.transactions.wechat.WechatMessageTransaction
import com.freedom.transactions.profile.createProfileVisitTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.gesture.api.AndroidGestureSystem
import com.freedom.gesture.api.GestureApi

/** Native service connection and event configuration. */
class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        private val supportedPackages = setOf("com.immomo.momo", "com.tencent.mm")
        private const val EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_SELECTED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED

        @Volatile
        private var nativeService: FreedomAccessibilityService? = null

        var onRunFactsChanged: (() -> Unit)? = null
        val isConnected: Boolean get() = nativeService != null
        val isRunning: Boolean get() = nativeService?.running == true
        val isTargetWindow: Boolean get() = nativeService?.targetWindow == true

        fun startBusiness(): Boolean = nativeService?.setRunning(true) == true
        fun stopBusiness() { nativeService?.setRunning(false) }

    }

    private val wechatMessage = WechatMessageTransaction()
    private var wechatPage: WechatMessageTransaction.Page? = null
    @Volatile private var activePackage: String? = null

    private val nativeChange = Object()
    private var changeMarker = 0L
    private var boundary = 0L
    private var connected = false
    @Volatile private var running = false
    @Volatile private var targetWindow = false
    private var executingThread: Thread? = null

    private fun setRunning(value: Boolean): Boolean = synchronized(nativeChange) {
        if (!connected) return false
        if (running == value) return true
        running = value
        boundary = changeMarker
        wechatPage = null
        if (!value) executingThread?.interrupt()
        nativeChange.notifyAll()
        true
    }

    private fun currentChange(): Long = synchronized(nativeChange) { changeMarker }

    /** A notification is not a page or action result. No nodes are held by this monitor. */
    private fun awaitChange(after: Long): Boolean = synchronized(nativeChange) {
        while (connected && running && !Thread.currentThread().isInterrupted &&
            changeMarker == after) {
            nativeChange.wait()
        }
        connected && running && !Thread.currentThread().isInterrupted && changeMarker != after
    }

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
            awaitChange = ::awaitChange)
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
            awaitChange = ::awaitChange)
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
                    val page = synchronized(nativeChange) {
                        while (connected && (!running || !targetWindow || changeMarker == boundary)) {
                            try {
                                nativeChange.wait()
                            } catch (_: InterruptedException) {
                                if (!connected) return@execute
                            }
                        }
                        if (!connected) return@execute
                        boundary = changeMarker
                        executingThread = Thread.currentThread()
                        wechatPage.also { wechatPage = null }
                    }
                    try {
                        if (page != null && running && activePackage == "com.tencent.mm" && !Thread.currentThread().isInterrupted) {
                            val observed = boundary
                            val messages = wechatMessage.read(this, ocr, page) {
                                running && activePackage == "com.tencent.mm" && currentChange() == observed
                            }
                            if (messages != null) RuntimeLog.normal("微信消息事务", "消息解析完成", "条数=${messages.size}")
                        }
                        if (running && activePackage == "com.immomo.momo" && !Thread.currentThread().isInterrupted) privateMessages?.execute()
                        if (running && activePackage == "com.immomo.momo" && !Thread.currentThread().isInterrupted) receivedGreetings?.execute()
                        if (running && activePackage == "com.immomo.momo" && !Thread.currentThread().isInterrupted) nearbyBrowse?.execute()
                        if (running && activePackage == "com.immomo.momo" && !Thread.currentThread().isInterrupted) dynamicBrowsing?.execute()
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
        RuntimeLog.normal("原生服务", "连接", "无障碍服务已连接")
        onRunFactsChanged?.invoke()
    }

    private fun configureEvents() {
        val config = serviceInfo
        config.packageNames = null
        config.eventTypes = EVENTS
        serviceInfo = config
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val windowChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        val eventPackage = event.packageName?.toString()
        // Event metadata only filters unrelated content; the active root remains authoritative.
        if (!windowChanged && eventPackage != null && eventPackage !in supportedPackages) return
        val root = rootInActiveWindow
        var page: WechatMessageTransaction.Page? = null
        val packageName = root?.packageName?.toString()
        val belongsToTarget = try {
            val activePackage = packageName
            if (running && activePackage == "com.tencent.mm" && root != null) {
                wechatMessage.recognize(event, activePackage, root.windowId)?.let {
                    page = WechatMessageTransaction.Page(root.windowId, it)
                }
            }
            activePackage in supportedPackages
        } finally {
            @Suppress("DEPRECATION")
            root?.recycle()
        }
        val changed = targetWindow != belongsToTarget
        synchronized(nativeChange) {
            if (!connected) return
            targetWindow = belongsToTarget
            activePackage = packageName
            wechatPage = if (running) page else null
            if (running && (belongsToTarget || changed)) {
                changeMarker++
                nativeChange.notifyAll()
            }
        }
        if (changed || windowChanged) onRunFactsChanged?.invoke()
    }

    override fun onInterrupt() {
        // Interrupt is not evidence of an unbind or revoked permission.
    }

    private fun disconnect() {
        synchronized(nativeChange) {
            connected = false
            running = false
            targetWindow = false
            activePackage = null
            wechatPage = null
            executingThread?.interrupt()
            nativeChange.notifyAll()
        }
        if (nativeService === this) {
            nativeService = null
            onRunFactsChanged?.invoke()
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
