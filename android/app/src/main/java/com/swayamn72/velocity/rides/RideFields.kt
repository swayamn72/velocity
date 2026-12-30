package com.swayamn72.velocity.rides

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.Counter
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asRideTime
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.Point
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// The questions about a ride. Planning one asks them in three steps, and editing shows them all
// on one page.

/** A place of the ride that the rider is choosing on the map. */
enum class Spot(val title: String) {
    Start("Where do you meet?"),
    Stop("Where do you stop?"),
    End("Where to?");

    /** Where the map opens: at the old place, or else at the one before it. */
    fun near(draft: RideDraft): Point? = when (this) {
        Start -> draft.start
        Stop -> draft.stops.lastOrNull() ?: draft.start
        End -> draft.end ?: draft.stops.lastOrNull() ?: draft.start
    }?.point

    fun put(place: Place, draft: RideDraft): RideDraft = when (this) {
        Start -> draft.copy(start = place)
        Stop -> draft.copy(stops = draft.stops + place)
        End -> draft.copy(end = place)
    }
}

/** Start, stops and destination. */
@Composable
fun WhereFields(
    draft: RideDraft, route: Route?, onChange: (RideDraft) -> Unit, onPick: (Spot) -> Unit,
) {
    var changing by remember { mutableStateOf<Int?>(null) }
    Ask(changing?.let { stopQuestion(draft, it, onChange) }) { changing = null }
    val end = draft.end
    val colours = Theme.colours
    Row(
        Modifier
            .testTag("destination")
            .press { onPick(Spot.End) }
            .fillMaxWidth()
            .background(colours.field, RoundedCornerShape(24.dp))
            .heightIn(min = 58.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(R.drawable.ic_search)
        Text(
            end?.name ?: Spot.End.title,
            color = if (end == null) colours.dim else colours.ink,
            style = Type.strong,
        )
    }
    ItemRow(
        R.drawable.ic_map_pin,
        draft.start?.let { "From ${it.name}" } ?: Spot.Start.title,
        Modifier.testTag("start").press { onPick(Spot.Start) }.box(),
        route?.length,
    ) { Symbol(R.drawable.ic_pencil, size = 18.dp, tint = colours.dim) }
    draft.stops.forEachIndexed { index, stop ->
        ItemRow(
            R.drawable.ic_coffee, stop.name, Modifier.press { changing = index }.box(),
            route?.after(index)?.let { "After $it" },
        ) { Symbol(R.drawable.ic_ellipsis, size = 20.dp) }
    }
    if (end != null && draft.stops.size < RideDraft.MAX_STOPS) {
        ItemRow(
            R.drawable.ic_plus, "Add a stop", Modifier.press { onPick(Spot.Stop) }.box(),
            if (draft.stops.isEmpty()) "Such as chai or fuel" else null,
        )
    }
}

/** Such as "88 km, about 2 hr 30 min". */
private val Route.length: String
    get() = "${meters.roundToInt().asDistance()}, about " +
        Duration.ofSeconds(seconds.toLong()).asRideTime()

/** How far it is from the start to a stop. */
private fun Route.after(stop: Int): String? =
    if (stop >= legs.size) null
    else legs.take(stop + 1).sumOf { it.meters }.roundToInt().asDistance()

private fun stopQuestion(draft: RideDraft, index: Int, onChange: (RideDraft) -> Unit): Question {
    val stops = draft.stops
    fun swap(other: Int) {
        val new = stops.toMutableList()
        new[index] = stops[other]
        new[other] = stops[index]
        onChange(draft.copy(stops = new))
    }
    return Question(
        stops[index].name,
        choices = buildList {
            if (index > 0) {
                add(Question.Choice("Move up", R.drawable.ic_chevron_up) { swap(index - 1) })
            }
            if (index < stops.lastIndex) {
                add(Question.Choice("Move down", R.drawable.ic_chevron_down) { swap(index + 1) })
            }
            add(
                Question.Choice("Remove this stop", R.drawable.ic_trash_2) {
                    onChange(draft.copy(stops = stops.filterIndexed { at, _ -> at != index }))
                },
            )
        },
    )
}

/** The day and the time. */
@Composable
fun WhenFields(draft: RideDraft, route: Route?, onChange: (RideDraft) -> Unit) {
    val day = draft.startsAt.atZone(ZoneId.systemDefault()).toLocalDate()
    Text(
        draft.startsAt.format("EEEEdMMMM"), Modifier.fillMaxWidth(), style = Type.strong,
        textAlign = TextAlign.Center,
    )
    DayStrip(day) { onChange(draft.on(it)) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(R.drawable.ic_minus, "Earlier", { onChange(draft.later(-15)) }, size = 52.dp)
        Text(
            draft.startsAt.asTime(), Modifier.weight(1f),
            style = Type.big.copy(fontSize = 40.sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        RoundButton(R.drawable.ic_plus, "Later", { onChange(draft.later(15)) }, size = 52.dp)
    }
    val end = draft.end
    if (route != null && end != null) {
        val arrival = draft.startsAt.plusSeconds(route.seconds.toLong()).asTime()
        Note(
            "You'd reach ${end.area ?: end.name} around $arrival, plus your breaks.",
            Modifier.fillMaxWidth(), TextAlign.Center,
        )
    }
}

/** The next year, day by day. */
@Composable
private fun DayStrip(day: LocalDate, onPick: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val chosen = ChronoUnit.DAYS.between(today, day).toInt().coerceAtLeast(0)
    val list = rememberLazyListState((chosen - 2).coerceAtLeast(0))
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(364) { offset ->
            val date = today.plusDays(offset.toLong())
            val isOn = offset == chosen
            val colours = Theme.colours
            CompositionLocalProvider(
                LocalContentColor provides if (isOn) colours.onGradient else colours.ink,
            ) {
                Column(
                    Modifier
                        .press(role = Role.RadioButton) { onPick(date) }
                        .semantics(mergeDescendants = true) { selected = isOn }
                        .background(
                            if (isOn) colours.gradient else SolidColor(colours.box),
                            RoundedCornerShape(18.dp),
                        )
                        .width(54.dp)
                        .height(70.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(date.format("EEE"), style = Type.small, maxLines = 1)
                    Text("${date.dayOfMonth}", style = Type.number)
                }
            }
        }
    }
}

/** Who may join, how many, and how the group rides. */
@Composable
fun WhoFields(
    draft: RideDraft,
    /** Riders who are already in can't be too many. */
    fewest: Int = 2,
    onChange: (RideDraft) -> Unit,
) {
    Named(if (draft.clubId == null) "Who can find it" else "Who can find it, besides your club") {
        ChipPicker(draft.visibility, Visibility.entries, { it.label }) {
            onChange(draft.copy(visibility = it))
        }
    }
    Named("Pace") {
        ChipPicker(draft.pace, Pace.entries, { it.title }) { onChange(draft.copy(pace = it)) }
    }
    Counter("Up to ${draft.maxRiders} riders", draft.maxRiders, maxOf(2, fewest)..50) {
        onChange(draft.copy(maxRiders = it))
    }
}

/** What most rides don't need. */
@Composable
fun ExtraFields(
    session: Session,
    draft: RideDraft,
    isNew: Boolean,
    onChange: (RideDraft) -> Unit,
    onAsk: () -> Unit,
) {
    Named("Name of the ride") {
        Field(draft.title, { onChange(draft.copy(title = it)) }, draft.suggestedTitle, limit = 80)
    }
    Named("Good for") {
        ChipPicker(draft.experience, Experience.entries, { it.label }) {
            onChange(draft.copy(experience = it))
        }
    }
    Named("Bikes") {
        // Another version of the app may have saved another size.
        val sizes = (EngineSize.choices + draft.minEngineCc).distinct().sorted()
        ChipPicker(draft.minEngineCc, sizes, EngineSize::label) {
            onChange(draft.copy(minEngineCc = it))
        }
    }
    if (isNew) {
        Named("Your bike") {
            BikePicker(session, draft.bikeId) { onChange(draft.copy(bikeId = it)) }
        }
    }
    OpenRow(R.drawable.ic_message_circle, "What you ask riders", draft.joinForm.label, onAsk)
}

/** Lets the rider say which of their bikes they'll ride. */
@Composable
fun BikePicker(
    session: Session, selected: String?, empty: String = "Not decided", onPick: (String?) -> Unit,
) {
    val bikes = session.profile?.bikes.orEmpty()
    ChipPicker(
        selected, listOf(null) + bikes.map { it.id },
        { id -> bikes.find { it.id == id }?.let { "${it.make} ${it.model}" } ?: empty }, onPick,
    )
}
