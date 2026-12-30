package com.olaph.xdm.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import com.olaph.xdm.data.ThemeMode
import com.olaph.xdm.engine.FileCategory

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E3FD),
    onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF476075),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAE6F2),
    onSecondaryContainer = Color(0xFF0E1D2A),
    tertiary = Color(0xFF00796B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC8F3EC),
    onTertiaryContainer = Color(0xFF00201C),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF14181F),
    surface = Color(0xFFF6F8FC),
    onSurface = Color(0xFF14181F),
    surfaceVariant = Color(0xFFE3E8F0),
    onSurfaceVariant = Color(0xFF444C59),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEDF1F8),
    surfaceContainerHigh = Color(0xFFE5EAF4),
    surfaceContainerHighest = Color(0xFFDDE3F0),
    outline = Color(0xFF737B8A),
    outlineVariant = Color(0xFFD0D7E3),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AB4F8),
    onPrimary = Color(0xFF002D6F),
    primaryContainer = Color(0xFF0A439B),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFB3C7D9),
    onSecondary = Color(0xFF1B3144),
    secondaryContainer = Color(0xFF2B3E50),
    onSecondaryContainer = Color(0xFFD5E4F2),
    tertiary = Color(0xFF6AD5C8),
    onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF005048),
    onTertiaryContainer = Color(0xFFA7F2E8),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1117),
    onBackground = Color(0xFFE6E9F0),
    surface = Color(0xFF0E1117),
    onSurface = Color(0xFFE6E9F0),
    surfaceVariant = Color(0xFF232936),
    onSurfaceVariant = Color(0xFFA9B2C3),
    surfaceContainerLowest = Color(0xFF090B0F),
    surfaceContainerLow = Color(0xFF141821),
    surfaceContainer = Color(0xFF181D27),
    surfaceContainerHigh = Color(0xFF1F2532),
    surfaceContainerHighest = Color(0xFF181D27),
    outline = Color(0xFF566073),
    outlineVariant = Color(0xFF283040),
)

private fun ColorScheme.asAmoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0C10),
    surfaceContainer = Color(0xFF0E1117),
    surfaceContainerHigh = Color(0xFF141821),
    surfaceContainerHighest = Color(0xFF0E1117),
    surfaceVariant = Color(0xFF171C26),
    outlineVariant = Color(0xFF222836),
)

private val XdmTypography = Typography().let { base ->
    base.copy(
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Applies tabular lining numerals so ticking speeds, bytes and percentages never jitter horizontally. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Semantic accent/container pair for file categories (high contrast in light, dark and AMOLED themes). */
data class CategoryColors(val container: Color, val content: Color)

fun categoryColors(category: FileCategory, dark: Boolean): CategoryColors = when (category) {
    FileCategory.VIDEO -> if (dark) CategoryColors(Color(0xFF212B4A), Color(0xFF93B8FF)) else CategoryColors(Color(0xFFE1EBFF), Color(0xFF1952B3))
    FileCategory.AUDIO -> if (dark) CategoryColors(Color(0xFF12332F), Color(0xFF6FE3D2)) else CategoryColors(Color(0xFFD6F5EF), Color(0xFF006A5E))
    FileCategory.IMAGES -> if (dark) CategoryColors(Color(0xFF3A2438), Color(0xFFF6A5DE)) else CategoryColors(Color(0xFFFCE4F4), Color(0xFFA02279))
    FileCategory.DOCUMENTS -> if (dark) CategoryColors(Color(0xFF3D2124), Color(0xFFFFA8AD)) else CategoryColors(Color(0xFFFFE5E7), Color(0xFFB3242E))
    FileCategory.ARCHIVES -> if (dark) CategoryColors(Color(0xFF3A2D15), Color(0xFFF8CA72)) else CategoryColors(Color(0xFFFFF0D4), Color(0xFF9A6000))
    FileCategory.APPS -> if (dark) CategoryColors(Color(0xFF173522), Color(0xFF7BE5A0)) else CategoryColors(Color(0xFFDDF7E6), Color(0xFF136C35))
    FileCategory.OTHER -> if (dark) CategoryColors(Color(0xFF242B36), Color(0xFFB8C4D6)) else CategoryColors(Color(0xFFE8EDF5), Color(0xFF425066))
}

@Composable
fun XdmTheme(
    mode: ThemeMode,
    useDynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val amoled = mode == ThemeMode.AMOLED
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    val context = LocalContext.current
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            var ctx: Context? = view.context
            var activity: Activity? = null
            while (ctx is ContextWrapper) {
                if (ctx is Activity) {
                    activity = ctx
                    break
                }
                ctx = ctx.baseContext
            }
            activity?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val base = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    val colors = if (amoled) base.asAmoled() else base
    MaterialTheme(colorScheme = colors, typography = XdmTypography, content = content)
}
