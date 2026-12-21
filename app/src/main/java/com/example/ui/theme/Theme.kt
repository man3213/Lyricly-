package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.example.data.AppBackgroundPreset

@Immutable
data class StudioColors(
    val accent: Color = LyriclyBlue,
    val accentBright: Color = LyriclyBlueBright,
    val accentGlow: Color = StudioGlowBg,
    val onAccent: Color = Color.White,
    val isLight: Boolean = false,
    val bgVoid: Color = StudioVoid,
    val bgDeep: Color = StudioDeepBg,
    val railBg: Color = StudioRailBg,
    val panel: Color = StudioPanel,
    val card: Color = StudioCard,
    val cardElevated: Color = StudioCardElevated,
    val inputBg: Color = StudioInputBg,
    val border: Color = StudioBorder,
    val borderSubtle: Color = StudioBorderSubtle,
    val textPrimary: Color = StudioTextPrimary,
    val textSecondary: Color = StudioTextSecondary,
    val textMuted: Color = StudioTextMuted,
    val trackInactive: Color = StudioTrackInactive,
    val warningBg: Color = WarningBg,
    val warningBorder: Color = WarningBorder,
    val warningText: Color = WarningText,
    val successBg: Color = SuccessBg,
    val successBorder: Color = SuccessBorder,
    val successText: Color = SuccessText,
)

val LocalStudioColors = staticCompositionLocalOf { StudioColors() }

private val StudioShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun LyriclyTheme(
    backgroundPreset: AppBackgroundPreset = AppBackgroundPreset.OCEAN_BLUE,
    accentColor: Color = LyriclyBlue,
    accentBright: Color = LyriclyBlueBright,
    accentGlow: Color = StudioGlowBg,
    content: @Composable () -> Unit,
) {
    val isLight = backgroundPreset.isLight
    // On light backgrounds, a pure white accent needs slate contrast; keep readable everywhere.
    val effectiveAccent = if (isLight && accentColor.luminance() > 0.72f) {
        Color(0xFF475569)
    } else {
        accentColor
    }
    val effectiveBright = if (isLight && accentBright.luminance() > 0.72f) {
        Color(0xFF1E293B)
    } else {
        accentBright
    }
    val onAccent = if (effectiveAccent.luminance() > 0.56f) Color(0xFF0F172A) else Color.White

    val studioColors = when (backgroundPreset) {
        AppBackgroundPreset.OCEAN_BLUE -> StudioColors(
            accent = effectiveAccent,
            accentBright = effectiveBright,
            accentGlow = Color(0xFF284363),
            onAccent = onAccent,
            isLight = false,
            bgVoid = Color(0xFF162231),
            bgDeep = Color(0xFF1D2C3F),
            railBg = Color(0xFF182536),
            panel = Color(0xFF223347),
            card = Color(0xFF283B52),
            cardElevated = Color(0xFF324863),
            inputBg = Color(0xFF1B2838),
            border = Color(0xFF435D7C),
            borderSubtle = Color(0xFF324863),
            textPrimary = Color(0xFFF3F7FC),
            textSecondary = Color(0xFFB8C9DC),
            textMuted = Color(0xFF8AA1BA),
            trackInactive = Color(0xFF3C5370),
        )
        AppBackgroundPreset.SOFT_GRAY -> StudioColors(
            accent = effectiveAccent,
            accentBright = effectiveBright,
            accentGlow = Color(0xFF424A58),
            onAccent = onAccent,
            isLight = false,
            bgVoid = Color(0xFF262B34),
            bgDeep = Color(0xFF2F3540),
            railBg = Color(0xFF282E38),
            panel = Color(0xFF353C49),
            card = Color(0xFF3C4452),
            cardElevated = Color(0xFF464F5F),
            inputBg = Color(0xFF2B313C),
            border = Color(0xFF566073),
            borderSubtle = Color(0xFF464F5F),
            textPrimary = Color(0xFFF5F7FA),
            textSecondary = Color(0xFFC5CCD8),
            textMuted = Color(0xFF98A2B3),
            trackInactive = Color(0xFF4F5869),
        )
        AppBackgroundPreset.PEARL_WHITE -> StudioColors(
            accent = effectiveAccent,
            accentBright = effectiveBright,
            accentGlow = Color(0xFFDAE6F5),
            onAccent = onAccent,
            isLight = true,
            bgVoid = Color(0xFFE9EEF5),
            bgDeep = Color(0xFFF4F6FA),
            railBg = Color(0xFFFFFFFF),
            panel = Color(0xFFFFFFFF),
            card = Color(0xFFFDFEFF),
            cardElevated = Color(0xFFF0F4F9),
            inputBg = Color(0xFFEDF1F7),
            border = Color(0xFFC8D3E1),
            borderSubtle = Color(0xFFDFE6F0),
            textPrimary = Color(0xFF172130),
            textSecondary = Color(0xFF475569),
            textMuted = Color(0xFF64748B),
            trackInactive = Color(0xFF94A3B8),
            warningBg = Color(0xFFFFF4E5),
            warningBorder = Color(0xFFF5C987),
            warningText = Color(0xFF9A5B00),
            successBg = Color(0xFFE8F8EE),
            successBorder = Color(0xFF9CDCB4),
            successText = Color(0xFF166534),
        )
        AppBackgroundPreset.WARM_BROWN -> StudioColors(
            accent = effectiveAccent,
            accentBright = effectiveBright,
            accentGlow = Color(0xFF594337),
            onAccent = onAccent,
            isLight = false,
            bgVoid = Color(0xFF2B201A),
            bgDeep = Color(0xFF382B24),
            railBg = Color(0xFF30241E),
            panel = Color(0xFF41322A),
            card = Color(0xFF4A3930),
            cardElevated = Color(0xFF57443A),
            inputBg = Color(0xFF332620),
            border = Color(0xFF6E574B),
            borderSubtle = Color(0xFF59453B),
            textPrimary = Color(0xFFFAF3EE),
            textSecondary = Color(0xFFD6C2B5),
            textMuted = Color(0xFFAD9688),
            trackInactive = Color(0xFF634D41),
        )
        AppBackgroundPreset.OBSIDIAN -> StudioColors(
            accent = effectiveAccent,
            accentBright = effectiveBright,
            accentGlow = accentGlow,
            onAccent = onAccent,
            isLight = false,
            bgVoid = Color(0xFF0A0708),
            bgDeep = Color(0xFF130D0F),
            railBg = Color(0xFF110B0C),
            panel = Color(0xFF1B1214),
            card = Color(0xFF231618),
            cardElevated = Color(0xFF2C1B1E),
            inputBg = Color(0xFF160E10),
            border = Color(0xFF452428),
            borderSubtle = Color(0xFF31191D),
            textPrimary = Color(0xFFF9F3F3),
            textSecondary = Color(0xFFB59E9F),
            textMuted = Color(0xFF81686A),
            trackInactive = Color(0xFF382325),
        )
    }

    val colorScheme = if (isLight) {
        lightColorScheme(
            primary = effectiveAccent,
            onPrimary = onAccent,
            primaryContainer = effectiveAccent.copy(alpha = 0.16f),
            onPrimaryContainer = studioColors.textPrimary,
            secondary = effectiveBright,
            onSecondary = onAccent,
            secondaryContainer = studioColors.cardElevated,
            onSecondaryContainer = studioColors.textPrimary,
            background = studioColors.bgDeep,
            onBackground = studioColors.textPrimary,
            surface = studioColors.panel,
            onSurface = studioColors.textPrimary,
            surfaceVariant = studioColors.card,
            onSurfaceVariant = studioColors.textSecondary,
            outline = studioColors.border,
            outlineVariant = studioColors.borderSubtle,
            error = Color(0xFFDC2626),
            onError = Color.White,
        )
    } else {
        darkColorScheme(
            primary = effectiveAccent,
            onPrimary = onAccent,
            primaryContainer = effectiveAccent.copy(alpha = 0.24f),
            onPrimaryContainer = studioColors.textPrimary,
            secondary = effectiveBright,
            onSecondary = onAccent,
            secondaryContainer = studioColors.cardElevated,
            onSecondaryContainer = studioColors.textPrimary,
            background = studioColors.bgDeep,
            onBackground = studioColors.textPrimary,
            surface = studioColors.panel,
            onSurface = studioColors.textPrimary,
            surfaceVariant = studioColors.card,
            onSurfaceVariant = studioColors.textSecondary,
            outline = studioColors.border,
            outlineVariant = studioColors.borderSubtle,
            error = Color(0xFFFF5252),
            onError = Color.White,
        )
    }

    CompositionLocalProvider(LocalStudioColors provides studioColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = StudioShapes,
            content = content,
        )
    }
}
