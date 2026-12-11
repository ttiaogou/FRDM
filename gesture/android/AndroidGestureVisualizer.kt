package com.freedom.adapters.accessibility.android

import android.content.Context
import com.freedom.core.accessibility.gesture.GestureCommand
import com.freedom.core.accessibility.gesture.GestureVisualizationPort
import com.freedom.core.accessibility.gesture.GestureVisualizationResult

/** Android accessibility-overlay adapter for the shared screen-gesture visualization port. */
internal class AndroidGestureVisualizer(
    private val serviceContext: Context
) : GestureVisualizationPort {
    private val overlay = GestureTrailOverlay()

    override fun show(command: GestureCommand): GestureVisualizationResult =
        overlay.showGesture(serviceContext, command)

    override fun onCompleted(command: GestureCommand) = overlay.completeGesture(command.id)

    override fun onCancelled(command: GestureCommand) = overlay.cancelGesture(command.id)

    override fun onRejected(
        command: GestureCommand,
        reason: String
    ) = overlay.rejectGesture(command.id, reason)

    override fun onFailed(
        command: GestureCommand,
        reason: String
    ) = overlay.failGesture(command.id, reason)

    override fun clear() = overlay.clear()
}
