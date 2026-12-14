package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent

/** PICO keyboard contact scroll uses distance axes even when encoded as SOURCE_MOUSE. */
internal fun MotionEvent.hasTouchpadScroll(): Boolean =
    classification==MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE ||
        (-1 until historySize).any {i ->
            fun axis(id: Int)=if(i<0)getAxisValue(id)else getHistoricalAxisValue(id,i)
            axis(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE)!=0f || axis(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE)!=0f ||
                axis(MotionEvent.AXIS_GESTURE_X_OFFSET)!=0f || axis(MotionEvent.AXIS_GESTURE_Y_OFFSET)!=0f
        }

internal fun MotionEvent.touchpadDelta(index: Int,width: Int,height: Int,pixelScale: Float,percent: Int): PointerAxisDelta? {
    fun axis(id: Int)=if(index<0)getAxisValue(id)else getHistoricalAxisValue(id,index)
    return decodePointerAxis(0f,0f,
        axis(MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE)*pixelScale,
        axis(MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE)*pixelScale,
        axis(MotionEvent.AXIS_GESTURE_Y_OFFSET),axis(MotionEvent.AXIS_GESTURE_X_OFFSET),
        width.toFloat(),height.toFloat())?.withTouchpadSpeed(percent)
}
