package com.swayamn72.velocity.find

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Chip
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.PillButton
import com.swayamn72.velocity.design.PillKind
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.PlacePicker
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.rememberLocationRequest
import com.swayamn72.velocity.rides.Experience
import com.swayamn72.velocity.rides.Pace
import com.swayamn72.velocity.rides.RideMatch
import com.swayamn72.velocity.rides.RideRow
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.SearchPage
import com.swayamn72.velocity.rides.findRides
import com.swayamn72.velocity.rides.match
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Where and what to look for. */
data class Area(
    /** Empty means where the rider is. */
    val place: Place? = null,
    val radiusKm: Int = 50,
    val match: RideMatch = RideMatch(),
)

class FindViewModel(private val session: Session) : Loader() {
    var area by mutableStateOf(Area(match = session.choices.match))
        private set
    var rides by mutableStateOf<List<RideSummary>?>(null)
        private set

    /** The phone doesn't say where it is, so there is nothing to search around. */
    var needsLocation by mutableStateOf(false)
        private set
    private var point: Point? = null
    private var next: JsonObject? = null
    private var isLoadingMore = false

    fun change(new: Area) {
        area = new
        session.choices.match = new.match
        rides = null
        search()
    }

    fun search() = start(replace = true) {
        val middle = area.place?.point ?: session.places.here()
        needsLocation = middle == null
        point = middle
        if (middle != null) {
            val page = page(middle, after = null)
            rides = page.rides
            next = page.next
        }
    }

    fun loadMore() {
        val after = next ?: return
        val middle = point ?: return
        if (isLoadingMore) return
        isLoadingMore = true
        viewModelScope.launch {
            try {
                val page = page(middle, after)
                // Drop the page if a new search began meanwhile.
                if (next == after) {
                    rides = (rides.orEmpty() + page.rides).distinctBy { it.id }
                    next = page.next
                }
            } catch (problem: ApiError) {
                error = problem
            } finally {
                isLoadingMore = false
            }
        }
    }

    private suspend fun page(near: Point, after: JsonObject?): SearchPage {
        val match = area.match
        // Empty for an electric bike, which fits any ride.
        val engine = session.profile?.bikes?.find { it.id == match.bikeId }?.engineCc
        return session.api.findRides(near, area.radiusKm, match, engine, after)
    }
}

/** Upcoming public rides near the rider, or near a place they choose. */
@Composable
fun FindScreen(session: Session, onOpenRide: (String) -> Unit) {
    val model = viewModel { FindViewModel(session) }
    val list = rememberLazyListState()
    var isPicking by rememberSaveable { mutableStateOf(false) }
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    val askForLocation = rememberLocationRequest(isExact = false) { model.search() }
    LaunchedEffect(Unit) { if (model.rides == null) model.search() }
    LaunchedEffect(model.needsLocation) {
        if (model.needsLocation && !wasAsked) {
            wasAsked = true
            askForLocation()
        }
    }
    ErrorDialog(model.error) { model.error = null }

    if (isPicking) {
        PlacePicker("Find rides near", session.places, onBack = { isPicking = false }) {
            isPicking = false
            model.change(model.area.copy(place = it))
        }
        return
    }
    val rides = model.rides
    GlowScreen(
        "Find rides",
        isRefreshing = model.isRefreshing && rides != null,
        onRefresh = model::search,
        list = list,
    ) {
        item { Choices(session, model.area, model::change) { isPicking = true } }
        when {
            rides != null && rides.isEmpty() -> item {
                Footnote("No rides found. Try a bigger distance or other choices above.")
            }
            rides != null -> items(rides, key = { it.id }) { ride ->
                RideRow(ride) { onOpenRide(ride.id) }
                if (ride.id == rides.last().id) {
                    LaunchedEffect(ride.id) { model.loadMore() }
                }
            }
            model.isLoading -> item { LoadingRow() }
            model.needsLocation -> {
                item { Footnote("Velocity doesn't know where you are. You can also choose a place.") }
                item { PillButton("Choose a place", { isPicking = true }, kind = PillKind.Solid) }
                item { PillButton("Allow location", askForLocation, kind = PillKind.Glass) }
            }
        }
    }
}

@Composable
private fun Choices(session: Session, area: Area, onChange: (Area) -> Unit, onPick: () -> Unit) {
    val match = area.match
    fun change(new: RideMatch) = onChange(area.copy(match = new))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Chip(
                area.place?.name?.take(24) ?: "My location",
                listOf(false, true),
                { isPlace -> if (isPlace) "Choose a place" else "My location" },
                R.drawable.ic_location,
            ) { isPlace -> if (isPlace) onPick() else onChange(area.copy(place = null)) }
        }
        item {
            Chip("${area.radiusKm} km", listOf(10, 25, 50, 100, 200), { "$it km" }) {
                onChange(area.copy(radiusKm = it))
            }
        }
        item {
            Chip(
                match.pace?.title ?: "Any pace",
                listOf(null) + Pace.entries,
                { it?.label ?: "Any pace" },
            ) { change(match.copy(pace = it)) }
        }
        item {
            Chip(
                match.experience?.ownLabel ?: "Any experience",
                listOf(null) + Experience.entries,
                { it?.ownLabel ?: "Any experience" },
            ) { change(match.copy(experience = it)) }
        }
        val bikes = session.profile?.bikes.orEmpty()
        if (bikes.isNotEmpty()) {
            item {
                Chip(
                    bikes.find { it.id == match.bikeId }?.model ?: "Any bike",
                    listOf(null) + bikes,
                    { bike -> bike?.let { "${it.make} ${it.model}" } ?: "Any bike" },
                ) { change(match.copy(bikeId = it?.id)) }
            }
        }
    }
}
