package com.zkwz.spatialstudio.platform

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.compositor.CompositorState
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.supervisor.CredentialReadiness
import com.zkwz.spatialstudio.supervisor.SessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Once per application process, not once per Activity or per Linux window. */
internal class LinuxStartupWarmup(private val application: Application, private val graph: AppGraph) {
    private val notices = DebugPopupNotifier(application, graph.appScope)
    private val startAt = SystemClock.elapsedRealtime()

    fun start() {
        val visible = MutableStateFlow(false)
        val resumed = mutableSetOf<Activity>()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { resumed.add(activity); visible.value = true }
            override fun onActivityPaused(activity: Activity) { resumed.remove(activity); visible.value = resumed.isNotEmpty() }
            override fun onActivityDestroyed(activity: Activity) { resumed.remove(activity); visible.value = resumed.isNotEmpty() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        graph.appScope.launch {
            try {
                graph.supervisor.onAppStartRecovery()
                // Respect the existing initialization/update decision and Android FGS foreground admission.
                combine(visible, graph.onboarding.completed, graph.tools.rootfsInstall.snapshot, graph.rootfsManager.snapshot) {
                    inForeground, onboarded, install, rootfs ->
                    inForeground && onboarded && install.canContinue && rootfs.state == RootfsState.READY
                }.first { it }
                report("environment", R.string.debug_warmup_environment)
                prepare()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                report("complete", R.string.debug_warmup_failed, "error")
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    application.unregisterActivityLifecycleCallbacks(callbacks)
                    resumed.clear()
                }
            }
        }
    }

    private suspend fun prepare() = coroutineScope {
        var compositorResult: kotlinx.coroutines.Deferred<Boolean>? = null
        val services = graph.supervisor.withRuntimeUse {
            graph.compositorHost.start(graph.appScope)
            compositorResult = async {
                val running = graph.compositorHost.state.first { it != CompositorState.Starting } == CompositorState.Running
                report("compositor", if (running) R.string.debug_warmup_compositor else R.string.debug_warmup_compositor_failed,
                    if (running) "ok" else "error")
                running
            }
            val running = graph.supervisor.state.value == SessionState.RUNNING || graph.supervisor.startSession() ||
                graph.supervisor.state.value == SessionState.RUNNING
            report("session", if (running) R.string.debug_warmup_session else R.string.debug_warmup_session_failed,
                if (running) "ok" else "error")
            if (!running) return@withRuntimeUse false

            // The ordinary launch path shares these same managers and their single-flight locks.
            val provision = async {
                val ready = graph.provisioner.ensureProvisioned()
                // Only wake the package service when the previous repair left files to restore.
                val pendingRepair = ready && withContext(Dispatchers.IO) {
                    graph.rootfsManager.liveRootfsDir()?.resolve("var/lib/pacman")?.listFiles()?.any {
                        it.name.startsWith("interrupted.") && it.resolve("usr").isDirectory
                    } == true
                }
                if (pendingRepair) graph.launcher.ensurePackageService()
                report("provision", if (ready) R.string.debug_warmup_provision else R.string.debug_warmup_provision_failed,
                    if (ready) "ok" else "error")
                ready
            }
            val audio = async {
                val started = graph.launcher.prepareSessionAudio()
                report("audio", if (started) R.string.debug_warmup_audio else R.string.debug_warmup_audio_failed,
                    if (started) "ok" else "degraded")
                started
            }
            val credentials = async {
                var busReady = false
                val readiness = graph.launcher.prepareSessionCredentials {
                    busReady = true
                    report("dbus", R.string.debug_warmup_dbus)
                }
                if (!busReady) report("dbus", R.string.debug_warmup_dbus_failed, "error")
                else when (readiness) {
                    CredentialReadiness.READY -> report("credentials", R.string.debug_warmup_credentials)
                    CredentialReadiness.LEGACY_LOCKED -> report("credentials", R.string.debug_warmup_credentials_locked, "degraded")
                    CredentialReadiness.UNAVAILABLE -> report("credentials", R.string.debug_warmup_credentials_failed, "error")
                }
                readiness == CredentialReadiness.READY
            }
            // Await all independent phases even if one failed; no failure is a new launch admission check.
            val provisionReady = provision.await()
            val audioStarted = audio.await()
            val credentialsReady = credentials.await()
            provisionReady && audioStarted && credentialsReady
        }
        val compositorReady = compositorResult?.await() == true
        if (services == null) report("complete", R.string.debug_warmup_skipped, "skipped")
        else if (services && compositorReady) report("complete", R.string.debug_warmup_complete)
        else report("complete", R.string.debug_warmup_failed, "degraded")
    }

    private fun report(stage: String, label: Int, result: String = "ok") {
        val elapsed = SystemClock.elapsedRealtime() - startAt
        StructuredLog.event(if (result == "ok") LogLevel.INFO else LogLevel.WARN,
            Component.APP_SHELL, Events.RUNTIME_WARMUP, durationMs = elapsed, result = result,
            fields = mapOf("stage" to stage, "elapsed_ms" to elapsed.toString()))
        notices.show(application.getString(label), elapsed)
    }
}
