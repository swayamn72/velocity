package com.swayamn72.velocity.rides

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.BigPage
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.FieldColumn
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.placeAt
import com.swayamn72.velocity.map.routeThrough
import com.swayamn72.velocity.places.PlacePicker
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.rememberLocationRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A ride that is being written, and its road. */
abstract class RoadViewModel(private val session: Session) : Loader() {
    var draft by mutableStateOf<RideDraft?>(null)
        private set
    var route by mutableStateOf<Route?>(null)
        private set

    /** Why there is no road. */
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
}

class PlanViewModel(private val session: Session, club: String?) : RoadViewModel(session) {
    init {
        change(RideDraft(clubId = club))
    }

    /** Most rides start near home, so that is the first suggestion. */
    fun suggestStart() {
        if (draft?.start != null) return
        viewModelScope.launch {
            val here = session.location.here() ?: return@launch
            val place = session.api.placeAt(here)
            draft?.let { if (it.start == null) change(it.copy(start = place)) }
        }
    }
}

/** Planning a ride on one page. */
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
    var picking by remember { mutableStateOf<Spot?>(null) }
    var isShowingMore by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val askForLocation = rememberLocationRequest(isExact = true) { model.suggestStart() }
    LaunchedEffect(Unit) { if (model.draft?.start == null) askForLocation() }

    val draft = model.draft ?: return
    picking?.let { spot ->
        return PlacePicker(session, spot.title, spot.near(draft), { picking = null }) {
            picking = null
            model.change(spot.put(it, draft))
        }
    }
    if (isShowingMore) {
        return WhoCanJoin(session, draft, model::change) { isShowingMore = false }
    }
    BigPage(
        clubName?.let { "Ride with $it" } ?: "Plan a ride", onClose, list,
        footer = {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (club == null && draft.end == null) {
                    GoButton("I have a code", onCode, Modifier.weight(1f), Go.Quiet)
                }
                AsyncGoButton("Create ride", Modifier.weight(1f), enabled = draft.isComplete) {
                    onCreated(session.api.create(draft.asNewRide))
                }
            }
        },
    ) {
        item {
            FieldColumn {
                MainFields(draft, model.route, model.problem, onChange = model::change) {
                    picking = it
                }
                OpenRow(
                    R.drawable.ic_users, "Who can join",
                    "${draft.visibility.label}, ${draft.pace.title.lowercase()} pace",
                ) { isShowingMore = true }
            }
        }
    }
}

@Composable
private fun WhoCanJoin(
    session: Session, draft: RideDraft, onChange: (RideDraft) -> Unit, onClose: () -> Unit,
) {
    var isAsking by remember { mutableStateOf(false) }
    if (isAsking) {
        return JoinFormEditor(
            draft.joinForm, { onChange(draft.copy(joinForm = it)) }, { isAsking = false },
        )
    }
    BackHandler(onBack = onClose)
    Page("Who can join?", onClose, Leave.Close, footer = { GoButton("Done", onClose) }) {
        item {
            FieldColumn {
                WhoFields(draft, onChange)
                Note(
                    "You approve everyone who isn't invited by you. Only riders who are in see "
                        + "the exact places.",
                    Modifier.padding(horizontal = 4.dp),
                )
                ExtraFields(session, draft, isNew = true, onChange) { isAsking = true }
            }
        }
    }
}

class EditRideViewModel(
    private val session: Session, private val id: String,
) : RoadViewModel(session) {
    var riders = 2
        private set
    private var old: RideDraft? = null

    fun load() = start {
        val ride = session.api.ride(id)
        val details = ride.details
        if (details != null) {
            riders = ride.riderCount
            old = RideDraft.of(ride, details).also(::change)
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
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { if (model.draft == null) model.load() }
    ErrorCard(model.error) { model.error = null }
    val draft = model.draft
    val spot = picking
    if (spot != null && draft != null) {
        return PlacePicker(session, spot.title, spot.near(draft), { picking = null }) {
            picking = null
            model.change(spot.put(it, draft))
        }
    }
    if (isAsking && draft != null) {
        return JoinFormEditor(
            draft.joinForm, { model.change(draft.copy(joinForm = it)) }, { isAsking = false },
        )
    }
    BigPage(
        "Edit ride", onClose, list,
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
            return@BigPage
        }
        item {
            FieldColumn {
                MainFields(draft, model.route, model.problem, model.riders, model::change) {
                    picking = it
                }
                WhoFields(draft, model::change)
                ExtraFields(session, draft, isNew = false, model::change) { isAsking = true }
            }
        }
    }
}
