package com.zkwz.spatialstudio.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** Open the device's actual PICO store; the dialog also explains manual search. */
fun openPicoStore(context: Context): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage("com.picovr.store") ?: return false
    return try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false
    } catch (_: SecurityException) { false }
}
