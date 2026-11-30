package app.dsh.mobile.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Ink {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF111113)
    val Raised = Color(0xFF1C1C1F)
    val Line = Color(0xFF2A2A2E)
    val Text = Color(0xFFF2F2F3)
    val Muted = Color(0xFF8E8E96)
    val Faint = Color(0xFF5C5C63)
    val Accent = Color(0xFF4C9BFF)
    val Danger = Color(0xFFFF5A5F)

    /** Avatar colours a pinned chat can take. */
    val Avatars = listOf(
        Color(0xFF19C3A6), Color(0xFFFF4D8D), Color(0xFFFFA51F), Color(0xFFF2453D),
        Color(0xFF2F7BF6), Color(0xFFB06CFF), Color(0xFF7BD63A), Color(0xFF8E8E96),
    )
}

private val Scheme = darkColorScheme(
    primary = Ink.Text,
    onPrimary = Ink.Bg,
    background = Ink.Bg,
    onBackground = Ink.Text,
    surface = Ink.Bg,
    onSurface = Ink.Text,
    surfaceVariant = Ink.Raised,
    onSurfaceVariant = Ink.Muted,
    outline = Ink.Line,
    error = Ink.Danger,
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

@Composable
fun DshTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type) {
        // Text takes LocalContentColor, which is black unless a Surface sets it.
        Surface(color = Ink.Bg, contentColor = Ink.Text, modifier = Modifier.fillMaxSize(), content = content)
    }
}
