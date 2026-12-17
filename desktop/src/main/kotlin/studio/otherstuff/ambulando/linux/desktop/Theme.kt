package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Ambulando colour tokens. Values follow the Mac app's `Amb` tokens
 * (`native-ip` `Ambulando/Theme/AmbulandoTheme.swift` and `NativeChatTypography.swift`),
 * which in turn follow the web `ambulando-tokens.css`.
 */
@Immutable
data class AmbColors(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val sidebar: Color,
    val raised: Color,
    val muted: Color,
    val selectedFill: Color,
    val hoverFill: Color,
    val foreground: Color,
    val secondaryForeground: Color,
    val mutedForeground: Color,
    val faint: Color,
    val border: Color,
    val borderStrong: Color,
    val primary: Color,
    val primaryButton: Color,
    val primaryForeground: Color,
    val primaryText: Color,
    val accent: Color,
    val accentForeground: Color,
    val destructive: Color,
    val destructiveBackground: Color,
    val success: Color,
    val successBackground: Color,
    val warning: Color,
    val warningBackground: Color,
    val info: Color,
    val infoBackground: Color,
    val link: Color,
    val focusRing: Color,
)

private fun rgb(value: Long) = Color(0xFF000000 or value)

val LightAmbColors = AmbColors(
    isDark = false,
    background = rgb(0xFFFFFF), card = rgb(0xFFFFFF), sidebar = rgb(0xF7F7F8), raised = rgb(0xFFFFFF),
    muted = rgb(0xF0F0F2), selectedFill = rgb(0xE9E9ED), hoverFill = rgb(0xF5F5F6),
    foreground = rgb(0x1B1C1F), secondaryForeground = rgb(0x45474D), mutedForeground = rgb(0x6B6E75), faint = rgb(0x72757C),
    border = rgb(0xEBEBEE), borderStrong = rgb(0xDCDCE1),
    primary = rgb(0x6E56CF), primaryButton = rgb(0x6E56CF), primaryForeground = rgb(0xFFFFFF), primaryText = rgb(0x6E56CF),
    accent = rgb(0xF0EDFC), accentForeground = rgb(0x5A43B8),
    destructive = rgb(0xB42318), destructiveBackground = rgb(0xFEECEB),
    success = rgb(0x25613E), successBackground = rgb(0xE6F2E9),
    warning = rgb(0x805400), warningBackground = rgb(0xFFF3D6),
    info = rgb(0x215C85), infoBackground = rgb(0xE8F1F9),
    link = rgb(0x0B5CC7), focusRing = rgb(0x6E56CF),
)

val DarkAmbColors = AmbColors(
    isDark = true,
    background = rgb(0x0F1011), card = rgb(0x141516), sidebar = rgb(0x08090A), raised = rgb(0x1C1C1F),
    muted = rgb(0x191A1B), selectedFill = rgb(0x232326), hoverFill = rgb(0x1B1C1D),
    foreground = rgb(0xF7F8F8), secondaryForeground = rgb(0xD0D6E0), mutedForeground = rgb(0x8A8F98), faint = rgb(0x7A7F88),
    border = rgb(0x23252A), borderStrong = rgb(0x34343A),
    primary = rgb(0x7C6AE6), primaryButton = rgb(0x6E5BDC), primaryForeground = rgb(0xFFFFFF), primaryText = rgb(0xC6BBFF),
    accent = rgb(0x24203A), accentForeground = rgb(0xC6BBFF),
    destructive = rgb(0xFCA59D), destructiveBackground = rgb(0x411710),
    success = rgb(0xA4D1B5), successBackground = rgb(0x203D2C),
    warning = rgb(0xF3CF80), warningBackground = rgb(0x40331C),
    info = rgb(0xADD2F0), infoBackground = rgb(0x20384C),
    link = rgb(0x8CC4FF), focusRing = rgb(0xC6BBFF),
)

/** Shape and spacing tokens (Mac `Amb.radiusPanel`, `Amb.radiusControl`). */
object AmbMetrics {
    val radiusPanel = 10.dp
    val radiusControl = 6.dp
    val stripHeight = 36.dp
    val sidebarWidthMedium = 220.dp
    val sidebarWidthExpanded = 260.dp
    val contentMaxWidth = 860.dp
}

val LocalAmbColors = staticCompositionLocalOf { LightAmbColors }

@Composable
fun AmbulandoTheme(dark: Boolean, content: @Composable () -> Unit) {
    val amb = if (dark) DarkAmbColors else LightAmbColors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = amb.primaryButton,
        onPrimary = amb.primaryForeground,
        primaryContainer = amb.accent,
        onPrimaryContainer = amb.accentForeground,
        secondary = amb.secondaryForeground,
        background = amb.background,
        onBackground = amb.foreground,
        surface = amb.card,
        onSurface = amb.foreground,
        surfaceVariant = amb.muted,
        onSurfaceVariant = amb.mutedForeground,
        outline = amb.borderStrong,
        outlineVariant = amb.border,
        error = amb.destructive,
        errorContainer = amb.destructiveBackground,
    )
    CompositionLocalProvider(LocalAmbColors provides amb) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
