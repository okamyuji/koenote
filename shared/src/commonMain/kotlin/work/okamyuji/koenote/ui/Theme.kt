package work.okamyuji.koenote.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Coral = Color(0xFFD93A4A)
private val Teal = Color(0xFF007A70)
private val Navy = Color(0xFF22223B)

private val LightColors = lightColorScheme(
    primary = Coral,
    onPrimary = Color.White,
    secondary = Teal,
    onSecondary = Color.White,
    background = Color(0xFFFFF9F2),
    onBackground = Navy,
    surface = Color.White,
    onSurface = Navy,
    surfaceVariant = Color(0xFFFFEFDD),
    onSurfaceVariant = Color(0xFF55506B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF8A8F),
    onPrimary = Color(0xFF40000A),
    secondary = Color(0xFF5FD8CC),
    onSecondary = Color(0xFF003731),
    background = Color(0xFF16162A),
    onBackground = Color(0xFFF1EEFA),
    surface = Color(0xFF22223B),
    onSurface = Color(0xFFF1EEFA),
    surfaceVariant = Color(0xFF33334F),
    onSurfaceVariant = Color(0xFFC9C4DC),
)

val RecordingRed = Color(0xFFE5263B)
val InterruptedYellow = Color(0xFFE0A100)
val StoppedGray = Color(0xFF7A7A8C)

private val SpeakerColors = listOf(
    Color(0xFFD93A4A),
    Color(0xFF007A70),
    Color(0xFF3D5AFE),
    Color(0xFFB25600),
    Color(0xFF8E24AA),
    Color(0xFF2E7D32),
    Color(0xFFAD1457),
    Color(0xFF00658F),
)

fun speakerColor(id: Int?): Color = id?.let { SpeakerColors[it % SpeakerColors.size] } ?: StoppedGray

@Composable
fun KoenoteTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
