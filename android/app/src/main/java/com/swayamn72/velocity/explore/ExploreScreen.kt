package com.swayamn72.velocity.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.RidePage
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.TabBar
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.PlacePicker
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.rememberLocationRequest
import com.swayamn72.velocity.rides.BikePicker
import com.swayamn72.velocity.rides.Experience
import com.swayamn72.velocity.rides.JoinButtons
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.Pace
import com.swayamn72.velocity.rides.RideCard
import com.swayamn72.velocity.rides.RideMatch
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.SearchPage
import com.swayamn72.velocity.rides.findRides
import com.swayamn72.velocity.rides.marker
import com.swayamn72.velocity.rides.match
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Where to look and for what. Changing it starts a new search. */
data class Area(
    /** Empty means where the rider is. */
    val place: Place? = null,
    val radiusKm: Int = 50,
    val match: RideMatch = RideMatch(),
)

class ExploreViewModel(private val session: Session) : Loader() {
    var area by mutableStateOf(Area(match = session.choices.match))
        private set
    var rides by mutableStateOf<List<RideSummary>?>(null)
        private set

    /** The middle of the search. */
    var middle by mutableStateOf<Point?>(null)
        private set

    /** The phone doesn't say where it is, so there is nothing to search around. */
    var needsLocation by mutableStateOf(false)
        private set
    private var next: JsonObject? = null
    private var isLoadingMore = false

    fun change(new: Area) {
        if (new == area) return
        area = new
        session.choices.match = new.match
        rides = null
        search()
    }

    fun search() = start(replace = true) {
        val point = area.place?.point ?: session.location.here()
        needsLocation = point == null
        middle = point
        if (point != null) {
            val page = page(point, after = null)
            rides = page.rides
            next = page.next
        }
    }

    fun loadMore() {
        val after = next ?: return
        val point = middle ?: return
        if (isLoadingMore) return
        isLoadingMore = true
        viewModelScope.launch {
            try {
                val page = page(point, after)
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

    /** After asking to join, the list shows it at once. */
    fun asked(ride: String, status: MemberStatus?) {
        rides = rides?.map { if (it.id == ride) it.copy(myStatus = status) else it }
    }

    private suspend fun page(near: Point, after: JsonObject?): SearchPage {
        val match = area.match
        // Empty for an electric bike, which fits any ride.
        val engine = session.profile?.bikes?.find { it.id == match.bikeId }?.engineCc
        return session.api.findRides(near, area.radiusKm, match, engine, after)
    }
}

private enum class Over { Place, Choices, Nearby }

/** Upcoming rides near the rider, or near a place they choose, on the map. */
@Composable
fun ExploreScreen(session: Session, open: (Address) -> Unit) {
    val model = viewModel { ExploreViewModel(session) }
    var over by rememberSaveable { mutableStateOf<Over?>(null) }
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    val askForLocation = rememberLocationRequest(isExact = false) { model.search() }
    LaunchedEffect(Unit) { if (model.rides == null) model.search() }
    LaunchedEffect(model.needsLocation) {
        if (model.needsLocation && !wasAsked) {
            wasAsked = true
            askForLocation()
        }
    }
    ErrorCard(model.error) { model.error = null }

    when (over) {
        Over.Place -> return PlacePicker(
            session, "Rides near", model.area.place?.point ?: model.middle, { over = null },
        ) {
            over = null
            model.change(model.area.copy(place = it))
        }
        Over.Choices -> return ExploreChoices(session, model.area, model::change) { over = null }
        Over.Nearby -> return NearbyScreen(session) { over = null }
        null -> Unit
    }

    val rides = model.rides.orEmpty()
    val pages = rememberPagerState { rides.size }
    val scope = rememberCoroutineScope()
    val selected = rides.getOrNull(pages.currentPage)
    MapPage(
        map = { covered ->
            val ends = rides.mapNotNull { it.roughEnd }
            val middle = model.middle
            val focus = when {
                ends.isNotEmpty() -> MapFocus.Places(ends + listOfNotNull(middle))
                middle != null -> MapFocus.Spot(middle, 9.0)
                else -> MapFocus.Country
            }
            val markers = rides.mapIndexedNotNull { index, ride ->
                ride.marker(isOn = ride == selected) {
                    scope.launch { pages.animateScrollToPage(index) }
                }
            }
            VelocityMap(focus, covered, markers = markers)
        },
        freeMap = 220.dp,
        top = { SearchBar(model, { over = Over.Place }) { over = Over.Choices } },
        buttons = {
            RoundButton(
                R.drawable.ic_fuel, "Fuel, food and repair nearby", { over = Over.Nearby },
                Modifier.padding(bottom = 2.dp), 52.dp,
            )
        },
        footer = { TabBar() },
    ) {
        when {
            selected != null -> {
                HorizontalPager(pages, pageSpacing = 10.dp, key = { rides[it].id }) { page ->
                    RideCard(rides[page]) { open(RidePage(rides[page].id)) }
                    if (page == rides.lastIndex) LaunchedEffect(page) { model.loadMore() }
                }
                val status = selected.myStatus
                val mayAsk = status == null || status == MemberStatus.Left
                if (mayAsk && selected.hostId != session.profile?.id) {
                    JoinButtons(session, selected, onAsked = { new ->
                        model.asked(new.id, new.myStatus)
                        if (new.details != null) open(RidePage(new.id))
                    })
                } else {
                    GoButton("Open ride", { open(RidePage(selected.id)) })
                }
            }
            model.rides != null -> {
                Text("No rides here yet", style = Type.heading)
                Text(
                    "Look somewhere else, or plan one yourself with +.", color = Theme.colours.dim,
                )
                GoButton("Change the search", { over = Over.Choices }, kind = Go.Quiet)
            }
            model.needsLocation -> {
                Text("Where do you want to ride?", style = Type.heading)
                Text("Allow location, or choose a place.", color = Theme.colours.dim)
                GoButton("Choose a place", { over = Over.Place })
                GoButton("Allow location", askForLocation, kind = Go.Quiet)
            }
            model.isLoading -> Waiting()
            else -> GoButton("Try again", { model.search() })
        }
    }
}

@Composable
private fun SearchBar(model: ExploreViewModel, onPlace: () -> Unit, onFilter: () -> Unit) {
    val colours = Theme.colours
    val shape = RoundedCornerShape(28.dp)
    val place = model.area.place
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(8.dp, shape)
            .background(colours.page, shape)
            .background(colours.glass, shape)
            .border(1.dp, colours.line, shape)
            .padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).press(onClick = onPlace).heightIn(min = 58.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Symbol(R.drawable.ic_search)
            Text(
                place?.name ?: "Rides near you", style = Type.strong, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (place != null) {
            Symbol(
                R.drawable.ic_locate_fixed,
                Modifier
                    .press(name = "Rides near me") { model.change(model.area.copy(place = null)) }
                    .padding(12.dp),
                22.dp,
            )
        }
        Symbol(
            R.drawable.ic_sliders_horizontal,
            Modifier.press(name = "Filter", onClick = onFilter).padding(13.dp),
            22.dp,
        )
    }
}

/** Which rides the map shows. */
@Composable
private fun ExploreChoices(
    session: Session, area: Area, onChange: (Area) -> Unit, onClose: () -> Unit,
) {
    var new by remember { mutableStateOf(area) }
    val match = new.match
    Page(
        "Which rides?", onClose, Leave.Close,
        footer = {
            GoButton("Show rides", {
                onChange(new)
                onClose()
            })
        },
    ) {
        item {
            Named("How far away they start") {
                ChipPicker(new.radiusKm, listOf(10, 25, 50, 100, 200), { "$it km" }) {
                    new = new.copy(radiusKm = it)
                }
            }
        }
        item {
            Named("Pace") {
                ChipPicker(match.pace, listOf(null) + Pace.entries, { it?.label ?: "Any" }) {
                    new = new.copy(match = match.copy(pace = it))
                }
            }
        }
        item {
            Named("Your experience") {
                ChipPicker(
                    match.experience, listOf(null) + Experience.entries, { it?.ownLabel ?: "Any" },
                ) { new = new.copy(match = match.copy(experience = it)) }
            }
        }
        if (session.profile?.bikes.orEmpty().isNotEmpty()) {
            item {
                Named("Your bike") {
                    BikePicker(session, match.bikeId, "Any") {
                        new = new.copy(match = match.copy(bikeId = it))
                    }
                }
            }
        }
    }
}
