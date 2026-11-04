package com.zkwz.spatialstudio.environmentdemo

import android.app.Application
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.launch
import com.pico.spatial.ui.platform.LocalStageImmersionManager
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.LogcatSink
import com.zkwz.spatialstudio.diagnostics.JsonlFileSink
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.Ids
import java.io.File

/** Dedicated Debug process: no AppGraph, PRoot, downloads or environment preparation. */
class EnvironmentDemoApplication : Application() {
    internal val controls = EnvironmentDemoController()

    override fun onCreate() {
        super.onCreate()
        StructuredLog.init(Ids.newSessionId(), LogcatSink(), JsonlFileSink(File(filesDir, "logs")),
            monotonicNow = { SystemClock.elapsedRealtimeNanos() },
            pidProvider = { Process.myPid() }, filesDirPrefix = filesDir.absolutePath, minLevel = LogLevel.DEBUG)
        launch {
            Stage(id = ENVIRONMENT_STAGE_ID, immersion = Immersion(default = 100, min = 0, max = 100),
                targetActivity = EnvironmentDemoStageActivity::class.java) {
                val immersion by LocalStageImmersionManager.current.currentImmersionLevel
                DisposableEffect(controls) {
                    controls.stageAttached(true)
                    onDispose { controls.stageAttached(false) }
                }
                SideEffect { controls.immersionChanged(immersion) }
                EnvironmentDemoScene(controls::environmentChanged)
            }
            DefaultWindowContainer { PicoTheme { EnvironmentDemoWindow(controls) } }
        }
    }
}

class EnvironmentDemoActivity : SpatialLaunchActivity()

/** Non-default Stage owns the environment; the launcher remains a separate WindowContainer. */
class EnvironmentDemoStageActivity : ComponentActivity() {
    private val spatialDelegate by spatialActivityDelegate()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        spatialDelegate.setSpatialContent()
    }
}
