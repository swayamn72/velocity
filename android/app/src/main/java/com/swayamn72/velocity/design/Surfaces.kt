package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R

/** The large card that every screen has. What scrolls inside it stays inside. */
@Composable
fun Modifier.cardSurface(fill: Brush = Theme.colours.card, radius: Dp = 40.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .shadow(14.dp, shape)
        .clip(shape)
        .background(fill)
        .border(1.dp, Theme.colours.line, shape)
}

private val boxShape = RoundedCornerShape(22.dp)

/** A box inside a card. */
@Composable
fun Modifier.box(padding: Dp = 14.dp): Modifier = this
    .fillMaxWidth()
    .background(Theme.colours.box, boxShape)
    .padding(horizontal = padding + 2.dp, vertical = padding)

private val floatShape = RoundedCornerShape(26.dp)

/** Something small that floats on the map. */
@Composable
fun Modifier.floating(): Modifier = this
    .shadow(8.dp, floatShape)
    .background(Theme.colours.page, floatShape)
    .background(Theme.colours.glass, floatShape)
    .border(1.dp, Theme.colours.line, floatShape)
    .padding(horizontal = 16.dp, vertical = 12.dp)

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
        Modifier.fillMaxWidth().padding(top = 8.dp).semantics { heading() },
        style = Type.strong,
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
        Symbol(icon, size = 34.dp, tint = Theme.colours.accent)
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
