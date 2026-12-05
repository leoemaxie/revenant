package io.github.leoemaxie.revenant.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leoemaxie.revenant.core.model.Severity

/**
 * Revenant's palette: a dark, candle lit look that keeps body text at high contrast.
 *
 * Text on [Background] meets WCAG AA contrast for both [Mist] and [Faded].
 */
object Palette {
    val Background = Color(0xFF0B0A10)
    val Surface = Color(0xFF15131D)
    val SurfaceRaised = Color(0xFF1F1B2B)
    val Outline = Color(0xFF332D45)
    val Mist = Color(0xFFEDE9F7)
    val Faded = Color(0xFFA59FBD)
    val Ectoplasm = Color(0xFF7CF5C4)
    val Candle = Color(0xFFF5B95C)
    val Blood = Color(0xFFFF6B79)
    val LostLine = Color(0x33FF6B79)
    val KeptLine = Color(0x267CF5C4)

    /** Accent colour for a severity. */
    fun severity(severity: Severity): Color =
        when (severity) {
            Severity.HIGH -> Blood
            Severity.MEDIUM -> Candle
            Severity.LOW -> Faded
        }
}

/** Spacing scale in density independent pixels. */
object Spacing {
    val Xs = 4.dp
    val S = 8.dp
    val M = 12.dp
    val L = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

/** Text styles. Code and note content use a monospace face so lines align in comparisons. */
object Type {
    val Display =
        TextStyle(color = Palette.Mist, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    val Title = TextStyle(color = Palette.Mist, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(color = Palette.Mist, fontSize = 14.sp, lineHeight = 20.sp)
    val Caption = TextStyle(color = Palette.Faded, fontSize = 12.sp, lineHeight = 16.sp)
    val Label =
        TextStyle(color = Palette.Mist, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
    val Code = TextStyle(color = Palette.Mist, fontSize = 13.sp, fontFamily = FontFamily.Monospace, lineHeight = 19.sp)
}
