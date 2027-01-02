package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.swayamn72.velocity.crew.save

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
                Leave.Back -> RoundButton(R.drawable.ic_arrow_left, "Back", onLeave)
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

/** The name of a tab in large letters, with a button at the end. */
@Composable
fun BigHeader(title: String, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp).heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BigTitle(title, Modifier.weight(1f).semantics { heading() }, lines = 1)
        actions()
    }
}

/**
 * A page without a map. Its content scrolls below the header, and the footer, such as a Save
 * button, stays.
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
) {
    Column(Modifier.fillMaxSize().background(Theme.colours.page).statusBarsPadding()) {
        Box(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 12.dp)) {
            PageHeader(title, onLeave, leave, actions)
        }
        Refreshing(isRefreshing, onRefresh, Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                list,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
        Footer(footer)
    }
}

/** A page that opened on top of another one, with its name in large letters. */
@Composable
fun BigPage(
    title: String,
    onClose: () -> Unit,
    list: LazyListState = rememberLazyListState(),
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Theme.colours.page).statusBarsPadding()) {
        LazyColumn(
            Modifier.weight(1f),
            list,
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "title") {
                BigHeader(title) { RoundButton(R.drawable.ic_x, "Close", onClose) }
            }
            content()
        }
        Footer(footer)
    }
}

/** The buttons that stay at the bottom. */
@Composable
private fun Footer(content: (@Composable ColumnScope.() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = if (content == null) 0.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content?.invoke(this) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Refreshing(
    isRefreshing: Boolean, onRefresh: (() -> Unit)?, modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (onRefresh == null) Box(modifier) { content() }
    else PullToRefreshBox(isRefreshing, onRefresh, modifier) { content() }
}

/** The first page of a tab. Its content goes on behind the tabs. */
@Composable
fun TabPage(
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(Theme.colours.page)) {
        Refreshing(isRefreshing, onRefresh) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, bottom + TabBarSpace),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
        // What scrolls behind the tabs fades away, so that it doesn't look cut off.
        val page = Theme.colours.page
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottom + TabBarSpace)
                .background(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page))),
        )
        TabBar(Modifier.align(Alignment.BottomCenter))
    }
}

private val PhotoHeight = 400.dp

/** A page that starts with a large photo. Only the buttons at the top and bottom stay. */
@Composable
fun PhotoPage(
    /** Empty while it is loading. */
    @DrawableRes picture: Int?,
    title: String,
    onBack: () -> Unit,
    /** Small words above the name, such as when it starts. */
    tags: List<String> = emptyList(),
    detail: String? = null,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState()
    // The rows of the page are then below the buttons at the top, so a band hides them.
    val buttons = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 70.dp
    val photoPart = with(LocalDensity.current) { (PhotoHeight - buttons).toPx() }
    val isPastPhoto by remember(photoPart) {
        derivedStateOf {
            list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > photoPart
        }
    }
    val band by animateFloatAsState(if (isPastPhoto) 1f else 0f, label = "band")
    val page = Theme.colours.page
    Box(Modifier.fillMaxSize().background(page)) {
        Column(Modifier.fillMaxSize()) {
            Refreshing(isRefreshing, onRefresh, Modifier.weight(1f)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = list,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "photo") { PhotoHeader(picture, title, tags, detail) }
                    content()
                }
            }
            Footer(footer)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0.8f to page.copy(alpha = band), 1f to page.copy(alpha = 0f),
                    ),
                )
                .statusBarsPadding()
                .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RoundButton(R.drawable.ic_arrow_left, "Back", onBack, floats = true)
            actions()
        }
    }
}

@Composable
private fun PhotoHeader(
    @DrawableRes picture: Int?, title: String, tags: List<String>, detail: String?,
) {
    Box(
        Modifier
            .wide()
            .height(PhotoHeight)
            .clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp))
            .background(Theme.colours.bar),
    ) {
        if (picture != null) Scenery(picture, Modifier.fillMaxSize())
        // The time and the battery of the phone are in the colour of the page's text.
        Box(
            Modifier.fillMaxWidth().height(96.dp).background(
                Brush.verticalGradient(
                    listOf(Theme.colours.page.copy(alpha = 0.55f), Color.Transparent),
                ),
            ),
        )
        Box(Modifier.fillMaxSize().shade(0.4f))
        OnDark {
            Column(
                Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { Tag(it, isWhite = true) }
                }
                BigTitle(title, Modifier.semantics { heading() })
                if (detail != null) Text(detail, style = Type.chip)
            }
        }
    }
}

/** How much of the map is behind other things. What it shows stays between them. */
data class Covered(val top: Dp, val bottom: Dp, val left: Dp = 0.dp)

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
    /** A round button just above the card. The one that says who made the map moves next to it. */
    leftButton: (@Composable () -> Unit)? = null,
    /** The same on the right. */
    buttons: @Composable RowScope.() -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    /** The first page of a tab has the tabs below its card. */
    hasTabs: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    var topHeight by remember { mutableStateOf(0.dp) }
    var cardHeight by remember { mutableStateOf(0.dp) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Theme.colours.page)) {
        val space = maxHeight
        map(Covered(maxOf(topHeight, 60.dp), cardHeight, if (leftButton == null) 0.dp else 62.dp))
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { topHeight = with(density) { it.height.toDp() } }
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 8.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = top,
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                leftButton?.invoke()
                Spacer(Modifier.weight(1f))
                buttons()
            }
            Column(
                Modifier
                    .onSizeChanged { cardHeight = with(density) { it.height.toDp() } }
                    .heightIn(max = (space - topHeight - freeMap).coerceAtLeast(220.dp))
                    .imePadding()
                    .then(
                        if (hasTabs) Modifier.navigationBarsPadding().padding(bottom = 86.dp)
                        else Modifier,
                    )
                    .padding(10.dp)
                    .cardSurface(),
            ) {
                InCard {
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = content,
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(if (hasTabs) Modifier else Modifier.navigationBarsPadding())
                            .padding(
                                start = 14.dp, end = 14.dp,
                                bottom = if (footer == null) 4.dp else 14.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) { footer?.invoke(this) }
                }
            }
        }
        if (hasTabs) TabBar(Modifier.align(Alignment.BottomCenter))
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

/** Makes something in a page as wide as the screen. */
fun Modifier.wide() = layout { measurable, limits ->
    val width = limits.maxWidth + 32.dp.roundToPx()
    val placeable = measurable.measure(limits.copy(minWidth = width, maxWidth = width))
    layout(limits.maxWidth, placeable.height) {
        placeable.place((limits.maxWidth - width) / 2, 0)
    }
}
