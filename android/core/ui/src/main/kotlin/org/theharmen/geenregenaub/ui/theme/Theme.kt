package org.theharmen.geenregenaub.ui.theme

import android.os.Build
import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/** Geen regen aub's own accent: a clear "dry sky" blue. Rain intensity scales from it. */
object GeenRegenColors {
    val Sky = Color(0xFF1F6FEB)
    val SkyLight = Color(0xFFA9C7FF)
    val Dusk = Color(0xFF0B1D3A)

    val RainLight = Color(0xFF8DB8F5)
    val RainModerate = Color(0xFF3D7FE0)
    val RainHeavy = Color(0xFF16408F)

    // Sleet, snow and hail, light to heavy; they match the relay's radar map colours.
    val SleetLight = Color(0xFFF4AFD2)
    val SleetModerate = Color(0xFFD65FA5)
    val SleetHeavy = Color(0xFF962073)
    val SnowLight = Color(0xFFC0C7F2)
    val SnowModerate = Color(0xFF8C92CE)
    val SnowHeavy = Color(0xFF56569F)
    val HailLight = Color(0xFFFFE266)
    val HailModerate = Color(0xFFF5B914)
    val HailHeavy = Color(0xFFD78200)
}

/**
 * What dry looks like: the advice and the dry gap on the graph. Like the rain's own colours these
 * stay the same with wallpaper colours on; the web page has them as --dry, --on-dry and --dry-line.
 */
data class DryColors(val container: Color, val onContainer: Color, val line: Color)

private val LightDry = DryColors(Color(0xFFC3ECD7), Color(0xFF0B3D2A), Color(0xFF1B7F56))
private val DarkDry = DryColors(Color(0xFF1D4D39), Color(0xFFC3ECD7), Color(0xFF7FD3AB))

/** [DryColors] for the theme on screen, light or dark. */
@Composable
fun dryColors(): DryColors = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) DarkDry else LightDry

private val LightColors = lightColorScheme(
    primary = GeenRegenColors.Sky,
    onPrimary = Color.White,
    secondary = GeenRegenColors.RainModerate,
)

private val DarkColors = darkColorScheme(
    primary = GeenRegenColors.SkyLight,
    onPrimary = GeenRegenColors.Dusk,
    secondary = GeenRegenColors.RainLight,
)

/**
 * The app theme. By default it follows the choice in Instellingen (licht, donker or systeem, and
 * wallpaper colours on or off); pass [darkTheme] or [dynamicColor] to override, e.g. in previews.
 */
@Composable
fun GeenRegenTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val appearance = rememberAppearance()
    val dark = darkTheme ?: isAppInDarkTheme(appearance)
    val useDynamic = dynamicColor ?: appearance.dynamicColor
    val colorScheme = geenRegenColorScheme(LocalContext.current, dark, useDynamic)
    MaterialTheme(colorScheme = colorScheme, content = content)
}

/**
 * The colour scheme for light or dark, with or without wallpaper colours. Outside Compose
 * too, so the home-screen widgets can match the app.
 */
fun geenRegenColorScheme(context: Context, dark: Boolean, dynamicColor: Boolean): ColorScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    dark -> DarkColors
    else -> LightColors
}
