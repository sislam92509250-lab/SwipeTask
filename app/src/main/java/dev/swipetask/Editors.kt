package dev.swipetask

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.*

private fun pickDate(context: Context, start: Long?, picked: (Long) -> Unit) {
    val base = start?.local() ?: LocalDateTime.now().plusHours(1)
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            picked(LocalDateTime.of(year, month + 1, day, hour, minute).millis())
        }, base.hour, base.minute, DateFormat.is24HourFormat(context)).show()
    }, base.year, base.monthValue - 1, base.dayOfMonth).apply {
        datePicker.minDate = LocalDate.now().atStartOfDay().millis()
        show()
    }
}

@Composable
fun Options(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

@Composable
fun Field(value: String, hint: String, limit: Int, modifier: Modifier = Modifier,
          numeric: Boolean = false, multi: Boolean = false, done: (() -> Unit)? = null,
          update: (String) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(value, { s ->
        if (s.length <= limit && (!numeric || s.all { it in '0'..'9' })) update(s)
    }, modifier.fillMaxWidth(), singleLine = !multi, maxLines = if (multi) 4 else 1,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink), cursorBrush = SolidColor(ink),
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(
            capitalization = if (numeric) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = if (done != null) ImeAction.Done else ImeAction.Default
        ), keyboardActions = if (done == null) KeyboardActions.Default else KeyboardActions(onDone = { done() }),
        decorationBox = { input ->
            Column(Modifier.fillMaxWidth().heightIn(min = compactHeight)
                .border(if (focused) 1.5.dp else 1.dp, if (focused) ink else line, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                if (focused || value.isNotEmpty()) {
                    Text(hint, color = subtle, fontSize = 11.sp, lineHeight = 14.sp)
                    input()
                } else {
                    Box {
                        Text(hint, color = subtle, fontSize = 14.sp, lineHeight = 19.sp)
                        input()
                    }
                }
            }
        })

}

@Composable
fun Primary(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = compactHeight),
        shape = shape) {
        Text(label, fontSize = 15.sp, fontWeight = appWeight)
    }
}

@Composable
fun TaskEditor(task: Task?, data: Snapshot, filter: Long?, view: View, close: () -> Unit,
               save: (Task) -> Unit, delete: (Long) -> Unit) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf(task?.title.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(task?.note.orEmpty()) }
    var cat by rememberSaveable { mutableLongStateOf(if (task != null) task.category ?: 0L else filter ?: data.choices.first().id) }
    var minutes by rememberSaveable { mutableStateOf(task?.snooze?.toString().orEmpty()) }
    var more by rememberSaveable { mutableStateOf(note.isNotEmpty() || minutes.isNotEmpty()) }
    var due by rememberSaveable { mutableStateOf(
        if (task == null && view == View.Upcoming) LocalDate.now().plusDays(1).atNine() else task?.due?.takeIf { task.loop == null }
    ) }
    var error by rememberSaveable { mutableStateOf("") }
    val validMinutes = minutes.isEmpty() || (minutes.toIntOrNull() ?: 0) in 1..525600
    val focusManager = LocalFocusManager.current
    var repeating by rememberSaveable { mutableStateOf(task?.loop != null) }
    var days by rememberSaveable {
        mutableStateOf(task?.loop?.slots.orEmpty().map { it.day }.distinct().toIntArray())
    }
    var codes by rememberSaveable {
        mutableStateOf(task?.loop?.slots.orEmpty().map { it.code }.toIntArray())
    }
    val slots = remember(codes) { codes.map(Slot::fromCode) }
    val chosen = slots.filter { it.day in days }
    val validLoop = days.isNotEmpty() && days.all { day -> chosen.any { it.day == day } }
    val canSave = title.isNotBlank() && validMinutes && (!repeating || validLoop)
    fun submit() {
        if (!canSave) return
        if (!repeating && due != task?.due && (due ?: Long.MAX_VALUE) <= System.currentTimeMillis()) {
            error = "Pick a time in the future."
            return
        }
        val loop = if (repeating) WeeklyLoop(chosen) else null
        val next = loop?.next(System.currentTimeMillis()) ?: due
        save((task ?: Task(title = "")).copy(title = title.trim(), category = cat.takeUnless { it == 0L }, due = next,
            note = note.trim(), snooze = minutes.toIntOrNull(), loop = loop,
            status = if (repeating) PENDING else task?.status ?: PENDING))
    }
    SheetTitle(if (task == null) "New task" else "Edit task", close)
    val focus = remember { FocusRequester() }
    Field(title, "Task title", 160, Modifier.focusRequester(focus), done = ::submit) { title = it }
    LaunchedEffect(Unit) { if (task == null) focus.requestFocus() }
    Caption("Category")
    Options { data.choices.forEach { c -> Pill(c.name, cat == c.id, c) { cat = c.id } } }
    Caption("Repeat")
    Options {
        Pill("Once", !repeating) { repeating = false; focusManager.clearFocus() }
        Pill("Custom Loop", repeating) { repeating = true; focusManager.clearFocus() }
    }
    if (repeating) {
        LoopEditor(days.toList(), slots, { days = it.toIntArray() },
            { list -> codes = list.map { it.code }.toIntArray() })
    } else {
        Caption("Reminder")
        Options {
            Pill("No date", due == null) { due = null; error = "" }
            Pill("In 1 hour") {
                due = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0).millis()
                error = ""
            }
            Pill("Tomorrow") { due = LocalDate.now().plusDays(1).atNine(); error = "" }
        }
        Row(Modifier.fillMaxWidth().clip(shape).background(wash).clickable {
            pickDate(context, due) { due = it; error = "" }
        }.heightIn(min = compactHeight).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(Symbol.Calendar, 20.dp)
            Text(due?.let { "${it.dateText()} · ${it.clock()}" } ?: "Choose date and time",
                Modifier.weight(1f), fontSize = 15.sp)
            Glyph(Symbol.Right, 16.dp)
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    }
    if (!more) {
        TextButton(onClick = { more = true }) {
            Glyph(Symbol.Plus, 17.dp)
            Spacer(Modifier.width(6.dp))
            Text("Note and snooze options")
        }
    } else {
        Field(note, "Note (optional)", 2000, multi = true) { note = it }
        Field(minutes, "Snooze minutes (default ${data.prefs.minutes})", 6, numeric = true) { minutes = it }
        if (!validMinutes) Text("Use 1 to 525600 minutes or leave blank.", color = MaterialTheme.colorScheme.error)
    }
    Primary(if (task == null) "Add task" else "Save changes", canSave, ::submit)
    if (task != null) {
        TextButton(onClick = { delete(task.id) }, modifier = Modifier.fillMaxWidth()) {
            Glyph(Symbol.Bin, 18.dp, MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text("Delete task", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun SnoozeSheet(task: Task, prefs: Prefs, close: () -> Unit, apply: (Long) -> Unit) {
    val context = LocalContext.current
    var custom by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf(false) }
    val minutes = task.snooze ?: prefs.minutes
    fun later(value: Int) = apply(System.currentTimeMillis() + value * 60000L)
    SheetTitle("Snooze", close)
    Text(task.title, color = subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Options {
        Pill("+10m") { later(10) }
        Pill("+30m") { later(30) }
        Pill("+1h") { later(60) }
        Pill("Tomorrow") { apply(LocalDate.now().plusDays(1).atNine()) }
    }
    Text("Tomorrow sets the reminder for 9:00 AM.", color = subtle, fontSize = 13.sp)
    Field(custom, "Custom duration in minutes", 6, numeric = true) { custom = it }
    val value = if (custom.isEmpty()) minutes else custom.toIntOrNull() ?: 0
    Primary("Snooze for $value min", value in 1..525600) { later(value) }
    OutlinedButton(onClick = {
        pickDate(context, null) {
            if (it > System.currentTimeMillis()) apply(it) else error = true
        }
    }, modifier = Modifier.fillMaxWidth().heightIn(min = compactHeight), shape = shape) {
        Glyph(Symbol.Calendar, 18.dp)
        Spacer(Modifier.width(8.dp))
        Text("Custom date and time")
    }
    if (error) Text("Pick a time in the future.", color = MaterialTheme.colorScheme.error)
}
