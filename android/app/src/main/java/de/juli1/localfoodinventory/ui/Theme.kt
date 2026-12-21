package de.juli1.localfoodinventory.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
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

@Composable
fun LfiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LfiColors,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
