package com.zkwz.spatialstudio.windowhost

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The old Shared windows were independent Android tasks, not entries in the Full placement store. */
class RetiredDeskTasksReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val activities = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (task in activities.appTasks) {
            try {
                val root = task.taskInfo.baseIntent.component ?: continue
                if (root.packageName != context.packageName) continue
                when (root.className) {
                    "com.zkwz.spatialstudio.windowhost.SharedWidgetActivity",
                    "com.zkwz.spatialstudio.windowhost.SharedPropActivity",
                    "com.zkwz.spatialstudio.windowhost.SharedPaperActivity" -> task.finishAndRemoveTask()
                }
            } catch (_: IllegalArgumentException) {
                // The task can disappear between listing it and asking ActivityManager about it.
            }
        }
    }
}
