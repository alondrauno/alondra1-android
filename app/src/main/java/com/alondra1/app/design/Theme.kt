package com.alondra1.app.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alondra1.app.data.settings.ThemeMode

/**
 * Brand tokens: the Hey Genda design system 1.0.0 (heygenda-strategy design-system/tokens/colors.json; decision D-015,
 * the Windows light and dark palette). Text pairs meet WCAG AA in both themes.
 */
object Brand {
    // Light
    val Page = Color(0xFFF6F4FA) // page
    val Surface = Color(0xFFFFFFFF) // surface
    val Subtle = Color(0xFFFAF9FD) // surface-subtle
    val Hover = Color(0xFFF0EEF8) // hover
    val SelectedLight = Color(0xFFE7E5F6) // selected
    val Text = Color(0xFF2A2940) // text
    val Muted = Color(0xFF5F5E7A) // text-muted
    val LineLight = Color(0xFFE2DFEE) // border
    val Link = Color(0xFF55569E) // link
    val Primary = Color(0xFF6C6DB0) // brand (white text 4.7:1)
    val DangerLight = Color(0xFFC42B1C) // danger
    val StarLight = Color(0xFFB26A00) // warning: the important star (icon, 3:1)
    val OnBrand = Color(0xFFFFFFFF) // on-brand
    val EventLight = Color(0xFF3657D6) // exception: calendar event marker (light)
    val TaskLight = Color(0xFF16803C) // exception: calendar task marker (light)
    val ProgressLight = Color(0xFF3F55D6) // exception: progress accent (light)

    // Dark
    val Chrome = Color(0xFF16151F) // page
    val Panel = Color(0xFF1E1D2A) // surface: task cards, panels
    val Row = Color(0xFF252434) // surface-subtle: composer, raised blocks
    val HoverDark = Color(0xFF2A293B) // hover
    val Line = Color(0xFF33324A) // border
    val TextDark = Color(0xFFECEBF5) // text
    val MutedDark = Color(0xFFA4A3BE) // text-muted
    val Accent = Color(0xFFBEBFF2) // link: accent text and selection
    val Selected = Color(0xFF302F54) // selected
    val Warm = Color(0xFFF4CDB9) // warm
    val Star = Color(0xFFF2C14E) // warning: the important star
    val Overdue = Color(0xFFFF7A7A) // danger
    val OverdueLight = Color(0xFFC42B1C) // danger (light)
    val AccentStrong = Color(0xFF7589FF) // exception: progress accent (dark)
    val EventColor = Color(0xFF6E8BFF) // exception: calendar event marker (dark)
    val TaskColor = Color(0xFF5FD08A) // exception: calendar task marker (dark)
}

private val DarkColors = darkColorScheme(
    primary = Brand.Accent,
    onPrimary = Brand.Text,
    primaryContainer = Brand.Selected,
    onPrimaryContainer = Brand.TextDark,
    secondary = Brand.Accent,
    onSecondary = Brand.Text,
    secondaryContainer = Brand.Selected,
    onSecondaryContainer = Brand.TextDark,
    tertiary = Brand.Warm,
    background = Brand.Chrome,
    onBackground = Brand.TextDark,
    surface = Brand.Chrome,
    onSurface = Brand.TextDark,
    surfaceVariant = Brand.Row,
    onSurfaceVariant = Brand.MutedDark,
    surfaceContainerLowest = Brand.Chrome,
    surfaceContainerLow = Brand.Panel,
    surfaceContainer = Brand.Panel,
    surfaceContainerHigh = Brand.Row,
    surfaceContainerHighest = Brand.HoverDark,
    outline = Brand.Line,
    outlineVariant = Brand.Line,
    error = Brand.Overdue,
)

private val LightColors = lightColorScheme(
    // Material draws primary both as fills and as text (text buttons, links). The brand color is 4.32:1 as text on the
    // page, so primary is the link color (6.0:1), as DarkColors does; brand fills stay where they are drawn explicitly.
    primary = Brand.Link,
    onPrimary = Brand.OnBrand,
    primaryContainer = Brand.SelectedLight,
    onPrimaryContainer = Brand.Text,
    secondary = Brand.Link,
    secondaryContainer = Brand.Hover,
    onSecondaryContainer = Brand.Text,
    tertiary = Brand.Link,
    background = Brand.Page,
    onBackground = Brand.Text,
    surface = Brand.Page,
    onSurface = Brand.Text,
    surfaceVariant = Brand.Hover,
    onSurfaceVariant = Brand.Muted,
    surfaceContainerLowest = Brand.Surface,
    surfaceContainerLow = Brand.Surface,
    surfaceContainer = Brand.Subtle,
    surfaceContainerHigh = Brand.Hover,
    surfaceContainerHighest = Brand.SelectedLight,
    outline = Brand.LineLight,
    outlineVariant = Brand.LineLight,
    error = Brand.DangerLight,
)

@Immutable
data class Extra(val star: Color, val overdue: Color, val event: Color, val task: Color, val isDark: Boolean, val progress: Color = Brand.AccentStrong)

val LocalExtra = staticCompositionLocalOf { Extra(Brand.Star, Brand.Overdue, Brand.EventColor, Brand.TaskColor, true) }

/** Spacing and shape tokens (4 dp grid, Android UI spec §3.2). Use these instead of ad-hoc values on new screens. */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val screen = 20.dp // horizontal screen padding
    val card = 16.dp // inner card padding
    val cardGap = 10.dp // between task cards
    val touch = 48.dp // smallest interactive target
}

object Radius {
    val card = RoundedCornerShape(20.dp)
    val composer = RoundedCornerShape(20.dp)
    val control = RoundedCornerShape(14.dp)
}

/** Type scale in sp so it follows the user's font size (title 28 bold, task title 16 medium, metadata 13). */
val AppTypography = androidx.compose.material3.Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
        bodyLarge = t.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = t.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelMedium = t.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    )
}

@Composable
fun HeyGendaTheme(mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val extra = if (dark) Extra(Brand.Star, Brand.Overdue, Brand.EventColor, Brand.TaskColor, true)
    else Extra(Brand.StarLight, Brand.OverdueLight, Brand.EventLight, Brand.TaskLight, false, progress = Brand.ProgressLight)
    // Status and navigation bar icons follow the app theme, not the system one (spec §3.3: readable over the app).
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            (view.context as? android.app.Activity)?.window?.let { window ->
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalExtra provides extra) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = Shapes(
                small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(22.dp),
            ),
            content = content,
        )
    }
}
