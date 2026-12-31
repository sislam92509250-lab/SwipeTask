package dev.swipetask

import android.Manifest
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import java.time.LocalDate

enum class Sheet { Edit, Snooze, Settings, Groups, GroupEditor }

fun interface Write {
    operator fun invoke(operation: Store.() -> Unit)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeTask(data: Snapshot, store: Store, selected: Long?, consumed: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as SwipeApp
    val write = remember(store) {
        Write { operation ->
            app.scope.launch {
                try { store.operation() }
                catch (e: Exception) {
                    if (e is CancellationException) throw e
                    store.messages.trySend(Message("Couldn’t save changes. Please try again."))
                }
            }
        }
    }
    var view by rememberSaveable { mutableStateOf(View.All) }
    var category by rememberSaveable { mutableStateOf<Long?>(null) }
    var panel by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var snoozeTarget by rememberSaveable { mutableStateOf<LongArray?>(null) }
    var group by rememberSaveable { mutableStateOf<Long?>(null) }
    var toast by remember { mutableStateOf<Message?>(null) }
    var notifications by remember { mutableStateOf(store.reminders.enabled()) }
    var exact by remember { mutableStateOf(store.reminders.exact()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var foreground by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications = store.reminders.enabled()
        write { refresh() }
    }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !asked &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            asked = true
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val channel = context.getSystemService(android.app.NotificationManager::class.java)
            val intent = if (channel?.areNotificationsEnabled() == true)
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
            else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            context.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    fun promptIfNeeded() {
        if (!notifications && !asked && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            askNotifications()
    }

    LifecycleResumeEffect(Unit) {
        notifications = store.reminders.enabled()
        exact = store.reminders.exact()
        now = System.currentTimeMillis()
        foreground = true
        onPauseOrDispose { foreground = false }
    }
    LaunchedEffect(selected) {
        if (selected != null) {
            if (data.tasks.any { it.id == selected }) {
                editing = selected
                panel = Sheet.Edit
            }
            consumed()
        }
    }
    LaunchedEffect(data.choices) {
        if (data.choices.none { it.id == category }) category = null
    }
    LaunchedEffect(store) {
        for (event in store.messages) toast = event
    }
    LaunchedEffect(toast) {
        if (toast != null) { delay(3000); toast = null }
    }
    // Refresh visible labels at the next event or local midnight, only while open.
    LaunchedEffect(foreground, data.tasks, now) {
        if (foreground) {
            val midnight = now.local().toLocalDate().plusDays(1).atStartOfDay().millis()
            val next = data.tasks.asSequence().filter { it.status != DONE }.flatMap { t ->
                sequenceOf(t.due) + t.loop?.pending.orEmpty().asSequence().map { it.at }
            }.filterNotNull()
                .filter { it > now }.minOrNull() ?: midnight
            delay((minOf(midnight, next) - System.currentTimeMillis() + 50L).coerceAtLeast(1L))
            now = System.currentTimeMillis()
        }
    }
    val today = now.local().toLocalDate()
    val tasks = remember(data, view, category, now) { data.visible(view, category, today, now) }
    val timed = data.tasks.any { it.status != DONE && it.due != null && !it.alerted }
    val warning = when {
        !timed -> null
        !notifications -> "Notifications are off. Tap to enable reminders."
        !exact -> "Reminders paused. Tap to allow exact alarms."
        else -> null
    }
    Surface(Modifier.fillMaxSize(), color = paper, contentColor = ink) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                TaskList(tasks, data.choices, view, category, now,
                    onFilter = { f, c -> view = f; category = c },
                    onGroups = { panel = Sheet.Groups }, onSettings = { panel = Sheet.Settings },
                    onEdit = { editing = it.id; panel = Sheet.Edit },
                    onToggle = { task ->
                        write { if (task.status == DONE) reopen(task.id) else complete(task.id, task.focus(now)) }
                    },
                    onSnooze = { task ->
                        editing = task.id
                        snoozeTarget = task.focus(now)?.let { longArrayOf(it.original, it.at) }
                        panel = Sheet.Snooze
                    }, warning = warning,
                    removeCompleted = { ids -> write { removeCompleted(ids) } })
                if (view != View.Completed || tasks.isEmpty()) Button(
                    onClick = { editing = null; panel = Sheet.Edit },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).heightIn(min = compactHeight),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 9.dp), shape = shape,
                    elevation = ButtonDefaults.buttonElevation(2.dp)
                ) {
                    Glyph(Symbol.Plus, 19.dp, paper)
                    Spacer(Modifier.width(9.dp))
                    Text("New task", fontSize = 15.sp, fontWeight = appWeight)
                }
                AnimatedVisibility(toast != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 62.dp),
                    enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
                    toast?.let { event ->
                        Snackbar(modifier = Modifier.padding(horizontal = 14.dp), containerColor = ink, contentColor = paper,
                            shape = shape, action = {
                                event.undo?.let { task ->
                                    TextButton(onClick = { write { undo(task) }; toast = null }) {
                                        Text("Undo", color = paper, fontWeight = appWeight)
                                    }
                                }
                            }) { Text(event.text) }
                    }
                }
            }
        }
    }

    val active = panel ?: return
    val current = data.tasks.firstOrNull { it.id == editing }
    val close = { panel = null }
    val contentDensity = LocalDensity.current
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = paper, contentColor = ink, dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
        CompositionLocalProvider(LocalDensity provides contentDensity) {
            key(active, editing, group) {
                Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).size(38.dp, 4.dp).background(line, CircleShape))
                    when (active) {
                        Sheet.Edit -> {
                            if (editing != null && current == null) {
                                SheetTitle("Task unavailable", close)
                            } else TaskEditor(current, data, category, view, close,
                                save = { draft ->
                                    write { saveTask(draft) }
                                    if (draft.due != null && draft.status != DONE) promptIfNeeded()
                                    if (draft.status != DONE) {
                                        if (view == View.Completed || view == View.Today && draft.due?.local()?.toLocalDate() != today ||
                                            view == View.Upcoming && (draft.due == null || draft.due.local().toLocalDate() <= today)) view = View.All
                                        if (category != null) category = draft.category ?: 0L
                                    }
                                    close()
                                }, delete = { id -> write { deleteTask(id) }; close() })
                        }
                        Sheet.Snooze -> if (current != null && current.status != DONE) {
                            SnoozeSheet(current, data.prefs, close) { until ->
                                val target = snoozeTarget?.let { Occurrence(it[0], it[1]) }
                                write {
                                    snooze(current.id, until, target)
                                    messages.trySend(Message("Snoozed until ${until.dateText()} · ${until.clock()}"))
                                }
                                promptIfNeeded()
                                close()
                            }
                        } else SheetTitle("Task unavailable", close)
                        Sheet.Groups -> Groups(data, close) { id -> group = id; panel = Sheet.GroupEditor }
                        Sheet.GroupEditor -> CategoryEditor(data, group, write) { panel = Sheet.Groups }
                        Sheet.Settings -> SettingsSheet(data, write, notifications, exact, ::askNotifications,
                            alarmAccess = {
                                if (Build.VERSION.SDK_INT >= 31) {
                                    val uri = "package:${context.packageName}".toUri()
                                    try { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri)) }
                                    catch (_: android.content.ActivityNotFoundException) {
                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
                                    }
                                }
                            }, manage = { panel = Sheet.Groups }, close = close, restored = {
                                view = View.All; category = null; toast = null; close()
                            })
                    }
                }
            }
        }
    }
}

@Composable
fun SheetTitle(title: String, close: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 21.sp, lineHeight = 26.sp, letterSpacing = (-0.5).sp, fontWeight = appWeight)
        Tool(Symbol.X, "Close", click = close)
    }
}
