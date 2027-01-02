package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.rides.Member

/**
 * Chooses one of a few pictures. The same rider, ride or bike always gets the same one, on
 * Android and on iPhone.
 */
fun pictureNumber(id: String, count: Int): Int = id.uppercase().sumOf { it.code } % count

@DrawableRes
private val helmets = intArrayOf(
    R.drawable.helmet_0, R.drawable.helmet_1, R.drawable.helmet_2,
    R.drawable.helmet_3, R.drawable.helmet_4, R.drawable.helmet_5,
)

/** The picture of a rider without a photo. */
@Composable
fun Helmet(rider: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Image(
        painterResource(helmets[pictureNumber(rider, helmets.size)]),
        contentDescription = null,
        modifier.size(size).clip(CircleShape),
    )
}

/** The riders of a ride, overlapping. Only the first few, and then how many more. */
@Composable
fun HelmetStack(
    riders: List<Member>,
    size: Dp = 38.dp,
    most: Int = 4,
    /** At the end, such as "3/10". */
    count: String? = null,
) {
    val edge = if (Theme.isInCard) Theme.colours.card else Theme.box
    Row(
        Modifier.clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy((-11).dp),
    ) {
        riders.take(most).forEach {
            RiderPicture(it.userId, it.photoId, Modifier.border(2.dp, edge, CircleShape), size)
        }
        val last = count ?: (riders.size - most).takeIf { it > 0 }?.let { "+$it" }
        if (last != null) {
            Box(
                Modifier
                    .size(size)
                    .background(Color.White, CircleShape)
                    .border(2.dp, edge, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    last, color = LightColours.ink, maxLines = 1,
                    style = Type.tiny.copy(fontSize = if (last.length > 4) 10.sp else 12.sp),
                )
            }
        }
    }
}

@DrawableRes
private val roads = intArrayOf(
    R.drawable.ride_pine, R.drawable.ride_ghat, R.drawable.ride_coast, R.drawable.ride_tea,
    R.drawable.ride_fort, R.drawable.ride_bridge, R.drawable.ride_falls, R.drawable.ride_rider,
)

@DrawableRes
private val groups = intArrayOf(
    R.drawable.club_group, R.drawable.club_chai, R.drawable.club_camp, R.drawable.club_city,
)

@DrawableRes
private val bikes = intArrayOf(R.drawable.bike_0, R.drawable.bike_1, R.drawable.bike_2)

/** A photo for a ride. */
@DrawableRes
fun sceneryOf(id: String, hour: Int): Int =
    if (hour >= 19 || hour < 4) R.drawable.ride_night else roads[pictureNumber(id, roads.size)]

/** A photo for a club. */
@DrawableRes
fun clubSceneryOf(id: String): Int = groups[pictureNumber(id, groups.size)]

/** A bike on white. */
@DrawableRes
fun bikePictureOf(id: String): Int = bikes[pictureNumber(id, bikes.size)]

@Composable
fun Scenery(@DrawableRes picture: Int, modifier: Modifier = Modifier) {
    Image(painterResource(picture), null, modifier, contentScale = ContentScale.Crop)
}

/** Dark at the bottom, so that white words can be read on any photo. */
fun Modifier.shade(from: Float = 0.35f) = background(
    Brush.verticalGradient(
        from to Color.Transparent,
        from + (1f - from) * 0.55f to Color.Black.copy(alpha = 0.5f),
        1f to Color.Black.copy(alpha = 0.82f),
    ),
)

/** Something short with an icon, such as "88 km". */
class Fact(@param:DrawableRes val icon: Int, val text: String)

@Composable
fun Facts(facts: List<Fact>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        facts.forEach { fact ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Symbol(fact.icon, size = 18.dp)
                Text(fact.text, style = Type.chip, maxLines = 1)
            }
        }
    }
}

/** A photo with its name at the bottom, and something small at the top. */
@Composable
fun PhotoCard(
    @DrawableRes picture: Int,
    title: String,
    modifier: Modifier = Modifier,
    facts: List<Fact> = emptyList(),
    height: Dp = 210.dp,
    /** What covers the lower part, such as the tabs. */
    covered: Dp = 0.dp,
    top: @Composable RowScope.() -> Unit = {},
    /** Below the name. */
    more: @Composable ColumnScope.() -> Unit = {},
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(if (height > 300.dp) 38.dp else 30.dp)),
    ) {
        Scenery(picture, Modifier.fillMaxSize())
        OnDark {
            Box(Modifier.fillMaxSize().shade(if (height > 300.dp) 0.35f else 0.1f))
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                content = top,
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 19.dp + covered),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Shrinking(title, Type.photo, lines = 2)
                if (facts.isNotEmpty()) Facts(facts)
                more()
            }
        }
    }
}

/** A few numbers next to each other, each in its own box. */
@Composable
fun Stats(vararg items: Pair<String, String>) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        items.forEach { (label, value) ->
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .box(padding = 14.dp)
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Shrinking(value, Type.number)
                Text(
                    label, color = Theme.colours.dim, style = Type.small, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The same with an icon instead of a name. */
@Composable
fun Tiles(facts: List<Fact>) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) { facts.forEach { Tile(it.icon, it.text, Modifier.weight(1f)) } }
}

/** An icon with a word below it, in its own box. */
@Composable
fun Tile(
    @DrawableRes icon: Int, text: String, modifier: Modifier = Modifier,
    style: TextStyle = Type.chip.copy(fontWeight = Type.strong.fontWeight),
) {
    Column(
        modifier
            .fillMaxHeight()
            .box(padding = 8.dp)
            .padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Symbol(icon, size = 24.dp)
        Text(text, style = style, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** How much of something is done, from 0 to 1. */
@Composable
fun ProgressBar(value: Float, modifier: Modifier = Modifier) {
    val ink = LocalContentColor.current
    Box(
        modifier.fillMaxWidth().height(9.dp).background(ink.copy(alpha = 0.14f), CircleShape),
    ) {
        Box(
            Modifier
                .fillMaxWidth(value.coerceIn(0.04f, 1f))
                .fillMaxHeight()
                .background(ink, CircleShape),
        )
    }
}

/** Who found the places and roads. The free plan of Geoapify asks for this. */
@Composable
fun MapCredit(modifier: Modifier = Modifier) {
    Text(
        "Powered by Geoapify, © OpenStreetMap contributors",
        modifier,
        color = Theme.colours.dim,
        style = Type.small.copy(fontSize = 11.sp),
    )
}

/** The name of a screen, or of its main thing. */
@Composable
fun BigTitle(text: String, modifier: Modifier = Modifier, lines: Int = 2) =
    Shrinking(text, Type.big, modifier, lines)

/** Long words get smaller letters instead of being cut off. */
@Composable
fun Shrinking(text: String, style: TextStyle, modifier: Modifier = Modifier, lines: Int = 1) = Text(
    text, modifier, style = style.copy(lineHeight = 1.08.em), maxLines = lines,
    overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(
        minFontSize = style.fontSize * 0.6, maxFontSize = style.fontSize,
    ),
)
