package com.swayamn72.velocity.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Every colour of the app, the same ones as Theme.swift. To try another look, change these. */
@Immutable
class Colours(
    /** Behind everything, with two soft glows at the top. */
    val page: Color,
    val glowLeft: Color,
    val glowRight: Color,
    /** Cards and rows. */
    val glass: Color,
    val line: Color,
    /** Menus, dialogs and the bar at the bottom, which must stay readable. */
    val panel: Color,
    /** The strongest plain button. */
    val solid: Color,
    val onSolid: Color,
    val accent: Color,
    val text: Color,
    val quietText: Color,
) {
    /** For the one most important thing on a screen. */
    val gradient = Brush.linearGradient(
        listOf(Color(0xFF86A8FF), Color(0xFF7FE0F2), Color(0xFFC9F5C0)),
    )
    val onGradient = Color(0xFF121212)

    /** Only for asking for help, so that it never looks like anything else. */
    val help = Color(0xFFE01F3D)
}

val LightColours = Colours(
    page = Color(0xFFF3F2EC),
    glowLeft = Color(0xFFC9D6FF),
    glowRight = Color(0xFFC4F1F8),
    glass = Color.White.copy(alpha = 0.78f),
    line = Color.White,
    panel = Color(0xFFF8F7F2),
    solid = Color(0xFF141414),
    onSolid = Color.White,
    accent = Color(0xFF0A63A8),
    text = Color(0xFF111114),
    quietText = Color(0xFF5B5D66),
)

val DarkColours = Colours(
    page = Color(0xFF0F0D14),
    glowLeft = Color(0xFF1B3478),
    glowRight = Color(0xFF0D4F57),
    glass = Color.White.copy(alpha = 0.08f),
    line = Color.White.copy(alpha = 0.16f),
    panel = Color(0xFF1A1822),
    solid = Color.White,
    onSolid = Color(0xFF141414),
    accent = Color(0xFF7FD4FF),
    text = Color(0xFFF5F5F7),
    quietText = Color(0xFFA9ABB6),
)

private val LocalColours = staticCompositionLocalOf { LightColours }

/** Use it as `Theme.colours.glass`. */
object Theme {
    val colours: Colours
        @Composable get() = LocalColours.current
}

@Composable
fun VelocityTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ours = if (dark) DarkColours else LightColours
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colours = base.copy(
        primary = ours.accent,
        onPrimary = ours.page,
        background = ours.page,
        onBackground = ours.text,
        surface = ours.panel,
        onSurface = ours.text,
        onSurfaceVariant = ours.quietText,
        surfaceContainer = ours.panel,
        surfaceContainerHigh = ours.panel,
        secondaryContainer = ours.accent.copy(alpha = 0.18f),
        onSecondaryContainer = ours.accent,
    )
    MaterialTheme(colorScheme = colours) {
        // Without the second one, texts straight on the background would always be black.
        CompositionLocalProvider(
            LocalColours provides ours,
            LocalContentColor provides ours.text,
            content = content,
        )
    }
}

/** The background of every screen. */
@Composable
fun Modifier.glow(): Modifier {
    val colours = Theme.colours
    return drawWithCache {
        fun glow(colour: Color, x: Float) = Brush.radialGradient(
            listOf(colour, colour.copy(alpha = 0f)),
            center = Offset(size.width * x, 0f),
            radius = 380.dp.toPx(),
        )
        val left = glow(colours.glowLeft, 0.1f)
        val right = glow(colours.glowRight, 0.95f)
        onDrawBehind {
            drawRect(colours.page)
            drawRect(left)
            drawRect(right)
        }
    }
}
