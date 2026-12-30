package com.ailecemberi.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

// Crisp Samsung Find Hub (One UI) Inspired Palette
val BrandObsidian = Color(0xFF111827)
val BrandPrimary = Color(0xFF1A73E8)
val BrandPrimaryDark = Color(0xFF1557B0)
val LiveEmerald = Color(0xFF10B981)
val BrandSoft = Color(0xFFE8F1FD)

val PageBackground = Color(0xFFF3F5F8)
val SurfaceWhite = Color(0xFFFFFFFF)
val SurfaceMuted = Color(0xFFF0F3F7)
val HairlineDivider = Color(0xFFEBEEF3)

val GlassWhite = Color(0xF5FFFFFF)
val GlassDark = Color(0xE6111827)
val GlassBorder = Color(0x140F172A)

val TextPrimary = Color(0xFF111827)
val TextSecondary = Color(0xFF6B7280)
val TextTertiary = Color(0xFF9CA3AF)

val DangerRed = Color(0xFFEF4444)
val DangerDark = Color(0xFFDC2626)
val DangerSoft = Color(0xFFFEF2F2)

val AmberAccent = Color(0xFFF59E0B)
val AmberBg = Color(0xFFFFFBEB)
val AmberText = Color(0xFFB45309)

val RadarDeepBg = Color(0xFF07111A)
val RadarEmerald = Color(0xFF38BDF8)

private val LightColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = BrandSoft,
    onPrimaryContainer = BrandPrimaryDark,
    secondary = LiveEmerald,
    onSecondary = Color.White,
    background = PageBackground,
    onBackground = TextPrimary,
    surface = SurfaceWhite,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceMuted,
    onSurfaceVariant = TextSecondary,
    outline = HairlineDivider,
    error = DangerRed,
    onError = Color.White,
    errorContainer = DangerSoft,
    onErrorContainer = DangerDark
)

@Composable
fun AileCemberiTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = LightColors,
            content = content
        )
    }
}
