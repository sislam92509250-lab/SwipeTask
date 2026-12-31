package dev.swipetask

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.io.File
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoopTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notices get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private lateinit var db: LocalDatabase
    private lateinit var store: Store
    private val data get() = store.state.value!!
    private val task get() = data.tasks.single()
    private val sat = LocalDate.of(2027, 1, 2)
    private fun time(hour: Int, min: Int = 0, day: Long = 0) = sat.plusDays(day).atTime(hour, min).millis()
    private var now = time(9, 59)
    private val loop = WeeklyLoop(listOf(Slot(6,10,0), Slot(6,18,0),
        Slot(7,9,0), Slot(7,14,0), Slot(7,20,0)))
    private val draft = Task(title = "Review", category = 3, loop = loop, snooze = 540)

    @Before fun start() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        db = Room.inMemoryDatabaseBuilder(app, LocalDatabase::class.java).allowMainThreadQueries().build()
        store = Store(db, Reminders(app)) { now }
        store.refresh()
    }

    @After fun close() { db.close() }

    private fun alarm(at: Long) {
        val scheduled = alarms.scheduledAlarms.single()
        assertEquals(at, scheduled.triggerAtMs)
        assertEquals(0L, scheduled.windowLengthMs)
        assertTrue(scheduled.isAllowWhileIdle)
        assertEquals(0L, scheduled.intervalMs)
    }

    private fun fire(at: Long) {
        alarm(at)
        now = at
        store.receive("dev.swipetask.DUE", emptyList())
    }

    private fun tap(intent: Intent) = store.receive(intent.action, intent.data!!.pathSegments)

    @Test fun weeklyOrderAndStrictBoundary() {
        val slots = listOf(time(10), time(18), time(9, day=1), time(14, day=1),
            time(20, day=1), time(10, day=7))
        var cursor = now
        for (expected in slots) {
            assertEquals(expected, loop.next(cursor))
            cursor = expected
        }
        assertEquals(time(18), loop.next(time(10)))
    }

    @Test fun notificationSnoozeAcrossNextSlotAndStaleDone() {
        store.saveTask(draft)
        fire(time(10))
        val notice = notices.allNotifications.single()
        val done = shadowOf(notice.actions[0].actionIntent).savedIntent
        tap(shadowOf(notice.actions[1].actionIntent).savedIntent)
        assertTrue(notices.allNotifications.isEmpty())
        assertEquals(time(19), task.loop!!.pending.single().at)
        tap(done)
        alarm(time(18))
        fire(time(18))
        assertEquals(time(18), task.focus(now)!!.original)
        alarm(time(19))
        val evening = shadowOf(notices.allNotifications.single().actions[0].actionIntent).savedIntent
        tap(evening)
        assertEquals(time(18), task.loop!!.lastDone)
        assertEquals(PENDING, task.status)
        assertEquals(time(19), task.displayDue(now))
        fire(time(19))
        assertEquals(time(10), task.focus(now)!!.original)
        store.complete(task.id, task.focus(now))
        assertTrue(task.loop!!.pending.isEmpty())
        assertEquals(time(10), task.loop!!.lastDone)
        assertEquals(loop.slots, task.loop!!.slots)
        alarm(time(9, day=1))
    }

    @Test fun simultaneousRegularAndSnoozedEventsAreIndependent() {
        store.saveTask(draft)
        fire(time(10))
        store.snooze(task.id, time(18), task.focus(now))
        fire(time(18))
        assertEquals(2, notices.allNotifications.size)
        val actions = notices.allNotifications.map { shadowOf(it.actions[0].actionIntent).savedIntent }
        assertNotEquals(actions[0].data, actions[1].data)
        tap(actions[0])
        assertEquals(1, notices.allNotifications.size)
        tap(actions[1])
        assertTrue(notices.allNotifications.isEmpty())
        assertTrue(task.loop!!.pending.isEmpty())
        alarm(time(9,day=1))
    }

    @Test fun cardActionsBeforeDueAndChangesToSchedule() {
        store.saveTask(draft)
        val first = task.focus(now)
        store.complete(task.id, first)
        store.complete(task.id, first)
        alarm(time(18))
        store.snooze(task.id, time(12), task.focus(now))
        alarm(time(12))
        store.saveTask(task.copy(title = "Edited"))
        alarm(time(12))
        store.saveTask(task.copy(loop = WeeklyLoop(listOf(Slot(7, 14, 0)))))
        alarm(time(14,day=1))
        store.saveTask(task.copy(loop = null, due = time(16)))
        alarm(time(16))
        store.complete(task.id)
        assertEquals(DONE, task.status)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun bootRebuildsOneAlarmForEachLoopAndOnce() {
        store.saveTask(draft)
        store.saveTask(draft.copy(title = "Other", loop = WeeklyLoop(listOf(Slot(6,10,30)))))
        store.saveTask(Task(title = "Once", due = time(10,15)))
        val expected = listOf(time(10), time(10,15), time(10,30))
        assertEquals(expected, alarms.scheduledAlarms.map { it.triggerAtMs }.sorted())
        data.tasks.forEach { store.reminders.schedule(it.id, null) }
        store.receive(Intent.ACTION_BOOT_COMPLETED, emptyList())
        assertEquals(expected, alarms.scheduledAlarms.map { it.triggerAtMs }.sorted())
        for (at in expected) {
            now = at
            store.receive("dev.swipetask.DUE", emptyList())
        }
        assertEquals(3, notices.allNotifications.size)
        assertEquals(listOf(time(18),time(10,30,7)), alarms.scheduledAlarms.map { it.triggerAtMs }.sorted())
    }

    @Test fun missedRemindersCatchUpOnlyOnceThenContinue() {
        store.saveTask(draft)
        now = time(15, day=15)
        store.receive(Intent.ACTION_BOOT_COMPLETED, emptyList())
        assertEquals(time(14,day=15), task.focus(now)!!.at)
        assertEquals(1, notices.allNotifications.size)
        store.refresh()
        alarm(time(20,day=15))
        fire(time(20,day=15))
        assertEquals(1, notices.allNotifications.size)
        alarm(time(10,day=21))
    }

    @Test fun slotsFollowLocalZoneAndDstBoundaries() {
        val ny = ZoneId.of("America/New_York")
        val spring = WeeklyLoop(listOf(Slot(7,2,30)))
        assertEquals(Instant.parse("2027-03-21T06:30:00Z").toEpochMilli(),
            spring.next(Instant.parse("2027-03-14T05:00:00Z").toEpochMilli(), ny))
        val fall = WeeklyLoop(listOf(Slot(7,1,30)))
        val first = fall.next(Instant.parse("2027-11-07T04:00:00Z").toEpochMilli(), ny)
        assertEquals(Instant.parse("2027-11-07T05:30:00Z").toEpochMilli(), first)
        assertEquals(Instant.parse("2027-11-14T06:30:00Z").toEpochMilli(), fall.next(first,ny))
        val shifted = draft.copy(loop = loop.copy(zone = "UTC"), due = time(10)).advanceLoop(now, ny)
        assertEquals(loop.next(now, ny), shifted.due)
    }

    @Test fun v1AndV2BackupsAndInvalidSchedules() {
        store.saveTask(Task(title = "Legacy", due = time(17)))
        val legacy = JSONObject(Backup.encode(data).decodeToString()).put("version",1)
        legacy.getJSONArray("tasks").getJSONObject(0).remove("loop")
        assertEquals(data, Backup.decode(legacy.toString().byteInputStream()))
        store.deleteTask(task.id)
        store.saveTask(draft)
        fire(time(10))
        store.snooze(task.id, time(11))
        val before = data
        val bytes = Backup.encode(before)
        store.restore(Backup.decode(bytes.inputStream()))
        assertEquals(before,data)
        alarm(time(11))
        val bad = JSONObject(bytes.decodeToString())
        val slots = bad.getJSONArray("tasks").getJSONObject(0).getJSONObject("loop").getJSONArray("slots")
        slots.getJSONObject(0).put("minute",60)
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(bad.toString().byteInputStream()) }
        slots.getJSONObject(0).put("minute",0)
        slots.put(slots.getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { Backup.decode(bad.toString().byteInputStream()) }
    }

    @Test fun realV1SchemaUpgradesWithoutLosingData() {
        val name = "upgrade-test.db"
        app.deleteDatabase(name)
        val schema = JSONObject(File("schemas/dev.swipetask.LocalDatabase/1.json").readText()).getJSONObject("database")
        app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { sqlite ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                fun run(sql: String) = sqlite.execSQL(sql.replace("${'$'}{TABLE_NAME}", e.getString("tableName")))
                run(e.getString("createSql"))
                val indices = e.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) run(indices.getJSONObject(j).getString("createSql"))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sqlite.execSQL(setup.getString(i))
            sqlite.execSQL("INSERT INTO categories VALUES(8, 'Study', '#2255DD')")
            sqlite.execSQL("INSERT INTO settings VALUES('theme_mode', 'Dark'), ('default_snooze_min', '25')")
            sqlite.execSQL("INSERT INTO tasks VALUES(41,8,'Saved','Keep this',123456,15,'snoozed',456,0)")
            sqlite.execSQL("INSERT INTO tasks VALUES(42,8,'Old','',NULL,NULL,'done',789,0)")
            sqlite.version = 1
        }
        val upgraded = Room.databaseBuilder(app, LocalDatabase::class.java, name)
            .addMigrations(MIGRATION_1_2).allowMainThreadQueries().build()
        try {
            val q = upgraded.queries()
            assertEquals(Prefs(25,Theme.Dark), q.preferences())
            assertEquals("Study", q.categories().single().name)
            assertEquals(Task(41,8,"Saved","Keep this",123456,15,SNOOZED,456), q.task(41))
            assertEquals(DONE,q.task(42)!!.status)
            val newId = q.insert(draft.copy(category = 8, due = time(10)))
            assertTrue(newId > 42)
            assertEquals(loop,q.task(newId)!!.loop)
        } finally { upgraded.close(); app.deleteDatabase(name) }
    }
}
