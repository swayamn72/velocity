package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One of our icons. It grows with the text size, and riders who can't see it hear nothing. */
@Composable
fun Symbol(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalContentColor.current,
) {
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Icon(painterResource(icon), contentDescription = null, modifier.size(size * scale), tint)
}

/** For a whole row or picture that can be tapped. It only shows that it is being pressed. */
fun Modifier.press(
    enabled: Boolean = true,
    role: Role = Role.Button,
    name: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val touches = remember { MutableInteractionSource() }
    val isPressed by touches.collectIsPressedAsState()
    val size by animateFloatAsState(if (isPressed) 0.97f else 1f, label = "press")
    this
        .graphicsLayer {
            scaleX = size
            scaleY = size
            alpha = 1f - (1f - size) * 6
        }
        .clickable(touches, indication = null, enabled, role = role, onClick = onClick)
        .semantics { if (name != null) contentDescription = name }
}

enum class Go { Main, Quiet, Help }

/** The large button of a page. */
@Composable
fun GoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: Go = Go.Main,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    isWorking: Boolean = false,
) {
    val colours = Theme.colours
    val (fill, ink) = when (kind) {
        Go.Main -> colours.main to colours.onMain
        Go.Quiet -> Theme.box to colours.ink
        Go.Help -> colours.help to Color.White
    }
    Box(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.4f)
            .press(enabled && !isWorking, onClick = onClick)
            .background(fill, CircleShape)
            .heightIn(min = 60.dp)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            Row(
                Modifier.alpha(if (isWorking) 0f else 1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) Symbol(icon, size = 22.dp)
                Text(text, style = Type.button, textAlign = TextAlign.Center)
            }
            if (isWorking) CircularProgressIndicator(Modifier.size(26.dp), color = ink)
        }
    }
}

/** A large button for something that takes a moment. */
@Composable
fun AsyncGoButton(
    text: String,
    modifier: Modifier = Modifier,
    kind: Go = Go.Main,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    action: suspend () -> Unit,
) {
    val work = rememberAsync(action)
    GoButton(text, work.start, modifier, kind, icon, enabled, work.isWorking)
}

/** A small button with only words, such as "Clear". */
@Composable
fun WordButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .press(enabled, onClick = onClick)
            .background(Theme.box, CircleShape)
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Symbol(icon, size = 18.dp)
        Text(text, style = Type.chip.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** One of a few choices next to each other. */
@Composable
fun Chip(
    isOn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton,
    content: @Composable RowScope.() -> Unit,
) {
    val colours = Theme.colours
    CompositionLocalProvider(
        LocalContentColor provides if (isOn) colours.onMain else colours.ink,
        LocalTextStyle provides Type.chip,
    ) {
        Row(
            modifier
                .press(role = role, onClick = onClick)
                .background(if (isOn) colours.main else Theme.box, CircleShape)
                .heightIn(min = 44.dp)
                .padding(horizontal = 17.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** A few words on a photo, such as when the ride starts. */
@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    isWhite: Boolean = false,
    /** A small dot in front, for something that is next or happening now. */
    hasDot: Boolean = false,
) {
    val ink = if (isWhite) LightColours.ink else Color.White
    Row(
        modifier
            .background(if (isWhite) Color.White else LightColours.bar, CircleShape)
            .heightIn(min = 38.dp)
            .padding(horizontal = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasDot) Box(Modifier.size(8.dp).background(ink, CircleShape))
        Text(text, color = ink, style = Type.chip, maxLines = 1)
    }
}

/** A round button with only an icon. `name` is read to riders who can't see the icon. */
@Composable
fun RoundButton(
    @DrawableRes icon: Int,
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    /** On a map or a photo. */
    floats: Boolean = false,
) {
    Box(
        modifier
            .press(name = name, onClick = onClick)
            .then(if (floats) Modifier.lifted(CircleShape) else Modifier)
            .defaultMinSize(size, size)
            .background(if (floats) Theme.colours.card else Theme.box, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // On a photo the text around it is white, and this is not.
        Symbol(icon, size = size * 0.44f, tint = Theme.colours.ink)
    }
}
