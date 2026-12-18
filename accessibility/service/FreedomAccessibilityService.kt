package com.freedom.accessibility.service

import com.freedom.runtimelog.RuntimeLog

import android.accessibilityservice.AccessibilityService
import android.content.Intent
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

        @Volatile
        var targetPackage: String = DEFAULT_TARGET
            private set

        fun setTargetPackage(packageName: String) {
            if (packageName == targetPackage) return
            nativeService?.applyTarget(packageName)
            targetPackage = packageName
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
            createConversation = { entry ->
                createConversationTransaction(this, gestures, entry,
                    createDetail = { source, locate ->
                        createDynamicDetailTransaction(this, gestures, ocr, source, locate)
                    })
            },
            createMessage = { target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target)
            }, followUps = data)
        receivedGreetings = ReceivedGreetingsBusiness(this, gestures, data, greetings::read,
            createConversation = { entry ->
                createConversationTransaction(this, gestures, entry,
                    createDetail = { source, locate ->
                        createDynamicDetailTransaction(this, gestures, ocr, source, locate)
                    })
            },
            createMessage = { target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target)
            })
        nearbyBrowse = NearbyBrowseBusiness(this, gestures,
            createProfile = { source, threshold, locate ->
                createProfileVisitTransaction(this, gestures, source, locate,
                    createDetail = { parent, regions ->
                        createDynamicDetailTransaction(this, gestures, ocr, parent, regions)
                    }, dynamicCountThreshold = threshold)
            })
        dynamicBrowsing = DynamicBrowsingBusiness(this, gestures,
            createDetail = { source, locate ->
                createDynamicDetailTransaction(this, gestures, ocr, source, locate)
            })
        businessThread = Executors.newSingleThreadExecutor()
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
            businessThread?.execute {
                privateMessages?.execute()
                receivedGreetings?.execute()
                nearbyBrowse?.execute()
                dynamicBrowsing?.execute()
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
