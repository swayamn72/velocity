package com.swayamn72.velocity.live

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.RiderContacts
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.InCard
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.MapPage
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.WordButton
import com.swayamn72.velocity.design.floating
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.design.rememberAsync
import com.swayamn72.velocity.explore.NearbyScreen
import com.swayamn72.velocity.explore.openLink
import com.swayamn72.velocity.map.MapFocus
import com.swayamn72.velocity.map.MapMarker
import com.swayamn72.velocity.map.VelocityMap
import com.swayamn72.velocity.map.googleMapsWay
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.PlacePicker
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.rides.RideAction
import com.swayamn72.velocity.rides.change
import com.swayamn72.velocity.rides.focus
import com.swayamn72.velocity.rides.placesOnTheWay
import com.swayamn72.velocity.voice.WalkieView
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the map shows until the rider moves it. */
private enum class Shown { Me, Group, Free }

/** Pages that open on top of the live map. */
private enum class OnTop { Riders, Nearby, Regroup }

/** Opens the live ride. Going back to it shows the same one again. */
@Composable
fun LiveScreen(session: Session, ride: String, open: (Address) -> Unit, onBack: () -> Unit) {
    LaunchedEffect(ride) { session.goLive(ride) }
    val live = session.live?.takeIf { it.rideId == ride } ?: return
    val askForPermissions = rememberPermissions { live.share() }
    LaunchedEffect(live) { askForPermissions() }
    // Again after coming back from the settings of the phone.
    LifecycleResumeEffect(live) {
        live.share()
        onPauseOrDispose {}
    }
    val state = live.state
    if (state is LiveRide.State.Over) Goodbye(live, state.reason, onBack)
    else OnTheRoad(session, live, open, onBack)
}

/** Android asks only for those that the rider hasn't answered yet. */
@Composable
private fun rememberPermissions(onAnswer: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(RequestMultiplePermissions()) { onAnswer() }
    return {
        launcher.launch(
            listOfNotNull(
                ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION,
                POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 },
            ).toTypedArray(),
        )
    }
}

/**
 * The screen for the road: the next turn, the group on the map, and large buttons to talk and to
 * ask for fuel, a stop or help.
 */
@Composable
private fun OnTheRoad(
    session: Session, live: LiveRide, open: (Address) -> Unit, onBack: () -> Unit,
) {
    val myId = session.profile?.id
    val context = LocalContext.current
    var shown by remember { mutableStateOf(Shown.Me) }
    var spot by remember { mutableStateOf<Point?>(null) }
    var focusCount by remember { mutableIntStateOf(0) }
    var onTop by remember { mutableStateOf<OnTop?>(null) }
    var question by remember { mutableStateOf<Question?>(null) }
    // Goes on now and then, so that old locations fade.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(live) {
        while (true) {
            now = Instant.now()
            live.checkGroup()
            delay(15_000)
        }
    }
    KeepScreenOn()
    Feedback(live)
    Ask(question) { question = null }

    fun show(point: Point) {
        shown = Shown.Free
        spot = point
        focusCount++
    }

    var newRegroup by remember { mutableStateOf<Place?>(null) }
    val setRegroup = rememberAsync { live.setRegroup(newRegroup) }
    when (onTop) {
        OnTop.Riders -> return GroupList(live, myId, { onTop = null }) {
            onTop = null
            show(it)
        }
        OnTop.Nearby -> return NearbyScreen(session) { onTop = null }
        OnTop.Regroup -> return PlacePicker(
            session, "Regroup at", live.ride?.details?.regroup?.point ?: live.myPoint,
            { onTop = null },
        ) {
            onTop = null
            newRegroup = it
            setRegroup.start()
        }
        null -> Unit
    }

    val menu = Menu(
        session, live, onAsk = { question = it }, onOpen = { onTop = it },
        openLink = context::openLink, onStop = onBack,
    )
    val help = live.myHelp
    val progress = live.progress
    MapPage(
        map = { covered ->
            VelocityMap(
                live.focus(shown, spot, now), covered,
                focusCount = focusCount,
                markers = markers(session, live, now),
                line = (live.way ?: live.route)?.points.orEmpty(),
                onDrag = { shown = Shown.Free },
            )
        },
        freeMap = 150.dp,
        top = {
            if (help != null) {
                HelpBanner(help.state)
            } else if (progress != null) {
                TurnCard(progress, live.isSpeaking) { live.isSpeaking = !live.isSpeaking }
            }
            InCard {
                Notices(
                    live, now, isHost = live.ride?.hostId == myId, onShow = ::show,
                    onContacts = {
                        open(RiderContacts(live.rideId, it.userId, live.name(it.userId)))
                    },
                    onClearRegroup = {
                        newRegroup = null
                        setRegroup.start()
                    },
                )
            }
        },
        leftButton = {
            RoundButton(
                R.drawable.ic_chevron_down, "Close the map", onBack, size = 52.dp, floats = true,
            )
        },
        buttons = {
            val isMe = shown == Shown.Me
            RoundButton(
                if (isMe) R.drawable.ic_users else R.drawable.ic_locate_fixed,
                if (isMe) "Show the whole group" else "Show where I am",
                {
                    shown = if (isMe) Shown.Group else Shown.Me
                    focusCount++
                },
                size = 52.dp, floats = true,
            )
        },
    ) {
        if (help != null) {
            MyHelpCard(session, live, help)
            return@MapPage
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val news = live.groupNews(myId, now)
            ItemRow(
                news.text,
                Modifier
                    .weight(1f)
                    .testTag("group")
                    .press { onTop = OnTop.Riders }
                    .heightIn(min = 48.dp),
                progress?.let { it.stop?.text(it, now) },
                start = {
                    val rider = news.rider ?: myId
                    if (rider != null) RiderPicture(rider, live.photo(rider), size = 48.dp)
                },
            )
            RoundButton(R.drawable.ic_ellipsis, "More", { question = menu.more() })
        }
        WalkieView(live)
        // Large, because riders wear gloves.
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            SignalButton(SignalKind.Fuel, Modifier.weight(1f)) { live.send(SignalKind.Fuel) }
            SignalButton(SignalKind.Stop, Modifier.weight(1f)) { live.send(SignalKind.Stop) }
            SignalButton(SignalKind.Help, Modifier.weight(1f)) {
                question = askForHelp {
                    live.send(SignalKind.Help)
                    shown = Shown.Group
                    focusCount++
                }
            }
        }
    }
}

/** The screen must not go dark while the rider reads the next turn. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** The phone shakes a little when a signal arrives, and when one was sent. */
@Composable
private fun Feedback(live: LiveRide) {
    val shake = LocalHapticFeedback.current
    val arrived = live.signals.firstOrNull()?.id
    val sent = live.outgoing.lastOrNull { it.state == LiveRide.Outgoing.State.Sent }?.id
    LaunchedEffect(arrived) {
        if (arrived != null) shake.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    LaunchedEffect(sent) {
        if (sent != null) shake.performHapticFeedback(HapticFeedbackType.Confirm)
    }
}

// The map

private fun LiveRide.focus(shown: Shown, spot: Point?, now: Instant): MapFocus {
    val me = myPoint
    if (shown == Shown.Free && spot != null) return MapFocus.Spot(spot, 15.0)
    if (shown == Shown.Me && me != null) return MapFocus.Follow(me, myHeading)
    val riders = locations.values.filter { !it.isOld(now) }.map { it.point } + listOfNotNull(me)
    val places = riders.ifEmpty { ride?.details?.route.orEmpty() }
    return if (places.isEmpty()) MapFocus.Country else MapFocus.Places(places)
}

private fun markers(session: Session, live: LiveRide, now: Instant): List<MapMarker> = buildList {
    live.ride?.details?.let { addAll(it.placesOnTheWay()) }
    val myId = session.profile?.id
    for (location in live.locations.values.sortedBy { it.userId }) {
        val rider = location.userId
        if (rider == myId) continue
        val isOld = location.isOld(now)
        val name = live.name(rider)
        val needsHelp = live.signals.any { it.userId == rider && it.kind == SignalKind.Help }
        val isLeader = rider == live.leader
        val spoken = listOfNotNull(
            name, "leads the ride".takeIf { isLeader }, "needs help".takeIf { needsHelp },
            "no signal".takeIf { isOld },
        ).joinToString(", ")
        add(
            MapMarker("rider-$rider", location.point, spoken, order = if (needsHelp) 6 else 4) {
                RiderMarker(rider, live.photo(rider), name, isLeader, isOld, needsHelp)
            },
        )
    }
    val me = live.myPoint
    if (me != null && myId != null) {
        add(
            MapMarker("me", me, "You", order = 5) {
                RiderMarker(
                    myId, session.profile?.photoId, "You", isLeader = myId == live.leader,
                    needsHelp = live.myHelp != null,
                )
            },
        )
    }
}

// What is happening

@Composable
private fun Notices(
    live: LiveRide, now: Instant, isHost: Boolean, onShow: (Point) -> Unit,
    onContacts: (Signal) -> Unit, onClearRegroup: () -> Unit,
) {
    val context = LocalContext.current
    when (live.state) {
        LiveRide.State.Connecting ->
            ItemRow(R.drawable.ic_radio, "Connecting…", Modifier.floating())
        LiveRide.State.Reconnecting -> ItemRow(
            R.drawable.ic_wifi_off, "No connection. Trying again…", Modifier.floating(),
        )
        else -> Unit
    }
    if (!live.isLocationAllowed) {
        ItemRow(
            R.drawable.ic_map_pin, "The group can't see you", Modifier.floating(),
            "Allow location in Settings.",
        )
    }
    live.outgoing.filter { it.kind != SignalKind.Help }.forEach { signal ->
        ItemRow(signal.kind.icon, signal.message, Modifier.floating()) {
            val isSending = signal.state == LiveRide.Outgoing.State.Sending
            WordButton(if (isSending) "Cancel" else "OK", { live.cancel(signal) })
        }
    }
    live.visibleSignals(now).take(2).forEach { signal ->
        SignalCard(
            signal, live.name(signal.userId), away = live.gap(signal.userId)?.text, now,
            point = live.locations[signal.userId]?.point ?: signal.point,
            onShow,
            onContacts = if (signal.kind == SignalKind.Help && isHost) {
                { onContacts(signal) }
            } else {
                null
            },
            onHide = { live.dismiss(signal) },
        )
    }
    live.ride?.details?.regroup?.let { place ->
        ItemRow(R.drawable.ic_users, "Regroup at ${place.name}", Modifier.floating()) {
            if (live.canRegroup) {
                WordButton("Clear", onClearRegroup)
            } else {
                WordButton("Way there", {
                    googleMapsWay(listOf(place.point))?.let(context::openLink)
                })
            }
        }
    }
}

private val LiveRide.Outgoing.message
    get() = when (state) {
        LiveRide.Outgoing.State.Sending -> "Sending ${kind.label}…"
        LiveRide.Outgoing.State.Sent -> "${kind.label} sent to the group"
        LiveRide.Outgoing.State.Failed -> "${kind.label} wasn't sent"
    }

/** Something about the group, and who it is about. */
private class News(val text: String, val rider: String? = null)

/** The one thing about the group that matters most now. */
private fun LiveRide.groupNews(me: String?, now: Instant): News {
    val alone = separated.maxByOrNull { it.value }
    if (alone != null) {
        val distance = alone.value.asDistance()
        return if (alone.key == me) News("You're $distance from the group", me)
        else News("${name(alone.key)} is $distance from the group", alone.key)
    }
    val others = locations.values.filter { it.userId != me }
    val current = others.filter { !it.isOld(now) }
    val last = current
        .mapNotNull { rider -> (gap(rider.userId) as? Gap.Behind)?.let { rider.userId to it.meters } }
        .maxByOrNull { it.second }
    if (last != null) {
        return News("${name(last.first)} is ${last.second.asDistance()} behind", last.first)
    }
    return when {
        others.isEmpty() -> News("Only you are on the map")
        current.isEmpty() -> News("The others have no signal", others.first().userId)
        current.size == 1 -> News("1 rider is with you", current.first().userId)
        else -> News("${current.size} riders are with you", current.first().userId)
    }
}

@Composable
private fun SignalButton(kind: SignalKind, modifier: Modifier, onClick: () -> Unit) {
    val isHelp = kind == SignalKind.Help
    val ink = if (isHelp) Color.White else Theme.colours.ink
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(
            modifier
                .press(onClick = onClick)
                .background(
                    if (isHelp) Theme.colours.help else Theme.box, RoundedCornerShape(24.dp),
                )
                .heightIn(min = 82.dp)
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Symbol(kind.icon, size = 27.dp)
            Text(kind.label, style = Type.strong)
        }
    }
}

// Questions

/** Asks once more, because a wrong tap would worry the whole group. */
private fun askForHelp(onSend: () -> Unit) = Question(
    "Ask the group for help?",
    "Everyone in the ride is told where you are, and the host can see your emergency contacts.",
    listOf(
        Question.Choice(
            "Send help", R.drawable.ic_triangle_alert, Go.Help, opens = true,
        ) { onSend() },
    ),
)

/** Everything that isn't needed often. */
private class Menu(
    private val session: Session, private val live: LiveRide,
    private val onAsk: (Question) -> Unit, private val onOpen: (OnTop) -> Unit,
    private val openLink: (String) -> Unit, private val onStop: () -> Unit,
) {
    fun more(): Question {
        val choices = buildList {
            add(
                Question.Choice("Fuel, food and repair nearby", R.drawable.ic_fuel, opens = true) {
                    onOpen(OnTop.Nearby)
                },
            )
            if (live.canRegroup) {
                add(
                    Question.Choice(
                        "Choose where to regroup", R.drawable.ic_users, opens = true,
                    ) { onOpen(OnTop.Regroup) },
                )
            }
            val left = live.progress?.stopsLeft ?: 1
            googleMapsWay(live.ride?.details?.route.orEmpty().takeLast(left))?.let { way ->
                add(
                    Question.Choice(
                        "See traffic in Google Maps", R.drawable.ic_navigation, opens = true,
                    ) { openLink(way) },
                )
            }
            add(
                Question.Choice(
                    "Stop sharing my location", R.drawable.ic_map_pin, opens = true,
                ) { onAsk(stopSharing()) },
            )
            if (live.ride?.hostId == session.profile?.id) {
                add(
                    Question.Choice("End the ride", R.drawable.ic_flag, opens = true) {
                        onAsk(endRide())
                    },
                )
            }
        }
        return Question("On the road", choices = choices, cancel = "Back to the map")
    }

    private fun stopSharing() = Question(
        "Stop sharing your location?",
        "You also won't get signals from the group. You stay in the ride.",
        listOf(
            Question.Choice("Stop sharing", kind = Go.Main, opens = true) {
                live.stop()
                onStop()
            },
        ),
    )

    private fun endRide() = Question(
        "End the ride for everyone?", "Nobody shares their location after that.",
        listOf(
            Question.Choice("End ride", kind = Go.Main) {
                session.api.change(live.rideId, RideAction.End)
            },
        ),
    )
}

@Composable
private fun Goodbye(live: LiveRide, reason: LiveRide.Reason, onBack: () -> Unit) {
    val title = when (reason) {
        LiveRide.Reason.Ended -> "The ride has ended"
        LiveRide.Reason.Removed -> "You're no longer in this ride"
        LiveRide.Reason.OpenedElsewhere -> "The live map was opened again"
        LiveRide.Reason.Stopped -> "You stopped sharing"
    }
    Page(live.ride?.title ?: "Ride", onBack, Leave.Close) {
        item {
            Nothing(R.drawable.ic_flag, title, "Your location is no longer shared.") {
                GoButton("Back to the ride", onBack)
            }
        }
    }
}
