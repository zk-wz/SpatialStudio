package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.translation.*

/** Shares the screenshot's exact window boundary and keyboard press ownership. */
internal class TranslationWindow(
    private val activity: Activity,
    private val sourceWindowId: WindowId,
    private val windowId: WindowId? = null,
    val inputController: TranslationInputController = TranslationInputController(),
    private val capture: (((Bitmap) -> Unit) -> Unit)? = null,
) {
    private val provider get() = activity.applicationContext as SpatialWindowHostProvider
    private var modelRef by mutableStateOf<TranslationViewModel?>(null)
    private val model get(): TranslationViewModel {
        val sessions = provider.windowHost.translationSessions
        return modelRef?.takeIf { sessions.owns(sourceWindowId, it) }
            ?: sessions.model(sourceWindowId, this).also { modelRef = it }
    }
    internal val existingModel get() = modelRef?.takeIf {provider.windowHost.translationSessions.owns(sourceWindowId,it)}
        ?: provider.windowHost.translationSessions.existing(sourceWindowId)
    val state get() = model.state
    private val presentation = TranslationPanelLifecycle()
    val sidebarState get() = presentation.state
    private val visibleSession get()=provider.windowHost.translationSessions.existing(sourceWindowId)?.state?.value?.visible==true
    private var dismissedKey: Int? = null
    fun openInput() {
        if (provider.translationPreferences.enabled && !provider.windowHost.recordingShortcut) {
            inputController.allowFocus()
            model.togglePanel()
        }
    }
    fun key(event: KeyEvent): Boolean {
        val host = provider.windowHost
        if (event.keyCode == dismissedKey) {
            if (event.action == KeyEvent.ACTION_UP) dismissedKey = null
            return true
        }
        if (visibleSession && event.keyCode in setOf(KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                dismissedKey = event.keyCode
                if (event.keyCode != KeyEvent.KEYCODE_BACK || host.backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis())) model.close()
            }
            return true
        }
        if (host.translationShortcutPresses.consumeExisting(event.keyCode, event.downTime, event.action == KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
        if (host.recordingShortcut || event.action != KeyEvent.ACTION_DOWN || !provider.translationPreferences.enabled) return false
        val chord = keyboardShortcutFromEvent(event) ?: return false
        val action = TranslationAction.entries.firstOrNull { provider.translationPreferences.binding(it) == chord.wireValue } ?: return false
        if (capture == null && action in setOf(TranslationAction.OCR, TranslationAction.SCREENSHOT)) return false
        host.translationShortcutPresses.claim(event.keyCode, event.downTime)
        if (event.repeatCount == 0) invoke(action)
        return true
    }
    fun invoke(action: TranslationAction) {
        inputController.allowFocus()
        val host = provider.windowHost
        val target = model
        when (action) {
            TranslationAction.INPUT -> target.togglePanel()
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
                target.selection { local ?: windowId?.let { provider.surfaceSink?.selectedText(it) } }
            }
            TranslationAction.OCR, TranslationAction.SCREENSHOT -> {
                // Capturing this independent window must freeze its current content before replacing it.
                if (activity !is TranslationActivity) target.prepareCapture(action == TranslationAction.OCR)
                capture?.invoke { image ->
                    if (host.translationSessions.owns(sourceWindowId, target)) {
                        // Confirming a crop is a new explicit operation after pointer focus left the panel.
                        inputController.allowFocus()
                        target.image(image, action == TranslationAction.OCR)
                    } else image.recycle()
                }
            }
        }
    }
    fun back(): Boolean {
        if (!visibleSession) return false
        if (provider.windowHost.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) model.close()
        return true
    }
    @Composable fun Content() {
        // Instantiate the retained model in composition so an Activity recreation restores its panel.
        val owner = model
        val state by owner.state.collectAsState()
        val shown = remember(owner) { TranslationPanelMotion() }
        var previous by remember(owner) { mutableStateOf<TranslationUiState?>(null) }
        shown.targetState = state.visible
        SideEffect {
            presentation.request(state.visible, state.widthDp)
            if (state.visible) previous = state
        }
        LaunchedEffect(owner, shown, state.visible) {
            if (!state.visible) {
                inputController.blur()
                snapshotFlow { shown.isIdle && !shown.currentState }.first { it }
                previous = null
            }
        }
        if (state.visible || previous != null) {
            val presented = if (state.visible) state else (previous ?: state).copy(visible = false, inputFocusRequest = 0)
            TranslationPanel(owner, presented, shown, ::key, inputController, presentation, detach = { height ->
                runCatching { provider.windowHost.detachTranslation(sourceWindowId, height) }
                    .onSuccess { modelRef = null }
                    .onFailure { android.widget.Toast.makeText(activity, R.string.translation_detach_failed, android.widget.Toast.LENGTH_SHORT).show() }
            }, editorWindow=sourceWindowId)
        }
    }
    fun cancelInput() {dismissedKey=null;inputController.blur()}
    fun destroy() {
        presentation.close()
        if (!activity.isChangingConfigurations && !provider.windowHost.retiringToStage(sourceWindowId)) provider.windowHost.translationSessions.release(sourceWindowId, this)
    }
}
