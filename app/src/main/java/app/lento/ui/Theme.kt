package app.lento.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

val Ink = Color(0xFF0E0C10)
val Raised = Color(0xFF1E1A22)
val Paper = Color(0xFFF6F1EE)
val Muted = Color(0xFFABA2AC)
val Apricot = Color(0xFFFFB27A)
val Danger = Color(0xFFFF8A80)

@Composable
fun LentoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Apricot,
            onPrimary = Ink,
            background = Ink,
            onBackground = Paper,
            surface = Ink,
            onSurface = Paper,
            surfaceVariant = Raised,
            onSurfaceVariant = Muted,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = Ink, contentColor = Paper, content = content)
    }
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

fun formatPercent(speed: Float): String = "${(speed * 100).roundToInt()}%"

/** "−2", "+4" o con un decimal si no es entero: "−1.3". */
fun formatSemitones(value: Float): String {
    val tenths = (value * 10).roundToInt()
    val size = abs(tenths)
    val number = if (size % 10 == 0) "${size / 10}" else "${size / 10}.${size % 10}"
    return when {
        tenths > 0 -> "+$number"
        tenths < 0 -> "−$number"
        else -> "0"
    }
}
