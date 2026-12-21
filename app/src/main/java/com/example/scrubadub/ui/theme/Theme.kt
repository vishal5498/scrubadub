package com.example.scrubadub.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

/** The two looks from the design. Stored in Room (settings table) by enum name. */
enum class ThemeChoice(val label: String, val colors: RetroColors) {
    GAME_BOY_COLOR("Game Boy Color", GameBoyColorPalette),
    ARCADE_NIGHT("Arcade Night", ArcadeNightPalette),
    ;

    fun next(): ThemeChoice = entries[(ordinal + 1) % entries.size]

    companion object {
        val Default = GAME_BOY_COLOR

        fun fromName(name: String?): ThemeChoice = entries.firstOrNull { it.name == name } ?: Default
    }
}

val LocalRetroColors = staticCompositionLocalOf { GameBoyColorPalette }

/** Shortcut: `RetroTheme.colors.primary`. */
object RetroTheme {
    val colors: RetroColors
        @Composable @ReadOnlyComposable
        get() = LocalRetroColors.current
}

@Composable
fun ScrubadubTheme(
    themeChoice: ThemeChoice = ThemeChoice.Default,
    content: @Composable () -> Unit,
) {
    val retro = themeChoice.colors
    // Material colors mapped from the retro palette, so any remaining Material widget
    // (progress spinner, text selection) matches the theme instead of the template purple.
    val base = if (retro.isDark) darkColorScheme() else lightColorScheme()
    val colorScheme = base.copy(
        primary = retro.primary,
        onPrimary = retro.onPrimary,
        secondary = retro.segmentOn,
        onSecondary = retro.onSegmentOn,
        background = retro.background,
        onBackground = retro.ink,
        surface = retro.surface,
        onSurface = retro.ink,
        surfaceVariant = retro.surface,
        onSurfaceVariant = retro.ink,
        outline = retro.outline,
    )
    MaterialTheme(colorScheme = colorScheme, typography = Typography) {
        CompositionLocalProvider(
            LocalRetroColors provides retro,
            LocalContentColor provides retro.ink,
            content = content,
        )
    }
}
