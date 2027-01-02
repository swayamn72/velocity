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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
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
import com.swayamn72.velocity.design.DarkCard
import com.swayamn72.velocity.design.LightColours
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Shrinking
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.lifted
import com.swayamn72.velocity.posts.RiderPicture
import java.time.Instant
import kotlin.math.ceil

/** The next turn in large letters. */
@Composable
fun TurnCard(progress: Guide.Progress, isSpeaking: Boolean, onSpeak: () -> Unit) {
    DarkCard(Modifier.lifted(RoundedCornerShape(36.dp)), padding = 14.dp) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val step = progress.step
            Box(
                Modifier.size(72.dp).background(Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Symbol(
                    if (progress.isOffRoad) R.drawable.ic_u_turn else turnIcon(step?.kind),
                    size = 38.dp, tint = Theme.colours.onMain,
                )
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                if (progress.isOffRoad) {
                    Text("Off the route", style = Type.heading)
                    Text("Looking for a new way", style = Type.chip)
                } else {
                    Shrinking(
                        progress.metersToStep.asTurnDistance(),
                        Type.big.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        step?.text ?: "Follow the road", style = Type.chip, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            RoundButton(
                if (isSpeaking) R.drawable.ic_volume_2 else R.drawable.ic_volume_x,
                "Spoken directions", onSpeak,
                Modifier.semantics { stateDescription = if (isSpeaking) "On" else "Off" },
            )
        }
    }
}

/** Such as "Chai at Khopoli in 11 km, 7:10 am". */
fun Guide.Stop.text(progress: Guide.Progress, now: Instant): String {
    val time = now.plusSeconds(progress.secondsToStop.toLong()).asTime()
    return "$name in ${progress.metersToStop.asDistance()}, $time"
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
                .background(Theme.colours.ink.copy(alpha = 0.16f), CircleShape),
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
                .then(if (isOld) Modifier else Modifier.lifted(CircleShape))
                .grey(isOld)
                .border(3.dp, Color.White, CircleShape),
            size = if (needsHelp) 60.dp else 50.dp,
        )
        if (isLeader) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(5.dp, (-3).dp)
                    .size(22.dp)
                    .background(LightColours.bar, CircleShape)
                    .border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Symbol(R.drawable.ic_star, size = 11.dp, tint = Color.White) }
        }
        // The name doesn't count for the size, so the picture stays on the exact place.
        Box(Modifier.matchParentSize().wrapContentSize(Alignment.TopCenter, unbounded = true)) {
            Text(
                name,
                Modifier
                    .padding(top = if (needsHelp) 74.dp else 55.dp)
                    .background(Color.White, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = LightColours.ink,
                style = Type.tiny.copy(fontWeight = FontWeight.SemiBold, lineHeight = 15.sp),
                maxLines = 1,
            )
        }
    }
}
