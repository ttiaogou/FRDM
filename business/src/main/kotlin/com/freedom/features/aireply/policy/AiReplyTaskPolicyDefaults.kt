package com.freedom.features.aireply.policy

import com.freedom.features.aireply.ai.ModelContextScope

/**
 * Shared declarative context settings; task admission, perception and recovery stay with their
 * production runtime owners.
 */
internal object AiReplyTaskPolicyDefaults {
    val receivedGreetingsContext = ContextPolicy(ModelContextScope.CURRENT_WINDOW_ONLY)
    val privateMessagesContext = ContextPolicy(ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW)
}
