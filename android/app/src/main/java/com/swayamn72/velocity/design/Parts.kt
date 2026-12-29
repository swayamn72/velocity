package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.riderMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Screens

/** The frame of a screen: glowing background, title, and a list that can be pulled down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlowScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    /** Keeps the place in the list while another page is shown. */
    list: LazyListState = rememberLazyListState(),
    actions: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Scaffold(
        modifier.fillMaxSize().glow(),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title,
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_left), "Back") }
                    }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { space ->
        val rows = @Composable {
            LazyColumn(
                Modifier.fillMaxSize().imePadding(),
                list,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
        if (onRefresh == null) {
            Box(Modifier.padding(space)) { rows() }
        } else {
            PullToRefreshBox(isRefreshing, onRefresh, Modifier.padding(space)) { rows() }
        }
    }
}

fun LazyListScope.sectionTitle(title: String) = item(key = "title $title") {
    Text(
        title,
        Modifier.padding(start = 6.dp, top = 10.dp).semantics { heading() },
        color = Theme.colours.quietText,
        style = MaterialTheme.typography.titleSmall,
    )
}

/** One glass card with rows and thin lines between them. */
@Composable
fun GlassRows(vararg rows: (@Composable () -> Unit)?) {
    Column(Modifier.glassCard(padding = 0.dp)) {
        rows.filterNotNull().forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 52.dp),
                contentAlignment = Alignment.CenterStart,
            ) { row() }
        }
    }
}

@Composable
fun Modifier.glassCard(padding: Dp = 18.dp): Modifier = this
    .fillMaxWidth()
    .clip(cardShape)
    .background(Theme.colours.glass)
    .border(1.dp, Theme.colours.line, cardShape)
    .padding(padding)

val cardShape = RoundedCornerShape(26.dp)

@Composable
fun GradientCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Theme.colours.gradient, cardShape).padding(20.dp),
        content = content,
    )
}

@Composable
fun LoadingRow() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** Small grey text that explains the card above it. */
@Composable
fun Footnote(text: String) = QuietText(text, Modifier.padding(horizontal = 6.dp))

// Buttons

enum class PillKind { Gradient, Solid, Glass, Help }

/** The round buttons of the app. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: PillKind = PillKind.Gradient,
    enabled: Boolean = true,
    isWorking: Boolean = false,
) {
    val colours = Theme.colours
    val (fill, ink) = when (kind) {
        PillKind.Gradient -> colours.gradient to colours.onGradient
        PillKind.Solid -> SolidColor(colours.solid) to colours.onSolid
        PillKind.Glass -> SolidColor(colours.glass) to colours.text
        PillKind.Help -> SolidColor(colours.help) to Color.White
    }
    Box(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled && !isWorking, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            Modifier.alpha(if (isWorking) 0f else 1f),
            color = ink,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (isWorking) CircularProgressIndicator(Modifier.size(24.dp), color = ink)
    }
}

/** A button for something that takes a moment. */
@Composable
fun AsyncPillButton(
    text: String,
    modifier: Modifier = Modifier,
    kind: PillKind = PillKind.Gradient,
    enabled: Boolean = true,
    action: suspend () -> Unit,
) {
    val work = rememberAsync(action)
    PillButton(text, work.start, modifier, kind, enabled, work.isWorking)
}

class AsyncAction(val isWorking: Boolean, val start: () -> Unit)

/** Runs something slow after a tap. It can't be started twice, and shows errors. */
@Composable
fun rememberAsync(action: suspend () -> Unit): AsyncAction {
    val scope = rememberCoroutineScope()
    val newest by rememberUpdatedState(action)
    var isWorking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    ErrorDialog(error) { error = null }
    return AsyncAction(isWorking) {
        if (!isWorking) {
            isWorking = true
            scope.launch {
                try {
                    newest()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (problem: Exception) {
                    error = problem
                } finally {
                    isWorking = false
                }
            }
        }
    }
}

/** Shows an error in a small window. */
@Composable
fun ErrorDialog(error: Throwable?, onDismiss: () -> Unit) {
    if (error == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
        title = { Text("That didn't work") },
        text = { Text(error.riderMessage) },
    )
}

// Pictures

/** The same rider always gets the same helmet, on Android and on iPhone. */
fun helmetNumber(id: String): Int = id.uppercase().sumOf { it.code } % 6

@DrawableRes
private val helmets = intArrayOf(
    R.drawable.helmet_0, R.drawable.helmet_1, R.drawable.helmet_2,
    R.drawable.helmet_3, R.drawable.helmet_4, R.drawable.helmet_5,
)

@Composable
fun Helmet(rider: String, size: Dp = 44.dp) {
    Image(
        painterResource(helmets[helmetNumber(rider)]),
        contentDescription = null,
        Modifier.size(size).clip(CircleShape),
    )
}

/** A painted picture for a ride. The same one always gets the same picture. */
@Composable
fun Scenery(id: String, hour: Int, modifier: Modifier = Modifier) {
    val picture = when {
        hour >= 19 || hour < 4 -> R.drawable.ride_night
        hour < 7 -> R.drawable.ride_dawn
        else -> intArrayOf(
            R.drawable.ride_coast, R.drawable.ride_rain, R.drawable.ride_dawn,
        )[helmetNumber(id) % 3]
    }
    Image(painterResource(picture), null, modifier, contentScale = ContentScale.Crop)
}

@Composable
fun IconTile(@DrawableRes icon: Int) {
    val accent = Theme.colours.accent
    Box(
        Modifier.size(40.dp).background(accent.copy(alpha = 0.18f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(22.dp), tint = accent) }
}

// Texts

private val dotted = FontFamily(Font(R.font.doto_black))

/** The dotted label on a bright card, like an old trip meter. */
@Composable
fun DottedLabel(text: String) {
    Text(text.uppercase(), fontFamily = dotted, fontSize = 20.sp, color = Theme.colours.onGradient)
}

/** A few numbers next to each other. */
@Composable
fun Stats(vararg items: Pair<String, String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items.forEach { (label, value) ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(
                    label,
                    color = Theme.colours.quietText,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
        }
    }
}

@Composable
fun QuietText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        color = Theme.colours.quietText,
        style = MaterialTheme.typography.bodyMedium,
    )
}
