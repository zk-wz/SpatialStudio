package com.zkwz.spatialstudio.content

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Shared horizontal navigation between a system window's root page and its child page. */
@Composable
internal fun <T : Any> ManagementPageTransition(page: T?, label: String, content: @Composable (T?) -> Unit) {
    AnimatedContent(targetState = page, modifier = Modifier.fillMaxSize(), label = label,
        transitionSpec = {
            val direction = if (targetState != null) 1 else -1
            (slideInHorizontally(tween(280)) { it * direction } + fadeIn(tween(180))) togetherWith
                (slideOutHorizontally(tween(280)) { -it * direction } + fadeOut(tween(180)))
        }) { target -> content(target) }
}
