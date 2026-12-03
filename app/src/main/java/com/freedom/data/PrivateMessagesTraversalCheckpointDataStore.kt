package com.freedom.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpoint
import com.freedom.features.aireply.ports.PrivateMessagesTraversalCheckpointRepository
import com.freedom.features.aireply.ports.UnfinishedPrivateSession
import com.freedom.features.aireply.ports.UnfinishedPrivateSessionDisposition

/** SharedPreferences storage for message-list traversal identity/state only. */
internal class PrivateMessagesTraversalCheckpointDataStore(context: Context) : PrivateMessagesTraversalCheckpointRepository {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    // Only changed business memory requires a synchronous disk barrier; unchanged
    // scroll/viewport checkpoints keep the existing inexpensive apply path.
    private var lastDurableBusinessMemory: Pair<String, String>? = null

    @Synchronized override fun load(nowEpochMs: Long): PrivateMessagesTraversalCheckpoint? {
        val raw = preferences.getString(KEY, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val saved = json.optLong("savedAtEpochMs", 0L)
            if (saved <= 0L || nowEpochMs < saved || nowEpochMs - saved > MAX_AGE_MS) {
                clear(); return null
            }
            PrivateMessagesTraversalCheckpoint(
                json.readSet("attemptedSessionKeys"), json.readSet("lockedUnreadSessionKeys"),
                json.readSet("ambiguousSessionIdentityKeys"), json.readList("lastStableVisibleKeys"),
                json.optString("phase", "POSITIONING_AT_BOTTOM"), json.optBoolean("atTop"),
                json.optBoolean("initialInboxPositionCheckCompleted"),
                json.optBoolean("initialUnreadGateSwipeCompleted"),
                json.optBoolean("lockedUnreadSetFinalized"), json.optBoolean("normalInboxHadUnread"),
                json.optBoolean("normalInboxUnreadStateUnknown"), saved,
                json.optString("resumeSessionKey").takeIf(String::isNotBlank),
                json.optString("resumeSessionName").takeIf(String::isNotBlank),
                json.optLong("runGeneration", 0L),
                json.optString("lastSuccessfulTaskId").takeIf(String::isNotBlank),
                json.optString("nextCursorKey").takeIf(String::isNotBlank),
                json.optString("traversalDirection", "BOTTOM_TO_TOP"),
                json.readSet("unresolvedUnknownUnreadKeys"),
                json.readList("unknownUnreadViewportKeys"),
                json.optBoolean("fullListPollingRoundRequired", false),
                json.readSet("unresolvedIncompleteUnreadKeys"),
                json.optBoolean("scanContinuityRecoveryPending", false),
                json.readUnfinishedSessions()
            )
        }.getOrElse { clear(); null }
    }

    @Synchronized override fun save(checkpoint: PrivateMessagesTraversalCheckpoint) {
        val json = JSONObject()
            .put("savedAtEpochMs", System.currentTimeMillis())
            .put("attemptedSessionKeys", JSONArray(checkpoint.attemptedSessionKeys.toList().takeLast(MAX_KEYS)))
            .put("lockedUnreadSessionKeys", JSONArray(checkpoint.lockedUnreadSessionKeys.toList().takeLast(MAX_KEYS)))
            .put("ambiguousSessionIdentityKeys", JSONArray(checkpoint.ambiguousSessionIdentityKeys.toList().takeLast(MAX_KEYS)))
            .put("lastStableVisibleKeys", JSONArray(checkpoint.lastStableVisibleKeys.takeLast(MAX_KEYS)))
            .put("phase", checkpoint.phase).put("atTop", checkpoint.atTop)
            .put("initialInboxPositionCheckCompleted", checkpoint.initialInboxPositionCheckCompleted)
            .put("initialUnreadGateSwipeCompleted", checkpoint.initialUnreadGateSwipeCompleted)
            .put("lockedUnreadSetFinalized", checkpoint.lockedUnreadSetFinalized)
            .put("normalInboxHadUnread", checkpoint.normalInboxHadUnread)
            .put("normalInboxUnreadStateUnknown", checkpoint.normalInboxUnreadStateUnknown)
            .put("resumeSessionKey", checkpoint.resumeSessionKey.orEmpty())
            .put("resumeSessionName", checkpoint.resumeSessionName.orEmpty())
            .put("runGeneration", checkpoint.runGeneration)
            .put("lastSuccessfulTaskId", checkpoint.lastSuccessfulTaskId.orEmpty())
            .put("nextCursorKey", checkpoint.nextCursorKey.orEmpty())
            .put("traversalDirection", checkpoint.traversalDirection)
            .put("unresolvedUnknownUnreadKeys", JSONArray(checkpoint.unresolvedUnknownUnreadKeys.toList().takeLast(MAX_KEYS)))
            .put("unknownUnreadViewportKeys", JSONArray(checkpoint.unknownUnreadViewportKeys.takeLast(MAX_KEYS)))
            .put("fullListPollingRoundRequired", checkpoint.fullListPollingRoundRequired)
            .put("unresolvedIncompleteUnreadKeys", JSONArray(checkpoint.unresolvedIncompleteUnreadKeys.toList().takeLast(MAX_KEYS)))
            .put("scanContinuityRecoveryPending", checkpoint.scanContinuityRecoveryPending)
            .put("unfinishedSessions", JSONArray(checkpoint.unfinishedSessions.map { entry ->
                JSONObject().put("sourceKey", entry.sourceKey).put("titleKey", entry.titleKey)
                    .put("verifiedKey", entry.verifiedKey.orEmpty())
                    .put("conversationKey", entry.conversationKey).put("openedAtMillis", entry.openedAtMillis)
                    .put("disposition", entry.disposition.name)
                    .put("replyRequestKey", entry.replyRequestKey.orEmpty())
            }))
        val businessMemory = json.getJSONArray("unfinishedSessions").toString() to
            checkpoint.lastSuccessfulTaskId.orEmpty()
        val editor = preferences.edit().putString(KEY, json.toString())
        if (lastDurableBusinessMemory != businessMemory) {
            check(editor.commit()) { "Private business memory could not be persisted" }
            lastDurableBusinessMemory = businessMemory
        } else {
            editor.apply()
        }
    }

    @Synchronized override fun clear() {
        lastDurableBusinessMemory = null
        preferences.edit().remove(KEY).apply()
    }

    private fun JSONObject.readUnfinishedSessions(): List<UnfinishedPrivateSession> {
        val array = optJSONArray("unfinishedSessions") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val entry = array.optJSONObject(index) ?: return@mapNotNull null
            val source = entry.optString("sourceKey")
            val title = entry.optString("titleKey")
            val conversation = entry.optString("conversationKey")
            val opened = entry.optLong("openedAtMillis")
            val disposition = runCatching { UnfinishedPrivateSessionDisposition.valueOf(entry.optString("disposition")) }
                .getOrDefault(UnfinishedPrivateSessionDisposition.INTERRUPTED)
            val request = entry.optString("replyRequestKey").takeIf { it.matches(Regex("[0-9a-f]{64}")) }
            // A blank conversation is an explicitly unverified tap intent, never
            // an eligible linked reply/terminal visit. Legacy nonblank entries still load.
            if (source.isBlank() || title.isBlank() || opened <= 0L ||
                (conversation.isBlank() && (!entry.has("conversationKey") ||
                    disposition != UnfinishedPrivateSessionDisposition.INTERRUPTED || request != null))) null
            else UnfinishedPrivateSession(source, title,
                entry.optString("verifiedKey").takeIf(String::isNotBlank), conversation, opened,
                disposition, request)
        }.distinctBy { it.sourceKey }
    }

    private fun JSONObject.readList(key: String): List<String> = readSet(key).toList()
    private fun JSONObject.readSet(key: String): LinkedHashSet<String> {
        val result = LinkedHashSet<String>(); val array = optJSONArray(key) ?: return result
        for (i in 0 until array.length().coerceAtMost(MAX_KEYS)) {
            array.optString(i).takeIf(String::isNotBlank)?.let(result::add)
        }
        return result
    }

    private companion object { const val PREFERENCES = "private_messages_traversal"; const val KEY = "checkpoint_v1"; const val MAX_KEYS = 600; const val MAX_AGE_MS = 24L * 60L * 60L * 1_000L }
}
