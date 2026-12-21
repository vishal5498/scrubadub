package com.example.scrubadub.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * One retro palette. Values come from the "Scrubadub: app screens" design (Game Boy Color and
 * Arcade Night boards). Every screen reads colors from here, never hard-codes them, so a theme
 * switch restyles the whole app.
 */
data class RetroColors(
    val isDark: Boolean,
    /** Screen background. */
    val background: Color,
    /** Cards, back buttons, progress track. */
    val surface: Color,
    /** Body text and headings. */
    val ink: Color,
    /** Outlines (3dp borders) around cards, buttons, tiles. */
    val outline: Color,
    /** Hard drop shadow under cards. */
    val cardShadow: Color,
    /** Hard drop shadow under the photo card on the review screen. */
    val photoShadow: Color,
    /** Primary button fill (Done, Start cleaning, Go to waiting room). */
    val primary: Color,
    val onPrimary: Color,
    /** Hard shadow under buttons. */
    val buttonShadow: Color,
    /** Secondary button fill (Undo, Select all). */
    val secondary: Color,
    val onSecondary: Color,
    /** Selected option of a segmented switch. */
    val segmentOn: Color,
    val onSegmentOn: Color,
    /** Review progress bar fill. */
    val progress: Color,
    /** Check badge on a selected grid tile. */
    val selectBadge: Color,
    val onSelectBadge: Color,
    /** Background behind a photo while it loads or when it doesn't fill its frame. */
    val photoBackdrop: Color,
)

val GameBoyColorPalette = RetroColors(
    isDark = false,
    background = Color(0xFFF3EEFC),
    surface = Color(0xFFFFFFFF),
    ink = Color(0xFF241C4D),
    outline = Color(0xFF241C4D),
    cardShadow = Color(0xFF241C4D),
    photoShadow = Color(0xFF241C4D),
    primary = Color(0xFF0E8F8B),
    onPrimary = Color(0xFFFFFFFF),
    buttonShadow = Color(0xFF241C4D),
    secondary = Color(0xFFF3EEFC),
    onSecondary = Color(0xFF241C4D),
    segmentOn = Color(0xFF5B3BA6),
    onSegmentOn = Color(0xFFFFFFFF),
    progress = Color(0xFF0E8F8B),
    selectBadge = Color(0xFF0E8F8B),
    onSelectBadge = Color(0xFFFFFFFF),
    photoBackdrop = Color(0xFF241C4D),
)

val ArcadeNightPalette = RetroColors(
    isDark = true,
    background = Color(0xFF12113A),
    surface = Color(0xFF1E1B52),
    ink = Color(0xFFF4F1DE),
    outline = Color(0xFF4DD4FF),
    cardShadow = Color(0xFFB35B1E),
    photoShadow = Color(0xFF4DD4FF),
    primary = Color(0xFFFF8A3D),
    onPrimary = Color(0xFF12113A),
    buttonShadow = Color(0xFFB35B1E),
    secondary = Color(0xFF12113A),
    onSecondary = Color(0xFFF4F1DE),
    segmentOn = Color(0xFFFFE14D),
    onSegmentOn = Color(0xFF12113A),
    progress = Color(0xFF3DFF8F),
    selectBadge = Color(0xFFFF8A3D),
    onSelectBadge = Color(0xFF12113A),
    photoBackdrop = Color(0xFF0A0928),
)

/** Decision colors are the same in both themes (the design's chip and icon colors). */
object DecisionColors {
    val Favorite = Color(0xFFD6336C)
    val Delete = Color(0xFFE03131)
    val Keep = Color(0xFF2F9E44)
    val WaitingRoom = Color(0xFF1971C2)
    val OnDecision = Color(0xFFFFFFFF)
}
