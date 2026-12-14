package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.withFrameNanos

enum class LessonScrollDirection { UP, DOWN }

enum class EnvironmentLessonStep {
    DEFAULT, PANORAMA_ENTRY, PHOTO_ENTRY,
    OBJECT_PLACE, OBJECT_SELECT, OBJECT_ROTATE, OBJECT_DELETE, DRAW_ENTRY, DRAW, REGION_SELECT, REGION_DELETE, SAVE
}

/** Stage owns the course, existing UI owns layout, scrolling, and real environment requests. */
interface EnvironmentOnboarding {
    val step: EnvironmentLessonStep?
    val ready: Boolean
    fun recordTarget(step: EnvironmentLessonStep, rasterKey: Any, bounds: Rect, unclippedBounds:Rect)
    fun recordViewport(rasterKey:Any,bounds:Rect)
    fun clearViewport(rasterKey:Any)
    fun clearTarget(step: EnvironmentLessonStep, rasterKey: Any)
    fun ownsRegion(id: Long): Boolean
}

@Composable
fun Modifier.environmentLessonTarget(lesson: EnvironmentOnboarding?, target: EnvironmentLessonStep): Modifier {
    val raster=LocalModelHoverRaster.current
    if(lesson==null || raster==null || lesson.step!=target)return this
    val requester=remember { BringIntoViewRequester() }
    DisposableEffect(lesson,target,raster) {onDispose {lesson.clearTarget(target,raster.key)}}
    LaunchedEffect(lesson,target,raster) {
        withFrameNanos {}
        requester.bringIntoView()
    }
    return bringIntoViewRequester(requester).onGloballyPositioned {
        val raw=Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))
        lesson.recordTarget(target,raster.key,it.boundsInRoot(),raw)
    }
}


/** Measured outer viewport, not the scrollable content's full laid-out height. */
@Composable
fun Modifier.environmentLessonViewport(lesson:EnvironmentOnboarding?):Modifier {
    val raster=LocalModelHoverRaster.current
    if(lesson==null || raster==null)return this
    DisposableEffect(lesson,raster) {onDispose {lesson.clearViewport(raster.key)}}
    return onGloballyPositioned {lesson.recordViewport(raster.key,it.boundsInRoot())}
}
