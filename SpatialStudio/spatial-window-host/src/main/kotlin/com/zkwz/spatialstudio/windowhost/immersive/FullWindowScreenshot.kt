package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment

internal const val SCREENSHOT_PANEL_KEY = "screenshot"

/** One presentation owns the overlay; WindowScreenshot keeps editing/export identical to Shared. */
internal class FullWindowScreenshot(private val scene: ImmersiveScene, val window: ModelWindow) : AutoCloseable {
    val save = ScreenshotSave(scene.activity, "screenshot-${window.id.raw}")
    private val root = object : FrameLayout(scene.activity) {
        init { isFocusableInTouchMode = true }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) scene.focusHardwareKeyboard()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            scene.dispatchKeyboardEvent(event) { super.dispatchKeyEvent(it) }

        override fun dispatchTouchEvent(event: MotionEvent) = dispatchCapture(event)
        override fun dispatchGenericMotionEvent(event: MotionEvent) = dispatchCapture(event)
        private fun dispatchCapture(event: MotionEvent): Boolean {
            val origin = IntArray(2).also(::getLocationInWindow)
            val mapped = MotionEvent.obtain(event)
            mapped.offsetLocation(origin[0].toFloat(), origin[1].toFloat())
            return try { controller.motion(mapped) } finally { mapped.recycle() }
        }
    }
    private fun area(): Rect {
        val viewport = window.committedViewport
        return if (window.hostContent == null && viewport != null)
            Rect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        else Rect(0, 0, window.contentGeometry.widthPx, window.contentGeometry.heightPx)
    }
    val controller: WindowScreenshot
    val translation get() = controller.translation

    /** The attachment has its own native focus. Its focused text child receives keys through this root. */
    fun claimKeyboardFocus(): Boolean =
        controller.active && root.hasWindowFocus() && (root.hasFocus() || root.requestFocus())

    private fun layoutRoot(bounds: Rect) {
        root.measure(View.MeasureSpec.makeMeasureSpec(bounds.width(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(bounds.height(), View.MeasureSpec.EXACTLY))
        root.layout(0, 0, bounds.width(), bounds.height())
    }
    init {
        // The isolated tree has its final initial size before capture starts; first attachment is
        // not a source resize and must not cancel the pending selection.
        val bounds = area()
        layoutRoot(bounds)
        controller = WindowScreenshot(scene.activity, window.id, root,
            contentBounds = { val rect = area(); Rect(0, 0, rect.width(), rect.height()) }, cornerRadiusPx = 0,
            beforeCapture = { layoutRoot(area()); scene.releaseInput(window); scene.keyboard.close(); scene.textInput.blur() },
            backInputCoordinator = scene.host.backInputCoordinator, saveDialog = save,
            allowCaptureShortcut = scene.host.registry.windows.value[window.id]?.contentSource != WindowContentSource.HOST_IMAGE,
            copyToGuest = { scene.sink.clipboardSetImage(it) },
            translationSource = window.id.takeIf { window.hostContent == null },
            onEditorInteraction = { scene.screenshotEdited(window.id) },
            onCaptureEnded = { returnFocus -> scene.screenshotEnded(window, returnFocus) },
            captureFrame = { destination, complete -> capture(destination, complete) })
    }
    private fun capture(destination: Bitmap, complete: (Int) -> Unit) {
        if (window.hostContent == null) window.captureContent(destination,complete)
        else scene.hostRasters[scene.contentKey(window.id)]?.captureFrame(destination,complete)
            ?: complete(PixelCopy.ERROR_SOURCE_NO_DATA)
    }
    @Composable
    fun Content() {
        val active = controller.active
        DisposableEffect(active) {
            val hold = if (active) scene.holdCapture(window.id) else null
            onDispose { hold?.close() }
        }
        val bounds = area()
        LaunchedEffect(bounds) {
            if (root.width != bounds.width() || root.height != bounds.height()) {
                controller.cancel()
                layoutRoot(bounds)
            }
        }
        if (active) {
            val density = LocalDensity.current
            val widthM = if (window.hostContent == null) bounds.width() / window.pixelsPerMeter else window.contentGeometry.widthM
            val placement = ModelPanelPlacement(NormalizedPoint3D.Center, AugmentContentAlignment.Center,
                Vector3.ZERO, null)
            ModelPanel(ModelPanelAnchor.CENTER, modal = true, widthM = widthM, placement = placement,
                onDismiss = controller::cancel, semanticKey = SCREENSHOT_PANEL_KEY, receivesKeyboardInput = true,
                replacesBodyInput = true, presentationGeneration = controller.presentationGeneration,
                motion = WorkspacePanelMotion(0, 0, 1f, 0f)) {
                controller.ControlsPanel(includeTranslationPanel = false)
                AndroidView(factory = { root }, modifier = Modifier.size(
                    with(density) { bounds.width().toDp() }, with(density) { bounds.height().toDp() }))
                save.notice.Content()
                ScreenshotSavePanel(save, owner = window.id)
            }
        } else if (save.notice.visible) {
            val density = LocalDensity.current
            val contentDensity = Density(density.density * window.hostDensityScale, density.fontScale)
            CompositionLocalProvider(LocalDensity provides contentDensity) {
                val placement = ModelPanelPlacement(NormalizedPoint3D.Bottom, AugmentContentAlignment.BottomCenter,
                    Vector3(0f, with(contentDensity) { (-16).dp.toPx() }, 0f), null)
                ModelPanel(ModelPanelAnchor.CENTER, widthM = null, placement = placement) {
                    save.notice.Content(inline = true)
                }
            }
        }
    }
    override fun close() {
        save.cancel()
        save.onDestroy(scene.activity)
        controller.destroy(releaseTranslation = false)
    }
}
