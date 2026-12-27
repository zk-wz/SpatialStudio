package com.zkwz.spatialstudio.platform

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import com.zkwz.spatialstudio.compositor.MicrophoneSource
import com.zkwz.spatialstudio.settings.SettingsRepository
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.supervisor.SessionState
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MicrophoneAccess(
    private val application: Application,
    supervisor: RuntimeSupervisor,
    scope: CoroutineScope,
    settings: SettingsRepository,
) {
    private val source = MicrophoneSource(File(application.filesDir, "linux/runtime")) {
        settings.snapshot.value.values.microphoneVolumePercent
    }
    val guestRecording: Boolean get() = source.guestRecording

    suspend fun test(stopRecording: kotlinx.coroutines.Deferred<Unit>, progress: (Boolean, Int, Int) -> Unit) =
        source.test(stopRecording, progress)

    private val permission = MutableStateFlow(false)
    val granted = permission.asStateFlow()
    private val visible = MutableStateFlow(false)

    fun refresh() {
        permission.value = application.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    init {
        refresh()
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private val started = mutableSetOf<Activity>()
            override fun onActivityStarted(activity: Activity) {
                refresh()
                started.add(activity)
                visible.value = true
            }
            override fun onActivityResumed(activity: Activity) = refresh()
            override fun onActivityStopped(activity: Activity) {
                started.remove(activity)
                visible.value = started.isNotEmpty()
            }
            override fun onActivityDestroyed(activity: Activity) = onActivityStopped(activity)
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        })
        scope.launch {
            combine(permission, visible, supervisor.state) { allowed, foreground, state ->
                allowed && foreground && state == SessionState.RUNNING
            }.distinctUntilChanged().collectLatest { enabled ->
                if (enabled) source.serve()
            }
        }
    }
}
