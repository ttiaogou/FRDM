package com.freedom.ui

import android.content.Context
import android.net.Uri
import android.widget.FrameLayout
import com.freedom.ui.aimodel.AiModelPage
import com.freedom.ui.calibration.CalibrationPreview
import com.freedom.ui.personalization.PersonalizationPage
import com.freedom.ui.home.HomePage
import com.freedom.ui.ocr.OcrPreviewScreens
import com.freedom.ui.export.ExportPreview
import com.freedom.ui.floating.FloatingPreview
import com.freedom.ui.inspector.InspectorPreview
import com.freedom.ui.settings.MenuDestination
import com.freedom.ui.settings.SettingsMenu

/** Minimal UI mount point; page composition and navigation live here, not in the Activity. */
class UiHost(
    context: Context,
    private val onExport: () -> Unit,
    initialFloatingEnabled: Boolean,
    private val onUiEvent: (String, Boolean, String) -> Unit,
    private val onOcrImagePicker: () -> Boolean,
    private val allowOcrActivityWake: () -> Boolean,
) : FrameLayout(context) {
    private var floatingPreviewEnabled = initialFloatingEnabled
    val isFloatingEnabled: Boolean get() = floatingPreviewEnabled
    private lateinit var homePage: HomePage
    private var currentPage: android.view.View? = null
    private var ocrScreens: OcrPreviewScreens? = null
    private var settingsMenu: SettingsMenu? = null

    init {
        homePage = HomePage(context,
            onOpenMenu = { openMenu() },
            onOpenPersonalization = { openPersonalization() },
            onOpenExport = { showExport() })
        display(homePage)
    }

    private fun display(view: android.view.View) {
        removeAllViews()
        currentPage = view
        addView(view, LayoutParams(-1, -1))
        if (floatingPreviewEnabled && view !is InspectorPreview) attachFloatingPreview()
    }

    private fun attachFloatingPreview() {
        addView(FloatingPreview(context,
            onExport = { showExport() },
            onInspect = { openInspector() }
        ), LayoutParams(-1, -1))
    }

    private fun openInspector() {
        val previous = currentPage ?: homePage
        lateinit var inspector: InspectorPreview
        inspector = InspectorPreview(context) {
            removeView(inspector)
            currentPage = previous
            if (floatingPreviewEnabled) attachFloatingPreview()
        }
        if (childCount > 1) removeViewAt(1)
        addView(inspector, LayoutParams(-1, -1))
    }

    private fun openPersonalization() {
        display(PersonalizationPage(context, (context.applicationContext as com.freedom.FreedomApplication).aiModel) { display(homePage) })
    }

    val isSettingsOpen: Boolean get() = settingsMenu?.isClosing == false

    fun restoreSettings() = openMenu(false)

    fun closeSettings(): Boolean {
        val menu = settingsMenu ?: return false
        menu.close()
        return true
    }

    private fun openMenu(animate: Boolean = true) {
        if (settingsMenu != null) return
        val panelWidth = ((width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels) * 0.86f).toInt()
        val menu = SettingsMenu(context, floatingPreviewEnabled, panelWidth,
            onUiEvent = onUiEvent,
            onClosed = { closed ->
                removeView(closed)
                if (settingsMenu === closed) settingsMenu = null
            },
            onFloatingChanged = { enabled ->
                floatingPreviewEnabled = enabled
                val floating = getChildAt(1) as? FloatingPreview
                if (enabled && floating == null && currentPage !is InspectorPreview) {
                    attachFloatingPreview()
                    settingsMenu?.bringToFront()
                } else if (!enabled && floating != null) removeView(floating)
            },
            onDestination = { destination ->
                when (destination) {
                    MenuDestination.AI_MODEL -> display(AiModelPage(context, (context.applicationContext as com.freedom.FreedomApplication).aiModel) { display(homePage) })
                    MenuDestination.CALIBRATION -> CalibrationPreview.show(context)
                    MenuDestination.OCR -> {
                        ocrScreens?.dispose()
                        ocrScreens = OcrPreviewScreens(
                            context,
                            (context.applicationContext as com.freedom.FreedomApplication).ocrManager,
                            com.freedom.ocr.OcrPluginInstaller(context, com.freedom.BuildConfig.OCR_PLUGIN_CATALOG_URL),
                            onOcrImagePicker,
                            allowOcrActivityWake,
                        ).also { it.showManager() }
                    }
                }
            }
        )
        settingsMenu = menu
        addView(menu, LayoutParams(-1, -1))
        menu.open(animate)
    }

    private fun showExport() { ExportPreview(context, onExport = onExport).show() }

    fun onOcrImageSelected(uri: Uri?) { ocrScreens?.onImageSelected(uri) }

    fun onHostResumed() {
        settingsMenu?.onHostResumed()
        ocrScreens?.onHostResumed()
    }

    fun dispose() {
        settingsMenu?.let { removeView(it) }
        settingsMenu = null
        ocrScreens?.dispose()
        ocrScreens = null
    }
}
