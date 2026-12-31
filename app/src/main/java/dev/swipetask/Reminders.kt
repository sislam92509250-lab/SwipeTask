package dev.swipetask

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import java.time.ZoneId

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

    private fun command(action: String, task: Task, event: Occurrence? = null): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(action)
        val extra = event?.let { "/${it.original}" }.orEmpty()
        intent.data = "swipetask://action/${task.id}/${event?.at ?: task.due}/${task.created}$extra".toUri()
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS)
    }

    // A stable identity per task replaces its previous alarm on every time change.
    private val scheduled = mutableMapOf<Long, Long>()
    private var legacyChecked = false

    private fun alarmIntent(id: Long?) = Intent(context, ReminderReceiver::class.java)
        .setAction(RING).apply { if (id != null) data = "swipetask://alarm/$id".toUri() }

    private fun cancel(id: Long?) {
        val old = PendingIntent.getBroadcast(context, 0, alarmIntent(id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
        if (old != null) {
            alarms.cancel(old)
            old.cancel()
        }
        if (id != null) scheduled.remove(id)
    }

    @SuppressLint("ScheduleExactAlarm")
    fun schedule(id: Long, next: Long?) {
        if (next == null || !exact()) {
            cancel(id)
            return
        }
        if (scheduled[id] == next) return
        val tick = PendingIntent.getBroadcast(context, 0, alarmIntent(id), FLAGS)
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, tick)
            scheduled[id] = next
        } catch (_: SecurityException) {
            // Never fall back to an approximate alarm when special access changes.
            cancel(id)
        }
    }

    fun invalidate() = scheduled.clear()

    private fun tag(id: Long, event: Occurrence?) = if (event == null) "$id" else "$id/${event.original}"
    fun clear(id: Long, event: Occurrence? = null) = manager.cancel(tag(id, event), 1)
    fun clearTask(task: Task) {
        cancel(task.id)
        clear(task.id)
        task.loop?.pending?.forEach { clear(task.id, it) }
    }
    fun clearAll() = manager.cancelAll()

    @SuppressLint("MissingPermission")
    private fun post(task: Task, category: String, event: Occurrence? = null): Boolean {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java)
                .setData("swipetask://task/${task.id}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS
        )
        val detail = if (event == null) category else "$category · ${event.original.loopTime()}" +
            if (event.snoozed) " · Snoozed" else ""
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.title)
            .setContentText(detail)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Done", command(COMPLETE, task, event)).build())
            .addAction(Notification.Action.Builder(null, "Snooze", command(SNOOZE, task, event)).build())
            .build()
        return try {
            manager.notify(tag(task.id, event), 1, notification)
            true
        } catch (_: SecurityException) { false }
    }

    fun reconcile(q: Queries, now: Long, resetClock: Boolean) {
        if (!legacyChecked) {
            cancel(null) // Remove the shared wake-up left by 1.0.
            legacyChecked = true
        }
        val allowed = enabled() && exact()
        val zone = ZoneId.systemDefault()
        val names by lazy { q.categories().associate { it.id to it.name } }
        for (saved in q.timedTasks()) {
            var task = saved.advanceLoop(now, zone, resetClock)
            val loop = task.loop
            if (loop != null) {
                for (old in saved.loop!!.pending) {
                    if (old.alerted && old !in loop.pending) clear(task.id, old)
                }
                if (allowed && loop.pending.any { !it.alerted && it.at <= now }) {
                    task = task.copy(loop = loop.copy(pending = loop.pending.map { event ->
                        if (!event.alerted && event.at <= now && post(task, names[task.category] ?: uncategorized.name, event))
                            event.copy(alerted = true) else event
                    }))
                }
            } else if (allowed && !task.alerted && (task.due ?: Long.MAX_VALUE) <= now) {
                if (post(task, names[task.category] ?: uncategorized.name)) task = task.copy(alerted = true)
            }
            if (task != saved) q.update(task)
            val next = task.nextAlarm()?.takeIf { allowed && it > now }
            schedule(task.id, next)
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
