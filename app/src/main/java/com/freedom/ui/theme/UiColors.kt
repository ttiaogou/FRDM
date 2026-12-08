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
    val floatingGreenStart = R.color.freedom_floating_green_start
    val floatingGreenEnd = R.color.freedom_floating_green_end
    val floatingExportStart = R.color.freedom_floating_export_start
    val floatingExportEnd = R.color.freedom_floating_export_end
    val floatingSurfaceEnd = R.color.freedom_floating_surface_end
    val floatingOutline = R.color.freedom_floating_outline
    val inspectorMenu = R.color.freedom_inspector_menu
    val inspectorBorder = R.color.freedom_inspector_border
    val inspectorNode = R.color.freedom_inspector_node
    val inspectorParent = R.color.freedom_inspector_parent
    val inspectorSelected = R.color.freedom_inspector_selected
    val inspectorSelectedFill = R.color.freedom_inspector_selected_fill
    val inspectorMatch = R.color.freedom_inspector_match
    val inspectorRegion = R.color.freedom_inspector_region
    val inspectorPanel = R.color.freedom_inspector_panel
    val inspectorInfo = R.color.freedom_inspector_info
}

fun Context.color(resource: Int): Int = getColor(resource)

fun Context.roundedBackground(color: Int, radiusDp: Float, strokeColor: Int? = null, strokeDp: Float = 1f) =
    GradientDrawable().apply {
        setColor(color)
        val density = resources.displayMetrics.density
        cornerRadius = radiusDp * density
        if (strokeColor != null) setStroke((strokeDp * density).toInt().coerceAtLeast(1), strokeColor)
    }
