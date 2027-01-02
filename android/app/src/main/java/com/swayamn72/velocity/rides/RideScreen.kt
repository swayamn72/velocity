package com.swayamn72.velocity.rides

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.CostsPage
import com.swayamn72.velocity.app.EditRide
import com.swayamn72.velocity.app.InviteQr
import com.swayamn72.velocity.app.InviteRiders
import com.swayamn72.velocity.app.LivePage
import com.swayamn72.velocity.app.RecapPage
import com.swayamn72.velocity.app.Requests
import com.swayamn72.velocity.app.RidersPage
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.Covered
import com.swayamn72.velocity.design.DarkCard
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Fact
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.HelmetStack
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Line
import com.swayamn72.velocity.design.MapCredit
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.PhotoPage
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Shrinking
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Tiles
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.asRideTime
import com.swayamn72.velocity.design.asSentence
import com.swayamn72.velocity.design.asSpeed
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.explore.openLink
import com.swayamn72.velocity.home.WaitingRiders
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.map.googleMapsWay
import com.swayamn72.velocity.map.routeOf
import com.swayamn72.velocity.places.Place
import java.time.Duration
import kotlin.math.roundToInt

/** With a code, the rider may see a private ride that they aren't in yet. */
class RideViewModel(
    private val session: Session,
    private val id: String?,
    val code: InviteCode?,
) : Loader() {
    var ride by mutableStateOf<Ride?>(null)
        private set
    var route by mutableStateOf<Route?>(null)
        private set

    val isHost get() = ride?.hostId == session.profile?.id

    fun load() = start { change(fetch()) }

    private suspend fun fetch(): Ride {
        if (code == null) return session.api.ride(id.orEmpty())
        val outside = session.api.invite(code)
        val isInside = outside.myStatus == MemberStatus.Approved
        return if (isInside) session.api.ride(outside.id) else outside
    }

    suspend fun act(action: RideAction) {
        val id = ride?.id ?: return
        change(session.api.change(id, action))
    }

    suspend fun leave() {
        val id = ride?.id ?: return
        session.api.leave(id)
        if (session.live?.rideId == id) session.live?.stop()
    }

    suspend fun change(new: Ride) {
        val places = new.details?.route
        if (places != ride?.details?.route) route = null
        ride = new
        if (places == null || route != null) return
        // Without it the map still shows the places.
        route = try {
            session.api.routeOf(new.id, places)
        } catch (_: ApiError) {
            null
        }
    }
}

/**
 * One ride. What it shows depends on whether this rider is the host, is in the ride, or is
 * still outside.
 */
@Composable
fun RideScreen(
    session: Session, id: String?, code: InviteCode?, open: (Address) -> Unit, onBack: () -> Unit,
) {
    val model = viewModel { RideViewModel(session, id, code) }
    // Runs again after coming back from another page or another app.
    LifecycleResumeEffect(Unit) {
        model.load()
        onPauseOrDispose {}
    }
    var question by remember { mutableStateOf<Question?>(null) }
    ErrorCard(model.error) { model.error = null }
    Ask(question) { question = null }
    val ride = model.ride
    val details = ride?.details
    val inviteCode = details?.inviteCode?.let(InviteCode::parse)?.takeIf { !ride.isOver }

    var isMapOpen by rememberSaveable { mutableStateOf(false) }
    if (isMapOpen && ride != null) return RoadMap(ride, model.route) { isMapOpen = false }

    PhotoPage(
        ride?.scenery, ride?.title ?: "Ride", onBack,
        tags = ride?.let {
            listOfNotNull(it.statusLabel, it.startsAt.asRideDate().takeIf { _ -> !ride.isOver })
        }.orEmpty(),
        detail = ride?.let {
            val isMine = it.hostId == session.profile?.id
            "Hosted by ${if (isMine) "you" else it.hostName ?: "a deleted rider"}"
        },
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ride != null && inviteCode != null) {
                    RoundButton(
                        R.drawable.ic_share_2, "Share invite",
                        { open(InviteQr(ride.title, inviteText(ride, inviteCode), inviteCode.text)) },
                        floats = true,
                    )
                }
                val more = moreChoices(model, open, onBack) { question = it }
                if (more != null) {
                    RoundButton(R.drawable.ic_ellipsis, "More", { question = more }, floats = true)
                }
            }
        },
        footer = if (ride == null) null else ({
            Buttons(session, ride, model, open, onBack) { question = it }
        }),
    ) {
        when {
            ride == null && model.isLoading -> item { Waiting() }
            ride == null -> item {
                Nothing(R.drawable.ic_wifi_off, "Can't show this ride", "Please try again.") {
                    GoButton("Try again", { model.load() }, kind = Go.Quiet)
                }
            }
            details != null -> inside(session, ride, details, model.route, open) { isMapOpen = true }
            else -> outside(ride) { isMapOpen = true }
        }
    }
}

// For riders in the ride

private fun LazyListScope.inside(
    session: Session, ride: Ride, details: RideDetails, route: Route?, open: (Address) -> Unit,
    onMap: () -> Unit,
) {
    val waiting = details.requestCount ?: 0
    if (waiting > 0 && !ride.isOver) {
        item { WaitingRiders(waiting) { open(Requests(ride.id)) } }
    }
    item {
        if (ride.status == RideStatus.Ended) {
            Results(ride, details.members.find { it.userId == session.profile?.id }?.distanceM)
        } else {
            Numbers(ride, route)
        }
    }
    item { Places(ride, details, route) }
    item { RoadCard(ride, route, onMap) }
    item {
        ItemRow(
            if (ride.isOver) ride.riders else "${ride.riderCount} of ${ride.maxRiders} in",
            Modifier.testTag("riders").press { open(RidersPage(ride.id)) }.box(padding = 13.dp),
            if (ride.isOver) null else ride.placesLeft.asSentence(),
        ) {
            HelmetStack(details.members)
            Forward()
        }
    }
    val requirements = ride.requirements
    if (requirements != null && !ride.isOver) {
        item { ItemRow(R.drawable.ic_motorbike, "Good for", Modifier.box(), requirements) }
    }
}

/**
 * How a finished ride went for this rider. Only they see these numbers. `mine` is empty if their
 * live map was off.
 */
@Composable
private fun Results(ride: Ride, mine: Int?) {
    val time = ride.duration
    DarkCard {
        Text(ride.startsAt.format("EEEEdMMMM"), style = Type.strong)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (mine != null) Result(mine.asDistance(), "you rode")
            if (time != null) Result(time.asRideTime(), "on the way")
            if (mine != null && time != null && time >= Duration.ofMinutes(1)) {
                Result((mine.toDouble() / time.seconds).asSpeed(), "with breaks")
            }
        }
        if (mine == null) Note("Your distance is measured while the live map is on.")
    }
}

@Composable
private fun RowScope.Result(value: String, label: String) {
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
        Shrinking(value, Type.heading)
        Note(label)
    }
}

@Composable
private fun Numbers(ride: Ride, route: Route?) {
    val road = route?.meters?.roundToInt() ?: ride.roadKm?.let { it * 1000 }
    Tiles(
        listOfNotNull(
            road?.let { Fact(R.drawable.ic_route, it.asDistance()) },
            if (route == null) Fact(R.drawable.ic_users, ride.placesLeft)
            else Fact(R.drawable.ic_clock, Duration.ofSeconds(route.seconds.toLong()).asRideTime()),
            Fact(R.drawable.ic_gauge, ride.pace.title),
        ),
    )
}

/** The exact places. Tapping one opens the way there. */
@Composable
private fun Places(ride: Ride, details: RideDetails, route: Route?) {
    val start = ride.startedAt ?: ride.startsAt

    /** When the group gets to the end of a part of the road. */
    fun arrival(leg: Int): String? {
        if (route == null || leg >= route.legs.size || ride.isOver) return null
        val seconds = route.legs.take(leg + 1).sumOf { it.seconds }
        return start.plusSeconds(seconds.toLong()).asTime()
    }
    Column(Modifier.box(padding = 4.dp)) {
        PlaceRow(R.drawable.ic_map_pin, details.start, "Meet here", ride.startsAt.asTime())
        details.stops.forEachIndexed { index, stop ->
            Line()
            PlaceRow(R.drawable.ic_coffee, stop, "Stop", arrival(index))
        }
        Line()
        PlaceRow(R.drawable.ic_flag, details.end, "Destination", arrival(details.stops.size))
        if (route != null && !ride.isOver) {
            Line()
            Note(
                "The times are without breaks.",
                Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            )
        }
    }
}

@Composable
private fun PlaceRow(icon: Int, place: Place, kind: String, time: String?) {
    val context = LocalContext.current
    Row(
        Modifier
            .press { googleMapsWay(listOf(place.point))?.let(context::openLink) }
            .semantics(mergeDescendants = true) { stateDescription = kind }
            .heightIn(min = 54.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon, size = 22.dp)
        Text(place.name, Modifier.weight(1f), style = Type.chip.copy(fontSize = Type.body.fontSize))
        if (time != null) Text(time, style = Type.strong)
        else Symbol(R.drawable.ic_navigation, size = 18.dp, tint = Theme.colours.dim)
    }
}

/** The road of the ride. Tapping it opens the large map. */
@Composable
private fun RoadCard(ride: Ride, route: Route?, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(26.dp))) {
            VelocityMap(
                ride.focus(route), Covered(56.dp, 8.dp), markers = ride.markers(),
                line = route?.points.orEmpty(),
            )
            // Over the map, so that the page still scrolls where the map is.
            Box(Modifier.fillMaxSize().press(name = "Open the map", onClick = onOpen))
        }
        if (route != null) MapCredit(Modifier.padding(start = 6.dp))
    }
}

/** The road on the whole screen, to look at it closely. */
@Composable
private fun RoadMap(ride: Ride, route: Route?, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        VelocityMap(
            ride.focus(route), Covered(140.dp, 60.dp), markers = ride.markers(),
            line = route?.points.orEmpty(),
        )
        RoundButton(
            R.drawable.ic_x, "Close", onClose,
            Modifier.statusBarsPadding().padding(16.dp).align(Alignment.TopEnd), floats = true,
        )
    }
}

// For riders who aren't in it

private fun LazyListScope.outside(ride: Ride, onMap: () -> Unit) {
    item { Numbers(ride, null) }
    item {
        ItemRow(
            ride.hostName ?: "Deleted rider", Modifier.box(padding = 13.dp),
            listOfNotNull("Host", ride.areas, ride.clubName).joinToString(", "),
            start = { Helmet(ride.hostId) },
        )
    }
    ride.requirements?.let { item { ItemRow(R.drawable.ic_motorbike, "Good for", Modifier.box(), it) } }
    if (ride.roughEnd != null) item { RoadCard(ride, null, onMap) }
    item {
        Note(
            when (ride.myStatus) {
                MemberStatus.Declined, MemberStatus.Removed ->
                    "The host said no to your request for this ride."
                MemberStatus.Requested -> "The host will answer soon."
                else ->
                    if (ride.invited) "After joining, you'll see the exact places and the riders."
                    else "If the host approves, you'll see the exact places and the riders."
            },
            Modifier.padding(horizontal = 6.dp),
        )
    }
}

// Buttons

@Composable
private fun Buttons(
    session: Session, ride: Ride, model: RideViewModel, open: (Address) -> Unit,
    onBack: () -> Unit, onAsk: (Question) -> Unit,
) {
    if (ride.details != null) {
        if (model.isHost && ride.status == RideStatus.Scheduled) {
            Two(
                { GoButton("Invite riders", { open(InviteRiders(ride.id)) }, it, Go.Quiet) },
                { GoButton("Start ride", { onAsk(startQuestion(model)) }, it) },
            )
        }
        if (ride.status == RideStatus.Live) {
            GoButton("Open live map", { open(LivePage(ride.id)) })
        }
        if (ride.status == RideStatus.Ended) {
            Two(
                { GoButton("Split the costs", { open(CostsPage(ride.id)) }, it, Go.Quiet) },
                { GoButton("Share your ride", { open(RecapPage(ride.id)) }, it) },
            )
        }
    } else if (!ride.isOver) {
        when (ride.myStatus) {
            MemberStatus.Requested -> AsyncGoButton("Take back request", kind = Go.Quiet) {
                model.leave()
                onBack()
            }
            MemberStatus.Declined, MemberStatus.Removed -> Unit
            else -> JoinButtons(
                session, ride, model.code, onAsked = { model.change(it) }, onDecline = onBack,
            )
        }
    }
}

/** Two buttons next to each other. */
@Composable
private fun Two(
    first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        first(Modifier.weight(1f))
        second(Modifier.weight(1f))
    }
}

private fun startQuestion(model: RideViewModel) = Question(
    "Start the ride?",
    "Everyone gets a notification, and can share their location with the group.",
    listOf(Question.Choice("Start ride", kind = Go.Main) { model.act(RideAction.Start) }),
)

/** Everything that isn't needed often. */
private fun moreChoices(
    model: RideViewModel, open: (Address) -> Unit, onBack: () -> Unit,
    onAsk: (Question) -> Unit,
): Question? {
    val ride = model.ride?.takeIf { it.details != null && !it.isOver } ?: return null
    val choices = buildList {
        if (model.isHost && ride.status == RideStatus.Scheduled) {
            add(
                Question.Choice("Edit ride", R.drawable.ic_pencil, opens = true) {
                    open(EditRide(ride.id))
                },
            )
            add(
                Question.Choice("Cancel ride", R.drawable.ic_trash_2, opens = true) {
                    onAsk(cancelQuestion(model))
                },
            )
        } else if (model.isHost) {
            add(
                Question.Choice("Invite riders", R.drawable.ic_user_plus, opens = true) {
                    open(InviteRiders(ride.id))
                },
            )
            add(
                Question.Choice("End ride", R.drawable.ic_flag, opens = true) {
                    onAsk(endQuestion(model))
                },
            )
        } else {
            add(
                Question.Choice("Leave ride", R.drawable.ic_log_out, opens = true) {
                    onAsk(leaveQuestion(model, onBack))
                },
            )
        }
    }
    return Question(ride.title, choices = choices, cancel = "Close")
}

private fun cancelQuestion(model: RideViewModel) = Question(
    "Cancel the ride?", "Everyone gets a notification. This can't be undone.",
    listOf(Question.Choice("Cancel ride", kind = Go.Main) { model.act(RideAction.Cancel) }),
    "Keep it",
)

private fun endQuestion(model: RideViewModel) = Question(
    "End the ride for everyone?", "Nobody shares their location after that.",
    listOf(Question.Choice("End ride", kind = Go.Main) { model.act(RideAction.End) }),
)

private fun leaveQuestion(model: RideViewModel, onLeft: () -> Unit) = Question(
    "Leave the ride?", "To come back, you'll have to ask the host again.",
    listOf(
        Question.Choice("Leave ride", kind = Go.Main) {
            model.leave()
            onLeft()
        },
    ),
    "Stay",
)
