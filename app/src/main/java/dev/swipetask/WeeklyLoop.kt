package dev.swipetask

import androidx.room.TypeConverter
import org.json.JSONArray
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

// ISO weekdays in storage. The editor starts with Saturday.
val week = listOf(6, 7, 1, 2, 3, 4, 5)
fun dayName(day: Int) = DayOfWeek.of(day).getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
private val clockFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
fun Long.loopTime() = local().format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.ENGLISH))

data class Slot(val day: Int, val hour: Int, val minute: Int) {
    init { require(day in 1..7 && hour in 0..23 && minute in 0..59) }
    val label get() = LocalTime.of(hour, minute).format(clockFormat)
    val code get() = day * 1440 + hour * 60 + minute
    companion object {
        fun fromCode(code: Int) = Slot(code / 1440, code % 1440 / 60, code % 60)
    }
}

// 'original' identifies a single occurrence even after repeated snoozes.
data class Occurrence(
    val original: Long, val at: Long = original,
    val snoozed: Boolean = false, val alerted: Boolean = false
)

data class WeeklyLoop(
    val slots: List<Slot>,
    val zone: String = ZoneId.systemDefault().id,
    val pending: List<Occurrence> = emptyList(),
    val lastDone: Long? = null
) {
    init {
        require(slots.isNotEmpty() && slots.distinct().size == slots.size)
        require(pending.distinctBy { it.original }.size == pending.size)
        require(pending.count { !it.snoozed } <= 1)
        require(pending.all { it.snoozed || it.at == it.original })
    }

    // Search by local calendar date, never by adding 24 hours to an instant.
    private fun find(time: Long, forward: Boolean, zoneId: ZoneId): Long {
        val start = Instant.ofEpochMilli(time).atZone(zoneId).toLocalDate()
        // Include an extra week if a spring-forward transition skips the only slot.
        for (offset in 0L..14L) {
            val date = start.plusDays(if (forward) offset else -offset)
            val times = slots.asSequence().filter { it.day == date.dayOfWeek.value }.mapNotNull {
                val local = date.atTime(it.hour, it.minute)
                val firstOffset = zoneId.rules.getValidOffsets(local).firstOrNull() ?: return@mapNotNull null
                local.toInstant(firstOffset).toEpochMilli()
            }
            val result = if (forward) times.filter { it > time }.minOrNull()
                         else times.filter { it <= time }.maxOrNull()
            if (result != null) return result
        }
        error("No matching weekday")
    }

    fun next(after: Long, zoneId: ZoneId = ZoneId.systemDefault()) = find(after, true, zoneId)
    fun latest(now: Long, zoneId: ZoneId) = find(now, false, zoneId)
}

// due_at always points to the next ordinary slot. Snoozes run alongside it.
fun Task.advanceLoop(now: Long, zoneId: ZoneId = ZoneId.systemDefault(), resetClock: Boolean = false): Task {
    val series = loop ?: return this
    if (series.zone != zoneId.id || (resetClock && due != null && due > now)) {
        return copy(due = series.next(now, zoneId), loop = series.copy(zone = zoneId.id))
    }
    if (due == null) return copy(due = series.next(now, zoneId))
    if (due > now) return this
    // After downtime only the most recent missed regular slot needs an alert.
    val latest = series.latest(now, zoneId)
    val waiting = series.pending.filter { it.snoozed && it.original != latest } + Occurrence(latest)
    return copy(due = series.next(now, zoneId), loop = series.copy(pending = waiting))
}

fun Task.nextAlarm(): Long? {
    if (status == DONE) return null
    val regular = due?.takeUnless { alerted }
    val snooze = loop?.pending?.filterNot { it.alerted }?.minOfOrNull { it.at }
    return listOfNotNull(regular, snooze).minOrNull()
}

fun Task.focus(now: Long): Occurrence? {
    val series = loop ?: return null
    val regular = due?.let { Occurrence(it) }
    val options = series.pending + listOfNotNull(regular)
    return options.filter { it.at <= now }.maxByOrNull { it.at } ?: options.minByOrNull { it.at }
}

fun Task.displayDue(now: Long) = focus(now)?.at ?: due

// Both UI and notification actions operate on the same immutable pair of times.
fun Task.actOnLoop(target: Occurrence, now: Long, snoozeUntil: Long?): Task {
    val series = loop ?: return this
    val waiting = series.pending.filterNot { it.original == target.original && it.at == target.at }
    val early = target.original == due && target.at == due
    if (!early && waiting.size == series.pending.size) return this
    val remaining = if (snoozeUntil == null) waiting
        else waiting + Occurrence(target.original, snoozeUntil, snoozed = true)
    return copy(
        due = if (early) series.next(target.original) else due,
        loop = series.copy(pending = remaining,
            lastDone = if (snoozeUntil == null) target.original else series.lastDone)
    ).advanceLoop(now)
}

// The same validated shape is used for Room and portable v2 backups.
class LoopJson {
    @TypeConverter fun encode(loop: WeeklyLoop?): String? = loop?.let { json(it).toString() }
    @TypeConverter fun decode(value: String?): WeeklyLoop? = value?.let { parse(JSONObject(it)) }

    companion object {
        fun json(loop: WeeklyLoop): JSONObject {
            val slots = JSONArray()
            loop.slots.forEach {
                slots.put(JSONObject().put("day", it.day).put("hour", it.hour).put("minute", it.minute))
            }
            val pending = JSONArray()
            loop.pending.forEach {
                pending.put(JSONObject().put("original", it.original).put("at", it.at)
                    .put("snoozed", it.snoozed).put("alerted", it.alerted))
            }
            return JSONObject().put("slots", slots).put("zone", loop.zone).put("pending", pending)
                .put("last_done", loop.lastDone ?: JSONObject.NULL)
        }

        fun parse(json: JSONObject): WeeklyLoop {
            val slots = json.getJSONArray("slots")
            require(slots.length() in 1..10080)
            val items = List(slots.length()) { i ->
                val s = slots.getJSONObject(i)
                Slot(s.get("day") as Int, s.get("hour") as Int, s.get("minute") as Int)
            }
            val pending = json.getJSONArray("pending")
            val events = List(pending.length()) { i ->
                val p = pending.getJSONObject(i)
                Occurrence(p.timestamp("original"), p.timestamp("at"),
                    p.get("snoozed") as Boolean, p.get("alerted") as Boolean)
            }
            val done = if (json.isNull("last_done")) null else json.timestamp("last_done")
            val zone = json.get("zone") as String
            require(zone.isNotBlank() && zone.length <= 128)
            return WeeklyLoop(items, zone, events, done)
        }

        private fun JSONObject.timestamp(name: String): Long {
            val n = get(name)
            require(n is Int || n is Long)
            return (n as Number).toLong().also { require(it in 0..253402300799999L) }
        }
    }
}
