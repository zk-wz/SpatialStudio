package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.translation.*

/** Shares the screenshot's exact window boundary and keyboard press ownership. */
internal class TranslationWindow(
    private val activity: Activity,
    private val windowId: WindowId? = null,
    private val capture: (((Bitmap) -> Unit) -> Unit)? = null,
) {
    private val provider get() = activity.applicationContext as SpatialWindowHostProvider
    private val model by lazy { ViewModelProvider(activity as ViewModelStoreOwner, TranslationViewModel.Factory(provider))[TranslationViewModel::class.java] }
    private var initialized = false
    private var dismissedKey: Int? = null
    fun key(event: KeyEvent): Boolean {
        val host = provider.windowHost
        if (event.keyCode == dismissedKey) {
            if (event.action == KeyEvent.ACTION_UP) dismissedKey = null
            return true
        }
        if (initialized && model.state.value.visible && event.keyCode in setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                dismissedKey = event.keyCode
                if (event.keyCode != KeyEvent.KEYCODE_BACK || host.backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis())) model.close()
            }
            return true
        }
        if (host.translationShortcutPresses.consumeExisting(event.keyCode, event.downTime, event.action == KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
        if (host.recordingScreenshotShortcut || event.action != KeyEvent.ACTION_DOWN || !provider.translationPreferences.enabled) return false
        val chord = screenshotShortcutFromEvent(event) ?: return false
        val action = TranslationAction.entries.firstOrNull { provider.translationPreferences.binding(it) == chord.wireValue } ?: return false
        if (capture == null && action in setOf(TranslationAction.OCR, TranslationAction.SCREENSHOT)) return false
        host.translationShortcutPresses.claim(event.keyCode, event.downTime)
        if (event.repeatCount == 0) invoke(action)
        return true
    }
    fun invoke(action: TranslationAction) {
        initialized = true
        when (action) {
            TranslationAction.INPUT -> model.open()
            TranslationAction.SELECTION -> {
                val focused = activity.currentFocus as? TextView
                val local = focused?.let { view ->
                    val variation = view.inputType and android.text.InputType.TYPE_MASK_VARIATION
                    val inputClass = view.inputType and android.text.InputType.TYPE_MASK_CLASS
                    if (view.transformationMethod is android.text.method.PasswordTransformationMethod ||
                        inputClass == android.text.InputType.TYPE_CLASS_TEXT && variation in setOf(android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,
                            android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) ||
                        inputClass == android.text.InputType.TYPE_CLASS_NUMBER && variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD) return@let null
                    val start = minOf(view.selectionStart, view.selectionEnd)
                    val end = maxOf(view.selectionStart, view.selectionEnd)
                    if (start >= 0 && end > start && end <= view.text.length) view.text.subSequence(start, end).toString() else null
                }
                model.selection { local ?: windowId?.let { provider.surfaceSink?.selectedText(it) } }
            }
            TranslationAction.OCR, TranslationAction.SCREENSHOT -> {
                model.close()
                capture?.invoke { image -> model.image(image, action == TranslationAction.OCR) }
            }
        }
    }
    fun back(): Boolean {
        if (!initialized || !model.state.value.visible) return false
        if (provider.windowHost.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) model.close()
        return true
    }
    @Composable fun Content() {
        // Instantiate the retained model in composition so an Activity recreation restores its panel.
        val state by model.state.collectAsState()
        if (state.visible) {
            initialized = true
            TranslationPanel(model, state, ::key)
        }
    }
    fun destroy() {
        if (!activity.isChangingConfigurations && initialized) model.close()
    }
}
