package com.freedom.ui

import android.animation.ArgbEvaluator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.view.WindowInsets
import android.view.View
import android.net.Uri
import android.widget.FrameLayout
import com.freedom.ui.aimodel.AiModelPage
import com.freedom.ui.calibration.CalibrationPreview
import com.freedom.ui.personalization.PersonalizationPage
import com.freedom.ui.home.HomePage
import com.freedom.ui.ocr.OcrPreviewScreens
import com.freedom.ocr.OcrPluginInstallAction
import java.io.File
import com.freedom.ui.settings.MenuDestination
import com.freedom.ui.settings.SettingsMenu
import com.freedom.ui.theme.UiColors
import com.freedom.ui.theme.color

/** Minimal UI mount point; page composition and navigation live here, not in the Activity. */
class UiHost(
    context: Context,
    onExport: () -> Unit,
    private val isFloatingEnabled: () -> Boolean,
    private val onFloatingChanged: (Boolean) -> Unit,
    private val onUiEvent: (String, Boolean, String) -> Unit,
    private val onOcrImagePicker: () -> Boolean,
    private val onOcrSystemInstall: (File, () -> OcrPluginInstallAction) -> OcrPluginInstallAction,
    private val onSystemBarsDark: (Boolean) -> Unit,
    onImageImport: (() -> Unit)? = null,
    onImageClear: (() -> Unit)? = null,
) : FrameLayout(context) {
    private lateinit var homePage: HomePage
    private var ocrScreens: OcrPreviewScreens? = null
    private var settingsMenu: SettingsMenu? = null
    private var personalizationPage: PersonalizationPage? = null
    private var aiPage: AiModelPage? = null
    private val homeColor = context.color(UiColors.background)
    private val menuColor = context.color(UiColors.darkPanel)
    private val barEvaluator = ArgbEvaluator()
    private val barPaint = Paint().apply { color = homeColor }

    init {
        setBackgroundColor(homeColor)
        setWillNotDraw(false)
        setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, ime.bottom))
                WindowInsets.CONSUMED
            } else {
                val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout else null
                setPadding(
                    maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                    maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                    maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                    maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
                )
                insets.consumeSystemWindowInsets()
            }
        }
        homePage = HomePage(
            context,
            onOpenMenu = { openMenu() },
            onOpenPersonalization = { openPersonalization() },
            onOpenExport = onExport,
            onImageImport = onImageImport,
            onImageClear = onImageClear,
            onUiEvent = onUiEvent
        )
        addView(homePage, LayoutParams(-1, -1))
    }

    // System bars are transparent; only the safe content area contains interactive pages.
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val right = width.toFloat()
        val bottom = height.toFloat()
        canvas.drawRect(0f, 0f, right, paddingTop.toFloat(), barPaint)
        canvas.drawRect(0f, bottom - paddingBottom, right, bottom, barPaint)
        canvas.drawRect(0f, 0f, paddingLeft.toFloat(), bottom, barPaint)
        canvas.drawRect(right - paddingRight, 0f, right, bottom, barPaint)
    }

    private fun updateSystemBars(progress: Float) {
        val color = barEvaluator.evaluate(progress.coerceIn(0f, 1f), homeColor, menuColor) as Int
        if (barPaint.color != color) {
            val wasDark = Color.luminance(barPaint.color) < 0.179f
            val dark = Color.luminance(color) < 0.179f
            barPaint.color = color
            if (wasDark != dark) onSystemBarsDark(dark)
            invalidate()
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) onSystemBarsDark(Color.luminance(barPaint.color) < 0.179f)
    }

    fun refreshConnectionState() {
        homePage.refreshConnectionState()
    }

    fun refreshFloatingState() {
        refreshConnectionState()
        settingsMenu?.refreshFloatingState(isFloatingEnabled())
    }

    fun openPersonalization() {
        if (personalizationPage != null || settingsMenu != null) return
        val page = PersonalizationPage(
            context,
            (context.applicationContext as com.freedom.FreedomApplication).aiModel,
            onPresented = { homePage.visibility = View.INVISIBLE },
            onBack = ::closePersonalization
        )
        personalizationPage = page
        homePage.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(page, LayoutParams(-1, -1))
    }

    private fun closePersonalization() {
        val page = personalizationPage ?: return
        personalizationPage = null
        removeView(page)
        homePage.visibility = View.VISIBLE
        homePage.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    val isPersonalizationOpen: Boolean get() = personalizationPage != null

    val isSettingsOpen: Boolean get() = settingsMenu?.isClosing == false

    val settingsDestination: String? get() = settingsMenu?.destination?.name

    fun restoreSettings(destination: String?) {
        openMenu(false)
        MenuDestination.entries.firstOrNull { it.name == destination }?.let {
            settingsMenu?.openDestination(it, animate = false)
        }
    }

    fun back(): Boolean {
        personalizationPage?.let {
            it.requestBack()
            return true
        }
        val menu = settingsMenu ?: return false
        menu.back()
        return true
    }

    private fun disposeOcr() {
        ocrScreens?.dispose()
        ocrScreens = null
    }

    private fun leaveDestination(): Boolean {
        if (aiPage?.requestLeave() == false) return false
        aiPage = null
        disposeOcr()
        return true
    }

    private fun discardSettings() {
        aiPage = null
        disposeOcr()
        settingsMenu?.let { removeView(it) }
        settingsMenu = null
        homePage.translationX = 0f
        updateSystemBars(0f)
    }

    private fun openMenu(animate: Boolean = true) {
        if (settingsMenu != null || personalizationPage != null) return
        val hostWidth = width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val panelWidth = ((hostWidth - paddingLeft - paddingRight).coerceAtLeast(1) * 0.86f).toInt().coerceAtLeast(1)
        val menu = SettingsMenu(
            context, isFloatingEnabled(), panelWidth,
            onUiEvent = onUiEvent,
            onHomeOffset = { offset, progress ->
                homePage.translationX = offset
                updateSystemBars(progress)
            },
            onClosed = { closed ->
                removeView(closed)
                if (settingsMenu === closed) settingsMenu = null
            },
            onFloatingChanged = onFloatingChanged,
            onDestination = { destination, onPresented ->
                when (destination) {
                    MenuDestination.AI_MODEL -> AiModelPage(
                        context,
                        (context.applicationContext as com.freedom.FreedomApplication).aiModel,
                        onSaveFinished = { settingsMenu?.refreshAiStatus() },
                        onPresented = onPresented
                    ).also { aiPage = it }
                    MenuDestination.CALIBRATION -> CalibrationPreview.content(context)
                    MenuDestination.OCR -> {
                        disposeOcr()
                        val screens = OcrPreviewScreens(
                            context,
                            (context.applicationContext as com.freedom.FreedomApplication).ocrManager,
                            com.freedom.ocr.OcrPluginInstaller(context, com.freedom.BuildConfig.OCR_PLUGIN_CATALOG_URL),
                            onOcrImagePicker,
                            onOcrSystemInstall,
                        )
                        ocrScreens = screens
                        screens.managerContent()
                    }
                }
            },
            onLeaveDestination = ::leaveDestination,
            readAiKeyLength = { (context.applicationContext as com.freedom.FreedomApplication).aiModel.settings().keyLength },
        )
        settingsMenu = menu
        addView(menu, LayoutParams(-1, -1))
        menu.open(animate)
    }

    fun onOcrImageSelected(uri: Uri?) {
        ocrScreens?.onImageSelected(uri)
    }

    fun onOcrSystemPackageResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        ocrScreens?.onSystemPackageResult(requestCode, resultCode, data)
    }

    fun refreshFollowUpSettings() = homePage.refreshFollowUpSettings()

    fun onHostResumed() {
        refreshFollowUpSettings()
        refreshFloatingState()
        settingsMenu?.onHostResumed()
        ocrScreens?.onHostResumed()
    }

    fun dispose() {
        closePersonalization()
        discardSettings()
    }
}
