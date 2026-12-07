package com.freedom.ui

import android.content.Context
import android.widget.FrameLayout
import com.freedom.ui.aimodel.AiModelPage
import com.freedom.ui.calibration.CalibrationPreview
import com.freedom.ui.personalization.PersonalizationPage
import com.freedom.ui.home.HomePage
import com.freedom.ui.ocr.OcrPreviewScreens
import com.freedom.ui.settings.MenuDestination
import com.freedom.ui.settings.SettingsMenu

/** Minimal UI mount point; page composition and navigation live here, not in the Activity. */
class UiHost(context: Context) : FrameLayout(context) {
    private var floatingPreviewEnabled = true
    private lateinit var homePage: HomePage

    init {
        homePage = HomePage(context,
            onOpenMenu = { openMenu() },
            onOpenPersonalization = { openPersonalization() })
        display(homePage)
    }

    private fun display(view: android.view.View) {
        removeAllViews()
        addView(view, LayoutParams(-1, -1))
    }

    private fun openPersonalization() {
        display(PersonalizationPage(context) { display(homePage) })
    }

    private fun openMenu() {
        SettingsMenu(context, floatingPreviewEnabled,
            onFloatingChanged = { floatingPreviewEnabled = it },
            onDestination = { destination ->
                when (destination) {
                    MenuDestination.AI_MODEL -> display(AiModelPage(context) { display(homePage) })
                    MenuDestination.CALIBRATION -> CalibrationPreview.show(context)
                    MenuDestination.OCR -> OcrPreviewScreens(context).showManager()
                }
            }
        ).show()
    }
}
