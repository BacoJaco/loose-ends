package app.owed

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class OwedApp : Application() {
    val store by lazy { Store(this) }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(Reminders.CHANNEL, "Hourly reminder", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }
}

/** An hourly nudge that only runs while something is pending. */
object Reminders {
    const val CHANNEL = "hourly"
    const val HOUR = 60 * 60 * 1000L
    private const val ID = 1

    private fun pending(store: Store) = store.chats.value.orEmpty().filter { it.state == ChatState.PENDING }

    /** Starts the hour when the first chat arrives, keeps a running one, and stops when the list is empty. */
    fun sync(context: Context, store: Store) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (!store.remindersOn.value || pending(store).isEmpty()) {
            alarms.cancel(alarm)
            store.nextReminder = 0
            context.getSystemService(NotificationManager::class.java).cancel(ID)
            return
        }
        val now = System.currentTimeMillis()
        var next = store.nextReminder
        if (next == 0L || next > now + HOUR) next = now + HOUR
        store.nextReminder = next
        // Android may hold an inexact alarm for an extra 45 minutes, which is too loose for "hourly".
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
    }

    fun remind(context: Context, store: Store) {
        val chats = pending(store)
        if (chats.isEmpty() || !store.remindersOn.value) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val now = System.currentTimeMillis()
        val lines = chats.map { "${it.title} on ${Source.of(it.pkg)?.label}, ${Rules.wait(it.waitingSince, now)}" }
        val style = Notification.InboxStyle()
        lines.take(6).forEach(style::addLine)
        if (lines.size > 6) style.setSummaryText("and ${lines.size - 6} more")
        fun base() = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setColor(0xFFF7362A.toInt())
            .setContentTitle(Rules.waitingLine(chats.size))
        val notification = base()
            .setContentText("Longest: ${lines.first()}")
            .setStyle(style)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(base().build())
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ID, notification)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = (context.applicationContext as OwedApp).store
        val result = goAsync()
        // After a reboot or update, settling is enough: it sets the alarm again.
        val tick = intent.action == TICK
        if (tick) store.nextReminder = System.currentTimeMillis() + Reminders.HOUR
        store.whenSettled {
            try {
                if (tick) Reminders.remind(context.applicationContext, store)
            } finally {
                result.finish()
            }
        }
    }

    companion object { const val TICK = "app.owed.TICK" }
}
