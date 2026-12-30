package com.swayamn72.velocity.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R

/**
 * Every colour of the app, the same ones as Theme.swift. To try another look, change these, and
 * the map in `map-style/`.
 */
@Immutable
class Colours(
    val isDark: Boolean,
    /** Behind everything, and the land on the map. */
    val page: Color,
    val ink: Color,
    /** Less important text. */
    val dim: Color,
    val accent: Color,
    /** Small things that float on the map. */
    val glass: Color,
    /** A box inside a card. */
    val box: Color,
    /** Where the rider types, and the empty part of a bar. */
    val field: Color,
    val line: Color,
    /** Around quiet buttons. */
    val border: Color,
    /** The large card on every screen. */
    val card: Brush,
    /** Gradient for large text. On a light card it has to be darker. */
    val title: Brush,
) {
    /** For the most important things on a screen. */
    val gradient: Brush = Brush.horizontalGradient(
        0f to Color(0xFFB79BFF), 0.55f to Color(0xFFF29BE0), 1f to Color(0xFFFFC596),
    )
    val onGradient = Color(0xFF1A0F22)

    /** Only for asking for help, so that it never looks like anything else. */
    val help = Color(0xFFE01F3D)
}

/** A gradient from the top to the bottom, leaning a little to the right. */
private fun leaning(vararg stops: Pair<Float, Color>): Brush = object : ShaderBrush() {
    override fun createShader(size: Size) = LinearGradientShader(
        from = Offset(size.width * 0.4f, 0f),
        to = Offset(size.width * 0.6f, size.height),
        colors = stops.map { it.second },
        colorStops = stops.map { it.first },
    )
}

val LightColours = Colours(
    isDark = false,
    page = Color(0xFFEFE9FB),
    ink = Color(0xFF1D1230),
    dim = Color(0xFF5C4F72),
    accent = Color(0xFF8A2F9E),
    glass = Color.White.copy(alpha = 0.94f),
    box = Color(0xFF6A45C9).copy(alpha = 0.08f),
    field = Color(0xFF6A45C9).copy(alpha = 0.11f),
    line = Color.White,
    border = Color(0xFF6A45C9).copy(alpha = 0.19f),
    card = leaning(0f to Color(0xFFE9DDFF), 0.46f to Color.White, 1f to Color(0xFFFFF6FB)),
    title = Brush.horizontalGradient(
        0f to Color(0xFF6A3FD6), 0.6f to Color(0xFFB5359B), 1f to Color(0xFFC75A1C),
    ),
)

val DarkColours = Colours(
    isDark = true,
    page = Color(0xFF160E24),
    ink = Color.White,
    dim = Color(0xFFCFC6DC),
    accent = Color(0xFFF2A3E6),
    glass = Color(0xFF2B1E40).copy(alpha = 0.9f),
    box = Color.White.copy(alpha = 0.08f),
    field = Color.White.copy(alpha = 0.12f),
    line = Color.White.copy(alpha = 0.18f),
    border = Color.White.copy(alpha = 0.18f),
    card = leaning(
        0f to Color(0xFF3A2468), 0.42f to Color(0xFF241539), 0.72f to Color(0xFF1A1029),
    ),
    title = Brush.horizontalGradient(
        0f to Color(0xFFB79BFF), 0.55f to Color(0xFFF29BE0), 1f to Color(0xFFFFC596),
    ),
)

private val sora = FontFamily(
    Font(R.font.sora_regular, FontWeight.Normal),
    Font(R.font.sora_semibold, FontWeight.SemiBold),
    Font(R.font.sora_bold, FontWeight.Bold),
    Font(R.font.sora_extrabold, FontWeight.ExtraBold),
)

private fun style(size: Double, weight: FontWeight, tracking: Double = 0.0, line: Double = 1.35) =
    TextStyle(
        fontFamily = sora,
        fontSize = size.sp,
        fontWeight = weight,
        letterSpacing = tracking.sp,
        lineHeight = (size * line).sp,
    )

/** The sizes of text. All of them grow with the text size the rider chose in Android. */
object Type {
    /** A place or a number that fills the width. */
    val huge = style(52.0, FontWeight.ExtraBold, -2.8, 1.05)

    /** The name of a screen's main thing. */
    val big = style(38.0, FontWeight.ExtraBold, -2.0, 1.1)

    /** The name of a page. */
    val heading = style(22.0, FontWeight.Bold, -0.6, 1.2)

    /** The number in a small box. */
    val number = style(20.0, FontWeight.Bold, -0.5, 1.2)

    /** The name of a row. */
    val strong = style(16.5, FontWeight.Bold)

    /** The words on a large button. */
    val button = style(17.5, FontWeight.ExtraBold, line = 1.2)
    val body = style(16.0, FontWeight.Normal)
    val small = style(14.0, FontWeight.Normal)

    /** Under the icons of the tabs. */
    val tab = style(12.5, FontWeight.SemiBold)
}

private val LocalColours = staticCompositionLocalOf { LightColours }

/** Use it as `Theme.colours.glass`. */
object Theme {
    val colours: Colours
        @Composable get() = LocalColours.current
}

@Composable
fun VelocityTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ours = if (dark) DarkColours else LightColours
    // Only the few ready-made parts we use, such as the blinking line in a text field, need it.
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colours = base.copy(
        primary = ours.accent,
        onPrimary = ours.page,
        background = ours.page,
        onBackground = ours.ink,
        surface = ours.page,
        onSurface = ours.ink,
        onSurfaceVariant = ours.dim,
    )
    MaterialTheme(colorScheme = colours) {
        CompositionLocalProvider(
            LocalColours provides ours,
            LocalContentColor provides ours.ink,
            LocalTextStyle provides Type.body,
            content = content,
        )
    }
}
