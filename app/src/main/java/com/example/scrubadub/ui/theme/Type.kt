package com.example.scrubadub.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.scrubadub.R

/** "Press Start 2P" (OFL), bundled in res/font. Used for headings, numbers and buttons. */
val PressStart2P = FontFamily(Font(R.font.press_start_2p, FontWeight.Normal))

/**
 * Text styles from the design CSS. Pixel styles use Press Start 2P; body styles use the system
 * font in bold, as in the design. No colors here: text takes the theme's ink via LocalContentColor.
 */
object RetroType {
    /** .h: screen titles (SCRUBADUB, SESSION SUMMARY). */
    val Heading = TextStyle(fontFamily = PressStart2P, fontSize = 14.sp, lineHeight = 20.sp)

    /** .n: numbers in the home boxes. */
    val Number = TextStyle(fontFamily = PressStart2P, fontSize = 22.sp, lineHeight = 28.sp)

    /** .big: the Space cleared headline. */
    val Big = TextStyle(fontFamily = PressStart2P, fontSize = 36.sp, lineHeight = 46.sp)

    /** .btn: button labels. */
    val Button = TextStyle(fontFamily = PressStart2P, fontSize = 12.sp, lineHeight = 16.sp)

    /** .sm / .dl: small pixel labels (chips, compact buttons). */
    val Small = TextStyle(fontFamily = PressStart2P, fontSize = 10.sp, lineHeight = 14.sp)

    /** .mut: secondary body text. */
    val Muted = TextStyle(fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 17.sp)

    /** .l: row labels in the summary. */
    val Label = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp)
}

// Material typography, for the few Material widgets still in use.
val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
)
