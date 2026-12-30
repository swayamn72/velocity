package com.swayamn72.velocity.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.routeOf
import com.swayamn72.velocity.map.routeThrough
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.metersTo
import com.swayamn72.velocity.rides.Ride
import com.swayamn72.velocity.rides.RideDetails
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.Role
import com.swayamn72.velocity.rides.ride
import com.swayamn72.velocity.voice.VoiceChannel
import com.swayamn72.velocity.voice.Walkie
import java.time.Instant
import java.util.UUID
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.Request

/**
 * A live ride on this phone: the connection, everyone's location and the signals. It belongs to
 * `Session`, not to a page, so it goes on when the map is closed.
 *
 * All of it runs on the main thread, one thing at a time.
 */
class LiveRide(
    val rideId: String,
    private val myId: String,
    private val api: ApiClient,
    private val choices: Choices,
    private val phone: RidePhone,
    private val scope: CoroutineScope,
    private val now: () -> Instant = Instant::now,
    private val openSocket: (Request) -> LiveSocket,
) {
    sealed interface State {
        data object Connecting : State
        data object Connected : State
        data object Reconnecting : State
        data class Over(val reason: Reason) : State
    }

    enum class Reason { Ended, Removed, OpenedElsewhere, Stopped }

    /** A signal from this phone. It stays for a while after it was sent, so the rider sees it. */
    data class Outgoing(val id: String, val kind: SignalKind, val state: State = State.Sending) {
        enum class State { Sending, Sent, Failed }
    }

    val walkie = Walkie(phone.audio, scope, now) { socket?.send(it) }

    var state by mutableStateOf<State>(State.Connecting)
        private set
    var ride by mutableStateOf<Ride?>(null)
        private set
    var locations by mutableStateOf(emptyMap<String, LiveLocation>())
        private set

    /** Newest first. */
    var signals by mutableStateOf(emptyList<Signal>())
        private set
    var outgoing by mutableStateOf(emptyList<Outgoing>())
        private set
    var isLocationAllowed by mutableStateOf(true)
        private set

    /** Riders who fell behind, with their distance in metres to the nearest other rider. */
    var separated by mutableStateOf(emptyMap<String, Double>())
        private set

    /** The road that everyone follows, once it is loaded. */
    var route by mutableStateOf<Route?>(null)
        private set
    var track by mutableStateOf<RouteTrack?>(null)
        private set

    /** The way for this rider. After a wrong turn it leads back, while `route` stays the same. */
    var way by mutableStateOf<Route?>(null)
        private set

    /** Where this rider is on that way. */
    var progress by mutableStateOf<Guide.Progress?>(null)
        private set

    /** This rider's phone knows better than the backend where it is. */
    var myPoint by mutableStateOf<Point?>(null)
        private set

    /** Which way they ride, in degrees from north. */
    var myHeading by mutableStateOf(0.0)
        private set

    /** How far along the road each rider is, in metres. Riders who left the road aren't in it. */
    var along by mutableStateOf(emptyMap<String, Double>())
        private set

    /** Set after a possible crash. Help is sent at this time, unless the rider says they're OK. */
    var crashDeadline by mutableStateOf<Instant?>(null)
        private set

    /** Signals the rider has closed on this phone. */
    private var dismissed by mutableStateOf(emptySet<String>())

    /** Spoken directions. Remembered for the next ride. */
    var isSpeaking: Boolean
        get() = choices[SPEAKING] != "off"
        set(value) {
            choices[SPEAKING] = if (value) null else "off"
            if (!value) phone.beQuiet()
        }

    private val log = DistanceLog(choices)
    private var distance = log[rideId]
    private var savedMeters = distance.meters
    private var socket: LiveSocket? = null
    private val rule = SharingRule()
    private val groupWatch = GroupWatch()
    private val crashRule = CrashRule()
    private var guide: Guide? = null
    private var crashTimer: Job? = null
    private var lastFix: Fix? = null
    private var loop: Job? = null
    private val sending = mutableMapOf<String, Job>()

    /** The places of `route`, to notice when the host changes them. */
    private var routePlaces: List<Point> = emptyList()
    private var isLoadingRoute = false
    private var offRoadSince: Instant? = null

    val isOver get() = state is State.Over

    fun start() {
        loop = scope.launch { run() }
    }

    /**
     * Shares the location with the group. Called again when the rider comes back from the
     * settings of the phone, because they may have allowed it there.
     */
    fun share() {
        if (isOver) return
        isLocationAllowed = phone.follow(ride?.title ?: "Live ride", ::share)
        if (isLocationAllowed && choices[CrashRule.SETTING] == "on") {
            phone.feel { crashRule.hit(it, now()) }
        }
    }

    /** The rider no longer wants to share. They stay in the ride. */
    fun stop() = finish(Reason.Stopped)

    private fun finish(reason: Reason) {
        if (isOver) return
        walkie.turnOff()
        phone.beQuiet()
        phone.stop()
        state = State.Over(reason)
        imOK()
        separated = emptyMap()
        log[rideId] = distance
        scope.launch { log.sendAll(api) }
        locations = emptyMap()
        along = emptyMap()
        socket?.close()
        socket = null
        sending.values.forEach { it.cancel() }
        sending.clear()
        outgoing = emptyList()
        loop?.cancel()
    }

    // The connection

    /** Connects, and connects again whenever the signal is lost. */
    private suspend fun run() {
        var failures = 0
        while (!isOver) {
            var open: LiveSocket? = null
            try {
                // Fetches what was missed. It also renews the access token if it has expired,
                // which the live connection can't do by itself.
                reload()
                if (isOver) return
                open = openSocket(api.liveRequest("/rides/$rideId/live"))
                socket = open
                rule.reset()
                while (!isOver) {
                    when (val message = open.receive()) {
                        is SocketMessage.Text -> handle(message.text)
                        is SocketMessage.Sound -> walkie.received(message.data)
                    }
                    failures = 0
                }
            } catch (error: ApiError.Refused) {
                if (error.name == "not_found") finish(Reason.Removed)
                if (error.name == "wrong_ride_state") finish(Reason.Ended)
            } catch (_: ApiError) {
                // No signal. Try again below.
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The connection was lost.
            } finally {
                open?.close()
            }
            if (isOver) return
            socket = null
            walkie.disconnected()
            state = State.Reconnecting
            failures += 1
            // 1, 2, 4, 8 and then every 16 seconds, at slightly different moments so that not
            // every phone comes back at once after a problem with the backend.
            val seconds = 2.0.pow(minOf(failures - 1, 4)) * Random.nextDouble(0.8, 1.2)
            delay((seconds * 1000).toLong())
        }
    }

    private suspend fun reload() {
        val new = api.ride(rideId)
        val details = new.details ?: return finish(Reason.Removed)
        if (new.status != RideStatus.Live) return finish(Reason.Ended)
        val loaded = api.signals(rideId)
        if (isOver) return
        // Something may have arrived over the connection while this was loading.
        val known = loaded.map { it.id }.toSet()
        signals = (signals.filter { it.id !in known } + loaded).sortedByDescending { it.createdAt }
        val before = ride?.details
        if (before != null && details.regroup != null && details.regroup != before.regroup) {
            phone.alert("Regroup at ${details.regroup.name}", "regroup-$rideId")
        }
        ride = new
        val members = details.members.map { it.userId }.toSet()
        locations = locations.filterKeys { it in members }
        along = along.filterKeys { it in members }
        if (!canUseClosedChannel) walkie.choose(VoiceChannel.Group)
        scope.launch { loadRoute(details) }
    }

    /** Loads again in the background. If that fails, the next message or connection does it. */
    private fun reloadLater() {
        scope.launch {
            try {
                reload()
            } catch (_: ApiError) {
            }
        }
    }

    private fun handle(text: String) {
        val message = try {
            ApiClient.json.decodeFromString<LiveMessage>(text)
        } catch (_: SerializationException) {
            return
        }
        val rider = message.userId
        val channel = message.channel
        when (message.type) {
            "snapshot" -> {
                state = State.Connected
                walkie.connected()
                locations = emptyMap()
                add(message.locations)
                // Catches a signal sent just before this connection was ready.
                reloadLater()
            }
            "locations" -> add(message.locations)
            "signal" -> message.signal?.let(::add)
            "signal_over" -> signals = signals.filter { it.id != message.id }
            "members_changed" -> reloadLater()
            "talking" -> if (rider != null && channel != null) walkie.talking(rider, channel)
            "talk_ended" ->
                if (rider != null && channel != null) walkie.stoppedTalking(rider, channel)
            "talk_allowed" -> walkie.talkAllowed()
            "talk_refused" -> walkie.talkRefused(message.by)
            "talk_over" -> walkie.talkOver()
            "ride_ended" -> finish(Reason.Ended)
            "removed" -> finish(Reason.Removed)
            "replaced" -> finish(Reason.OpenedElsewhere)
        }
    }

    /** Only when this rider is in it, with someone to talk to. */
    val canUseClosedChannel: Boolean
        get() {
            val inside = ride?.details?.members.orEmpty().filter { it.inClosedChannel == true }
            return inside.size > 1 && inside.any { it.userId == myId }
        }

    private fun add(new: List<LiveLocation>) {
        locations = locations + new.associateBy { it.userId }
        for (location in new) {
            val place = place(location)
            along = if (place == null) along - location.userId else along + place
            // Without its own GPS reading, the phone uses what the backend knows.
            if (location.userId == myId && lastFix == null) {
                location.heading?.let { myHeading = it.toDouble() }
                showWay(location.point)
            }
        }
        checkGroup()
    }

    // Along the route

    private suspend fun loadRoute(details: RideDetails) {
        if (details.route == routePlaces || isLoadingRoute) return
        isLoadingRoute = true
        val new = try {
            api.routeOf(rideId, details.route)
        } catch (_: ApiError) {
            // Without signal it is tried again when the ride is loaded again.
            null
        } finally {
            isLoadingRoute = false
        }
        if (new == null || isOver) return
        routePlaces = details.route
        route = new
        track = RouteTrack.of(new)
        along = emptyMap()
        along = locations.values.mapNotNull(::place).toMap()
        follow(new, details.namesAfterStart)
    }

    private fun follow(new: Route, names: List<String>) {
        guide = Guide.of(new, names)
        way = new
        progress = guide?.progress
        myPoint?.let(::showWay)
    }

    private fun showWay(point: Point) {
        myPoint = point
        val guide = guide ?: return
        val words = guide.moved(point)
        progress = guide.progress
        if (words != null) say(words)
        if (!guide.progress.isOffRoad) {
            offRoadSince = null
            return
        }
        // Not at once, because GPS is sometimes wrong for a moment.
        val now = now()
        val since = offRoadSince ?: now.also { offRoadSince = it }
        if (seconds(since, now) <= 12) return
        offRoadSince = now.plusSeconds(20)
        scope.launch { findNewWay(point) }
    }

    /** From here to the places that are left. */
    private suspend fun findNewWay(point: Point) {
        val details = ride?.details ?: return
        val left = guide?.progress?.stopsLeft ?: return
        if (left == 0) return
        val new = try {
            api.routeThrough(listOf(point) + details.route.takeLast(left))
        } catch (_: ApiError) {
            return
        }
        if (isOver) return
        follow(new, details.namesAfterStart.takeLast(left))
        progress?.step?.let { say("New way. ${it.text}") }
    }

    private fun say(text: String) {
        if (isSpeaking) phone.say(text)
    }

    private fun place(location: LiveLocation): Pair<String, Double>? =
        track?.position(location.point, along[location.userId])
            ?.let { location.userId to it.along }

    fun gap(rider: String): Gap? {
        val mine = locations[myId] ?: return null
        val theirs = locations[rider] ?: return null
        return Gap.of(along[myId], along[rider], mine.point.metersTo(theirs.point))
    }

    /** Empty for a rider who is off the route or without signal. */
    fun arrival(rider: String, now: Instant): Instant? {
        val track = track ?: return null
        val along = along[rider] ?: return null
        if (locations[rider]?.isOld(now) != false) return null
        return now.plusSeconds(track.secondsLeft(along).toLong())
    }

    /** The lead, or the host when nobody was chosen. */
    val leader: String?
        get() {
            val members = ride?.details?.members.orEmpty()
            return (members.find { it.role == Role.Lead } ?: members.find { it.role == Role.Host })
                ?.userId
        }

    /** Also runs while nothing arrives, because the wait before an alert goes on. */
    fun checkGroup() {
        val before = separated.keys
        separated = groupWatch.update(locations.values, now())
        for (rider in separated.keys - before - myId) {
            phone.alert("${name(rider)} has fallen behind", "behind-$rider")
        }
    }

    val canRegroup: Boolean
        get() {
            val role = ride?.details?.members?.find { it.userId == myId }?.role
            return role == Role.Host || role == Role.Lead
        }

    suspend fun setRegroup(place: Place?) {
        ride = api.setRegroup(place, rideId)
    }

    // My location

    @Serializable
    private data class MyLocation(
        val type: String, val lat: Double, val lng: Double, val heading: Int? = null,
    )

    private fun share(fix: Fix) {
        if (isOver) return
        lastFix = fix
        val isMoving = fix.speed > 1 && fix.course >= 0
        if (isMoving) myHeading = fix.course
        if (fix.accuracy in 0.0..60.0) showWay(fix.point)
        distance = distance.plus(fix)
        if (crashRule.moved(fix.speed, fix.time)) askIfOK()
        // Now and then, in case the app is closed or the phone runs out of battery.
        if (distance.meters - savedMeters > 500) {
            savedMeters = distance.meters
            log[rideId] = distance
        }
        val socket = socket ?: return
        if (state != State.Connected || !rule.shouldSend(fix, now())) return
        val message = MyLocation(
            "location", fix.point.lat, fix.point.lng,
            if (isMoving) fix.course.toInt() % 360 else null,
        )
        socket.send(SocketMessage.Text(ApiClient.json.encodeToString(message)))
    }

    // Signals

    /**
     * The signals to show on the map: from others, not closed, help first. Fuel and stop are
     * only interesting for a while.
     */
    fun visibleSignals(now: Instant): List<Signal> = signals.filter {
        it.userId != myId && it.id !in dismissed &&
            (it.kind == SignalKind.Help || seconds(it.createdAt, now) < 15 * 60)
    }.sortedByDescending { it.kind == SignalKind.Help }

    fun dismiss(signal: Signal) {
        dismissed = dismissed + signal.id
    }

    private fun member(rider: String) = ride?.details?.members?.find { it.userId == rider }

    /** Empty for riders who show a helmet. */
    fun photo(rider: String) = member(rider)?.photoId

    fun name(rider: String) = member(rider)?.displayName ?: "A rider"

    private fun add(signal: Signal) {
        if (signals.any { it.id == signal.id }) return
        signals = listOf(signal) + signals
        if (signal.userId != myId) phone.alert(signal.kind.message(name(signal.userId)), signal.id)
    }

    /** Keeps trying until the signal arrives, the rider cancels or the ride is over. */
    fun send(kind: SignalKind) {
        val id = UUID.randomUUID().toString()
        outgoing = outgoing + Outgoing(id, kind)
        sending[id] = scope.launch {
            while (isActive) {
                // The newest known location, but not an old one from before a long gap.
                val fix = lastFix?.takeIf { seconds(it.time, now()) < 300 }
                val point = if (kind == SignalKind.Help) fix?.point else null
                try {
                    api.sendSignal(id, kind, point, rideId)
                    break
                } catch (error: ApiError) {
                    if (error is ApiError.Refused && error.name !in TRY_AGAIN) {
                        mark(id, Outgoing.State.Failed)
                        return@launch
                    }
                    delay(3_000)
                }
            }
            // Tapped twice? One confirmation is enough.
            outgoing = outgoing.filter { it.kind != kind || it.state != Outgoing.State.Sent }
            mark(id, Outgoing.State.Sent)
            // Help stays until the rider says that they're OK.
            if (kind == SignalKind.Help) return@launch
            delay(CONFIRM_FOR)
            outgoing = outgoing.filter { it.id != id }
        }
    }

    private fun mark(id: String, state: Outgoing.State) {
        outgoing = outgoing.map { if (it.id == id) it.copy(state = state) else it }
    }

    /** Stops sending it, or takes away the message about it. */
    fun cancel(signal: Outgoing) {
        sending.remove(signal.id)?.cancel()
        outgoing = outgoing.filter { it.id != signal.id }
    }

    /** This rider asked for help, and hasn't said that they're OK again. */
    val myHelp: Outgoing?
        get() = outgoing.lastOrNull { it.kind == SignalKind.Help }
            ?: signals.find { it.userId == myId && it.kind == SignalKind.Help }
                ?.let { Outgoing(it.id, SignalKind.Help, Outgoing.State.Sent) }

    /** "I'm OK now". The group is told, because someone may already be on the way. */
    suspend fun takeBack(help: Outgoing) {
        sending[help.id]?.cancel()
        api.takeBackSignal(help.id, rideId)
        signals = signals.filter { it.id != help.id }
        cancel(help)
    }

    // After a possible crash

    /** Gives the rider half a minute to say they're OK. After that the group is told. */
    fun askIfOK() {
        if (crashDeadline != null || isOver) return
        crashDeadline = now().plusSeconds(CRASH_WAIT)
        phone.alert(
            "Are you OK? Open Velocity, or help is asked in $CRASH_WAIT seconds.", "crash",
        )
        crashTimer = scope.launch {
            delay(CRASH_WAIT * 1000)
            crashDeadline = null
            send(SignalKind.Help)
        }
    }

    fun imOK() {
        crashTimer?.cancel()
        crashTimer = null
        crashDeadline = null
    }

    /** Doesn't wait for the countdown. */
    fun helpNow() {
        imOK()
        send(SignalKind.Help)
    }

    companion object {
        private const val SPEAKING = "spoken_directions"
        private const val CRASH_WAIT = 30L

        /** Milliseconds. Riders can't always look at once. */
        private const val CONFIRM_FOR = 60_000L

        /** After these answers it may work a moment later. */
        private val TRY_AGAIN = setOf("internal", "too_many_requests")
    }
}

/** The stops and the destination, in order. */
val RideDetails.namesAfterStart get() = (stops + end).map { it.name }
