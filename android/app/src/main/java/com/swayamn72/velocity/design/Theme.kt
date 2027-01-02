package com.swayamn72.velocity.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R

/**
 * Every colour of the app, the same ones as Theme.swift. Black and white: the colour comes from
 * the photos and the map. To try another look, change these, and the map in `map-style/`.
 */
@Immutable
class Colours(
    val isDark: Boolean,
    /** Behind everything. */
    val page: Color,
    val ink: Color,
    /** Less important text. */
    val dim: Color,
    /** A card on the page, and what floats on the map. */
    val card: Color,
    /** A box inside a card. */
    val soft: Color,
    /** Buttons, and the choice that is on. */
    val main: Color,
    val onMain: Color,
    /** Dark in both modes, for the tabs and the one thing on a page that matters most. */
    val bar: Color,
    val line: Color,
) {
    /** Only for asking for help, so that it never looks like anything else. */
    val help = Color(0xFFE11D33)
}

val LightColours = Colours(
    isDark = false,
    page = Color(0xFFF5F5F3),
    ink = Color(0xFF141414),
    dim = Color(0xFF6B6B66),
    card = Color.White,
    soft = Color(0xFFEEEEEA),
    main = Color(0xFF161616),
    onMain = Color.White,
    bar = Color(0xFF161616),
    line = Color.Black.copy(alpha = 0.08f),
)

val DarkColours = Colours(
    isDark = true,
    page = Color(0xFF0C0C0C),
    ink = Color(0xFFF5F5F3),
    dim = Color(0xFFA3A39E),
    card = Color(0xFF1A1A1A),
    soft = Color(0xFF2B2B2B),
    main = Color.White,
    onMain = Color(0xFF141414),
    bar = Color(0xFF2B2B2B),
    line = Color.White.copy(alpha = 0.11f),
)

private val hanken = FontFamily(
    Font(R.font.hanken_regular, FontWeight.Normal),
    Font(R.font.hanken_medium, FontWeight.Medium),
    Font(R.font.hanken_semibold, FontWeight.SemiBold),
    Font(R.font.hanken_bold, FontWeight.Bold),
)

private fun style(size: Double, weight: FontWeight, tracking: Double = 0.0, line: Double = 1.35) =
    TextStyle(
        fontFamily = hanken,
        fontSize = size.sp,
        fontWeight = weight,
        letterSpacing = tracking.sp,
        lineHeight = (size * line).sp,
    )

/** The sizes of text. All of them grow with the text size the rider chose in Android. */
object Type {
    /** Two or three words that fill the width. */
    val huge = style(58.0, FontWeight.Bold, -2.2, 0.97)

    /** The name of a screen or of its main thing. */
    val big = style(40.0, FontWeight.Bold, -1.5, 1.05)

    /** The name of a ride on its photo. */
    val photo = style(32.0, FontWeight.SemiBold, -0.9, 1.1)

    /** The name of a page that opened from another one. */
    val heading = style(23.0, FontWeight.Bold, -0.5, 1.2)

    /** A number that riders look for. */
    val number = style(22.0, FontWeight.SemiBold, -0.5, 1.2)

    /** The name of a row. */
    val strong = style(16.5, FontWeight.SemiBold)

    /** The words on a large button. */
    val button = style(17.0, FontWeight.SemiBold, line = 1.2)
    val chip = style(15.0, FontWeight.Medium, line = 1.2)
    val body = style(16.0, FontWeight.Normal)
    val small = style(14.0, FontWeight.Normal)

    /** The smallest text, such as under an icon. */
    val tiny = style(13.0, FontWeight.Medium, line = 1.25)
}

private val LocalColours = staticCompositionLocalOf { LightColours }
private val LocalIsInCard = staticCompositionLocalOf { false }

/** Use it as `Theme.colours.ink`. */
object Theme {
    val colours: Colours
        @Composable get() = LocalColours.current

    /** Boxes are white on the page and grey inside a card, so that they always stand out. */
    val box: Color
        @Composable get() = if (LocalIsInCard.current) colours.soft else colours.card
    val isInCard: Boolean
        @Composable get() = LocalIsInCard.current
}

/** For what is on a card instead of directly on the page. */
@Composable
fun InCard(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalIsInCard provides true, content = content)

/** For what is on a photo or on something dark. It looks the same in both modes. */
@Composable
fun OnDark(content: @Composable () -> Unit) = WithColours(DarkColours, content)

/** For what is on something white in both modes. */
@Composable
fun OnLight(content: @Composable () -> Unit) = WithColours(LightColours, content)

@Composable
private fun WithColours(colours: Colours, content: @Composable () -> Unit) =
    CompositionLocalProvider(
        LocalColours provides colours,
        LocalContentColor provides colours.ink,
        LocalIsInCard provides true,
        content = content,
    )

@Composable
fun VelocityTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ours = if (dark) DarkColours else LightColours
    // Only the few ready-made parts we use, such as the calendar and the clock, need it.
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colours = base.copy(
        primary = ours.main,
        onPrimary = ours.onMain,
        primaryContainer = ours.main,
        onPrimaryContainer = ours.onMain,
        secondaryContainer = ours.main,
        onSecondaryContainer = ours.onMain,
        tertiaryContainer = ours.main,
        onTertiaryContainer = ours.onMain,
        background = ours.page,
        onBackground = ours.ink,
        surface = ours.page,
        onSurface = ours.ink,
        onSurfaceVariant = ours.dim,
        surfaceContainerHigh = ours.card,
        surfaceContainerHighest = ours.soft,
        outline = ours.line,
        outlineVariant = ours.line,
    )
    val fonts = Typography().run {
        copy(
            displayLarge = displayLarge.copy(fontFamily = hanken),
            headlineLarge = headlineLarge.copy(fontFamily = hanken),
            titleMedium = titleMedium.copy(fontFamily = hanken),
            titleSmall = titleSmall.copy(fontFamily = hanken),
            bodyLarge = bodyLarge.copy(fontFamily = hanken),
            labelLarge = labelLarge.copy(fontFamily = hanken),
        )
    }
    MaterialTheme(colorScheme = colours, typography = fonts) {
        CompositionLocalProvider(
            LocalColours provides ours,
            LocalContentColor provides ours.ink,
            LocalTextStyle provides Type.body,
            content = content,
        )
    }
}
