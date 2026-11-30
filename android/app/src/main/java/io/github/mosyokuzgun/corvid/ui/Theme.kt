package io.github.mosyokuzgun.corvid.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The panel's colours: neutral greys around the picture (like a reference monitor's surround)
// and tally colours for what is on air.
object Tally {
    val live = Color(0xFF39B54A)
    val standby = Color(0xFFF0A020)
    val fault = Color(0xFFE5484D)
    val off = Color(0xFF6B6F75)
    val faultText = Color(0xFFFF6B70)
}

val Surround = Color(0xFF1B1C1E)
val Paper = Color(0xFF26282B)
val Raised = Color(0xFF303236)
val Line = Color(0xFF3A3D41)

private val scheme = darkColorScheme(
    primary = Tally.live,
    onPrimary = Color.Black,
    secondary = Color(0xFF7C8085),
    secondaryContainer = Color(0xFF2B4430),
    onSecondaryContainer = Color(0xFFEDEDED),
    background = Surround,
    onBackground = Color(0xFFEDEDED),
    surface = Paper,
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Raised,
    onSurfaceVariant = Color(0xFFB4B7BB),
    surfaceContainer = Paper,
    surfaceContainerHigh = Raised,
    surfaceContainerHighest = Raised,
    outline = Line,
    outlineVariant = Line,
    error = Tally.fault,
)

@Composable
fun CorvidTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
