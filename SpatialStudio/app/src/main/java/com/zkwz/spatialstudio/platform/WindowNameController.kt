package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.catalog.CatalogStore
import com.zkwz.spatialstudio.catalog.WindowApplicationResolver
import com.zkwz.spatialstudio.catalog.WindowLaunchName
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.supervisor.GuestAppLauncher
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.cleanWindowLabel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** App composition: catalog + explicit launches + verified Wayland peer, off the main thread. */
internal class WindowNameController(
    private val host: SpatialWindowHost,
    private val catalog: CatalogStore,
    private val launcher: GuestAppLauncher,
    private val supervisor: RuntimeSupervisor,
) {
    private data class Input(val id: WindowId, val appId: String?, val title: String?, val pid: Int)
    private data class ProcessName(val start: String, val executable: String)

    fun start(scope: CoroutineScope) = scope.launch(Dispatchers.IO) {
        // Bound to WindowId; a later PID incarnation must not acquire the old window's name.
        val births = mutableMapOf<WindowId, String>()
        val inputs = host.registry.windows.map { windows -> windows.values
            .filter { it.contentSource == WindowContentSource.LINUX }
            .map { Input(it.windowId, it.appId, it.title, it.peerPid) }
        }.distinctUntilChanged()
        combine(inputs, catalog.windowApplications, launcher.applicationNames, supervisor.guests) { windows, entries, names, guests ->
            val live = windows.map { it.id }.toSet()
            births.keys.retainAll(live)
            windows.forEach { window ->
                val process = readProcess(window.pid)?.takeIf {
                    val birth = births.getOrPut(window.id) { it.start }
                    it.start == birth
                }
                val launched = if (process == null) null else guests.singleOrNull { it.guestPid == window.pid }
                    ?.let { names[it.launchId] }
                    ?.let { WindowLaunchName(it.appId, it.name, it.terminal) }
                val resolved = WindowApplicationResolver.resolve(window.appId, process?.executable, entries, launched)
                // A useful client title is a better fallback than an interpreter/launcher basename.
                val fallback = if (cleanWindowLabel(window.title).isEmpty()) process?.executable else null
                host.registry.updateApplicationName(window.id, window.appId, window.title, window.pid,
                    cleanWindowLabel(resolved.name ?: fallback).takeIf { it.isNotEmpty() },
                    if (resolved.name == null && fallback != null) "process" else resolved.source)
            }
        }.collect { }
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
