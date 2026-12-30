package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R

/** The same rider always gets the same helmet, on Android and on iPhone. */
fun helmetNumber(id: String): Int = id.uppercase().sumOf { it.code } % 6

@DrawableRes
private val helmets = intArrayOf(
    R.drawable.helmet_0, R.drawable.helmet_1, R.drawable.helmet_2,
    R.drawable.helmet_3, R.drawable.helmet_4, R.drawable.helmet_5,
)

/** A rider's picture. */
@Composable
fun Helmet(rider: String, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Image(
        painterResource(helmets[helmetNumber(rider)]),
        contentDescription = null,
        modifier.size(size).clip(CircleShape),
    )
}

/** The riders of a ride, overlapping. Only the first few, and then how many more. */
@Composable
fun HelmetStack(riders: List<String>, size: Dp = 38.dp, most: Int = 4) {
    val page = Theme.colours.page
    Row(
        Modifier.clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy((-11).dp),
    ) {
        riders.take(most).forEach { Helmet(it, Modifier.border(2.dp, page, CircleShape), size) }
        val more = riders.size - most
        if (more > 0) {
            Box(
                Modifier
                    .size(size)
                    .background(page, CircleShape)
                    .border(1.dp, Theme.colours.border, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("+$more", style = Type.strong.copy(fontSize = 13.sp)) }
        }
    }
}

/** A painted picture for a ride or club. The same one always gets the same picture. */
@DrawableRes
fun sceneryOf(id: String, hour: Int): Int = when {
    hour >= 19 || hour < 4 -> R.drawable.ride_night
    hour < 7 -> R.drawable.ride_dawn
    else -> intArrayOf(
        R.drawable.ride_coast, R.drawable.ride_rain, R.drawable.ride_dawn,
    )[helmetNumber(id) % 3]
}

@Composable
fun Scenery(@DrawableRes picture: Int, modifier: Modifier = Modifier) {
    Image(painterResource(picture), null, modifier, contentScale = ContentScale.Crop)
}

/** A picture with white text at the bottom. */
@Composable
fun PictureCard(
    @DrawableRes picture: Int,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    /** Such as "Live now". */
    label: String? = null,
    height: Dp = 190.dp,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(26.dp))
            .semantics(mergeDescendants = true) {},
    ) {
        Scenery(picture, Modifier.fillMaxSize())
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                // Dark enough to read the text on any picture.
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xFF12081F).copy(alpha = 0.86f)),
                    ),
                )
                .padding(start = 16.dp, top = 60.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (label != null) Text(label, color = Color.White, style = Type.strong)
            Text(
                title,
                color = Color.White,
                style = Type.big.copy(
                    fontSize = 28.sp, lineHeight = 31.sp, letterSpacing = (-1.2).sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(detail, color = Color.White, style = Type.small)
        }
    }
}

/** A few numbers next to each other, each in its own box. */
@Composable
fun Stats(vararg items: Pair<String, String>) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { (label, value) ->
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .box(padding = 11.dp)
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    label, color = Theme.colours.dim, style = Type.small, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    value, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    // Such as "4 hr 15 min", which needs more space.
                    style = if (value.length > 8) Type.strong else Type.number,
                )
            }
        }
    }
}

/** How much of something is done, from 0 to 1. */
@Composable
fun ProgressBar(value: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(12.dp).background(Theme.colours.field, CircleShape)) {
        Box(
            Modifier
                .fillMaxWidth(value.coerceIn(0.04f, 1f))
                .fillMaxHeight()
                .background(Theme.colours.gradient, CircleShape),
        )
    }
}

/** Which of the three steps to plan a ride this is. */
@Composable
fun StepBar(step: Int) {
    Row(
        Modifier.fillMaxWidth().semantics { contentDescription = "Step $step of 3" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (number in 1..3) {
            val fill =
                if (number <= step) Theme.colours.gradient else SolidColor(Theme.colours.field)
            Box(Modifier.weight(1f).height(6.dp).background(fill, CircleShape))
        }
    }
}

/** Who found the places and roads. The free plan of Geoapify asks for this. */
@Composable
fun MapCredit() {
    Text(
        "Powered by Geoapify, © OpenStreetMap contributors",
        color = Theme.colours.dim,
        style = Type.small.copy(fontSize = 11.sp),
    )
}

/** Large text in the colours of the app. */
@Composable
fun BigTitle(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) {
    // Long names get smaller letters instead of many lines.
    val size = if (text.length > 14) 30.sp else Type.big.fontSize
    Text(
        text,
        modifier,
        style = Type.big.copy(
            brush = Theme.colours.title, fontSize = size, lineHeight = size * 1.12f,
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}
