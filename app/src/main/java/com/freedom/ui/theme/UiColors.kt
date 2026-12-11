package com.freedom.ui.theme

import android.content.Context
import android.graphics.drawable.GradientDrawable
import com.freedom.R

/** Resource identifiers are the sole source for the frozen UI palette. */
object UiColors {
    val background = R.color.freedom_background
    val surface = R.color.freedom_surface
    val forest = R.color.freedom_forest
    val secondary = R.color.freedom_secondary
    val muted = R.color.freedom_muted
    val divider = R.color.freedom_divider
    val forestDark = R.color.freedom_forest_dark
    val lime = R.color.freedom_lime
    val limeDark = R.color.freedom_lime_dark
    val limeWash = R.color.freedom_lime_wash
    val switchTrackOff = R.color.freedom_switch_track_off
    val error = R.color.freedom_error
    val accentDark = R.color.freedom_accent_dark
    val darkPanel = R.color.freedom_dark_panel
    val panelMuted = R.color.freedom_panel_muted
    val panelDivider = R.color.freedom_panel_divider
    val ageInput = R.color.freedom_age_input
    val ageStroke = R.color.freedom_age_stroke
    val floatingExportStart = R.color.freedom_floating_export_start
    val floatingExportEnd = R.color.freedom_floating_export_end
    val floatingSurfaceEnd = R.color.freedom_floating_surface_end
    val floatingOutline = R.color.freedom_floating_outline
    val runWaiting = R.color.freedom_run_waiting
    val runPressed = R.color.freedom_run_pressed
}

fun Context.color(resource: Int): Int = getColor(resource)

fun Context.roundedBackground(
    color: Int,
    radiusDp: Float,
    strokeColor: Int? = null,
    strokeDp: Float = 1f
) = GradientDrawable().apply {
    setColor(color)
    val density = resources.displayMetrics.density
    cornerRadius = radiusDp * density
    if (strokeColor != null) setStroke((strokeDp * density).toInt().coerceAtLeast(1), strokeColor)
}
