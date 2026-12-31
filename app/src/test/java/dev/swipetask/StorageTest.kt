package dev.swipetask

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import androidx.room.Room
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notices get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private lateinit var db: LocalDatabase
    private lateinit var store: Store
    private val data get() = store.state.value!!
    private val now get() = System.currentTimeMillis()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        db = Room.inMemoryDatabaseBuilder(app, LocalDatabase::class.java).allowMainThreadQueries().build()
        store = Store(db, Reminders(app))
        store.refresh()
    }

    @After fun close() { db.close() }

    @Test fun categoriesDeletionUndoAndBackup() {
        assertEquals(defaults, data.categories)
        store.saveCategory(Category(name = "Study", color = "#FF8844"))
        val group = data.categories.last()
        store.saveCategory(group.copy(name = "Campus", color = "#3344FF"))
        store.saveTask(Task(title = "বাংলা notes", note = "A\nB", category = group.id, snooze = 7))
        store.preferences(Prefs(45, Theme.Dark))
        val original = data
        val saved = Backup.encode(original)
        val t = data.tasks.single()
        store.deleteTask(t.id)
        assertTrue(data.tasks.isEmpty())
        store.deleteCategory(group.id)
        store.undo(t)
        assertEquals(INBOX, data.tasks.single().category)
        store.restore(Backup.decode(saved.inputStream()))
        assertEquals(original, data)
        assertEquals("Campus", data.categories.last().name)
    }

    @Test fun invalidBackupsAndFailedTransactionLeaveExistingDataAlone() {
        store.saveTask(Task(title = "Keep me"))
        val original = data
        val text = Backup.encode(data).decodeToString()
        for (bad in listOf("{}", text.replace("Keep me", "  "), text.replace("#9095A1", "pink"),
            text.replace("pending", "bad"), text.replace("SwipeTask", "Other"))) {
            assertTrue(runCatching { Backup.decode(bad.byteInputStream()) }.isFailure)
        }
        val broken = original.copy(tasks = listOf(original.tasks.single().copy(category = 999)))
        assertTrue(runCatching { store.restore(broken) }.isFailure)
        store.refresh()
        assertEquals(original, data)
    }

    @Test fun oneAlarmPerTaskRebuiltOnBootAndCancelledOnCompletion() {
        val start = now
        store.saveTask(Task(title = "Later", due = start + 300000))
        store.saveTask(Task(title = "First", due = start + 60000))
        val times = listOf(start + 60000, start + 300000)
        assertEquals(times, alarms.scheduledAlarms.map { it.triggerAtMs }.sorted())
        assertTrue(alarms.scheduledAlarms.all { it.windowLengthMs == 0L })
        data.tasks.forEach { store.reminders.schedule(it.id, null) }
        assertTrue(alarms.scheduledAlarms.isEmpty())
        store.receive(Intent.ACTION_BOOT_COMPLETED, emptyList())
        assertEquals(times, alarms.scheduledAlarms.map { it.triggerAtMs }.sorted())
        store.complete(data.tasks.first { it.title == "First" }.id)
        assertEquals(start + 300000, alarms.scheduledAlarms.single().triggerAtMs)
        store.deleteTask(data.tasks.first { it.title == "Later" }.id)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun deniedAlarmAccessPausesUntilGranted() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        store.saveTask(Task(title = "Call home", due = now + 500000))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        store.receive(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED, emptyList())
        assertEquals(0L, alarms.scheduledAlarms.single().windowLengthMs)
    }

    @Test fun notificationButtonsUseOverrideAndIgnoreOldIntents() {
        store.saveTask(Task(title = "Exam", category = 3, due = now - 1000, snooze = 17))
        val notification = notices.allNotifications.single()
        assertEquals(listOf("Done", "Snooze"), notification.actions.map { it.title.toString() })
        assertEquals("University", notification.extras.getString(android.app.Notification.EXTRA_TEXT))
        val snooze = shadowOf(notification.actions[1].actionIntent).savedIntent
        val done = shadowOf(notification.actions[0].actionIntent).savedIntent
        val before = now
        store.receive(snooze.action, snooze.data!!.pathSegments)
        assertTrue(notices.allNotifications.isEmpty())
        val t = data.tasks.single()
        assertEquals(SNOOZED, t.status)
        assertTrue(t.due!! in (before + 17 * 60000)..(now + 17 * 60000))
        store.receive(done.action, done.data!!.pathSegments)
        assertEquals(SNOOZED, data.tasks.single().status)
        store.snooze(t.id, now - 1000)
        val latest = shadowOf(notices.allNotifications.single().actions[0].actionIntent).savedIntent
        store.receive(latest.action, latest.data!!.pathSegments)
        assertEquals(DONE, data.tasks.single().status)
        assertTrue(notices.allNotifications.isEmpty())
    }

    @Test fun globalSnoozeAndSimultaneousReminders() {
        store.preferences(Prefs(45))
        val due = now - 1000
        store.saveTask(Task(title = "A", due = due))
        store.saveTask(Task(title = "B", due = due))
        assertEquals(2, notices.allNotifications.size)
        val action = shadowOf(notices.allNotifications.first().actions[1].actionIntent).savedIntent
        val before = now
        store.receive(action.action, action.data!!.pathSegments)
        assertEquals(1, notices.allNotifications.size)
        val t = data.tasks.single { it.status == SNOOZED }
        assertTrue(t.due!! in (before + 45 * 60000)..(now + 45 * 60000))
    }

    @Test fun completedTasksAndPreferencesSurviveDatabaseReopen() {
        val name = "persistence-test.db"
        fun open() = Room.databaseBuilder(app, LocalDatabase::class.java, name)
            .allowMainThreadQueries().build()
        app.deleteDatabase(name)
        try {
            val first = open()
            try {
                val original = Store(first, Reminders(app))
                original.saveTask(Task(title = "Saved offline", category = 4))
                original.complete(original.state.value!!.tasks.single().id)
                original.preferences(Prefs(20, Theme.Dark))
            } finally { first.close() }
            val second = open()
            try {
                val reopened = Store(second, Reminders(app))
                reopened.refresh()
                val restored = reopened.state.value!!
                assertEquals("Saved offline", restored.tasks.single().title)
                assertEquals(DONE, restored.tasks.single().status)
                assertEquals(Prefs(20, Theme.Dark), restored.prefs)
                assertEquals(defaults, restored.categories)
            } finally { second.close() }
        } finally { app.deleteDatabase(name) }
    }

    @Test fun deletingBuiltInsPreservesLoopsCompletedTasksAndBackups() {
        store.saveTask(Task(title = "Read", category = 3, loop = WeeklyLoop(listOf(Slot(6,9,15)))))
        store.saveTask(Task(title = "Old", category = 3, status = DONE))
        val deadline = alarms.scheduledAlarms.single().triggerAtMs
        store.deleteCategory(3)
        assertTrue(data.tasks.all { it.category == INBOX })
        store.saveCategory(data.categories.first().copy(name = "General"))
        data.categories.forEach { store.deleteCategory(it.id) }
        store.refresh()
        assertTrue(data.categories.isEmpty())
        assertEquals(2, data.tasks.size)
        assertTrue(data.tasks.all { it.category == null })
        assertEquals(1, data.tasks.count { it.status == DONE })
        val snapshot = data
        store.restore(Backup.decode(Backup.encode(snapshot).inputStream()))
        assertEquals(snapshot, data)
        assertEquals(deadline, alarms.scheduledAlarms.single().triggerAtMs)
        assertEquals(listOf(uncategorized), data.choices)
    }

    @Test fun bulkDeletionChecksStatusAgainAndHandlesLargeLists() {
        val active = Task(2001, title = "Open")
        val loop = Task(2002, title = "Loop", loop = WeeklyLoop(listOf(Slot(6,9,0))))
        val completed = (1L..1001L).map { Task(it, title = "Finished $it", status = DONE) }
        store.restore(Snapshot(defaults, completed + active + loop, Prefs()))
        val selected = data.tasks.map { it.id }.toSet()
        val alarm = alarms.scheduledAlarms.single().triggerAtMs
        store.reopen(12L)
        store.removeCompleted(selected)
        assertEquals(setOf(12L,2001L,2002L), data.tasks.map { it.id }.toSet())
        assertEquals(alarm, alarms.scheduledAlarms.single().triggerAtMs)
    }
}
