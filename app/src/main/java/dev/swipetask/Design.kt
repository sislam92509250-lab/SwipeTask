package dev.swipetask

import androidx.core.graphics.toColorInt

import android.view.Window
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat

val ink @Composable get() = MaterialTheme.colorScheme.onSurface
val paper @Composable get() = MaterialTheme.colorScheme.surface
val subtle @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val line @Composable get() = MaterialTheme.colorScheme.outlineVariant
val wash @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val shape = RoundedCornerShape(13.dp)
val chipShape = RoundedCornerShape(11.dp)
val compactHeight = 46.dp
val chipHeight = 34.dp
fun Category.tint() = Color(color.toColorInt())

@Composable
fun SwipeTheme(theme: Theme, window: Window, content: @Composable () -> Unit) {
    val dark = theme == Theme.Dark || (theme == Theme.System && isSystemInDarkTheme())
    val bg = if (dark) Color.Black else Color.White
    val fg = if (dark) Color(0xfff8f8fa) else Color(0xff17181c)
    val palette = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = fg, onPrimary = bg, secondary = fg, onSecondary = bg,
        background = bg, onBackground = fg, surface = bg, onSurface = fg,
        surfaceTint = Color.Transparent,
        surfaceVariant = if (dark) Color(0xff19191c) else Color(0xfff5f5f7),
        onSurfaceVariant = if (dark) Color(0xffababb3) else Color(0xff686973),
        outline = if (dark) Color(0xff777780) else Color(0xff94959d),
        outlineVariant = if (dark) Color(0xff323236) else Color(0xffe3e4e9),
        error = if (dark) Color(0xffff908a) else Color(0xffbd4034)
    )
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val context = LocalContext.current.applicationContext
    val text = remember(context) { TextSettings(context) }
    val density = LocalDensity.current
    val scaled = remember(density, text.size) {
        Density(density.density, density.fontScale * text.size.scale)
    }
    val typography = remember(text.thickness) { appTypography(text.thickness.weight) }
    CompositionLocalProvider(LocalTextSettings provides text, LocalDensity provides scaled) {
        MaterialTheme(colorScheme = palette, typography = typography, content = content)
    }
}

enum class Symbol { Mark, Settings, Groups, Plus, Check, Clock, Alarm, Arrow, X, Calendar, Edit, Bin, Right }

@Composable
fun Glyph(type: Symbol, size: Dp = 22.dp, tint: Color = ink) {
    Canvas(Modifier.size(size)) {
        val scale = this.size.width / 24f
        val stroke = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun segment(x: Float, y: Float, u: Float, v: Float, w: Float = 1.8f) =
            drawLine(tint, Offset(x,y), Offset(u,v), w, StrokeCap.Round)
        fun circle(r: Float, x: Float = 12f, y: Float = 12f) =
            drawCircle(tint,r,Offset(x,y),style=stroke)
        fun box(x: Float,y: Float,w: Float,h: Float,r: Float = 2f) =
            drawRoundRect(tint,Offset(x,y),Size(w,h),CornerRadius(r),style=stroke)
        scale(scale, scale, Offset.Zero) {
            when (type) {
                Symbol.Mark, Symbol.Check -> {
                    val mark = type == Symbol.Mark
                    val mid = if (mark) 8f else 10f
                    val w = if (mark) 3f else 2.3f
                    segment(mid-5,12f,mid,17f,w)
                    segment(mid,17f,mid+11,6f,w)
                    if (mark) segment(15f,17f,20f,12f,w)
                }
                Symbol.Plus -> { segment(4f,12f,20f,12f,2.2f); segment(12f,4f,12f,20f,2.2f) }
                Symbol.X -> { segment(6f,6f,18f,18f); segment(18f,6f,6f,18f) }
                Symbol.Groups -> for (x in listOf(3f,14f)) for (y in listOf(3f,14f)) box(x,y,7f,7f)
                Symbol.Settings -> {
                    circle(3.2f)
                    val gear = Path()
                    repeat(8) { i ->
                        for ((a,r) in listOf(-22.5 to 8.0,-15.0 to 8.0,-10.0 to 10.0,10.0 to 10.0,15.0 to 8.0)) {
                            val rad = Math.toRadians(45*i+a)
                            val x = (12 + r*kotlin.math.cos(rad)).toFloat()
                            val y = (12 + r*kotlin.math.sin(rad)).toFloat()
                            if (gear.isEmpty) gear.moveTo(x,y) else gear.lineTo(x,y)
                        }
                    }
                    gear.close()
                    drawPath(gear,tint,style=stroke)
                }
                Symbol.Clock, Symbol.Alarm -> {
                    val alarm = type == Symbol.Alarm
                    val y = if (alarm) 13.5f else 12f
                    circle(if (alarm) 8f else 9.5f,12f,y)
                    segment(12f,y,12f,y-4.5f); segment(12f,y,15f,y+2f)
                    if (alarm) { segment(3f,6f,6f,3f); segment(18f,3f,21f,6f) }
                }
                Symbol.Arrow, Symbol.Right -> {
                    if (type == Symbol.Arrow) segment(3f,12f,20f,12f)
                    val x = if (type == Symbol.Arrow) 20f else 15f
                    segment(x-6,6f,x,12f); segment(x-6,18f,x,12f)
                }
                Symbol.Calendar -> {
                    box(3f,5f,18f,16f,3f); segment(3f,10f,21f,10f)
                    segment(8f,3f,8f,7f); segment(16f,3f,16f,7f)
                }
                Symbol.Bin -> {
                    segment(3f,6f,21f,6f); segment(9f,3f,15f,3f)
                    box(6f,6f,12f,15f); segment(10f,10f,10f,17f); segment(14f,10f,14f,17f)
                }
                Symbol.Edit -> {
                    segment(4f,15f,16f,3f); segment(16f,3f,21f,8f)
                    segment(21f,8f,9f,20f); segment(9f,20f,3f,21f)
                    segment(3f,21f,4f,15f); segment(13f,6f,18f,11f)
                }
            }
        }
    }
}

@Composable
fun Tool(icon: Symbol, label: String, color: Color = ink, click: () -> Unit) {
    IconButton(onClick = click, modifier = Modifier.semantics { contentDescription = label }) {
        Glyph(icon, tint = color)
    }
}

@Composable
fun Dot(c: Category, size: Dp = 8.dp) {
    Box(Modifier.size(size).background(c.tint(), CircleShape))
}

@Composable
fun Pill(label: String, active: Boolean = false, dot: Category? = null, click: () -> Unit) {
    val bg = if (active) ink else paper
    Row(
        Modifier.heightIn(min = chipHeight).clip(chipShape).background(bg)
            .border(1.dp, if (active) ink else line, chipShape)
            .semantics { selected = active }.clickable(onClick = click)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        dot?.let { Dot(it) }
        Text(label, color = if (active) paper else ink, fontWeight = appWeight, fontSize = 13.sp, lineHeight = 17.sp)
    }
}

@Composable
fun Caption(text: String, color: Color = subtle) {
    Text(text.uppercase(), color = color, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 1.sp, fontWeight = appWeight)
}
