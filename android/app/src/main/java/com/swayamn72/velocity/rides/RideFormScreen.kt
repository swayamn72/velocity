package com.swayamn72.velocity.rides

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ChoiceRow
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlassField
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.OptionMenu
import com.swayamn72.velocity.design.SaveButton
import com.swayamn72.velocity.design.StepperRow
import com.swayamn72.velocity.design.ValueRow
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.PlacePicker
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Keeps what the host typed while the phone is turned. */
class RideFormViewModel(private val session: Session, private val id: String?) : Loader() {
    /** Empty while an existing ride is still loading. */
    var draft by mutableStateOf(if (id == null) RideDraft() else null)
    var original by mutableStateOf<Ride?>(null)
        private set
    private var oldDraft = RideDraft()

    fun load() {
        if (id == null || draft != null) return
        start {
            val ride = session.api.ride(id)
            val details = ride.details ?: return@start
            oldDraft = RideDraft.of(ride, details)
            original = ride
            draft = oldDraft
        }
    }

    suspend fun save(draft: RideDraft): Ride =
        if (id == null) session.api.create(draft.asNewRide)
        else session.api.edit(id, draft.changesFrom(oldDraft))
}

private enum class Picking(val title: String) {
    Start("Start"), Stop("Stop"), End("Destination"), JoinForm("Join form")
}

/** Create a ride, or edit one that hasn't started. */
@Composable
fun RideFormScreen(session: Session, id: String?, onBack: () -> Unit, onSaved: (Ride) -> Unit) {
    val model = viewModel { RideFormViewModel(session, id) }
    LaunchedEffect(Unit) { model.load() }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    val list = rememberLazyListState()
    val title = if (id == null) "New ride" else "Edit ride"
    ErrorDialog(model.error) { model.error = null }

    val draft = model.draft
    if (draft == null) {
        GlowScreen(title, onBack = onBack) { if (model.isLoading) item { LoadingRow() } }
        return
    }
    when (val now = picking) {
        null -> GlowScreen(
            title,
            onBack = onBack,
            list = list,
            actions = {
                SaveButton("Save", draft.isComplete) { onSaved(model.save(draft)) }
            },
        ) {
            item {
                GlassRows({
                    GlassField(
                        draft.title,
                        { model.draft = draft.copy(title = it.take(80)) },
                        "Title, such as Sunday coffee run",
                        keyboard = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                        ),
                    )
                })
            }
            item { PlaceRows(draft, { model.draft = it }) { picking = it } }
            item { Footnote(privacyNote(draft)) }
            item {
                val bikes = session.profile?.bikes.orEmpty()
                GlassRows(
                    { StartTimeRow(draft.startsAt) { model.draft = draft.copy(startsAt = it) } },
                    {
                        // The host can't lower it below the riders who are already in.
                        val fewest = maxOf(2, model.original?.riderCount ?: 2)
                        StepperRow("Up to ${draft.maxRiders} riders", draft.maxRiders, fewest..50) {
                            model.draft = draft.copy(maxRiders = it)
                        }
                    },
                    if (id != null || bikes.isEmpty()) null else ({
                        BikeRow(session, draft.bikeId) { model.draft = draft.copy(bikeId = it) }
                    }),
                )
            }
            item {
                GlassRows(
                    {
                        ChoiceRow("Pace", Pace.entries, draft.pace, { it.label }) {
                            model.draft = draft.copy(pace = it)
                        }
                    },
                    {
                        ChoiceRow(
                            "Good for", Experience.entries, draft.experience, { it.label },
                        ) { model.draft = draft.copy(experience = it) }
                    },
                    {
                        // Another version of the app may have saved another size.
                        val sizes = (EngineSize.choices + draft.minEngineCc).distinct().sorted()
                        ChoiceRow("Bikes", sizes, draft.minEngineCc, EngineSize::label) {
                            model.draft = draft.copy(minEngineCc = it)
                        }
                    },
                )
            }
            item {
                Footnote("Helps riders find a ride that suits them. You still decide who joins.")
            }
            item {
                GlassRows(
                    {
                        ChoiceRow(
                            "Who can find it", Visibility.entries, draft.visibility, { it.label },
                        ) { model.draft = draft.copy(visibility = it) }
                    },
                    { ValueRow("Join form", draft.joinForm.label) { picking = Picking.JoinForm } },
                )
            }
            item { Footnote("You approve everyone who asks to join.") }
        }
        Picking.JoinForm -> JoinFormEditor(
            draft.joinForm,
            onChange = { model.draft = draft.copy(joinForm = it) },
            onBack = { picking = null },
        )
        else -> PlacePicker(now.title, session.places, onBack = { picking = null }) { place ->
            model.draft = when (now) {
                Picking.Start -> draft.copy(start = place)
                Picking.Stop -> draft.copy(stops = draft.stops + place)
                else -> draft.copy(end = place)
            }
            picking = null
        }
    }
}

private fun privacyNote(draft: RideDraft): String {
    val areas = listOfNotNull(draft.start?.area, draft.end?.area).joinToString(" to ")
    val note = "Only riders you approve see the exact places."
    return if (areas.isEmpty()) note else "$note Others see: $areas."
}

@Composable
private fun PlaceRows(draft: RideDraft, onChange: (RideDraft) -> Unit, onPick: (Picking) -> Unit) {
    val stops = draft.stops.mapIndexed { index, stop ->
        @Composable { StopRow(index, stop, draft.stops) { onChange(draft.copy(stops = it)) } }
    }
    GlassRows(
        { ValueRow("Start", draft.start?.name ?: "Choose") { onPick(Picking.Start) } },
        *stops.toTypedArray(),
        { ValueRow("Destination", draft.end?.name ?: "Choose") { onPick(Picking.End) } },
        if (stops.size >= RideDraft.MAX_STOPS) null else ({
            ValueRow("Add a stop") { onPick(Picking.Stop) }
        }),
    )
}

/** Tapping a stop offers to move or remove it. */
@Composable
private fun StopRow(index: Int, stop: Place, all: List<Place>, onChange: (List<Place>) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val options = listOfNotNull(
        "Move up".takeIf { index > 0 },
        "Move down".takeIf { index < all.lastIndex },
        "Remove",
    )
    Box {
        ValueRow("Stop ${index + 1}", stop.name) { isOpen = true }
        OptionMenu(isOpen, { isOpen = false }, options, { it }) { choice ->
            val others = all.toMutableList().apply { removeAt(index) }
            when (choice) {
                "Move up" -> others.add(index - 1, stop)
                "Move down" -> others.add(index + 1, stop)
            }
            onChange(others)
        }
    }
}

/** Lets the rider say which of their bikes they'll ride. */
@Composable
fun BikeRow(session: Session, selected: String?, onPick: (String?) -> Unit) {
    val bikes = session.profile?.bikes.orEmpty()
    ChoiceRow(
        "Your bike",
        listOf(null) + bikes.map { it.id },
        selected,
        { id -> bikes.find { it.id == id }?.let { "${it.make} ${it.model}" } ?: "Not decided" },
        onPick,
    )
}

/** First the day, then the time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartTimeRow(startsAt: Instant, onChange: (Instant) -> Unit) {
    val zone = ZoneId.systemDefault()
    val old = startsAt.atZone(zone)
    var isPickingDay by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    ValueRow("Starts", startsAt.asRideDate()) { isPickingDay = true }

    if (isPickingDay) {
        // The calendar counts in UTC, whatever the phone's time zone is.
        fun LocalDate.inMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val today = LocalDate.now()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = old.toLocalDate().inMillis(),
            yearRange = today.year..today.year + 1,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis in today.inMillis()..today.plusDays(364).inMillis()
            },
        )
        DatePickerDialog(
            onDismissRequest = { isPickingDay = false },
            confirmButton = {
                TextButton({
                    isPickingDay = false
                    day = state.selectedDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                }) { Text("Next") }
            },
            dismissButton = { TextButton({ isPickingDay = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    day?.let { chosen ->
        val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
        val state = rememberTimePickerState(old.hour, old.minute, is24Hour)
        AlertDialog(
            onDismissRequest = { day = null },
            confirmButton = {
                TextButton({
                    day = null
                    val time = LocalTime.of(state.hour, state.minute)
                    onChange(chosen.atTime(time).atZone(zone).toInstant())
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ day = null }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}
