package com.zkwz.spatialstudio.windowhost

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Independent Host window. Its transferred session no longer belongs to the source Activity. */
class TranslationActivity : ComponentActivity() {
    private val spatialDelegate by spatialActivityDelegate()
    private val host get() = (applicationContext as SpatialWindowHostProvider).windowHost
    private var id: WindowId? = null
    private var edgePx = 0
    private var screenshot: WindowScreenshot? by mutableStateOf(null)
    private val translationInput = TranslationInputController()
    private val screenshotSave by lazy { ScreenshotSave(this) }
    internal fun screenshotControllerForDebug(): WindowScreenshot? = if (BuildConfig.DEBUG) screenshot else null
    private fun screenshotController(): WindowScreenshot? {
        screenshot?.let { return it }
        val windowId = id ?: return null
        val root = findViewById<android.widget.FrameLayout>(android.R.id.content) ?: return null
        val provider = applicationContext as SpatialWindowHostProvider
        return WindowScreenshot(this, windowId, root,
            contentBounds = { android.graphics.Rect(edgePx, edgePx, root.width - edgePx, root.height - edgePx) },
            cornerRadiusPx = 0, backInputCoordinator = host.backInputCoordinator,
            saveDialog = screenshotSave, copyToGuest = { provider.surfaceSink?.clipboardSetImage(it) }, translationInput = translationInput
        ).also { screenshot = it }
    }
    private fun close() { id?.let(host::closeWindow) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY) ?: Bundle.EMPTY
        val raw = data.getString(BUNDLE_KEY_WINDOW_ID)
        if (raw.isNullOrBlank() || host.registry.windows.value[WindowId(raw)]?.contentSource != WindowContentSource.HOST_TRANSLATION) { finish(); return }
        val windowId = WindowId(raw)
        id = windowId
        edgePx = data.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX)
        host.bindTranslation(windowId, this)
        bindWindowLabel(host.registry, windowId)
        host.registry.onContainerOpened(windowId)
        spatialDelegate.setSpatialContent()
        // Only first creation consumes the initial size; user resize survives Activity recreation.
        if (savedInstanceState == null) host.resizeTranslation(this, data.getInt(BUNDLE_KEY_WINDOW_WIDTH), data.getInt(BUNDLE_KEY_WINDOW_HEIGHT))
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (screenshot?.platformBack() != true && host.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) close()
            }
        })
    }
    private fun closeKey(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                (event.keyCode != KeyEvent.KEYCODE_BACK || host.backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis()))) close()
            return true
        }
        return false
    }
    private fun translationKey(event: KeyEvent): Boolean = screenshotController()?.key(event) == true || closeKey(event)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = translationKey(event) || super.dispatchKeyEvent(event)
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
        screenshotController()?.motion(event) == true || super.dispatchTouchEvent(event)
    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean =
        screenshotController()?.motion(event) == true || super.dispatchGenericMotionEvent(event)
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) screenshot?.focusLost()
    }
    @Composable internal fun TranslationContent(windowConstraints: @Composable (Modifier, Dp) -> Modifier) {
        val windowId = id ?: return
        val model = remember(windowId) { host.translationSessions.model(windowId) }
        val state by model.state.collectAsStateWithLifecycle()
        LaunchedEffect(state.visible) { if (!state.visible) close() }
        val density = LocalDensity.current
        val edge = with(density) { edgePx.toDp() }
        BoxWithConstraints(windowConstraints(Modifier.fillMaxSize(), edge).padding(edge)) {
            val height = maxHeight
            TranslationPanelBody(model, state, height, ::translationKey, Modifier.fillMaxSize().onSizeChanged {
                model.resize(it.width / density.density, it.height / density.density)
            }, reserveResizeSpace = false, inputController = translationInput, editorWindow=windowId)
        }
        screenshot?.ControlsPanel(includeTranslationPanel = false)
        screenshotSave.notice.Content()
        ScreenshotSavePanel(screenshotSave, owner=id)
    }
    override fun onDestroy() {
        screenshot?.destroy(); screenshot = null
        id?.let { if (host.unbindTranslation(it, this) && !isChangingConfigurations) host.onHostWindowDestroyed(it) }
        super.onDestroy()
    }
}
