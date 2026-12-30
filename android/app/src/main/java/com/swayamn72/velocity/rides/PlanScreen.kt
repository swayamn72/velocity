package com.swayamn72.velocity.rides

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.FieldColumn
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.MapCredit
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.PageHeader
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.StepBar
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.map.placeAt
import com.swayamn72.velocity.map.routeThrough
import com.swayamn72.velocity.places.PlacePicker
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.rememberLocationRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class PlanViewModel(private val session: Session, club: String?) : ViewModel() {
    var draft by mutableStateOf(RideDraft(clubId = club))
        private set
    var route by mutableStateOf<Route?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    private var places: List<Point> = emptyList()
    private var job: Job? = null

    fun change(new: RideDraft) {
        draft = new
        if (new.route == places) return
        places = new.route
        job?.cancel()
        route = null
        problem = null
        if (places.isEmpty()) return
        job = viewModelScope.launch {
            try {
                route = session.api.routeThrough(places)
            } catch (error: ApiError) {
                // The ride can be made without the road. It is looked up again later.
                problem = if (error == ApiError.Refused("no_route")) {
                    "We found no road between these places. You can still plan the ride."
                } else {
                    "Can't load the road now. You can still go on."
                }
            }
        }
    }

    /** Most rides start near home, so that is the first suggestion. */
    fun suggestStart() {
        if (draft.start != null) return
        viewModelScope.launch {
            val here = session.location.here() ?: return@launch
            val place = session.api.placeAt(here)
            if (draft.start == null) change(draft.copy(start = place))
        }
    }
}

/** Planning a ride in three steps: where, when and who. The map shows the road all the time. */
@Composable
fun PlanScreen(
    session: Session,
    /** With a club, its members can see the ride. */
    club: String? = null,
    clubName: String? = null,
    onClose: () -> Unit,
    onCode: () -> Unit,
    onCreated: (Ride) -> Unit,
) {
    val model = viewModel { PlanViewModel(session, club) }
    var step by remember { mutableIntStateOf(1) }
    var picking by remember { mutableStateOf<Spot?>(null) }
    var isShowingMore by remember { mutableStateOf(false) }
    val askForLocation = rememberLocationRequest(isExact = true) { model.suggestStart() }
    LaunchedEffect(Unit) { if (model.draft.start == null) askForLocation() }
    BackHandler(enabled = step > 1) { step-- }

    val draft = model.draft
    picking?.let { spot ->
        return PlacePicker(session, spot.title, spot.near(draft), { picking = null }) {
            picking = null
            model.change(spot.put(it, draft))
        }
    }
    if (isShowingMore) {
        return MoreChoices(session, draft, model::change) { isShowingMore = false }
    }

    val route = model.route
    MapPage(
        map = { covered ->
            val line = route?.points.orEmpty()
            val ends = listOfNotNull(draft.start, draft.end).map { it.point }
            val focus = when {
                line.isNotEmpty() -> MapFocus.Places(line)
                draft.route.isNotEmpty() -> MapFocus.Places(draft.route)
                ends.isNotEmpty() -> MapFocus.Spot(ends[0], 11.0)
                else -> MapFocus.Country
            }
            VelocityMap(focus, covered, markers = draft.markers(), line = line)
        },
        freeMap = 150.dp,
        footer = {
            when (step) {
                1 -> {
                    GoButton("Next: when", { step = 2 }, enabled = draft.isComplete)
                    if (club == null && draft.end == null) {
                        GoButton("I have a code", onCode, kind = Go.Quiet)
                    }
                }
                2 -> GoButton("Next: who", { step = 3 })
                else -> AsyncGoButton("Create ride") {
                    onCreated(session.api.create(draft.asNewRide))
                }
            }
        },
    ) {
        val title = when (step) {
            1 -> clubName?.let { "Ride with $it" } ?: "Plan a ride"
            2 -> "When?"
            else -> "Who can join?"
        }
        if (step == 1) PageHeader(title, onClose, Leave.Close) else PageHeader(title, { step-- })
        StepBar(step)
        when (step) {
            1 -> {
                WhereFields(draft, route, model::change) { picking = it }
                model.problem?.let { Note(it) }
                if (route != null) MapCredit()
            }
            2 -> WhenFields(draft, route, model::change)
            else -> {
                WhoFields(draft, onChange = model::change)
                OpenRow(
                    R.drawable.ic_sliders_horizontal, "More choices",
                    "Name, experience, bikes, questions",
                ) { isShowingMore = true }
                Note(
                    "You approve everyone who isn't invited by you. Only riders who are in see "
                        + "the exact places.",
                )
            }
        }
    }
}

private fun RideDraft.markers() = buildList {
    stops.forEachIndexed { index, stop -> add(stopMarker(index, stop)) }
    start?.let { add(placeMarker("start-place", "Start", R.drawable.ic_map_pin, it)) }
    end?.let { add(placeMarker("end", "Destination", R.drawable.ic_flag, it, 1)) }
}

@Composable
private fun MoreChoices(
    session: Session, draft: RideDraft, onChange: (RideDraft) -> Unit, onClose: () -> Unit,
) {
    var isAsking by remember { mutableStateOf(false) }
    if (isAsking) {
        return JoinFormEditor(
            draft.joinForm, { onChange(draft.copy(joinForm = it)) }, { isAsking = false },
        )
    }
    BackHandler(onBack = onClose)
    Page("More choices", onClose, Leave.Close, footer = { GoButton("Done", onClose) }) {
        item {
            FieldColumn { ExtraFields(session, draft, isNew = true, onChange) { isAsking = true } }
        }
    }
}

class EditRideViewModel(private val session: Session, private val id: String) : Loader() {
    var draft by mutableStateOf<RideDraft?>(null)
    var riders = 2
        private set
    private var old: RideDraft? = null

    fun load() = start {
        val ride = session.api.ride(id)
        val details = ride.details
        if (details != null) {
            riders = ride.riderCount
            old = RideDraft.of(ride, details)
            draft = old
        }
    }

    suspend fun save() {
        val old = old ?: return
        val new = draft ?: return
        session.api.edit(id, new.changesFrom(old))
    }
}

/** Changes a ride that hasn't started. */
@Composable
fun EditRideScreen(session: Session, id: String, onClose: () -> Unit) {
    val model = viewModel { EditRideViewModel(session, id) }
    var picking by remember { mutableStateOf<Spot?>(null) }
    var isAsking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (model.draft == null) model.load() }
    ErrorCard(model.error) { model.error = null }
    val draft = model.draft
    val change = { new: RideDraft -> model.draft = new }
    val spot = picking
    if (spot != null && draft != null) {
        return PlacePicker(session, spot.title, spot.near(draft), { picking = null }) {
            picking = null
            change(spot.put(it, draft))
        }
    }
    if (isAsking && draft != null) {
        return JoinFormEditor(
            draft.joinForm, { change(draft.copy(joinForm = it)) }, { isAsking = false },
        )
    }
    Page(
        "Edit ride", onClose, Leave.Close,
        footer = {
            AsyncGoButton(
                "Save", enabled = draft?.isComplete == true && draft.title.isNotBlank(),
            ) {
                model.save()
                onClose()
            }
        },
    ) {
        if (draft == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item {
            FieldColumn {
                SectionTitle("Where")
                WhereFields(draft, null, change) { picking = it }
                SectionTitle("When")
                WhenFields(draft, null, change)
                SectionTitle("Who")
                WhoFields(draft, model.riders, change)
                SectionTitle("More")
                ExtraFields(session, draft, isNew = false, change) { isAsking = true }
            }
        }
    }
}
