package com.freedom.features.aireply.receivedgreetings

/** Ephemeral evidence from the existing verified greeting row/contact binding. Never a UI permit. */
data class GreetingReplySource(val rowKeyHash: String, val platformContactId: String)
