package com.zkwz.spatialstudio

import android.app.Activity
import android.app.ActivityManager
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.zkwz.spatialstudio.windowhost.ImmersiveWorkspace
import com.zkwz.spatialstudio.windowhost.ImmersiveWorkspaceActivity
import com.zkwz.spatialstudio.windowhost.IMMERSIVE_WORKSPACE_ID
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.SpatialAudioEffectPlayer
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.zkwz.spatialstudio.content.ManagementPage
import com.zkwz.spatialstudio.content.environments.prepareWorkspaceStageEntry
import com.zkwz.spatialstudio.content.workspaceExitPrompt
import com.zkwz.spatialstudio.content.store.NavigationWindowIcon
import com.zkwz.spatialstudio.content.onboarding.OnboardingPage
import com.zkwz.spatialstudio.content.onboarding.OnboardingStore
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.platform.HandleShortcutOpens
import com.zkwz.spatialstudio.windowhost.registerSpatialContainers
import com.zkwz.spatialstudio.windowhost.WindowContainerSpecs

fun mainApp(scope: SpatialAppScope, graph: AppGraph, onboarding: OnboardingStore) = with(scope) {
    // Register non-default containers (linux-window) via the PICO DSL.
    registerSpatialContainers(graph.windowHost)

    // One Progressive Stage: the portal supplies passthrough while scenery loads or is cleared.
    Stage(id = IMMERSIVE_WORKSPACE_ID, targetActivity = ImmersiveWorkspaceActivity::class.java,
        immersion = Immersion(default = 100, min = 0, max = 100)) {
        StudioTaskIcon()
        HandleShortcutOpens(graph)
        ImmersiveWorkspace(
            graph.windowHost,
            navigationIcon = { record, requestFrame -> NavigationWindowIcon(graph, record, requestFrame) },
            exitPrompt = workspaceExitPrompt(graph),
        )
    }

    // density is only valid here: SpatialApp.initialize() has run (launch is synchronous).
    graph.windowHost.validateSpecs(density.density)

    WindowContainer(
        id = "onboarding-ui",
        form = Form.Planar,
        properties = {
            defaultSize = WindowContainerSize(1400.dp, 800.dp)
            enableMaterialBackground = false
            defaultCaptionBarType = CaptionBarType.AutomaticHide
        },
    ) {
        StudioTaskIcon()
        // SpatialUI does not inject its audio provider into a custom WindowContainer;
        // provide the SDK implementation so StateSuccess is not a silent no-op.
        val view = LocalView.current
        val audioPlayer = remember(view) {
            runCatching {
                val type = Class.forName("com.pico.spatial.ui.platform.SpatialAudioEffectPlayerImpl")
                type.getConstructor(android.view.View::class.java).newInstance(view) as SpatialAudioEffectPlayer
            }.getOrNull()
        }
        DisposableEffect(audioPlayer) {
            onDispose {
                runCatching {
                    audioPlayer?.javaClass?.getMethod("cancel\$platform_release")?.invoke(audioPlayer)
                }
            }
        }
        if (audioPlayer != null) {
            CompositionLocalProvider(LocalAudioEffectPlayer provides audioPlayer) {
                PicoTheme { OnboardingPage(graph, onboarding) }
            }
        } else {
            PicoTheme { OnboardingPage(graph, onboarding) }
        }
    }

    DefaultWindowContainer {
        StudioTaskIcon()
        val context = LocalContext.current
        val environments = (context.applicationContext as com.zkwz.spatialstudio.windowhost.SpatialWindowHostProvider).immersiveEnvironments
        val workspaceState by graph.windowHost.workspace.state.collectAsState()
        val workspaceNavigator = LocalSpatialNavigator.current
        LaunchedEffect(workspaceState.mode, workspaceState.switching) {
            if (workspaceState.mode == com.zkwz.spatialstudio.windowhost.WorkspaceMode.IMMERSIVE && !workspaceState.switching && !graph.windowHost.workspace.isReady()) {
                val entry = try { prepareWorkspaceStageEntry(graph.windowHost, environments) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (failure: Exception) { graph.windowHost.workspace.reportRestoreFailure(); return@LaunchedEffect }
                entry.use {
                    val result = workspaceNavigator.openStage(IMMERSIVE_WORKSPACE_ID, entry.style, entry.bundle)
                    if (result is com.pico.spatial.ui.platform.containers.OpenStageResult.Allowed && entry.awaitLauncherHandoff(graph.windowHost.workspace)) {
                        workspaceNavigator.closeWindowContainer()
                    } else if(graph.windowHost.workspace.reportRestoreFailure() && result is com.pico.spatial.ui.platform.containers.OpenStageResult.Allowed) {
                        workspaceNavigator.closeStage()
                    }
                }
            }
        }
        DisposableEffect(context) {
            val binding = graph.windowHost.bindLauncherContext(context)
            onDispose { binding.close() }
        }
        val completed by onboarding.completed.collectAsState()
        if (completed) {
            Box(Modifier.windowConstraints(
                width = WindowContainerSpecs.LAUNCHER.widthDp.dp,
                height = WindowContainerSpecs.LAUNCHER.heightDp.dp,
            ).fillMaxSize()) {
                if (workspaceState.mode == com.zkwz.spatialstudio.windowhost.WorkspaceMode.SHARED && !workspaceState.switching) {
                    HandleShortcutOpens(graph)
                }
                PicoTheme { ManagementPage(graph) }
            }
        } else {
            OnboardingLauncher()
        }
    }
}

// Set task metadata on each Studio container, not on guest or utility windows.
@Composable
private fun StudioTaskIcon() {
    val context = LocalContext.current
    LaunchedEffect(context) {
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().first()
        activity.setTaskDescription(
            ActivityManager.TaskDescription.Builder()
                .setLabel(activity.title.toString())
                .setIcon(activity.applicationInfo.icon)
                .build()
        )
    }
}

@Composable
private fun OnboardingLauncher() {
    val navigator = LocalSpatialNavigator.current
    LaunchedEffect(Unit) {
        navigator.closeWindowContainer()
        navigator.openWindowContainer("onboarding-ui", tag = "tour")
    }
    Box(Modifier.fillMaxSize())
}
