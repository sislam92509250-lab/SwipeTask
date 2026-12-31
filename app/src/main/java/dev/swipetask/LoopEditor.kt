package dev.swipetask

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import java.time.LocalTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoopEditor(days: List<Int>, slots: List<Slot>, setDays: (List<Int>) -> Unit, setSlots: (List<Slot>) -> Unit) {
    val context = LocalContext.current
    fun pick(target: List<Int>) {
        val first = slots.lastOrNull { it.day in target }?.let { LocalTime.of(it.hour, it.minute).plusHours(1) }
            ?: LocalTime.of(9, 0)
        TimePickerDialog(context, { _, hour, minute ->
            val additions = target.map { Slot(it, hour, minute) }
            setSlots((slots + additions).distinct().sortedBy { it.code })
        }, first.hour, first.minute, DateFormat.is24HourFormat(context)).show()
    }
    Caption("Repeat on")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        week.forEach { day ->
            val active = day in days
            val bg by animateColorAsState(if (active) ink else wash, tween(180), label = "Day")
            Box(Modifier.weight(1f).heightIn(min = 38.dp).clip(chipShape)
                .background(bg).semantics { selected = active }
                .clickable { setDays(if (active) days - day else days + day) },
                contentAlignment = Alignment.Center) {
                Text(dayName(day), color = if (active) paper else ink, fontSize = 12.sp,
                    fontWeight = appWeight, maxLines = 1)
            }
        }
    }
    if (days.isEmpty()) {
        Text("Choose one or more days, then add times.", fontSize = 14.sp, color = subtle)
    }
    if (days.size > 1) {
        Row(Modifier.fillMaxWidth().clip(shape).background(wash).clickable { pick(days) }.padding(10.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Glyph(Symbol.Plus, 18.dp)
            Spacer(Modifier.width(6.dp))
            Text("Add time to all selected days", fontSize = 14.sp, fontWeight = appWeight)
        }
    }
    week.filter { it in days }.forEach { day ->
        val name = dayName(day)
        val times = slots.filter { it.day == day }
        Column(Modifier.fillMaxWidth().border(1.dp, line, shape).padding(horizontal = 10.dp, vertical = 1.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontWeight = appWeight, modifier = Modifier.weight(1f))
                TextButton(onClick = { pick(listOf(day)) },
                    modifier = Modifier.semantics { contentDescription = "Add time for $name" }) {
                    Glyph(Symbol.Plus, 16.dp)
                    Spacer(Modifier.width(4.dp))
                    Text("Add time")
                }
            }
            if (times.isEmpty()) {
                Text("Add at least one time", color = subtle, fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 8.dp))
            } else {
                FlowRow(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    times.forEach { time ->
                        Row(Modifier.heightIn(min = chipHeight).clip(chipShape).background(wash)
                            .semantics { contentDescription = "Remove $name ${time.label}" }
                            .clickable { setSlots(slots - time) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(time.label, fontSize = 13.sp)
                            Spacer(Modifier.width(7.dp))
                            Glyph(Symbol.X, 15.dp, subtle)
                        }
                    }
                }
            }
        }
    }
}
