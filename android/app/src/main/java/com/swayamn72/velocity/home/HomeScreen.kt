package com.swayamn72.velocity.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.LivePage
import com.swayamn72.velocity.app.MyRides
import com.swayamn72.velocity.app.Requests
import com.swayamn72.velocity.app.RidePage
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.BigTitle
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.HelmetStack
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.LocalTabs
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Tab
import com.swayamn72.velocity.design.TabBar
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.map.routeOf
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.Ride
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.focus
import com.swayamn72.velocity.rides.markers
import com.swayamn72.velocity.rides.myInvites
import com.swayamn72.velocity.rides.myRides
import com.swayamn72.velocity.rides.ride
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class HomeViewModel(private val session: Session) : Loader() {
    var rides by mutableStateOf<List<RideSummary>?>(null)
        private set
    var invites by mutableStateOf(emptyList<RideSummary>())
        private set

    /** The next ride with its places and riders. */
    var next by mutableStateOf<Ride?>(null)
        private set
    var route by mutableStateOf<Route?>(null)
        private set

    fun load() = start {
        // Both at once, so the screen is ready sooner.
        coroutineScope {
            val newRides = async { session.api.myRides() }
            invites = session.api.myInvites()
            val all = newRides.await()
            val first = nextOf(all)?.let { session.api.ride(it.id) }
            val places = first?.details?.route
            if (places != next?.details?.route) route = null
            next = first
            rides = all
            session.reminders.update(all)
            if (first != null && places != null) {
                // Without it the map still shows the places.
                route = try {
                    session.api.routeOf(first.id, places)
                } catch (_: ApiError) {
                    null
                }
            }
        }
    }

    companion object {
        /** A live ride, or else the first one that this rider is really in. */
        fun nextOf(rides: List<RideSummary>): RideSummary? {
            val mine = rides.filter { it.myStatus == MemberStatus.Approved }
            return mine.find { it.status == RideStatus.Live }
                ?: mine.filter { it.status == RideStatus.Scheduled }.minByOrNull { it.startsAt }
        }
    }
}

/** The Ride tab: the next ride and its road. */
@Composable
fun HomeScreen(session: Session, open: (Address) -> Unit) {
    val model = viewModel { HomeViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    val next = model.next
    MapPage(
        map = { covered ->
            VelocityMap(
                next.focus(model.route), covered,
                markers = next?.markers().orEmpty(),
                line = model.route?.points.orEmpty(),
            )
        },
        top = { Top(session.profile?.name) { open(MyRides) } },
        footer = { TabBar() },
    ) {
        model.invites.firstOrNull()?.let { Invitation(it) { open(RidePage(it.id)) } }
        when {
            next != null -> {
                val live = session.live?.takeIf { it.rideId == next.id && !it.isOver }
                NextRide(
                    next, onOpen = { open(RidePage(next.id)) },
                    onOpenLive = if (live == null) null else ({ open(LivePage(next.id)) }),
                    onOpenRequests = { open(Requests(next.id)) },
                )
            }
            model.rides != null -> NoRide()
            model.error == null -> Waiting()
            else -> Nothing(
                R.drawable.ic_wifi_off, "Can't load your rides", "Check your internet connection.",
            ) {
                GoButton("Try again", {
                    model.error = null
                    model.load()
                })
            }
        }
    }
}

@Composable
private fun Top(name: String?, onOpenAll: () -> Unit) {
    val colours = Theme.colours
    val firstName = name?.substringBefore(' ')
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .background(colours.glass, CircleShape)
                .border(1.dp, colours.line, CircleShape)
                .heightIn(min = 48.dp)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (firstName == null) "Hi" else "Hi, $firstName",
                Modifier.semantics { heading() },
                style = Type.strong,
            )
        }
        Spacer(Modifier.weight(1f))
        RoundButton(R.drawable.ic_calendar, "All my rides", onOpenAll)
    }
}

@Composable
private fun NextRide(
    ride: Ride,
    onOpen: () -> Unit,
    /** Only while this phone is connected to the live ride. */
    onOpenLive: (() -> Unit)?,
    onOpenRequests: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Note(if (ride.status == RideStatus.Live) "Live now" else ride.startsAt.asRideDate())
            BigTitle(ride.title)
        }
        ride.details?.let { details -> HelmetStack(details.members.map { it.userId }, most = 3) }
    }
    val waiting = ride.details?.requestCount ?: 0
    if (waiting > 0) WaitingRiders(waiting, onOpenRequests)
    if (onOpenLive != null) GoButton("Back to the live map", onOpenLive)
    GoButton("Open ride", onOpen, kind = if (onOpenLive == null) Go.Main else Go.Quiet)
}

/** Riders who asked the host to join. */
@Composable
fun WaitingRiders(count: Int, onClick: () -> Unit) = OpenRow(
    R.drawable.ic_user_plus,
    if (count == 1) "1 rider wants to join" else "$count riders want to join",
    onClick = onClick,
)

@Composable
private fun Invitation(ride: RideSummary, onClick: () -> Unit) {
    ItemRow(
        "${ride.hostName ?: "A rider"} invites you",
        Modifier.press(onClick = onClick).box(),
        "${ride.title}, ${ride.startsAt.asRideDate()}",
        start = { Helmet(ride.hostId, size = 42.dp) },
        end = { Forward() },
    )
}

@Composable
private fun NoRide() {
    val tabs = LocalTabs.current
    BigTitle("Where to next?")
    Text(
        "Plan a ride with your friends, or find one near you.", color = Theme.colours.dim,
    )
    GoButton("Plan a ride", tabs.plan)
    GoButton("Find rides near me", { tabs.open(Tab.Explore) }, kind = Go.Quiet)
}
