package dev.swipetask

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import kotlinx.coroutines.launch

const val CHANNEL = "task_reminders"
const val COMPLETE = "dev.swipetask.DONE"
const val SNOOZE = "dev.swipetask.SNOOZE"
private const val RING = "dev.swipetask.DUE"
private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class Reminders(private val context: Context) {
    private val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
    private val alarms = checkNotNull(context.getSystemService(AlarmManager::class.java))

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Task reminders", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    fun enabled() = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun exact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    private fun command(action: String, task: Task? = null): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(action)
        if (task != null) {
            intent.data = "swipetask://action/${task.id}/${task.due}/${task.created}".toUri()
        }
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS)
    }

    // One OS alarm covers all tasks at the next due time.
    @SuppressLint("ScheduleExactAlarm")
    fun schedule(next: Long?) {
        val tick = command(RING)
        if (next == null) {
            alarms.cancel(tick)
            return
        }
        if (exact()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tick)
                return
            } catch (_: SecurityException) {
                // Access was revoked between the check and the call.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tick)
    }

    fun clear(id: Long) = manager.cancel(id.toString(), 1)
    fun clearAll() = manager.cancelAll()

    @SuppressLint("MissingPermission")
    fun post(task: Task, category: String): Boolean {
        if (!enabled()) return false
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java)
                .setData("swipetask://task/${task.id}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.title)
            .setContentText(category)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Done", command(COMPLETE, task)).build())
            .addAction(Notification.Action.Builder(null, "Snooze", command(SNOOZE, task)).build())
            .build()
        return try {
            manager.notify(task.id.toString(), 1, notification)
            true
        } catch (_: SecurityException) { false }
    }

    fun reconcile(q: Queries) {
        val now = System.currentTimeMillis()
        schedule(q.nextDue(now))
        if (!enabled()) return
        val due = q.ready(now)
        if (due.isEmpty()) return
        val names = q.categories().associate { it.id to it.name }
        for (task in due) {
            if (post(task, names.getValue(task.category))) q.delivered(task.id)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SwipeApp
        val result = goAsync()
        app.scope.launch {
            try {
                app.store.receive(intent.action, intent.data?.pathSegments.orEmpty())
            } finally {
                result.finish()
            }
        }
    }
}
