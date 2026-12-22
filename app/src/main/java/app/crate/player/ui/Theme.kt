package app.crate.player.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Follows the wallpaper colours. The other colour choices in the brief come later. */
@Composable
fun CrateTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colours = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = colours, content = content)
}

/** The tab bar and the mini player. */
val ColorScheme.bar: Color get() = mix(surface, primaryContainer, 0.42f)

/** Buttons that aren't the main one, and the row of the song that is playing. */
val ColorScheme.soft: Color get() = mix(surface, primaryContainer, 0.62f)

private fun mix(a: Color, b: Color, amount: Float) = Color(
    red = a.red + (b.red - a.red) * amount,
    green = a.green + (b.green - a.green) * amount,
    blue = a.blue + (b.blue - a.blue) * amount,
)
