package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

enum class AppCenterLessonStep { SCROLL, CATEGORY, INSTALLED, OPEN }

/** The real App Center owns its widgets; the Stage owns only the lesson and window lifecycle. */
interface AppCenterOnboarding {
    val step: AppCenterLessonStep?
    val ready: Boolean
    fun recordTarget(step: AppCenterLessonStep,rasterKey: Any,bounds: Rect)
    fun clearTarget(step: AppCenterLessonStep,rasterKey: Any)
    fun reportScrollDirection(direction:LessonScrollDirection?)
    fun scrolled()
    fun categorySelected()
    fun installedSelected()
    fun openFiles(title: String)
}

@Composable
fun Modifier.appCenterLessonTarget(lesson: AppCenterOnboarding?,step: AppCenterLessonStep): Modifier {
    val raster=LocalModelHoverRaster.current
    if(lesson==null || raster==null)return this
    DisposableEffect(lesson,step,raster) {onDispose {lesson.clearTarget(step,raster.key)}}
    return onGloballyPositioned {lesson.recordTarget(step,raster.key,it.boundsInRoot())}
}
