package com.freedom.adapters.runtime.android

import android.os.Handler
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import java.util.concurrent.RejectedExecutionException

/** Handler-backed scheduler kept at the Android composition boundary. */
internal class HandlerTaskScheduler(private val handler: Handler) : TaskScheduler {
    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        val runnable = Runnable(task)
        if (!handler.postDelayed(runnable, delayMillis.coerceAtLeast(0L))) {
            throw RejectedExecutionException("Handler rejected delayed task because its Looper is not accepting work")
        }
        return ScheduledTask { handler.removeCallbacks(runnable) }
    }
}
