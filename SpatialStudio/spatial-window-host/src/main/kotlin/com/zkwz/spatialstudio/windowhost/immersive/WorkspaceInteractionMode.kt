package com.zkwz.spatialstudio.windowhost

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/** Target OS 6.2 WorldSpace/SpatialRuntimeService contract; an unknown mode never enables gaze. */
internal enum class WorkspaceInteractionMode(val allowsGaze: Boolean,val source: WorkspaceInputSource?) {
    UNKNOWN(false,null),EYE_HAND(true,WorkspaceInputSource.SPATIAL),
    POINTER(false,WorkspaceInputSource.POINTER),CONTROLLER(false,WorkspaceInputSource.SPATIAL),SPATIAL(false,WorkspaceInputSource.SPATIAL);

    fun inputSource(eventSource: WorkspaceInputSource)=source?:eventSource
    companion object {
        fun fromSystemValue(value: Int)=when(value) {
            3 -> EYE_HAND // gaze_pinch
            6 -> POINTER // mouse, including the system pointer/trackpad mode
            4 -> CONTROLLER // tracked controller ray, not gaze_controller
            1,2,5,7 -> SPATIAL // hmd, gaze_controller, hand, hmd_pinch
            else -> UNKNOWN
        }
    }
}

/** Read-only observer of the Settings.Global signal used by target-firmware WorldSpace. */
internal class WorkspaceInteractionModeObserver(private val resolver: ContentResolver,
    private val changed: (WorkspaceInteractionMode)->Unit) : AutoCloseable {
    private var active=false
    private var registered=false
    private var last: WorkspaceInteractionMode?=null
    private val observer=object: ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {if(active)refresh()}
    }
    fun start() {
        if(active)return
        active=true
        try {
            resolver.registerContentObserver(Settings.Global.getUriFor(KEY),false,observer)
            registered=true;refresh()
        } catch (_: SecurityException) {publish(WorkspaceInteractionMode.UNKNOWN)}
    }
    private fun refresh() {
        val mode=try {WorkspaceInteractionMode.fromSystemValue(Settings.Global.getInt(resolver,KEY))}
            catch (_: Settings.SettingNotFoundException) {WorkspaceInteractionMode.UNKNOWN}
            catch (_: SecurityException) {WorkspaceInteractionMode.UNKNOWN}
        publish(mode)
    }
    private fun publish(mode: WorkspaceInteractionMode) {if(last!=mode){last=mode;changed(mode)}}
    fun stop() {
        active=false
        if(registered){resolver.unregisterContentObserver(observer);registered=false}
        last=null
    }
    override fun close()=stop()
    companion object {private const val KEY="spatial_interaction_model"}
}
