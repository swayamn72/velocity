package com.swayamn72.velocity.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R

/** The background behind the cards of pages without a map. */
@Composable
fun Modifier.backdrop(): Modifier {
    val colours = Theme.colours
    return drawWithCache {
        val strength = if (colours.isDark) 0.4f else 0.55f
        fun glow(colour: Color, x: Float) = Brush.radialGradient(
            listOf(colour, colour.copy(alpha = 0f)),
            center = Offset(size.width * x, 0f),
            radius = 320.dp.toPx(),
        )
        val left = glow(Color(0xFF7B4DFF).copy(alpha = strength * 0.8f), 0.1f)
        val right = glow(Color(0xFFF29BE0).copy(alpha = strength), 0.95f)
        onDrawBehind {
            drawRect(colours.page)
            drawRect(left)
            drawRect(right)
        }
    }
}

/** How the rider leaves a page. */
enum class Leave {
    /** Back to the page it was opened from. */
    Back,

    /** It opened on top of another page. */
    Close,
}

/** The first line of a page: the way back, its name, and buttons. */
@Composable
fun PageHeader(
    title: String,
    onLeave: (() -> Unit)? = null,
    leave: Leave = Leave.Back,
    actions: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onLeave != null) {
            when (leave) {
                Leave.Back -> RoundButton(R.drawable.ic_chevron_left, "Back", onLeave)
                Leave.Close -> RoundButton(R.drawable.ic_x, "Close", onLeave)
            }
        }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = Type.heading,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/**
 * A page without a map: one large card with a header. Its content scrolls, and the footer, such
 * as a Save button, stays.
 */
@Composable
fun Page(
    title: String,
    onLeave: (() -> Unit)?,
    leave: Leave = Leave.Back,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    /** Keeps the place in the list while another page is shown. */
    list: LazyListState = rememberLazyListState(),
    actions: @Composable () -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) = FullCard(
    header = {
        Box(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 12.dp)) {
            PageHeader(title, onLeave, leave, actions)
        }
    },
    isRefreshing, onRefresh, list, footer, content,
)

/** The card of a page without a map. The first page of a tab uses it directly. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullCard(
    header: @Composable ColumnScope.() -> Unit,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    list: LazyListState = rememberLazyListState(),
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .backdrop()
            .statusBarsPadding()
            .padding(8.dp)
            .cardSurface(),
    ) {
        header()
        val rows = @Composable {
            LazyColumn(
                Modifier.fillMaxSize(),
                list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
        if (onRefresh == null) {
            Box(Modifier.weight(1f)) { rows() }
        } else {
            PullToRefreshBox(isRefreshing, onRefresh, Modifier.weight(1f)) { rows() }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = if (footer == null) 0.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { footer?.invoke(this) }
    }
}

/** How much of the map is behind other things. What it shows stays between them. */
data class Covered(val top: Dp = 0.dp, val bottom: Dp = 0.dp)

/**
 * A page with the map: something small at the top, and one card at the bottom. The map keeps
 * what it shows between them.
 */
@Composable
fun MapPage(
    map: @Composable (Covered) -> Unit,
    /** This much of the map stays free, however long the card is. */
    freeMap: Dp = 200.dp,
    top: @Composable ColumnScope.() -> Unit = {},
    /** Round buttons just above the card, on the right. */
    buttons: @Composable ColumnScope.() -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    var topHeight by remember { mutableStateOf(0.dp) }
    var cardHeight by remember { mutableStateOf(0.dp) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Theme.colours.page)) {
        val space = maxHeight
        map(Covered(maxOf(topHeight, 60.dp), cardHeight))
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { topHeight = with(density) { it.height.toDp() } }
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = top,
            )
            Spacer(Modifier.weight(1f))
            Column(
                Modifier.align(Alignment.End).padding(end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End,
                content = buttons,
            )
            Column(
                Modifier
                    .onSizeChanged { cardHeight = with(density) { it.height.toDp() } }
                    .heightIn(max = (space - topHeight - freeMap).coerceAtLeast(220.dp))
                    .imePadding()
                    .padding(10.dp)
                    .cardSurface(),
            ) {
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                    content = content,
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 14.dp, end = 14.dp, bottom = if (footer == null) 4.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { footer?.invoke(this) }
            }
        }
    }
}

/** A page with fields and a button that saves them. It closes when that worked. */
@Composable
fun FormPage(
    title: String,
    onClose: () -> Unit,
    canSave: Boolean,
    save: suspend () -> Unit,
    saveLabel: String = "Save",
    fields: @Composable ColumnScope.() -> Unit,
) = Page(
    title, onClose, Leave.Close,
    footer = {
        AsyncGoButton(saveLabel, enabled = canSave) {
            save()
            onClose()
        }
    },
) { item { FieldColumn(fields) } }

/** Makes something in a page as wide as its card. */
fun Modifier.wide() = layout { measurable, limits ->
    val width = limits.maxWidth + 32.dp.roundToPx()
    val placeable = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
    layout(limits.maxWidth, placeable.height) {
        placeable.place((limits.maxWidth - width) / 2, 0)
    }
}
