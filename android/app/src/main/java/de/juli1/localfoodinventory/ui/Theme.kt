package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val FreshGreen = Color(0xFF0E7C5A)
val FreshGreenDark = Color(0xFF0E3B2E)
val FridgeBlue = Color(0xFF2C7BB6)
val PantryAmber = Color(0xFFB26A00)
val StatusOk = Color(0xFF2E7D32)
val StatusSoon = Color(0xFFEF6C00)
val StatusExpired = Color(0xFFC62828)

private val LfiColors = lightColorScheme(
    primary = FreshGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F2E4),
    onPrimaryContainer = FreshGreenDark,
    secondary = FridgeBlue,
    tertiary = PantryAmber,
    background = Color(0xFFF6FBF8),
    surface = Color.White,
    error = StatusExpired,
)

private val LfiDarkColors = darkColorScheme(
    primary = Color(0xFF7FD9B8),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0E5A44),
    onPrimaryContainer = Color(0xFFC9F2E4),
    secondary = Color(0xFF9ECAEC),
    tertiary = Color(0xFFFFB77C),
    background = Color(0xFF101413),
    surface = Color(0xFF101413),
    error = Color(0xFFFFB4AB),
)

@Composable
fun LfiTheme(darkOverride: Boolean? = null, content: @Composable () -> Unit) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) LfiDarkColors else LfiColors,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
