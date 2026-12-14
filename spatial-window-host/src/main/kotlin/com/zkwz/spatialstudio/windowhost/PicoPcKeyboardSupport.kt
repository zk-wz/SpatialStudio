package com.zkwz.spatialstudio.windowhost

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Input prerequisites only. Actual PC behavior is checked on the live InputConnection. */
class PicoPcKeyboardSupport(private val context: Context) {
    suspend fun canRequestInput(): Boolean = withContext(Dispatchers.IO) {
        try {
            val selected = ComponentName.unflattenFromString(
                Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: "",
            ) ?: return@withContext false
            val imm = context.getSystemService(InputMethodManager::class.java) ?: return@withContext false
            // A selected, enabled service can be tried. Its package, version and APK bytes do not prove behavior.
            imm.enabledInputMethodList.any { it.component == selected }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
