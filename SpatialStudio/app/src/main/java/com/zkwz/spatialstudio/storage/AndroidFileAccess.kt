package com.zkwz.spatialstudio.storage

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.result.ActivityResultRegistryOwner
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog

internal fun Context.fileAccessActivityResults() = generateSequence(this) { (it as? ContextWrapper)?.baseContext }
    .filterIsInstance<ActivityResultRegistryOwner>().firstOrNull()?.activityResultRegistry

internal fun openFileAccessSettings(packageName: String, launch: (Intent) -> Unit): Boolean {
    val actions = listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
    )
    return actions.any { intent ->
        try {
            launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}

fun createFileAccess(application: Application): FileAccessController {
    val controller = FileAccessController(
        checkAccess = Environment::isExternalStorageManager,
        openSettings = {
            openFileAccessSettings(application.packageName) { intent ->
                application.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        report = { state ->
            StructuredLog.event(LogLevel.INFO, Component.APP_SHELL, Events.SETTINGS_STATE,
                result = if (state.message == null) "ok" else "error",
                fields = mapOf("scope" to "file_access", "granted" to state.granted.toString()))
        },
    )
    application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) = controller.refresh()
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
    controller.refresh()
    return controller
}
