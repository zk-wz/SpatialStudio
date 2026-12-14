package com.zkwz.spatialstudio.platform

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.download.ArtifactNetwork
import com.zkwz.spatialstudio.download.TransferProgress
import com.zkwz.spatialstudio.rootfs.InitializationReporter
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Owned by the application. Losing focus in Shared Space does not stop a visible Activity. */
internal class EnvironmentDownloads(val app: Application) : Application.ActivityLifecycleCallbacks {
    val visible = MutableStateFlow(false)
    val sessions = ConcurrentHashMap<Int, EnvironmentTransfer>()
    private val started = mutableSetOf<Activity>()
    private val ids = AtomicInteger(41000)
    fun nextId() = ids.incrementAndGet()
    init { app.registerActivityLifecycleCallbacks(this) }
    override fun onActivityStarted(activity: Activity) { started.add(activity); visible.value = true }
    override fun onActivityStopped(activity: Activity) { started.remove(activity); visible.value = started.isNotEmpty() }
    override fun onActivityDestroyed(activity: Activity) = onActivityStopped(activity)
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) = Unit

    // Only called between steps on the installer IO worker. Never interrupt an active Guest write.
    fun awaitForeground(reporter: InitializationReporter) {
        if (visible.value) return
        reporter.transfer(TransferProgress("WaitingForForeground", 0, 0, 1, 1), true)
        try { runBlocking { visible.first { it } } }
        finally { reporter.transfer(null, false) }
    }
}

/** The original download worker owns the partial file. A job only authorizes this live request. */
internal class EnvironmentTransfer(
    private val owner: EnvironmentDownloads,
    private val publish: (TransferProgress) -> Unit,
) : ArtifactNetwork, AutoCloseable {
    private val app = owner.app
    private val scheduler = app.getSystemService(JobScheduler::class.java)
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val id = owner.nextId()
    private val main = Handler(Looper.getMainLooper())
    private val online = MutableStateFlow(false)
    private val job = MutableStateFlow<JobParameters?>(null)
    private var service: EnvironmentDownloadJob? = null
    @Volatile private var registered = false
    private var attempted = false
    @Volatile private var userStopped = false
    @Volatile private var interrupted = false
    @Volatile private var latest = TransferProgress("Downloading", 0, 0, 1, 1)
    private var lastPercent = -1
    private val callback = object : ConnectivityManager.NetworkCallback() {
        private var current: Network? = null
        override fun onAvailable(network: Network) { current = network }
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            if (network == current) availability(!blocked)
        }
        override fun onLost(network: Network) {
            if (network == current) availability(false)
        }
    }

    // A socket read can still be blocked when Android reports loss of access.
    // Serialize that signal with byte updates so it cannot replace a later verification step.
    @Synchronized private fun availability(available: Boolean) {
        if (!available) interrupted = true
        val changed = online.value != available
        online.value = available
        if (changed && registered && latest.stage == "Downloading") publishLatest()
    }

    private fun publishLatest() {
        val value = latest
        publish(when {
            value.stage != "Downloading" || !registered -> value
            pausedInBackground() -> value.copy(stage = "PausedBackground")
            !online.value -> value.copy(stage = "WaitingForNetwork")
            else -> value
        })
    }

    @Synchronized fun progress(value: TransferProgress) {
        latest = value
        publishLatest()
        if (value.stage != "Downloading" || job.value == null) return
        val percent = (100L * value.bytes / value.total).toInt()
        if (percent != lastPercent) {
            lastPercent = percent
            main.post { updateNotification() }
        }
    }

    private fun requestJob() {
        attempted = true
        owner.sessions[id] = this
        val info = JobInfo.Builder(id, ComponentName(app, EnvironmentDownloadJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setEstimatedNetworkBytes(latest.total - latest.bytes, 0)
            .setUserInitiated(true).build()
        val accepted = try { scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS }
            catch (_: SecurityException) { false }
            catch (_: IllegalStateException) { false }
        log(if (accepted) "scheduled" else "foreground_only")
        // A deferred scheduler must not strand an already visible installer.
        if (accepted) runBlocking { withTimeoutOrNull(2000) { job.first { it != null } } }
    }

    override fun open(url: URL): HttpURLConnection {
        if (!registered) {
            online.value = connectivity.activeNetwork != null
            connectivity.registerDefaultNetworkCallback(callback)
            registered = true
        }
        awaitAccess()
        if (!attempted && owner.visible.value) requestJob()
        awaitAccess()
        interrupted = false
        return (job.value?.network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
    }

    private fun pausedInBackground() = !owner.visible.value && job.value == null

    private fun awaitAccess() {
        var paused = false
        while (true) {
            if (userStopped) throw EnvironmentDownloadStopped()
            val background = pausedInBackground()
            if (!background && online.value) {
                if (paused) synchronized(this) { publishLatest() }
                return
            }
            paused = true
            synchronized(this) { publishLatest() }
            runBlocking {
                combine(online, owner.visible, job) { connected, visible, active ->
                    userStopped || (connected && (visible || active != null)) || background != (!visible && active == null)
                }.first { it }
            }
        }
    }

    override fun beforeRead() {
        if (userStopped) throw EnvironmentDownloadStopped()
        if (!online.value || pausedInBackground()) {
            interrupted = true
            throw IOException("Environment transfer suspended")
        }
    }

    override fun retryInterrupted(): Boolean {
        if (userStopped) throw EnvironmentDownloadStopped()
        if (!interrupted && online.value && owner.visible.value) return false
        // A firmware background restriction can close sockets before the network callback arrives.
        if (!owner.visible.value) {
            publish(latest.copy(stage = "PausedBackground"))
            runBlocking { combine(owner.visible, job) { visible, _ -> visible || userStopped }.first { it } }
        }
        awaitAccess()
        return true
    }

    fun start(service: EnvironmentDownloadJob, params: JobParameters) {
        this.service = service
        job.value = params
        updateNotification()
        log("started")
    }

    fun stop(params: JobParameters) {
        userStopped = params.stopReason == JobParameters.STOP_REASON_USER
        interrupted = true
        job.value = null
        service = null
        log("stopped", params.stopReason)
    }

    private fun updateNotification() {
        val params = job.value ?: return
        val value = latest
        val title = app.getString(R.string.environment_transfer_title)
        val channel = "environment-download"
        val notification = Notification.Builder(app, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100, (100L * value.bytes / value.total.coerceAtLeast(1)).toInt(), false)
            .build()
        service?.setNotification(params, id, notification, JobService.JOB_END_NOTIFICATION_POLICY_REMOVE)
    }

    private fun log(result: String, reason: Int? = null) {
        StructuredLog.event(LogLevel.INFO, Component.ROOTFS_MANAGER, Events.INITIALIZATION_PROGRESS,
            result = result, fields = mapOf("stage" to "uidt", "job_id" to id.toString(), "reason" to (reason?.toString() ?: "")))
    }

    @Synchronized override fun close() {
        if (registered) {
            registered = false
            connectivity.unregisterNetworkCallback(callback)
        }
        if (attempted) main.post {
            owner.sessions.remove(id)
            val params = job.value
            if (params != null) service?.jobFinished(params, false) else scheduler.cancel(id)
            job.value = null
            service = null
        }
    }
}

internal class EnvironmentDownloadStopped : Exception()

class EnvironmentDownloadJob : JobService() {
    private val sessions get() = (application as SpatialApplication).environmentDownloads.sessions
    override fun onStartJob(params: JobParameters): Boolean {
        val transfer = sessions[params.jobId] ?: return false
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("environment-download", getString(R.string.environment_transfer_title), NotificationManager.IMPORTANCE_LOW))
        transfer.start(this, params)
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        sessions[params.jobId]?.stop(params)
        return false
    }
}
