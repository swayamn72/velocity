package com.swayamn72.velocity.home

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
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
import com.swayamn72.velocity.core.Profile
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Chip
import com.swayamn72.velocity.design.Fact
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.HelmetStack
import com.swayamn72.velocity.design.LocalTabs
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.PhotoCard
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Tab
import com.swayamn72.velocity.design.TabBar
import com.swayamn72.velocity.design.Tag
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.asRideTime
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.routeOf
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.Ride
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.myInvites
import com.swayamn72.velocity.rides.myRides
import com.swayamn72.velocity.rides.ride
import com.swayamn72.velocity.rides.scenery
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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
                // Without it the card only leaves out how long it takes.
                route = try {
                    session.api.routeOf(first.id, places)
                } catch (_: ApiError) {
                    null
                }
            }
        }
    }

    companion object {
        /** The rides that this rider is really in. A live one comes first. */
        fun upcoming(rides: List<RideSummary>): List<RideSummary> = rides
            .filter { it.myStatus == MemberStatus.Approved && !it.isOver }
            .sortedWith(compareBy({ it.status != RideStatus.Live }, { it.startsAt }))

        fun nextOf(rides: List<RideSummary>): RideSummary? = upcoming(rides).firstOrNull()
    }
}

/** Which rides the large cards are about. */
private enum class Shown { Upcoming, Invites, Past }

/** The Home tab: my next ride as one large photo. */
@Composable
fun HomeScreen(session: Session, open: (Address) -> Unit) {
    val model = viewModel { HomeViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    var chosen by rememberSaveable { mutableStateOf(Shown.Upcoming) }
    val upcoming = HomeViewModel.upcoming(model.rides.orEmpty())
    val past = model.rides.orEmpty().filter { it.isOver }
    // The last invitation may just have been answered.
    val shown = if (chosen == Shown.Invites && model.invites.isEmpty()) Shown.Upcoming else chosen
    val edge = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize().background(Theme.colours.page)) {
        // The card ends just below the tabs, but small phones have to scroll to its end.
        val height = (maxHeight - edge - 322.dp).coerceIn(410.dp, 640.dp)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(top = 12.dp, bottom = edge + 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Hello(session.profile, upcoming.firstOrNull()) { open(MyRides) }
            Text(
                "Just\nride", Modifier.padding(horizontal = 20.dp).semantics { heading() },
                style = Type.huge,
            )
            Choices(shown, model.invites.size) { chosen = it }
            when {
                model.rides == null && model.error == null -> Waiting()
                model.rides == null -> Nothing(
                    R.drawable.ic_wifi_off, "Can't load your rides",
                    "Check your internet connection.",
                ) {
                    GoButton("Try again", {
                        model.error = null
                        model.load()
                    }, Modifier.padding(horizontal = 16.dp))
                }
                shown == Shown.Invites -> Cards(model.invites, height) { Invitation(it, height, open) }
                shown == Shown.Past && past.isEmpty() ->
                    NoRide(height, "No rides yet", "Your finished rides show up here.")
                shown == Shown.Past -> Cards(past, height) { Finished(it, height, open) }
                upcoming.isEmpty() -> NoRide(
                    height, "Where to next?",
                    "Plan a ride with your friends, or find one near you.",
                )
                else -> Cards(upcoming, height) { ride ->
                    val isMine = model.next?.id == ride.id
                    Upcoming(
                        ride, model.next.takeIf { isMine }, model.route.takeIf { isMine }, height,
                        isConnected = session.live?.let { it.rideId == ride.id && !it.isOver } == true,
                        open,
                    )
                }
            }
        }
        TabBar(Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Hello(me: Profile?, next: RideSummary?, onOpenAll: () -> Unit) {
    val tabs = LocalTabs.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (me != null) {
            RiderPicture(
                me.id, me.photoId, Modifier.press(name = "You") { tabs.open(Tab.Profile) }, 46.dp,
            )
        }
        Column(Modifier.weight(1f)) {
            val name = me?.name?.substringBefore(' ')
            Text(if (name == null) "Hi" else "Hi, $name", style = Type.strong)
            Note(question(next))
        }
        RoundButton(R.drawable.ic_calendar, "All my rides", onOpenAll)
    }
}

/** Such as "Ready for tomorrow?". */
private fun question(next: RideSummary?): String {
    if (next == null) return "Where to next?"
    if (next.status == RideStatus.Live) return "Your ride is live"
    val day = next.startsAt.atZone(ZoneId.systemDefault()).toLocalDate()
    return when (ChronoUnit.DAYS.between(LocalDate.now(), day)) {
        in Long.MIN_VALUE..0L -> "Ready for today?"
        1L -> "Ready for tomorrow?"
        in 2L..6L -> "Ready for ${next.startsAt.format("EEEE")}?"
        else -> "Your next ride is waiting"
    }
}

@Composable
private fun Choices(shown: Shown, invites: Int, onPick: (Shown) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        @Composable
        fun choice(what: Shown, icon: Int, text: String) {
            val isOn = shown == what
            Chip(isOn, { onPick(what) }, Modifier.semantics { selected = isOn }) {
                Symbol(icon, size = 18.dp)
                Text(text)
            }
        }
        choice(Shown.Upcoming, R.drawable.ic_compass, "Upcoming")
        if (invites > 0) {
            val text = if (invites == 1) "1 invitation" else "$invites invitations"
            choice(Shown.Invites, R.drawable.ic_user_plus, text)
        }
        choice(Shown.Past, R.drawable.ic_flag, "Past rides")
    }
}

/** Large cards next to each other. The edge of the next one shows that there are more. */
@Composable
private fun Cards(
    rides: List<RideSummary>, height: Dp, card: @Composable (RideSummary) -> Unit,
) {
    HorizontalPager(
        rememberPagerState { rides.size },
        contentPadding = PaddingValues(start = 14.dp, end = if (rides.size > 1) 34.dp else 14.dp),
        pageSpacing = 10.dp,
        key = { rides.getOrNull(it)?.id ?: it },
    ) { page -> rides.getOrNull(page)?.let { card(it) } }
}

/** So much of a large card is behind the tabs. */
private val behindTabs = 78.dp

@Composable
private fun Upcoming(
    ride: RideSummary,
    /** With its riders. Only for the first one. */
    full: Ride?,
    route: Route?,
    height: Dp,
    /** This phone is connected to the live ride. */
    isConnected: Boolean,
    open: (Address) -> Unit,
) {
    val isLive = ride.status == RideStatus.Live
    PhotoCard(
        ride.scenery, ride.title, Modifier.press { open(RidePage(ride.id)) },
        facts = listOfNotNull(
            ride.roadKm?.let { Fact(R.drawable.ic_route, "$it km") },
            route?.let {
                Fact(
                    R.drawable.ic_clock, Duration.ofSeconds(it.seconds.toLong()).asRideTime(),
                )
            } ?: ride.hostName?.let { Fact(R.drawable.ic_crown, it) },
        ),
        height = height,
        covered = behindTabs,
        top = {
            Tag(if (isLive) "Live now" else ride.startsAt.asRideDate(), hasDot = true)
            HelmetStack(
                full?.details?.members.orEmpty(), most = 3,
                count = "${ride.riderCount}/${ride.maxRiders}",
            )
        },
    ) {
        val waiting = full?.details?.requestCount ?: 0
        if (waiting > 0) {
            Tag(
                joinText(waiting),
                Modifier.padding(top = 4.dp).press { open(Requests(ride.id)) }, isWhite = true,
            )
        }
        if (isConnected) GoButton("Back to the live map", { open(LivePage(ride.id)) })
    }
}

@Composable
private fun Invitation(ride: RideSummary, height: Dp, open: (Address) -> Unit) = PhotoCard(
    ride.scenery, ride.title, Modifier.press { open(RidePage(ride.id)) },
    facts = listOfNotNull(
        ride.roadKm?.let { Fact(R.drawable.ic_route, "$it km") },
        Fact(R.drawable.ic_users, ride.placesLeft),
    ),
    height = height, covered = behindTabs,
    top = { Tag(ride.startsAt.asRideDate(), hasDot = true) },
) { Text("${ride.hostName ?: "A rider"} invites you", style = Type.strong) }

@Composable
private fun Finished(ride: RideSummary, height: Dp, open: (Address) -> Unit) = PhotoCard(
    ride.scenery, ride.title, Modifier.press { open(RidePage(ride.id)) },
    facts = listOfNotNull(
        ride.roadKm?.let { Fact(R.drawable.ic_route, "$it km") },
        Fact(R.drawable.ic_users, ride.riders),
    ),
    height = height, covered = behindTabs,
    top = { Tag(ride.startsAt.format("EEEdMMM")) },
)

private fun joinText(count: Int) =
    if (count == 1) "1 rider wants to join" else "$count riders want to join"

/** Riders who asked the host to join. */
@Composable
fun WaitingRiders(count: Int, onClick: () -> Unit) =
    OpenRow(R.drawable.ic_user_plus, joinText(count), onClick = onClick)

@Composable
private fun NoRide(height: Dp, title: String, text: String) {
    val tabs = LocalTabs.current
    PhotoCard(
        R.drawable.ride_rider, title, Modifier.padding(horizontal = 14.dp), height = height,
        covered = behindTabs,
    ) {
        Text(text, Modifier.padding(bottom = 6.dp))
        GoButton("Plan a ride", tabs.plan)
        GoButton("Find rides near me", { tabs.open(Tab.Explore) }, kind = Go.Quiet)
    }
}
