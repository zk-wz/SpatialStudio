package com.zkwz.spatialstudio.windowhost

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Silent, fail-closed recognition of an actually tested private protocol implementation. */
class PicoPcKeyboardSupport(private val context: Context) {
    private val mutex = Mutex()
    private var verifiedFile: FileIdentity? = null

    private data class FileIdentity(val path: String, val bytes: Long, val modified: Long, val updated: Long)

    suspend fun isAvailable(): Boolean = try {
        withTimeout(8_000) {
            withContext(Dispatchers.IO) {
                mutex.withLock {
                    if (Build.VERSION.SDK_INT != 36) return@withLock false
                    val selected = ComponentName.unflattenFromString(
                        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: "",
                    ) ?: return@withLock false
                    if (selected.packageName != PACKAGE || selected.className != "$PACKAGE.PicoIME") return@withLock false
                    val imm = context.getSystemService(InputMethodManager::class.java) ?: return@withLock false
                    if (imm.enabledInputMethodList.none { it.component == selected }) return@withLock false
                    val pkg = context.packageManager.getPackageInfo(PACKAGE, 0)
                    val app = pkg.applicationInfo ?: return@withLock false
                    if (!app.enabled || app.flags and ApplicationInfo.FLAG_SYSTEM == 0 ||
                        pkg.longVersionCode != VERSION_CODE || !app.splitSourceDirs.isNullOrEmpty()) return@withLock false
                    val apk = File(app.sourceDir)
                    val identity = FileIdentity(apk.path, apk.length(), apk.lastModified(), pkg.lastUpdateTime)
                    if (identity.bytes != APK_BYTES) return@withLock false
                    // Immutable system APK identity is cached, but current selection/enabled state is checked every time.
                    if (verifiedFile == identity) return@withLock true
                    val digest = MessageDigest.getInstance("SHA-256")
                    apk.inputStream().buffered(128 * 1024).use { stream ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = stream.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > APK_BYTES) return@withLock false
                            digest.update(buffer, 0, count)
                        }
                        if (total != APK_BYTES) return@withLock false
                    }
                    val matched = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } == APK_SHA256
                    if (matched) verifiedFile = identity
                    matched
                }
            }
        }
    } catch (_: TimeoutCancellationException) {
        false
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    companion object {
        const val PACKAGE = "com.bytedance.pico.inputmethod"
        private const val VERSION_CODE = 1035146364L
        private const val APK_BYTES = 594642673L
        // OS 6.2.0 / PicoIME 1.2.8: real ordinary-UID PC callbacks verified on 2026-10-28.
        private const val APK_SHA256 = "5ad0bb3781361bf11ec7252185721235e281210ba6d8f9c7c140548c1f800a91"
    }
}
