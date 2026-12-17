package com.zkwz.spatialstudio.platform

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.content.store.StoreIconDecoder
import com.zkwz.spatialstudio.content.store.navigationShortcutKey
import com.zkwz.spatialstudio.content.store.storeBitmap
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ShortcutInstaller(private val graph: AppGraph) {
    val pending = MutableStateFlow(emptySet<String>())
    private val packaging = Mutex()

    fun installed(context: Context, id: String): Boolean =
        context.packageManager.queryIntentActivities(Intent("com.zkwz.spatialstudio.SHORTCUT"),
            PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong())).any {
            val shortcut = it.activityInfo.applicationInfo.metaData ?: return@any false
            // Older launchers hard-coded the original package and have no host metadata.
            shortcut.getString("desktop") == id &&
                shortcut.getString("hostPackage", "com.zkwz.spatialstudio") == context.packageName
        }

    fun install(context: Context, item: StoreItemSnapshot, name: String) {
        val id = navigationShortcutKey(item)
        val active = pending.value
        if (id in active || !pending.compareAndSet(active, active + id)) return
        graph.appScope.launch {
            try {
                packaging.withLock {
                    if (installed(context, id)) {
                        complete(id)
                        return@launch
                    }
                    val dir = Files.createTempDirectory(context.cacheDir.toPath(), "shortcut").toFile()
                    try {
                        val pkg = "com.zkwz.shortcut.app" + UUID.randomUUID().toString().replace("-", "")
                        val icon = graph.storeController.storeBitmap(context.resources, item, StoreIconDecoder.MAX_DECODE_PX)
                        val apk = buildShortcutApk(context, pkg, id, name, icon, dir)
                        val installer = context.packageManager.packageInstaller
                        val options = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                            setAppPackageName(pkg)
                            setAppLabel(name)
                            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                        }
                        val sessionId = installer.createSession(options)
                        try {
                            installer.openSession(sessionId).use { session ->
                                session.openWrite("base.apk", 0, apk.length()).use { out ->
                                    apk.inputStream().use { it.copyTo(out) }
                                    session.fsync(out)
                                }
                                val callback = Intent(context, ShortcutInstallReceiver::class.java)
                                    .putExtra(Intent.EXTRA_SHORTCUT_ID, id)
                                session.commit(PendingIntent.getBroadcast(context, sessionId, callback,
                                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
                            }
                        } catch (failure: Exception) {
                            installer.abandonSession(sessionId)
                            throw failure
                        }
                    } finally {
                        dir.deleteRecursively()
                    }
                }
            } catch (failure: Exception) {
                complete(id)
                StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, "shortcut_install",
                    result = failure.javaClass.simpleName)
            }
        }
    }

    fun complete(id: String) { pending.update { it - id } }
}

class ShortcutInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID) ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            if (confirmation != null) {
                try {
                    context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                } catch (failure: RuntimeException) {
                    StructuredLog.event(LogLevel.WARN, Component.APP_SHELL, "shortcut_confirmation",
                        result = failure.javaClass.simpleName)
                }
            }
        }
        (context.applicationContext as SpatialApplication).graph.shortcutInstaller.complete(id)
        StructuredLog.event(LogLevel.INFO, Component.APP_SHELL, "shortcut_install", result = status.toString())
    }
}
