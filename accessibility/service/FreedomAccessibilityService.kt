package com.freedom.accessibility.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.freedom.observation.api.Observation
import java.io.File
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
import com.freedom.observation.event.RoundOrigin
import com.freedom.observation.event.ObservationLevel
import com.freedom.observation.event.ObservationResult
import com.freedom.observation.event.ObservationRecord
import com.freedom.gesture.api.AndroidGestureSystem
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureStatus
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationFailureClass

/** Native service connection and event configuration. */
class FreedomAccessibilityService : AccessibilityService() {
    companion object {
        const val DEFAULT_TARGET = "com.immomo.momo"
        private const val TAG = "FreedomAccessibility"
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

    private val nativeChange = Object()
    private var changeMarker = 0L
    private var connected = false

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
    private var observation: Observation? = null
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
        val archive = runCatching { Observation.forProcess(File(filesDir, "observation")) }.getOrNull()
        observation = archive
        archive?.bindNativeService(this)
        val gestures = AndroidGestureSystem.create(this) { result, late ->
            archive?.submit(ObservationRecord(
                if (result.faultConfirmed) ObservationLevel.WARN else ObservationLevel.INFO,
                "gesture.execution", if (late) "ACTION_LATE_RESULT" else "ACTION_RESULT",
                when (result.status) {
                    GestureStatus.COMPLETED -> ObservationResult.SUCCESS
                    GestureStatus.CANCELLED -> ObservationResult.CANCELLED
                    GestureStatus.UNKNOWN -> ObservationResult.UNKNOWN
                    else -> ObservationResult.FAILURE
                },
                reason = result.reason,
                correlation = ObservationCorrelation(actionId = result.id),
                faultClass = ObservationFailureClass.UNKNOWN.takeIf { result.faultConfirmed },
                nonSensitiveContentConfirmed = true
            ), sourceService = this)
        }
        gesture = gestures
        val data = ConversationData.forProcess(this, archive)
        val input = TextInput(observation = archive)
        val ai = AiModelSystem.forProcess(this, observation = archive)
        val ocr = OcrManager.shared(this, observation = archive)
        val greetings = GreetingConfiguration(this)
        privateMessages = PrivateMessagesBusiness(this, gestures, data,
            createConversation = { round, entry ->
                val origin = RoundOrigin("private-messages", round, null)
                createConversationTransaction(this, gestures, entry,
                    createDetail = { source, locate ->
                        createDynamicDetailTransaction(this, gestures, ocr, source, locate, archive, origin, currentChange = ::currentChange, awaitChange = ::awaitChange)
                    }, observation = archive, observationOrigin = origin, currentChange = ::currentChange, awaitChange = ::awaitChange)
            },
            createMessage = { round, target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target, archive,
                    "direct/private-messages/$round")
            }, observation = archive, followUps = data, currentChange = ::currentChange, awaitChange = ::awaitChange)
        receivedGreetings = ReceivedGreetingsBusiness(this, gestures, data, greetings::read,
            createConversation = { round, entry ->
                val origin = RoundOrigin("received-greetings", round, null)
                createConversationTransaction(this, gestures, entry,
                    createDetail = { source, locate ->
                        createDynamicDetailTransaction(this, gestures, ocr, source, locate, archive, origin, currentChange = ::currentChange, awaitChange = ::awaitChange)
                    }, observation = archive, observationOrigin = origin, currentChange = ::currentChange, awaitChange = ::awaitChange)
            },
            createMessage = { round, target ->
                createMessageTransaction(this, gestures, input, ai, data, ocr, target, archive,
                    "direct/received-greetings/$round")
            }, observation = archive, currentChange = ::currentChange, awaitChange = ::awaitChange)
        nearbyBrowse = NearbyBrowseBusiness(this, gestures,
            createProfile = { round, source, locate ->
                val origin = RoundOrigin("nearby-browse", round, null)
                createProfileVisitTransaction(this, gestures, source, locate,
                    createDetail = { parent, regions ->
                        createDynamicDetailTransaction(this, gestures, ocr, parent, regions, archive, origin, currentChange = ::currentChange, awaitChange = ::awaitChange)
                    }, observation = archive, observationOrigin = origin, currentChange = ::currentChange, awaitChange = ::awaitChange)
            }, observation = archive, currentChange = ::currentChange, awaitChange = ::awaitChange)
        dynamicBrowsing = DynamicBrowsingBusiness(this, gestures, observation = archive,
            currentChange = ::currentChange, awaitChange = { after, timeout -> awaitChange(after, timeout) },
            createDetail = { round, source, locate ->
                createDynamicDetailTransaction(this, gestures, ocr, source, locate, archive,
                    RoundOrigin("dynamic-browsing", round, null), currentChange = ::currentChange, awaitChange = ::awaitChange)
            })
        val initial = synchronized(nativeChange) {
            connected = true
            changeMarker
        }
        businessThread = Executors.newSingleThreadExecutor().also { worker ->
            worker.execute {
                var boundary = initial
                try {
                    while (awaitChange(boundary)) {
                        boundary = currentChange()
                        privateMessages?.execute()
                        receivedGreetings?.execute()
                        nearbyBrowse?.execute()
                        dynamicBrowsing?.execute()
                    }
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (failure: RuntimeException) {
                    Log.e(TAG, "business worker stopped", failure)
                }
            }
        }
        Log.i(TAG, "connected target=$targetPackage events=$EVENTS")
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
            Log.d(TAG, "event type=${event.eventType}")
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
        Log.i(TAG, "interrupted")
    }

    private fun disconnect() {
        synchronized(nativeChange) {
            connected = false
            nativeChange.notifyAll()
        }
        if (nativeService === this) {
            nativeService = null
            observation?.bindNativeService(null)
            Log.i(TAG, "disconnected")
        }
        businessThread?.shutdownNow()
        businessThread = null
        privateMessages = null
        receivedGreetings = null
        nearbyBrowse = null
        dynamicBrowsing = null
        gesture?.close()
        gesture = null
        observation = null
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
