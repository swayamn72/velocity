package com.swayamn72.velocity.rides

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.BottomCard
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.Covered
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.InCard
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Line
import com.swayamn72.velocity.design.MapCredit
import com.swayamn72.velocity.design.MoreOrLess
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.Shrinking
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.lifted
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.Point
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// The questions about a ride, for planning one and for changing it.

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

/** Where it goes, on which day, at what time and with how many riders. */
@Composable
fun MainFields(
    draft: RideDraft,
    route: Route?,
    /** Why the map shows no road. */
    problem: String?,
    /** Riders who are already in can't be too many. */
    fewest: Int = 2,
    onChange: (RideDraft) -> Unit,
    onPick: (Spot) -> Unit,
) {
    RoadPicker(draft, route, onPick)
    problem?.let { Note(it, Modifier.padding(horizontal = 6.dp)) }
    DayStrip(draft.startsAt.atZone(ZoneId.systemDefault()).toLocalDate()) { onChange(draft.on(it)) }
    Row(
        Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LeaveAt(draft, Modifier.weight(1f).fillMaxHeight(), onChange)
        Column(
            Modifier.weight(1f).fillMaxHeight().box(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Note("Riders")
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${draft.maxRiders}", Modifier.weight(1f),
                    style = Type.photo.copy(fontSize = 28.sp), maxLines = 1,
                )
                InCard {
                    MoreOrLess("riders", draft.maxRiders, maxOf(2, fewest)..50) {
                        onChange(draft.copy(maxRiders = it))
                    }
                }
            }
        }
    }
    if (draft.end != null) Stops(draft, route, onChange) { onPick(Spot.Stop) }
    val end = draft.end
    if (route != null && end != null) {
        val arrival = draft.startsAt.plusSeconds(route.seconds.toLong()).asTime()
        Note(
            "You'd reach ${end.area ?: end.name} around $arrival, plus your breaks.",
            Modifier.padding(horizontal = 6.dp),
        )
    }
}

/** The road on the map, with both ends of it on a card. */
@Composable
private fun RoadPicker(draft: RideDraft, route: Route?, onPick: (Spot) -> Unit) {
    val line = route?.points.orEmpty()
    val ends = listOfNotNull(draft.start, draft.end).map { it.point }
    val focus = when {
        line.isNotEmpty() -> MapFocus.Places(line)
        draft.route.isNotEmpty() -> MapFocus.Places(draft.route)
        ends.isNotEmpty() -> MapFocus.Spot(ends[0], 11.0)
        else -> MapFocus.Country
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(318.dp)
            .clip(RoundedCornerShape(36.dp))
            .border(1.dp, Theme.colours.line, RoundedCornerShape(36.dp)),
    ) {
        VelocityMap(focus, Covered(64.dp, 100.dp), markers = draft.markers(), line = line)
        // Over the map, so that the page still scrolls where the map is.
        Box(Modifier.fillMaxSize().press(name = "Choose on the map") { onPick(Spot.End) })
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(10.dp)
                .lifted(RoundedCornerShape(28.dp))
                .fillMaxWidth()
                .background(Theme.colours.card, RoundedCornerShape(28.dp))
                .padding(horizontal = 18.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            End("From", draft.start, "Where from?", Modifier.weight(1f).testTag("start")) {
                onPick(Spot.Start)
            }
            Symbol(R.drawable.ic_arrow_right, size = 20.dp)
            End("To", draft.end, Spot.End.title, Modifier.weight(1f).testTag("destination")) {
                onPick(Spot.End)
            }
            if (route != null) {
                Text(
                    route.meters.roundToInt().asDistance(),
                    Modifier
                        .background(Theme.colours.main, CircleShape)
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    color = Theme.colours.onMain, style = Type.chip, maxLines = 1,
                )
            }
        }
    }
    if (route != null) MapCredit(Modifier.padding(start = 6.dp))
}

@Composable
private fun End(
    name: String, place: Place?, question: String, modifier: Modifier, onClick: () -> Unit,
) {
    Column(
        modifier.press(onClick = onClick).heightIn(min = 48.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Note(name)
        Text(
            place?.name ?: question, style = Type.strong, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun RideDraft.markers() = buildList {
    stops.forEachIndexed { index, stop -> add(stopMarker(index, stop)) }
    start?.let { add(placeMarker("start-place", "Start", R.drawable.ic_map_pin, it)) }
    end?.let { add(placeMarker("end", "Destination", R.drawable.ic_flag, it, 1)) }
}

@Composable
private fun Stops(
    draft: RideDraft, route: Route?, onChange: (RideDraft) -> Unit, onAdd: () -> Unit,
) {
    var changing by remember { mutableStateOf<Int?>(null) }
    Ask(changing?.let { stopQuestion(draft, it, onChange) }) { changing = null }
    Column(Modifier.box(padding = 4.dp)) {
        draft.stops.forEachIndexed { index, stop ->
            ItemRow(
                R.drawable.ic_coffee, stop.name,
                Modifier
                    .press { changing = index }
                    .heightIn(min = 58.dp)
                    .padding(horizontal = 12.dp),
                route?.after(index)?.let { "After $it" },
            ) { Symbol(R.drawable.ic_ellipsis, size = 20.dp, tint = Theme.colours.dim) }
            Line()
        }
        if (draft.stops.size < RideDraft.MAX_STOPS) {
            ItemRow(
                R.drawable.ic_plus, "Add a stop",
                Modifier.press(onClick = onAdd).heightIn(min = 58.dp).padding(horizontal = 12.dp),
            ) { if (draft.stops.isEmpty()) Note("Such as chai or fuel") }
        }
    }
}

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

/** The time, in the strongest box of the page. Tapping it opens a clock. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeaveAt(draft: RideDraft, modifier: Modifier, onChange: (RideDraft) -> Unit) {
    val colours = Theme.colours
    var isChoosing by remember { mutableStateOf(false) }
    if (isChoosing) {
        val old = draft.startsAt.atZone(ZoneId.systemDefault())
        val clock = rememberTimePickerState(
            old.hour, old.minute, DateFormat.is24HourFormat(LocalContext.current),
        )
        BottomCard({ isChoosing = false }) {
            Text("When do you leave?", style = Type.heading)
            TimePicker(
                clock, Modifier.padding(top = 8.dp),
                TimePickerDefaults.colors(
                    clockDialColor = colours.soft,
                    timeSelectorContainerColor = colours.soft,
                    periodSelectorContainerColor = colours.soft,
                ),
            )
            GoButton("Done", {
                onChange(draft.at(LocalTime.of(clock.hour, clock.minute)))
                isChoosing = false
            })
        }
    }
    CompositionLocalProvider(LocalContentColor provides colours.onMain) {
        Column(
            modifier
                .testTag("time")
                .press { isChoosing = true }
                .background(colours.main, RoundedCornerShape(26.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Leave at", Modifier.alpha(0.75f), style = Type.small)
            Shrinking(
                draft.startsAt.asTime(), Type.photo, Modifier.padding(bottom = 5.dp),
            )
        }
    }
}

/** The next year, day by day. */
@Composable
private fun DayStrip(day: LocalDate, onPick: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val chosen = ChronoUnit.DAYS.between(today, day).toInt().coerceAtLeast(0)
    val list = rememberLazyListState((chosen - 2).coerceAtLeast(0))
    LazyRow(
        Modifier.clip(RoundedCornerShape(26.dp)).background(Theme.box),
        list, PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items(364) { offset ->
            val date = today.plusDays(offset.toLong())
            val isOn = offset == chosen
            val colours = Theme.colours
            CompositionLocalProvider(
                LocalContentColor provides if (isOn) colours.onMain else colours.ink,
            ) {
                Column(
                    Modifier
                        .press(role = Role.RadioButton) { onPick(date) }
                        .semantics(mergeDescendants = true) { selected = isOn }
                        .background(
                            if (isOn) colours.main else Color.Transparent,
                            RoundedCornerShape(20.dp),
                        )
                        .width(54.dp)
                        .height(72.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // A new month is easy to miss otherwise.
                    Text(
                        if (date.dayOfMonth == 1) date.format("MMM") else date.format("EEE"),
                        Modifier.alpha(0.75f), style = Type.small, maxLines = 1,
                    )
                    Text("${date.dayOfMonth}", style = Type.number)
                }
            }
        }
    }
}

/** Who may join, and how the group rides. */
@Composable
fun WhoFields(draft: RideDraft, onChange: (RideDraft) -> Unit) {
    Named(if (draft.clubId == null) "Who can find it" else "Who can find it, besides your club") {
        ChipPicker(draft.visibility, Visibility.entries, { it.label }) {
            onChange(draft.copy(visibility = it))
        }
    }
    Named("Pace") {
        ChipPicker(draft.pace, Pace.entries, { it.title }) { onChange(draft.copy(pace = it)) }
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
