package dev.swipetask

import androidx.core.graphics.toColorInt

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
fun Groups(data: Snapshot, close: () -> Unit, edit: (Long?) -> Unit) {
    SheetTitle("Manage categories", close)
    data.categories.forEach { c ->
        Row(Modifier.fillMaxWidth().clip(shape).clickable { edit(c.id) }.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Dot(c, 10.dp)
            Text(c.name, Modifier.weight(1f), fontWeight = appWeight)
            Text(data.tasks.count { it.category == c.id && it.status != DONE }.toString(), color = subtle)
            Glyph(Symbol.Edit, 18.dp, subtle)
        }
    }
    Primary("Add category") { edit(null) }
}

@Composable
fun CategoryEditor(data: Snapshot, id: Long?, write: Write, close: () -> Unit) {
    val current = data.categories.find { it.id == id }
    var name by rememberSaveable { mutableStateOf(current?.name.orEmpty()) }
    val colors = listOf("#637FE6","#8273E8","#D665A2","#ED6464","#EE895D","#DFAC37","#21AE8C","#9095A1")
    var color by rememberSaveable { mutableStateOf(current?.color ?: colors.first()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val duplicate = uncategorized.name.equals(name.trim(), ignoreCase = true) || data.categories.any { it.id != id && it.name.equals(name.trim(), ignoreCase = true) }
    SheetTitle(if (id == null) "New category" else "Edit category", close)
    Field(name, "Category name", 32) { name = it }
    if (duplicate) Text("That name is already in use.", color = MaterialTheme.colorScheme.error)
    Caption("Dot color")
    Options {
        colors.forEach { choice ->
            Box(Modifier.size(33.dp).clip(CircleShape).background(Color(choice.toColorInt()))
                .semantics { contentDescription = "Color $choice"; selected = choice == color }
                .clickable { color = choice }, Alignment.Center) {
                if (color == choice) Glyph(Symbol.Check,20.dp,Color.White)
            }
        }
    }
    Primary("Save category", !duplicate && name.isNotBlank()) {
        write { saveCategory(Category(id ?: 0L, name.trim(), color)) }
        close()
    }
    if (id != null) {
        TextButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Delete category", color = MaterialTheme.colorScheme.error)
        }
        val fallback = data.categories.find { it.id == INBOX && it.id != id }?.name ?: uncategorized.name
        if (confirm) Confirm("Delete category?", "All its tasks will move to $fallback.",
            "Delete", { confirm = false }) {
            write { deleteCategory(id) }
            close()
        }
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, cancel: () -> Unit, ok: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, containerColor = paper, title = { Text(title) },
        text = { Text(text) }, confirmButton = {
            TextButton(onClick = ok) { Text(action, color = MaterialTheme.colorScheme.error) }
        }, dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}

@Composable
fun SettingsSheet(data: Snapshot, write: Write, notifications: Boolean, exact: Boolean,
                  allow: () -> Unit, alarmAccess: () -> Unit, manage: () -> Unit, close: () -> Unit, restored: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var minutes by rememberSaveable(data.prefs.minutes) { mutableStateOf(data.prefs.minutes.toString()) }
    var status by remember { mutableStateOf("") }
    var proposed by remember { mutableStateOf<Snapshot?>(null) }
    val export = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            status = "Saving backup…"
            status = withContext(Dispatchers.IO) {
                try {
                    val bytes = Backup.encode(data)
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                    "Backup saved."
                } catch (_: Exception) { "Couldn’t save the file. Check storage and file size." }
            }
        }
    }
    val import = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            status = "Checking backup…"
            proposed = withContext(Dispatchers.IO) {
                try { checkNotNull(resolver.openInputStream(uri)).use { Backup.decode(it) } }
                catch (_: Exception) { null }
            }
            status = if (proposed == null) "Invalid backup or file over 16 MB. Nothing changed." else ""
        }
    }
    SheetTitle("Settings", close)
    Caption("Appearance")
    Options {
        Theme.entries.forEach { t ->
            Pill(if (t == Theme.Dark) "AMOLED dark" else t.name, data.prefs.theme == t) {
                write { preferences(data.prefs.copy(theme = t)) }
            }
        }
    }
    val text = LocalTextSettings.current
    Caption("Font size")
    Options {
        TextSize.entries.forEach { size ->
            Pill(size.name, size == text.size) { text.choose(size) }
        }
    }
    Caption("Font weight")
    Options {
        Thickness.entries.forEach { weight ->
            Pill(weight.name, weight == text.thickness) { text.choose(weight) }
        }
    }
    Row(Modifier.fillMaxWidth().clip(shape).background(wash).clickable(onClick = manage)
        .heightIn(min = compactHeight).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(Symbol.Groups, 18.dp)
        Text("Manage categories", Modifier.weight(1f), fontSize = 14.sp)
        Glyph(Symbol.Right, 16.dp)
    }
    Caption("Reminders")
    Permission("Notifications", notifications, "Allow", allow)
    Permission("Alarm timing", exact, "Allow exact", alarmAccess, if (exact) "Exact" else "Paused")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(minutes, "Default snooze (minutes)", 4, Modifier.weight(1f), numeric = true) { minutes = it }
        val n = minutes.toIntOrNull() ?: 0
        TextButton(onClick = { write { preferences(data.prefs.copy(minutes = n)) } },
            enabled = n in 1..1440 && n != data.prefs.minutes) { Text("Save") }
    }
    if ((minutes.toIntOrNull() ?: 0) !in 1..1440)
        Text("Use 1 to 1440 minutes.", color = MaterialTheme.colorScheme.error)
    HorizontalDivider(color = line)
    Caption("Local backup")
    Text("Backups include tasks and notes in plain text. Keep them private.",
        color = subtle, fontSize = 13.sp, lineHeight = 17.sp)
    Options {
        Pill("Export JSON") { export.launch("SwipeTask-${java.time.LocalDate.now()}.json") }
        Pill("Import JSON") { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
    }
    if (status.isNotEmpty()) Text(status, color = subtle, fontSize = 14.sp)
    proposed?.let { backup ->
        Confirm("Replace local data?",
            "This backup has ${backup.tasks.size} tasks and ${backup.categories.size} categories. It will replace all current tasks, categories and settings.",
            "Replace", { proposed = null }) {
            proposed = null
            write {
                restore(backup)
                messages.trySend(Message("Backup restored"))
            }
            restored()
        }
    }
}

@Composable
private fun Permission(name: String, enabled: Boolean, label: String, click: () -> Unit,
                       detail: String = if (enabled) "On" else "Off") {
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), fontWeight = appWeight, fontSize = 14.sp)
        Text(detail, color = subtle, fontSize = 13.sp)
        if (!enabled) TextButton(onClick = click) { Text(label) }
    }
}
