package app.dsh.mobile.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Which palette the app uses. */
enum class ThemeMode { System, Light, Dark }

/** The app's colours for one appearance. */
@Immutable
data class Palette(
    val bg: Color,
    val surface: Color,
    val raised: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val accent: Color,
    val danger: Color,
    val dark: Boolean,
    /** Primary button fill and its content colour. */
    val action: Color = text,
    val onAction: Color = bg,
) {
    companion object {
        val Dark = Palette(
            bg = Color(0xFF000000),
            surface = Color(0xFF111113),
            raised = Color(0xFF1C1C1F),
            line = Color(0xFF2A2A2E),
            text = Color(0xFFF2F2F3),
            muted = Color(0xFF8E8E96),
            faint = Color(0xFF5C5C63),
            accent = Color(0xFF4C9BFF),
            danger = Color(0xFFFF5A5F),
            dark = true,
        )
        val Light = Palette(
            bg = Color(0xFFFFFFFF),
            surface = Color(0xFFF4F4F5),
            raised = Color(0xFFEBEBED),
            line = Color(0xFFDEDEE2),
            text = Color(0xFF111113),
            muted = Color(0xFF6B6B73),
            faint = Color(0xFF9F9FA7),
            accent = Color(0xFF1F6FEB),
            danger = Color(0xFFD93036),
            dark = false,
        )
    }
}

/**
 * Accent choices. `Mono` keeps the original look: primary buttons in the text
 * colour. Any other choice colours buttons, links, unread dots and selections.
 */
enum class Accent(val label: String, val color: Color?) {
    Mono("Mono", null),
    Blue("Blue", Color(0xFF2F7BF6)),
    Violet("Violet", Color(0xFF8B5CF6)),
    Teal("Teal", Color(0xFF14B8A6)),
    Green("Green", Color(0xFF22A55B)),
    Orange("Orange", Color(0xFFF97316)),
    Pink("Pink", Color(0xFFEC4899)),
    Red("Red", Color(0xFFE5484D)),
}

/** The palette with an accent applied. */
fun Palette.with(accent: Accent): Palette = accent.color?.let { copy(accent = it, action = it, onAction = Color.White) } ?: this

val LocalPalette = staticCompositionLocalOf { Palette.Dark }

/** The current palette's colours, read where they are drawn. */
object Ink {
    val Bg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface
    val Raised: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.raised
    val Line: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.line
    val Text: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text
    val Muted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
    val Faint: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.faint
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.danger
    val Action: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.action
    val OnAction: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onAction

    /** Avatar colours a pinned chat can take; saturated enough for both appearances. */
    val Avatars = listOf(
        Color(0xFF19C3A6), Color(0xFFFF4D8D), Color(0xFFFFA51F), Color(0xFFF2453D),
        Color(0xFF2F7BF6), Color(0xFFB06CFF), Color(0xFF7BD63A), Color(0xFF8E8E96),
    )
}

private fun Palette.scheme() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = text,
    onPrimary = bg,
    background = bg,
    onBackground = text,
    surface = bg,
    onSurface = text,
    surfaceVariant = raised,
    onSurfaceVariant = muted,
    surfaceContainer = raised,
    outline = line,
    error = danger,
)

private val Type = Typography().run {
    copy(
        titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
        titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    )
}

/** Whether a mode resolves to the dark palette right now. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

@Composable
fun DshTheme(mode: ThemeMode = ThemeMode.System, accent: Accent = Accent.Mono, content: @Composable () -> Unit) {
    val palette = (if (mode.isDark()) Palette.Dark else Palette.Light).with(accent)
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        // Status and navigation bar icons follow the palette, not the system setting.
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !palette.dark
            isAppearanceLightNavigationBars = !palette.dark
        }
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = palette.scheme(), typography = Type) {
            // Text takes LocalContentColor, which is black unless a Surface sets it.
            Surface(color = palette.bg, contentColor = palette.text, modifier = Modifier.fillMaxSize(), content = content)
        }
    }
}
