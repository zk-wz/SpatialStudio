package com.zkwz.spatialstudio.content.store

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.zkwz.spatialstudio.rootfs.RootfsManager
import com.zkwz.spatialstudio.runtime.api.GuestAccount
import com.zkwz.spatialstudio.supervisor.LaunchOutcome
import com.zkwz.spatialstudio.supervisor.RuntimeSupervisor
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class AppImageState { IDLE, INSTALLING, INSTALLED, INVALID, CONFLICT, FAILED }

/** The picker grants a single read. Only the private copy is ever passed to Linux. */
internal class AppImageController(
    private val scope: CoroutineScope,
    private val resolver: ContentResolver,
    private val supervisor: RuntimeSupervisor,
    private val rootfs: RootfsManager,
    private val ensureSession: suspend () -> Boolean,
    private val changed: () -> Unit,
) {
    private val current = MutableStateFlow(AppImageState.IDLE)
    val state = current.asStateFlow()

    fun dismiss() = current.update { if (it == AppImageState.INSTALLING) it else AppImageState.IDLE }

    fun install(file: File) = install {
        if (file.name.endsWith(".AppImage", ignoreCase = true) && Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
            Files.newInputStream(file.toPath(), NOFOLLOW_LINKS) else null
    }

    fun install(uri: Uri) = install source@{
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@source null
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        if (name?.endsWith(".AppImage", ignoreCase = true) == true) resolver.openInputStream(uri) else null
    }

    private fun install(open: () -> InputStream?) {
        if (!current.compareAndSet(AppImageState.IDLE, AppImageState.INSTALLING)) return
        scope.launch(Dispatchers.IO) {
            current.value = try {
                withUser(AppImageState.FAILED) { account ->
                    val home = rootfs.homeDirectory(account) ?: return@withUser AppImageState.FAILED
                    val incoming = File.createTempFile(".appimage-", ".part", home)
                    try {
                        val input = open() ?: return@withUser AppImageState.INVALID
                        input.use { source ->
                            Files.newOutputStream(incoming.toPath(), NOFOLLOW_LINKS).use { source.copyTo(it, 128 * 1024) }
                        }
                        when (command(account, "appimage-install", "${account.home}/${incoming.name}")) {
                            0 -> AppImageState.INSTALLED
                            65 -> AppImageState.INVALID
                            73 -> AppImageState.CONFLICT
                            else -> AppImageState.FAILED
                        }
                    } finally {
                        incoming.delete() // Successful imports already renamed the private copy.
                    }
                }
            } catch (_: IOException) {
                AppImageState.FAILED
            } catch (_: SecurityException) {
                AppImageState.FAILED
            } catch (_: IllegalArgumentException) {
                AppImageState.INVALID
            }
        }
    }

    suspend fun remove(id: String): Boolean = withUser(false) { command(it, "appimage-remove", id) == 0 }

    private suspend fun <T : Any> withUser(failure: T, action: suspend (GuestAccount) -> T): T =
        supervisor.withRuntimeUse {
            if (!ensureSession()) return@withRuntimeUse failure
            action(supervisor.account() ?: return@withRuntimeUse failure)
        } ?: failure

    private suspend fun command(account: GuestAccount, mode: String, target: String): Int? {
        val result = supervisor.launchCommand(listOf("/sbin/guest-init", mode, target),
            uid = account.uid, gid = account.gid, timeoutMs = 180_000)
        if (result is LaunchOutcome.TimedOut) supervisor.stopLaunch(result.launchId)
        val exit = (result as? LaunchOutcome.Completed)?.exit ?: return null
        if (exit.signal != null) return null
        if (exit.exitCode == 0) changed()
        return exit.exitCode
    }
}
