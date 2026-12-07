package com.freedom.adapters.social.momo.shared.sample

import java.io.File

/** Neutral, monitor-scoped access to the current sample run. */
internal data class MomoSampleRunScope(
    val acceptingRecords: Boolean,
    val directory: File?,
    val onArchiveWriteFailure: () -> Unit
)
