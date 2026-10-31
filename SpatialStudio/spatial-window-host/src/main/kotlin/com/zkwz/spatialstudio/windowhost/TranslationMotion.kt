package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.view.View
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@Stable
internal class TranslationPanelMotion {
    val fraction = Animatable(0f)
    var targetState by mutableStateOf(false)
    var ready by mutableStateOf(false)
    val currentState get() = fraction.value > 0f
    val isIdle get() = ready && !fraction.isRunning && fraction.value == if (targetState) 1f else 0f
}

/** Warm the complete UI while transparent, so cold layout/icon work cannot consume its entrance. */
internal suspend fun awaitTranslationContentFrame(root: View) = suspendCancellableCoroutine<Unit> { continuation ->
    var registered = false
    lateinit var frame: Runnable
    lateinit var listener: android.view.ViewTreeObserver.OnGlobalLayoutListener
    fun cleanup() {
        if (root.viewTreeObserver.isAlive) {
            root.viewTreeObserver.removeOnGlobalLayoutListener(listener)
            if (registered) root.viewTreeObserver.unregisterFrameCommitCallback(frame)
        }
    }
    frame = Runnable { cleanup(); if (continuation.isActive) continuation.resume(Unit) }
    fun check() {
        if (!registered && root.isAttachedToWindow && root.width > 0 && root.height > 0) {
            registered = true
            root.viewTreeObserver.registerFrameCommitCallback(frame)
            root.postInvalidateOnAnimation()
        }
    }
    listener = android.view.ViewTreeObserver.OnGlobalLayoutListener { check() }
    root.viewTreeObserver.addOnGlobalLayoutListener(listener)
    check()
    continuation.invokeOnCancellation { root.post { cleanup() } }
}

internal object TranslationMotion {
    const val ENTER_MS = 280
    const val EXIT_MS = 180
    const val CONTENT_MS = 240
    const val FADE_MS = 140
}

/** Keep outgoing content alive while its space and opacity settle. */
@Composable
internal fun TranslationExpand(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(visible = visible, modifier = modifier,
        enter = expandVertically(tween(TranslationMotion.CONTENT_MS), expandFrom = Alignment.Top) + fadeIn(tween(TranslationMotion.FADE_MS)),
        exit = shrinkVertically(tween(TranslationMotion.CONTENT_MS), shrinkTowards = Alignment.Top) + fadeOut(tween(TranslationMotion.FADE_MS))) {
        content()
    }
}

/** Null clears the model immediately, but the previous visual survives its closing transition. */
@Composable
internal fun <T : Any> TranslationOptional(value: T?, content: @Composable (T) -> Unit) {
    val shown = remember { MutableTransitionState(value != null) }
    var previous by remember { mutableStateOf(value) }
    shown.targetState = value != null
    val presented = value ?: previous
    SideEffect {
        if (value != null) previous = value
        else if (shown.isIdle && !shown.currentState) previous = null
    }
    AnimatedVisibility(visibleState = shown,
        enter = expandVertically(tween(TranslationMotion.CONTENT_MS), expandFrom = Alignment.Top) + fadeIn(tween(TranslationMotion.FADE_MS)),
        exit = shrinkVertically(tween(TranslationMotion.CONTENT_MS), shrinkTowards = Alignment.Top) + fadeOut(tween(TranslationMotion.FADE_MS))) {
        presented?.let { content(it) }
    }
}
