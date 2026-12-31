package dev.swipetask

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TaskList(
    tasks: List<Task>, categories: List<Category>, view: View, category: Long?, now: Long,
    onFilter: (View, Long?) -> Unit, onGroups: () -> Unit, onSettings: () -> Unit,
    onEdit: (Task) -> Unit, onToggle: (Task) -> Unit, onSnooze: (Task) -> Unit,
    warning: String?
) {
    val names = remember(categories) { categories.associateBy { it.id } }
    var open by remember(view, category) { mutableStateOf<Long?>(null) }
    val scroll = rememberLazyListState()
    LaunchedEffect(view, category) { scroll.scrollToItem(0) }
    val title = category?.let { names[it]?.name } ?: if (view == View.All) "All tasks" else view.title
    val date = now.local().format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 21.dp, end = 9.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(ink, RoundedCornerShape(9.dp)), Alignment.Center) {
                Glyph(Symbol.Mark, 23.dp, paper)
            }
            Spacer(Modifier.width(9.dp))
            Text("SwipeTask", Modifier.weight(1f), fontWeight = FontWeight.Bold,
                fontSize = 19.sp, letterSpacing = (-0.6).sp, maxLines = 1)
            Tool(Symbol.Groups, "Manage categories", click = onGroups)
            Tool(Symbol.Settings, "Settings", click = onSettings)
        }
        LazyColumn(Modifier.fillMaxSize(), state = scroll,
            contentPadding = PaddingValues(bottom = 112.dp)) {
            item("header") {
                Column(Modifier.padding(start = 21.dp, end = 21.dp, top = 21.dp, bottom = 20.dp)) {
                    Text(date, color = subtle, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f, fill = false), fontSize = 35.sp, lineHeight = 40.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = (-1.25).sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(11.dp))
                        Box(Modifier.background(wash, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(tasks.size.toString(), color = subtle, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    View.entries.forEach { f ->
                        Pill(f.title, view == f && category == null) { onFilter(f, null) }
                    }
                    Box(Modifier.padding(horizontal = 3.dp).size(1.dp, 22.dp).background(line))
                    categories.forEach { c -> Pill(c.name, c.id == category, c) { onFilter(View.All, c.id) } }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (warning != null) item("access") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                    .clip(shape).background(wash).clickable(onClick = onSettings).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Glyph(Symbol.Alarm, 18.dp)
                    Text(warning, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 18.sp)
                    Glyph(Symbol.Right, 16.dp)
                }
            }
            if (tasks.isEmpty()) item("empty") {
                EmptyList(view, category)
            } else {
                tasks.groupBy { it.section(now) }.forEach { (heading, rows) ->
                    item("section-$heading") {
                        Row(Modifier.padding(start = 22.dp, top = 14.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Caption(heading, if (heading == "Overdue") MaterialTheme.colorScheme.error else subtle)
                            Spacer(Modifier.width(8.dp))
                            Text(rows.size.toString(), color = subtle, fontSize = 12.sp)
                        }
                    }
                    items(rows, key = { it.id }) { task ->
                        Box(Modifier.animateItem(fadeInSpec = tween(180), placementSpec = tween(200, easing = LinearOutSlowInEasing),
                            fadeOutSpec = tween(150)).padding(horizontal = 18.dp, vertical = 5.dp)) {
                            TaskCard(task, names.getValue(task.category), now, open == task.id,
                                { open = if (it) task.id else null },
                                { if (open == null) onEdit(task) else open = null },
                                { open = null; onToggle(task) }, { open = null; onSnooze(task) })
                        }
                    }
                }
                if (view != View.Completed) item("tip") {
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center) {
                        Glyph(Symbol.Arrow,16.dp,subtle)
                        Spacer(Modifier.width(6.dp))
                        Text("Swipe right for Done or Snooze", fontSize = 12.sp, color = subtle)
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskCard(t: Task, c: Category, now: Long, open: Boolean, reveal: (Boolean) -> Unit,
                     edit: () -> Unit, toggle: () -> Unit, snooze: () -> Unit) {
    val done = t.status == DONE
    val width = with(LocalDensity.current) { 158.dp.toPx() }
    var drag by remember { mutableStateOf<Float?>(null) }
    val x by animateFloatAsState(drag ?: if (open) width else 0f,
        if (drag != null) snap() else tween(190, easing = LinearOutSlowInEasing), label = "Swipe")
    val state = rememberDraggableState { d -> drag = ((drag ?: x) + d).coerceIn(0f, width) }
    val swipe = Modifier.draggable(state, Orientation.Horizontal, enabled = !done,
        onDragStarted = { drag = x }, onDragStopped = { speed ->
            reveal(speed > 700f || (speed >= -700f && (drag ?: x) > width * 0.4f))
            drag = null
        })
    Box(Modifier.fillMaxWidth().clip(shape).background(wash).then(swipe)) {
        if (!done && (open || x > 0f)) {
            Row(Modifier.matchParentSize()) {
                Action("Done", Symbol.Check, ink, paper, toggle)
                Action("Snooze", Symbol.Alarm, wash, ink, snooze)
            }
        }
        Row(Modifier.offset { IntOffset(x.roundToInt(), 0) }.fillMaxWidth().clip(shape)
            .background(paper).border(1.dp, line, shape)
            .semantics { if (!done) customActions = listOf(CustomAccessibilityAction("Snooze") { snooze(); true }) }
            .clickable(onClick = edit).padding(start = 3.dp, end = 13.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).semantics {
                contentDescription = if (done) "Reopen ${t.title}" else "Complete ${t.title}"
            }.clickable(onClick = toggle), Alignment.Center) {
                Box(Modifier.size(22.dp).border(1.6.dp, if (done) ink else MaterialTheme.colorScheme.outline,
                    CircleShape).background(if (done) ink else paper, CircleShape), Alignment.Center) {
                    if (done) Glyph(Symbol.Check, 15.dp, paper)
                }
            }
            Column(Modifier.weight(1f).padding(start = 2.dp)) {
                Text(t.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp,
                    color = if (done) subtle else ink, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null)
                if (t.note.isNotBlank()) Text(t.note, fontSize = 13.sp, lineHeight = 19.sp, color = subtle,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(c)
                    Spacer(Modifier.width(6.dp))
                    Text(c.name, Modifier.weight(1f, fill = false), color = subtle, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    t.due?.let { due ->
                        val alert = if (!done && due <= now) MaterialTheme.colorScheme.error else subtle
                        Spacer(Modifier.width(12.dp))
                        Glyph(if (t.status == SNOOZED) Symbol.Alarm else Symbol.Clock, 14.dp, alert)
                        Spacer(Modifier.width(4.dp))
                        val day = due.dateText(now.local().toLocalDate())
                        val prefix = if (!done && day in listOf("Today", "Tomorrow") && due > now) "" else "$day · "
                        Text(prefix + due.clock(), color = alert, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
            if (!done) Tool(Symbol.Alarm, "Snooze ${t.title}", subtle, snooze)
        }
    }
}

@Composable
private fun Action(label: String, symbol: Symbol, bg: Color, fg: Color, click: () -> Unit) {
    Column(Modifier.width(79.dp).fillMaxHeight().background(bg).clickable(onClick = click),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Glyph(symbol, 22.dp, fg)
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = fg)
    }
}

@Composable
private fun EmptyList(view: View, category: Long?) {
    val bg = paper
    val fg = ink
    val halo = wash
    val edge = line
    Column(Modifier.fillMaxWidth().padding(top = 58.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(176.dp, 126.dp)) {
            val s = size.width / 176f
            scale(s, s, Offset.Zero) {
                drawCircle(halo, 60f, Offset(88f,62f))
                fun card(offset: Offset, stroke: Color) {
                    drawRoundRect(bg,offset,Size(98f,72f),CornerRadius(13f))
                    drawRoundRect(stroke,offset,Size(98f,72f),CornerRadius(13f),style=Stroke(1.6f))
                }
                rotate(-12f, Offset(83f,60f)) { card(Offset(31f,22f),edge) }
                rotate(7f, Offset(90f,62f)) {
                    card(Offset(42f,28f),fg)
                    listOf(0xffee895d,0xff8273e8,0xff21ae8c).forEachIndexed { i, color ->
                        val y = 46f + 18*i
                        drawCircle(Color(color),4f,Offset(59f,y))
                        drawLine(fg, Offset(72f,y),Offset(117f-10*i,y),3f,StrokeCap.Round)
                    }
                }
                drawCircle(bg,21f,Offset(132f,91f))
                drawCircle(fg,18f,Offset(132f,91f))
                drawLine(bg,Offset(124f,91f),Offset(130f,97f),3f,StrokeCap.Round)
                drawLine(bg,Offset(130f,97f),Offset(140f,86f),3f,StrokeCap.Round)
                for (point in listOf(Offset(151f,22f),Offset(21f,84f))) {
                    drawLine(fg,point-Offset(5f,0f),point+Offset(5f,0f),1.8f,StrokeCap.Round)
                    drawLine(fg,point-Offset(0f,5f),point+Offset(0f,5f),1.8f,StrokeCap.Round)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        val (headline, hint) = when (view) {
            View.All -> (if (category == null) "Your list is clear" else "No tasks here") to "Tap New task to add a reminder."
            View.Completed -> "Nothing completed yet" to "Tasks you finish will appear here."
            View.Today -> "You're free today" to "Tasks due today will appear here."
            View.Upcoming -> "Nothing coming up" to "Add a task for tomorrow or later."
        }
        Text(headline, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Spacer(Modifier.height(6.dp))
        Text(hint, fontSize = 14.sp, color = subtle, textAlign = TextAlign.Center)
    }
}
