package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R

/** A soft shadow for what floats over the map or over the page. */
fun Modifier.lifted(shape: Shape, colour: Color = Color.Black): Modifier = dropShadow(
    shape,
    Shadow(radius = 18.dp, color = colour.copy(alpha = 0.2f), offset = DpOffset(0.dp, 6.dp)),
)

/** A large card over the map or over another page. What scrolls inside it stays inside. */
@Composable
fun Modifier.cardSurface(radius: Dp = 38.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .lifted(shape)
        .clip(shape)
        .background(Theme.colours.card)
        .border(1.dp, Theme.colours.line, shape)
}

/**
 * For the one thing on a page that matters most, such as the next turn. It is dark in both
 * modes, so its content is always light.
 */
@Composable
fun DarkCard(
    modifier: Modifier = Modifier,
    radius: Dp = 36.dp,
    padding: Dp = 22.dp,
    space: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    val fill = Theme.colours.bar
    val line = DarkColours.line
    OnDark {
        Column(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(fill)
                .border(1.dp, line, shape)
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(space),
            content = content,
        )
    }
}

/** A card on the page, or a box inside a card. */
@Composable
fun Modifier.box(padding: Dp = 16.dp): Modifier = this
    .fillMaxWidth()
    .background(Theme.box, RoundedCornerShape(if (Theme.isInCard) 22.dp else 26.dp))
    .padding(horizontal = padding + 2.dp, vertical = padding)

/** A card on the page with more than one line in it, such as words with buttons below. */
@Composable
fun Boxed(
    modifier: Modifier = Modifier, space: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit,
) = Column(modifier.box(), verticalArrangement = Arrangement.spacedBy(space)) {
    InCard { content() }
}

private val floatShape = RoundedCornerShape(26.dp)

/** Something small that floats on the map. */
@Composable
fun Modifier.floating(): Modifier = this
    .lifted(floatShape)
    .background(Theme.colours.card, floatShape)
    .border(1.dp, Theme.colours.line, floatShape)
    .padding(horizontal = 18.dp, vertical = 13.dp)

/** A thin line between two rows of the same card. */
@Composable
fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Theme.colours.line))

/** An icon or a picture, a name with a line below it, and something at the end. */
@Composable
fun ItemRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    start: @Composable () -> Unit = {},
    end: @Composable () -> Unit = {},
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        start()
        // A row that can be tapped is read as one thing, together with its name and detail.
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = Type.strong)
            if (detail != null) Note(detail)
        }
        end()
    }
}

/** The same with one of our icons at the start. */
@Composable
fun ItemRow(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    end: @Composable () -> Unit = {},
) = ItemRow(title, modifier, detail, { Symbol(icon) }, end)

/** A box that opens another page. */
@Composable
fun OpenRow(
    @DrawableRes icon: Int,
    title: String,
    detail: String? = null,
    onClick: () -> Unit,
) = ItemRow(icon, title, Modifier.press(onClick = onClick).box(), detail) { Forward() }

/** The arrow at the end of a row that opens something. */
@Composable
fun Forward() = Symbol(R.drawable.ic_chevron_right, size = 18.dp, tint = Theme.colours.dim)

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp).semantics { heading() },
        style = Type.number.copy(fontSize = Type.button.fontSize * 1.1f),
    )
}

/** Small and less important. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(text, modifier, color = Theme.colours.dim, style = Type.small, textAlign = align)
}

/** Shown where there is nothing yet, with what the rider can do about it. */
@Composable
fun Nothing(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    actions: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(72.dp).background(Theme.box, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Symbol(icon, size = 30.dp) }
        Text(title, style = Type.heading, textAlign = TextAlign.Center)
        Note(text, align = TextAlign.Center)
        actions()
    }
}

/** While something is loading. */
@Composable
fun Waiting() {
    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), Alignment.Center) {
        CircularProgressIndicator(Modifier.size(38.dp))
    }
}
