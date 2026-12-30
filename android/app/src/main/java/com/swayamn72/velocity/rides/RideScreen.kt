package com.swayamn72.velocity.rides

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.HelmetStack
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.MapCredit
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.PageHeader
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Stats
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asDistance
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
import java.time.Instant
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

    MapPage(
        map = { covered ->
            VelocityMap(
                ride.focus(model.route), covered,
                markers = ride?.markers().orEmpty(),
                line = model.route?.points.orEmpty(),
            )
        },
        freeMap = 170.dp,
        footer = if (ride == null) null else ({
            Buttons(session, ride, model, open, onBack) { question = it }
        }),
    ) {
        PageHeader(ride?.title ?: "Ride", onBack) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ride != null && inviteCode != null) {
                    RoundButton(
                        R.drawable.ic_share_2, "Share invite",
                        { open(InviteQr(ride.title, inviteText(ride, inviteCode), inviteCode.text)) },
                    )
                }
                val more = moreChoices(model, open, onBack) { question = it }
                if (more != null) RoundButton(R.drawable.ic_ellipsis, "More", { question = more })
            }
        }
        when {
            ride == null && model.isLoading -> Waiting()
            ride == null -> {
                Text("Can't show this ride.", color = Theme.colours.dim)
                GoButton("Try again", { model.load() }, kind = Go.Quiet)
            }
            details != null -> Inside(session, ride, details, model.route, open)
            else -> Outside(ride)
        }
    }
}

// For riders in the ride

@Composable
private fun Inside(
    session: Session, ride: Ride, details: RideDetails, route: Route?, open: (Address) -> Unit,
) {
    if (ride.status == RideStatus.Ended) {
        val mine = details.members.find { it.userId == session.profile?.id }?.distanceM
        Results(ride, mine)
    } else {
        ride.statusLabel?.let { Text(it, color = Theme.colours.accent, style = Type.strong) }
        Numbers(ride, route)
    }
    val host = if (ride.hostId == session.profile?.id) "you" else ride.hostName ?: "a deleted rider"
    ItemRow(
        if (ride.isOver) ride.riders else "${ride.riderCount} of ${ride.maxRiders} in",
        Modifier.testTag("riders").press { open(RidersPage(ride.id)) }.box(),
        "Hosted by $host",
    ) {
        HelmetStack(details.members.map { it.userId })
        Forward()
    }
    val waiting = details.requestCount ?: 0
    if (waiting > 0 && !ride.isOver) WaitingRiders(waiting) { open(Requests(ride.id)) }
    Places(ride, details, route)
    val requirements = ride.requirements
    if (requirements != null && !ride.isOver) {
        ItemRow(R.drawable.ic_motorbike, "Good for", Modifier.box(), requirements)
    }
}

/**
 * How a finished ride went for this rider. Only they see these numbers. `mine` is empty if their
 * live map was off.
 */
@Composable
private fun Results(ride: Ride, mine: Int?) {
    val time = ride.duration
    CompositionLocalProvider(LocalContentColor provides Theme.colours.onGradient) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Theme.colours.gradient, RoundedCornerShape(30.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                Text(ride.startsAt.format("EEEEdMMMM"), style = Type.strong)
                Shrinking(ride.title, Type.huge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (mine != null) Fact(mine.asDistance(), "you rode")
                if (time != null) Fact(time.asRideTime(), "on the way")
                if (mine != null && time != null && time >= Duration.ofMinutes(1)) {
                    Fact((mine.toDouble() / time.seconds).asSpeed(), "with breaks")
                }
            }
            if (mine == null) {
                Text("Your distance is measured while the live map is on.", style = Type.small)
            }
        }
    }
}

@Composable
private fun RowScope.Fact(value: String, label: String) {
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
        Shrinking(value, Type.heading)
        Text(label, style = Type.small)
    }
}

/** One line that gets smaller instead of being cut off. */
@Composable
private fun Shrinking(text: String, style: TextStyle) = Text(
    text, style = style, maxLines = 1,
    autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.5, maxFontSize = style.fontSize),
)

@Composable
private fun Numbers(ride: Ride, route: Route?) {
    val isSoon = ride.startsAt < Instant.now().plus(Duration.ofDays(6))
    val road = route?.meters?.roundToInt() ?: ride.roadKm?.let { it * 1000 }
    val items = listOfNotNull(
        ride.startsAt.format(if (isSoon) "EEEE" else "EEEdMMM") to ride.startsAt.asTime(),
        road?.let { "Road" to it.asDistance() },
        "Pace" to ride.pace.title,
    )
    Stats(*items.toTypedArray())
}

/** The exact places. Tapping one opens the way there. */
@Composable
private fun Places(ride: Ride, details: RideDetails, route: Route?) {
    /** When the group gets to the end of a part of the road. */
    fun arrival(leg: Int): String? {
        if (route == null || leg >= route.legs.size || ride.isOver) return null
        val seconds = route.legs.take(leg + 1).sumOf { it.seconds }
        return (ride.startedAt ?: ride.startsAt).plusSeconds(seconds.toLong()).asTime()
    }
    Column(Modifier.box(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PlaceRow(R.drawable.ic_map_pin, details.start, "Meet here")
        details.stops.forEachIndexed { index, stop ->
            PlaceRow(R.drawable.ic_coffee, stop, arrival(index)?.let { "Around $it" } ?: "Stop")
        }
        PlaceRow(
            R.drawable.ic_flag, details.end,
            arrival(details.stops.size)?.let { "Around $it, plus breaks" } ?: "Destination",
        )
        if (route != null) MapCredit()
    }
}

@Composable
private fun PlaceRow(icon: Int, place: Place, detail: String) {
    val context = LocalContext.current
    ItemRow(
        icon, place.name,
        Modifier.press { googleMapsWay(listOf(place.point))?.let(context::openLink) }, detail,
    ) { Symbol(R.drawable.ic_navigation, size = 20.dp, tint = Theme.colours.dim) }
}

// For riders who aren't in it

@Composable
private fun Outside(ride: Ride) {
    ride.statusLabel?.let { Text(it, color = Theme.colours.accent, style = Type.strong) }
    Numbers(ride, null)
    ItemRow(
        "Hosted by ${ride.hostName ?: "a deleted rider"}", Modifier.box(),
        listOfNotNull(ride.areas, ride.clubName).joinToString(", ").ifEmpty { null },
        start = { Helmet(ride.hostId, size = 42.dp) },
    )
    ItemRow(
        R.drawable.ic_users, ride.placesLeft.asSentence(), Modifier.box(),
        ride.requirements?.let { "Good for: $it" },
    )
    Note(
        when (ride.myStatus) {
            MemberStatus.Declined, MemberStatus.Removed ->
                "The host said no to your request for this ride."
            MemberStatus.Requested -> "The host will answer soon."
            else ->
                if (ride.invited) "After joining, you'll see the exact places and the riders."
                else "If the host approves, you'll see the exact places and the riders."
        },
    )
}

// Buttons

@Composable
private fun Buttons(
    session: Session, ride: Ride, model: RideViewModel, open: (Address) -> Unit,
    onBack: () -> Unit, onAsk: (Question) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (ride.details != null) {
            if (model.isHost && ride.status == RideStatus.Scheduled) {
                GoButton("Start ride", { onAsk(startQuestion(model)) })
                GoButton("Invite riders", { open(InviteRiders(ride.id)) }, kind = Go.Quiet)
            }
            if (ride.status == RideStatus.Live) {
                GoButton("Open live map", { open(LivePage(ride.id)) })
            }
            if (ride.status == RideStatus.Ended) {
                GoButton(
                    "Share your ride", { open(RecapPage(ride.id)) }, icon = R.drawable.ic_share_2,
                )
                GoButton("Split the costs", { open(CostsPage(ride.id)) }, kind = Go.Quiet)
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
