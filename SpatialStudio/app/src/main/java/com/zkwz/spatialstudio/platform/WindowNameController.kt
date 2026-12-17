package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.catalog.AppEntry
import com.zkwz.spatialstudio.catalog.CatalogStore
import com.zkwz.spatialstudio.catalog.WindowApplicationResolver
import com.zkwz.spatialstudio.catalog.WindowLaunchName
import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.GuestApplicationName
import com.zkwz.spatialstudio.supervisor.GuestProcess
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.WindowContainerRegistry
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.cleanWindowLabel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** App composition: catalog + explicit launches + verified Wayland peer, off the main thread. */
internal class WindowNameController(
    private val host: SpatialWindowHost,
    private val catalog: CatalogStore,
    private val launcher: GuestAppLauncher,
    private val supervisor: RuntimeSupervisor,
) {
    internal data class ProcessName(val start: String, val executable: String)

    fun start(scope: CoroutineScope) = scope.launch(Dispatchers.IO) {
        val updates = Updates(host.registry, ::readProcess)
        combine(host.registry.windows, catalog.windowApplications, launcher.applicationNames, supervisor.guests,
            updates::apply).collect { }
    }

    /** Confined to one collector. Compare immutable snapshots, never cache /proc results by PID. */
    internal class Updates(
        private val registry: WindowContainerRegistry,
        private val readProcess: (Int) -> ProcessName?,
    ) {
        private val births = mutableMapOf<WindowId, String>()
        private var previous = emptyMap<WindowId, WindowRecord>()
        private var lastEntries = emptyList<AppEntry>()
        private var lastNames = emptyMap<LaunchId, GuestApplicationName>()
        private var lastGuests = emptyList<GuestProcess>()

        fun apply(
            windows: Map<WindowId, WindowRecord>,
            entries: List<AppEntry>,
            names: Map<LaunchId, GuestApplicationName>,
            guests: List<GuestProcess>,
        ) {
            val refreshAll = entries !== lastEntries || names !== lastNames || guests !== lastGuests
            births.keys.removeAll { windows[it]?.contentSource != WindowContentSource.LINUX }
            for ((id, window) in windows) {
                if (window.contentSource != WindowContentSource.LINUX) continue
                val old = previous[id]
                if (!refreshAll && old != null && old.contentSource == window.contentSource &&
                    old.appId == window.appId && old.title == window.title && old.peerPid == window.peerPid) continue

                val process = readProcess(window.peerPid)?.takeIf { peer ->
                    peer.start == births.getOrPut(id) { peer.start }
                }
                val launched = if (process == null) null else guests.singleOrNull { it.guestPid == window.peerPid }
                    ?.let { names[it.launchId] }
                    ?.let { WindowLaunchName(it.appId, it.name, it.terminal) }
                val resolved = WindowApplicationResolver.resolve(window.appId, process?.executable, entries, launched)
                // A useful client title is a better fallback than an interpreter/launcher basename.
                val fallback = if (cleanWindowLabel(window.title).isEmpty()) process?.executable else null
                registry.updateApplicationName(id, window.appId, window.title, window.peerPid,
                    cleanWindowLabel(resolved.name ?: fallback).takeIf { it.isNotEmpty() },
                    if (resolved.name == null && fallback != null) "process" else resolved.source)
            }
            previous = windows
            lastEntries = entries
            lastNames = names
            lastGuests = guests
        }
    }

    private fun readProcess(pid: Int): ProcessName? {
        if (pid <= 0) return null
        return runCatching {
            val root = File("/proc/$pid")
            fun start(): String {
                val stat = File(root, "stat").inputStream().use { it.readNBytes(4096).toString(Charsets.UTF_8) }
                // comm may contain spaces and parentheses; field 22 follows the last ')'.
                return stat.substringAfterLast(')').trim().split(' ')[19]
            }
            val before = start()
            val kernelExecutable = Files.readSymbolicLink(File(root, "exe").toPath()).fileName.toString()
                .removeSuffix(" (deleted)")
            val executable = PeerExecutable.basename(kernelExecutable) { File(root, "cmdline").inputStream() }
            if (start() != before || executable == null) null else ProcessName(before, executable)
        }.getOrNull()
    }
}
