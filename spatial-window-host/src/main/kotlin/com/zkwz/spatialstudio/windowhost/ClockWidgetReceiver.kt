package com.zkwz.spatialstudio.windowhost

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri

internal class ClockReminders(private val app: Context) {
    private val scheduler = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    val exact get() = scheduler.canScheduleExactAlarms()
    val canNotify get() = notifications.areNotificationsEnabled() && notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun createChannel() {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.clock_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        })
    }
    private fun broadcast(event: String, action: String, flags: Int): PendingIntent? = PendingIntent.getBroadcast(app, 0,
        Intent(app, ClockWidgetReceiver::class.java).setAction(action).setData(Uri.fromParts("desk-clock", event, null)), flags or PendingIntent.FLAG_IMMUTABLE)

    private fun schedule(event: String, type: Int, due: Long?) {
        if (due == null) {
            broadcast(event, FIRE, PendingIntent.FLAG_NO_CREATE)?.let { scheduler.cancel(it); it.cancel() }
        } else {
            val operation = broadcast(event, FIRE, PendingIntent.FLAG_UPDATE_CURRENT)!!
            if (exact) scheduler.setExactAndAllowWhileIdle(type, due, operation) else scheduler.setAndAllowWhileIdle(type, due, operation)
        }
    }
    fun scheduleAlarm(event: String, due: Long?) = schedule(event, AlarmManager.RTC_WAKEUP, due)
    fun scheduleFocus(timer: DeskFocus, now: ClockMark) = schedule(FOCUS, AlarmManager.ELAPSED_REALTIME_WAKEUP,
        if (timer.started == null) null else now.elapsed + timer.left(now))

    fun notify(event: String, text: String) {
        createChannel()
        if (!canNotify) return // Do not play around the user's channel, DND, or permission choice.
        val stop = broadcast(event, STOP, PendingIntent.FLAG_UPDATE_CURRENT)!!
        val ringing = event != FOCUS
        val notice = Notification.Builder(app, CHANNEL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setCategory(Notification.CATEGORY_ALARM).setContentTitle(app.getString(if (ringing) R.string.clock_alarm else R.string.clock_focus))
            .setContentText(text).setAutoCancel(true).setContentIntent(stop)
            .addAction(Notification.Action.Builder(null, app.getString(if (ringing) R.string.clock_stop_ringing else R.string.clock_dismiss), stop).build())
        if (ringing) notice.setTimeoutAfter(120_000L)
        val notification = notice.build()
        if (ringing) notification.flags = notification.flags or Notification.FLAG_INSISTENT
        notifications.notify(event, NOTICE, notification)
    }
    fun stop(event: String) = notifications.cancel(event, NOTICE)

    companion object {
        const val CHANNEL = "desk_clock_reminders"
        const val FOCUS = "pomodoro"
        const val FIRE = "com.zkwz.spatialstudio.clock.FIRE"
        const val STOP = "com.zkwz.spatialstudio.clock.STOP"
        private const val NOTICE = 1 // Distinct alarm IDs and Pomodoro use NotificationManager's string tag.
    }
}

class ClockWidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clocks = ClockWidgets(context)
        when (intent.action) {
            ClockReminders.FIRE, ClockReminders.STOP -> {
                val event = intent.data!!.schemeSpecificPart
                if (intent.action == ClockReminders.STOP) clocks.reminders.stop(event) else clocks.deliver(event)
            }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> clocks.restore(civilTimeChanged = true)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> clocks.restore()
        }
    }
}
