package dev.swipetask

import android.content.Context
import androidx.compose.material3.Typography
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class TextSize(val scale: Float) { Compact(0.90f), Default(1f), Large(1.16f) }
enum class Thickness(val weight: FontWeight) {
    Normal(FontWeight.Normal), Medium(FontWeight.Medium),
    SemiBold(FontWeight.SemiBold), Bold(FontWeight.Bold)
}

@Stable
class TextSettings(context: Context) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var size by mutableStateOf(TextSize.entries.find { it.name == prefs.getString("size", null) } ?: TextSize.Default)
        private set
    var thickness by mutableStateOf(Thickness.entries.find { it.name == prefs.getString("weight", null) } ?: Thickness.SemiBold)
        private set

    fun choose(value: TextSize) {
        size = value
        prefs.edit().putString("size", value.name).apply()
    }

    fun choose(value: Thickness) {
        thickness = value
        prefs.edit().putString("weight", value.name).apply()
    }
}

val LocalTextSettings = staticCompositionLocalOf<TextSettings> { error("Missing app text settings") }
val appWeight @Composable get() = LocalTextSettings.current.thickness.weight

fun appTypography(weight: FontWeight): Typography {
    fun style(size: Int, line: Int) = TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
    return Typography(
        bodyLarge = style(15,20), bodyMedium = style(13,18), bodySmall = style(12,16),
        labelLarge = style(14,18), labelMedium = style(13,17), labelSmall = style(11,15),
        titleLarge = style(20,25), titleMedium = style(16,21), titleSmall = style(14,18),
        headlineSmall = style(21,26), headlineMedium = style(24,30), headlineLarge = style(27,34)
    )
}
