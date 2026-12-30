package com.swayamn72.velocity.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.posts.RiderPicture
import java.time.Instant
import kotlin.math.ceil

/** The next turn in large letters, and the next stop below it. */
@Composable
fun TurnCard(progress: Guide.Progress, isSpeaking: Boolean, now: Instant, onSpeak: () -> Unit) {
    val colours = Theme.colours
    val shape = RoundedCornerShape(28.dp)
    CompositionLocalProvider(LocalContentColor provides colours.onGradient) {
        Column(
            Modifier
                .fillMaxWidth()
                .shadow(10.dp, shape)
                .background(colours.gradient, shape)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val step = progress.step
                Symbol(
                    if (progress.isOffRoad) R.drawable.ic_u_turn else turnIcon(step?.kind),
                    size = 50.dp,
                )
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    if (progress.isOffRoad) {
                        Text("Off the route", style = Type.heading)
                        Text("Looking for a new way", style = Type.strong)
                    } else {
                        Text(progress.metersToStep.asTurnDistance(), style = Type.big, maxLines = 1)
                        Text(
                            step?.text ?: "Follow the road", style = Type.strong, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    Modifier
                        .press(name = "Spoken directions", onClick = onSpeak)
                        .semantics { stateDescription = if (isSpeaking) "On" else "Off" }
                        .size(48.dp)
                        .background(colours.onGradient.copy(alpha = 0.1f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Symbol(
                        if (isSpeaking) R.drawable.ic_volume_2 else R.drawable.ic_volume_x,
                        size = 22.dp,
                    )
                }
            }
            progress.stop?.let { stop ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colours.onGradient.copy(alpha = 0.19f)),
                )
                Row(
                    Modifier.semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val style = Type.small.copy(fontWeight = FontWeight.SemiBold)
                    Symbol(if (stop.isLast) R.drawable.ic_flag else R.drawable.ic_coffee, size = 20.dp)
                    Text(
                        stop.name, Modifier.weight(1f), style = style, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val time = now.plusSeconds(progress.secondsToStop.toLong()).asTime()
                    Text("${progress.metersToStop.asDistance()}, $time", style = style, maxLines = 1)
                }
            }
        }
    }
}

/** Rounded the way a person would say it, such as "600 m" or "3 km". */
fun Double.asTurnDistance(): String = when {
    this < 30 -> "Now"
    this < 1000 -> (ceil(this / 50) * 50).asDistance()
    else -> asDistance()
}

/** The whole road as a line with everyone on it, like the track map of a race. */
@Composable
fun GroupLine(live: LiveRide, track: RouteTrack, myId: String?, now: Instant) {
    // This rider comes last, so that they are never hidden behind another.
    val riders = live.along.keys.sortedWith(compareBy({ it == myId }, { it }))
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(44.dp).clearAndSetSemantics {},
        contentAlignment = Alignment.CenterStart,
    ) {
        val size = 38.dp
        val width = maxWidth - size - 6.dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(7.dp)
                .alpha(0.55f)
                .background(Theme.colours.gradient, CircleShape),
        )
        riders.forEach { rider ->
            val part = ((live.along[rider] ?: 0.0) / track.meters).toFloat()
            RiderPicture(
                rider, live.photo(rider),
                Modifier
                    .offset(x = 3.dp + width * part)
                    .grey(live.locations[rider]?.isOld(now) != false)
                    .border(if (rider == myId) 4.dp else 2.5.dp, Color.White, CircleShape),
                size,
            )
        }
    }
}

private val withoutColour = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** For riders without signal. */
private fun Modifier.grey(isGrey: Boolean) =
    if (isGrey) graphicsLayer { colorFilter = withoutColour } else this

/** A rider on the map. */
@Composable
fun RiderMarker(
    rider: String,
    photo: String?,
    name: String,
    isLeader: Boolean = false,
    isOld: Boolean = false,
    needsHelp: Boolean = false,
) {
    val colours = Theme.colours
    val glow = if (needsHelp) colours.help else Color(0xFFF29BE0)
    Box(
        Modifier
            .drawBehind {
                if (needsHelp) drawCircle(colours.help, size.minDimension / 2 + 10.dp.toPx())
            }
            .alpha(if (isOld) 0.8f else 1f),
    ) {
        RiderPicture(
            rider, photo,
            Modifier
                .then(
                    if (isOld) Modifier
                    else Modifier.shadow(11.dp, CircleShape, ambientColor = glow, spotColor = glow),
                )
                .grey(isOld)
                .border(3.dp, Color.White, CircleShape),
            size = if (needsHelp) 58.dp else 46.dp,
        )
        if (isLeader) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(5.dp, 5.dp)
                    .size(22.dp)
                    .background(colours.gradient, CircleShape)
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Symbol(R.drawable.ic_star, size = 12.dp, tint = colours.onGradient) }
        }
        // The name doesn't count for the size, so the helmet stays on the exact place.
        Box(Modifier.matchParentSize().wrapContentSize(Alignment.CenterStart, unbounded = true)) {
            Text(
                name,
                Modifier
                    .offset(x = if (needsHelp) 74.dp else 54.dp)
                    .background(Color(0xFF1A1029).copy(alpha = 0.91f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.White,
                style = Type.tab.copy(fontWeight = FontWeight.Bold, lineHeight = 15.sp),
                maxLines = 1,
            )
        }
    }
}
