package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Submit a frame at the real companion-window size before exposing content across a resize. */
internal suspend fun awaitSidePanelFrame(root: View, size: IntSize, awaitVisualState: Boolean = true, atLeastSize: Boolean = false) {
    // Let Compose apply the transparent visual state before observing its Android drawing pass.
    if (awaitVisualState) withFrameNanos { }
    suspendCancellableCoroutine<Unit> { continuation ->
        val handler = root.handler
        if (!root.isAttachedToWindow || !root.isHardwareAccelerated || handler == null) {
            continuation.cancel(CancellationException("Companion window has no hardware drawing endpoint"))
            return@suspendCancellableCoroutine
        }
        val observer = root.viewTreeObserver
        var submitted = false
        fun matchesSize()=if(atLeastSize)root.width>=size.width && root.height>=size.height
            else root.width==size.width && root.height==size.height
        lateinit var draw: ViewTreeObserver.OnDrawListener
        lateinit var committed: Runnable
        lateinit var attachment: View.OnAttachStateChangeListener
        fun cleanup() {
            if (observer.isAlive) {
                observer.removeOnDrawListener(draw)
                observer.unregisterFrameCommitCallback(committed)
            }
            root.removeOnAttachStateChangeListener(attachment)
        }
        committed = Runnable {
            handler.post {
                if (!continuation.isActive) cleanup()
                else if (matchesSize()) {
                    cleanup()
                    continuation.resume(Unit)
                } else {
                    submitted = false
                    root.postInvalidateOnAnimation()
                }
            }
        }
        draw = ViewTreeObserver.OnDrawListener {
            if (!submitted && matchesSize() && observer.isAlive) {
                submitted = true
                observer.registerFrameCommitCallback(committed)
                root.postInvalidateOnAnimation()
            }
        }
        attachment = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                continuation.cancel(CancellationException("Companion window detached"))
            }
        }
        root.addOnAttachStateChangeListener(attachment)
        observer.addOnDrawListener(draw)
        continuation.invokeOnCancellation { handler.post { cleanup() } }
        root.postInvalidateOnAnimation()
    }
}
