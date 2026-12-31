package dev.swipetask

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

fun Long.local(): LocalDateTime = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDateTime()
fun LocalDateTime.millis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun LocalDate.atNine(): Long = atTime(9, 0).millis()
fun Long.clock(): String = local().format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
fun Long.dateText(today: LocalDate = LocalDate.now()): String {
    val date = local().toLocalDate()
    return when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern(
            if (today.year == date.year) "MMM d" else "MMM d, yyyy", Locale.ENGLISH
        ))
    }
}

enum class View(val title: String) { All("All"), Today("Today"), Upcoming("Upcoming"), Completed("Completed") }

fun Snapshot.visible(view: View, category: Long?, today: LocalDate, now: Long = System.currentTimeMillis()): List<Task> {
    val matching = tasks.filter { t ->
        val day = t.displayDue(now)?.local()?.toLocalDate()
        (category == null || category == (t.category ?: 0L)) && when (view) {
            View.Completed -> t.status == DONE
            View.Today -> t.status != DONE && day == today
            View.Upcoming -> t.status != DONE && day != null && day > today
            View.All -> t.status != DONE
        }
    }
    return if (view == View.Completed) matching else matching.sortedBy { it.displayDue(now) ?: Long.MAX_VALUE }
}

fun Task.section(now: Long): String {
    val today = now.local().toLocalDate()
    val due = displayDue(now)
    return when {
        status == DONE -> "Completed"
        due == null -> "No date"
        due <= now -> "Overdue"
        due.local().toLocalDate() == today -> "Today"
        due.local().toLocalDate() == today.plusDays(1) -> "Tomorrow"
        else -> "Later"
    }
}
