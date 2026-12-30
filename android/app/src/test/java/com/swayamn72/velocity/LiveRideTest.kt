package com.swayamn72.velocity

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.Reply
import com.swayamn72.velocity.live.CrashRule
import com.swayamn72.velocity.live.DistanceLog
import com.swayamn72.velocity.live.Fix
import com.swayamn72.velocity.live.LiveRide
import com.swayamn72.velocity.live.LiveRide.Outgoing
import com.swayamn72.velocity.live.LiveRide.Reason
import com.swayamn72.velocity.live.LiveRide.State
import com.swayamn72.velocity.live.SignalKind
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.voice.VoiceChannel
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** One live ride against a pretend backend. Time is pretended too, so nothing really waits. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveRideTest {
    private val start = Instant.parse("2027-01-10T00:30:00Z")
    private val phone = FakePhone()
    private val choices = Choices()
    private val sockets = mutableListOf<FakeSocket>()
    private val requests = mutableListOf<Request>()

    // The backend
    private var status = "live"
    private var signals = "[]"
    private var isOffline = false
    private val signalIds = mutableListOf<String>()
    private val takenBack = mutableListOf<String>()
    private val distances = mutableListOf<String>()
    private val newWays = mutableListOf<String>()

    private val api = ApiClient("https://test.invalid", MemoryTokenStore("saved"), ::answer)

    private fun answer(request: Request): Reply {
        val path = request.path
        val isSignal = path.endsWith("/signals") && request.method == "POST"
        if (isSignal) {
            signalIds += Regex("\"id\":\"([^\"]+)\"").find(request.text)!!.groupValues[1]
        }
        if (path == "/maps/route") newWays += request.text
        if (request.method == "DELETE") takenBack += path.substringAfterLast('/')
        if (isOffline) throw IOException("no signal")
        return Reply(
            200,
            when {
                path == "/auth/refresh" -> """{"access_token": "fresh", "refresh_token": "b"}"""
                isSignal || request.method == "DELETE" -> ""
                path.endsWith("/my-distance") -> "".also { distances += request.text }
                path.endsWith("/route") -> Demo.route
                path.endsWith("/signals") -> signals
                else -> ride()
            },
        )
    }

    private fun ride(): String {
        val place = """{"lat": 19, "lng": 72, "name": "x", "area": null}"""
        return """
            {"id": "$RIDE", "title": "Ride", "status": "$status", "visibility": "public",
             "start_area": null, "end_area": null, "starts_at": "2027-01-10T00:30:00Z",
             "max_riders": 5, "rider_count": 2, "host_id": "$ME", "host_name": "Asha",
             "my_status": "approved", "details": {"start": $place, "end": $place, "stops": [$place],
             "invite_code": null, "request_count": null, "members": [
               {"user_id": "$ME", "name": "Asha", "role": "host"},
               {"user_id": "$FRIEND", "name": "Kabir", "role": "rider"}]}}
            """
    }

    private fun TestScope.now() = start.plusMillis(currentTime)

    private fun TestScope.liveRide() = LiveRide(
        RIDE, ME, api, choices, phone, backgroundScope, { now() },
    ) {
        requests += it
        FakeSocket().also(sockets::add)
    }

    /** A ride that is connected, with a friend on the map. */
    private fun TestScope.connected(): LiveRide {
        val live = liveRide()
        live.start()
        runCurrent()
        sockets.last().push(location("snapshot", 19.1))
        runCurrent()
        assertEquals(State.Connected, live.state)
        return live
    }

    private fun location(type: String, lat: Double, rider: String = FRIEND) =
        """
        {"type": "$type", "locations": [{"user_id": "$rider", "lat": $lat, "lng": 72.8,
         "heading": 90, "received_at": "2027-01-10T00:30:00.5Z"}]}
        """

    private fun signal(kind: String, id: String = UUID.randomUUID().toString()) =
        """
        {"id": "$id", "user_id": "$FRIEND", "type": "$kind", "lat": null, "lng": null,
         "created_at": "$start"}
        """

    private fun TestScope.receive(text: String) {
        sockets.last().push(text)
        runCurrent()
    }

    @Test
    fun `the map follows the group`() = runTest {
        val live = connected()
        assertEquals("/rides/$RIDE/live", requests[0].path)
        assertEquals("Bearer fresh", requests[0].header("Authorization"))
        receive("""{"type": "something_new", "data": 1}""")
        receive("not even JSON")
        receive(location("locations", 19.2))
        assertEquals(19.2, live.locations.getValue(FRIEND).lat, 0.0)
        assertEquals("Kabir", live.name(FRIEND))
    }

    @Test
    fun `the walkie-talkie comes back after a lost connection`() = runTest {
        val live = liveRide()
        live.start()
        runCurrent()
        live.walkie.turnOn()
        assertEquals("not connected yet", emptyList<String>(), sockets[0].sent)
        val listen = listOf("""{"type": "listen", "on": true}""")
        receive(location("snapshot", 19.1))
        assertEquals(listen, sockets[0].sent)
        receive("""{"type": "talking", "channel": "group", "user_id": "$FRIEND"}""")
        assertEquals(mapOf(VoiceChannel.Group to FRIEND), live.walkie.speakers)

        sockets[0].close()
        advanceTimeBy(2_000)
        assertEquals(2, sockets.size)
        assertTrue(live.walkie.speakers.isEmpty())
        receive(location("snapshot", 19.1))
        assertEquals(listen, sockets[1].sent)
        live.stop()
        assertFalse(live.walkie.isOn)
    }

    @Test
    fun `a lost connection comes back with what was missed`() = runTest {
        val live = connected()
        signals = "[${signal("help")}]"
        sockets[0].close()
        runCurrent()
        assertEquals(State.Reconnecting, live.state)
        advanceTimeBy(2_000)
        assertEquals(2, sockets.size)
        assertEquals(listOf(SignalKind.Help), live.signals.map { it.kind })
        assertFalse("last known places stay on the map", live.locations.isEmpty())
        receive(location("snapshot", 19.3))
        assertEquals(State.Connected, live.state)
    }

    @Test
    fun `it tries less and less often without signal`() = runTest {
        isOffline = true
        val live = liveRide()
        live.start()
        advanceTimeBy(60_000)
        assertEquals(State.Reconnecting, live.state)
        assertEquals(0, sockets.size)
        isOffline = false
        advanceTimeBy(20_000)
        assertEquals(1, sockets.size)
    }

    @Test
    fun `the end of the ride stops everything`() = runTest {
        val live = connected()
        live.share()
        assertNotNull(phone.onFix)
        receive("""{"type": "ride_ended"}""")
        assertEquals(State.Over(Reason.Ended), live.state)
        assertTrue(live.locations.isEmpty())
        assertTrue(sockets[0].isClosed)
        assertNull("the phone no longer follows the rider", phone.onFix)
        advanceTimeBy(60_000)
        assertEquals("it doesn't connect again", 1, sockets.size)
    }

    @Test
    fun `a ride that ended while offline is noticed`() = runTest {
        val live = connected()
        status = "ended"
        sockets[0].close()
        advanceTimeBy(2_000)
        assertEquals(State.Over(Reason.Ended), live.state)
    }

    @Test
    fun `a signal is repeated with the same id until it arrives`() = runTest {
        val live = connected()
        isOffline = true
        live.send(SignalKind.Help)
        advanceTimeBy(10_000)
        assertTrue(signalIds.size >= 2)
        assertEquals(listOf(Outgoing.State.Sending), live.outgoing.map { it.state })
        isOffline = false
        advanceTimeBy(4_000)
        assertEquals(listOf(Outgoing.State.Sent), live.outgoing.map { it.state })
        assertEquals(1, signalIds.toSet().size)
    }

    @Test
    fun `the rider sees for a minute that a signal was sent`() = runTest {
        val live = liveRide()
        live.send(SignalKind.Help)
        live.send(SignalKind.Fuel)
        live.send(SignalKind.Fuel)
        runCurrent()
        assertEquals(3, signalIds.size)
        assertEquals("one message is enough", 2, live.outgoing.size)
        advanceTimeBy(50_000)
        assertEquals(2, live.outgoing.size)
        advanceTimeBy(20_000)
        assertEquals(
            "help stays until the rider is OK", listOf(SignalKind.Help),
            live.outgoing.map { it.kind },
        )
    }

    @Test
    fun `help is shown first and only once`() = runTest {
        val live = connected()
        val help = """{"type": "signal", "signal": ${signal("help")}}"""
        listOf(help, help, """{"type": "signal", "signal": ${signal("fuel")}}""").forEach {
            receive(it)
        }
        fun visible(at: Instant = start) = live.visibleSignals(at).map { it.kind }
        assertEquals(listOf(SignalKind.Help, SignalKind.Fuel), visible())
        assertEquals(listOf("Kabir needs help", "Kabir needs fuel"), phone.alerts)
        assertEquals(listOf(SignalKind.Help), visible(start.plusSeconds(3600)))
        live.dismiss(live.visibleSignals(start)[0])
        assertEquals(listOf(SignalKind.Fuel), visible())
    }

    @Test
    fun `a rider who is OK again is not shown any more`() = runTest {
        val live = connected()
        receive("""{"type": "signal", "signal": ${signal("help", "one")}}""")
        assertEquals(1, live.visibleSignals(start).size)
        receive("""{"type": "signal_over", "id": "one"}""")
        assertEquals(0, live.visibleSignals(start).size)
    }

    @Test
    fun `help can be taken back`() = runTest {
        val live = liveRide()
        live.send(SignalKind.Help)
        runCurrent()
        val help = live.myHelp!!
        assertEquals(Outgoing.State.Sent, help.state)
        isOffline = true
        try {
            live.takeBack(help)
            fail("there is no signal")
        } catch (_: ApiError.Offline) {
        }
        assertNotNull("the group still thinks that they need help", live.myHelp)
        isOffline = false
        live.takeBack(help)
        assertNull(live.myHelp)
        assertEquals(help.id, takenBack.last())
    }

    // On the road

    private fun TestScope.fix(point: Point, speed: Double = 15.0) =
        Fix(point, 5.0, speed, 90.0, now())

    @Test
    fun `it leads the way and finds a new one after a wrong turn`() = runTest {
        val live = connected()
        live.share()
        assertEquals("the road is loaded", 164, live.route?.points?.size)
        val road = live.route!!.points
        phone.onFix!!(fix(road[88]))
        assertEquals("Turn left onto Khopoli Road.", live.progress?.step?.text)
        assertEquals(false, live.progress?.isOffRoad)
        assertTrue(sockets[0].sent.single().contains("\"location\""))

        val wrong = Point(road[88].lat + 0.01, road[88].lng + 0.01)
        phone.onFix!!(fix(wrong))
        assertEquals(true, live.progress?.isOffRoad)
        advanceTimeBy(13_000)
        phone.onFix!!(fix(wrong))
        runCurrent()
        assertTrue("from where the rider is now", newWays.single().contains("${wrong.lat}"))
        assertTrue(phone.said.last().startsWith("New way."))
    }

    @Test
    fun `the voice stays quiet when it is off`() = runTest {
        val live = connected()
        live.share()
        live.isSpeaking = false
        val road = live.route!!.points
        for (point in road) phone.onFix!!(fix(point))
        assertEquals(emptyList<String>(), phone.said)
        assertFalse("remembered for the next ride", liveRide().isSpeaking)
        live.isSpeaking = true
        assertTrue(live.isSpeaking)
    }

    @Test
    fun `the distance is sent after the ride and again if that fails`() = runTest {
        val live = connected()
        live.share()
        repeat(100) {
            phone.onFix!!(fix(Point(19 + it * 0.0003, 72.8)))
            advanceTimeBy(1_000)
        }
        isOffline = true
        live.stop()
        runCurrent()
        assertNotNull("kept on the phone", choices[DistanceLog.KEY])
        isOffline = false
        status = "ended"
        DistanceLog(choices).sendAll(api)
        assertEquals(1, distances.size)
        val meters = Regex("\\d+").find(distances[0])!!.value.toInt()
        assertTrue("$meters m", meters in 3_200..3_350)
        assertNull("the backend has it", choices[DistanceLog.KEY])
    }

    // After a crash

    @Test
    fun `help is asked when a rider does not answer after a crash`() = runTest {
        choices[CrashRule.SETTING] = "on"
        val live = connected()
        live.share()
        val here = Point(19.0, 72.8)
        phone.onFix!!(fix(here))
        phone.onHit!!(6.0)
        repeat(12) {
            advanceTimeBy(1_000)
            phone.onFix!!(fix(here, speed = 0.0))
        }
        assertNotNull(live.crashDeadline)
        assertEquals(emptyList<String>(), signalIds)
        advanceTimeBy(31_000)
        assertNull(live.crashDeadline)
        assertEquals(1, signalIds.size)
    }

    @Test
    fun `nobody is told when the rider is OK`() = runTest {
        val live = connected()
        live.share()
        assertNull("off until the rider turns it on", phone.onHit)
        live.askIfOK()
        live.imOK()
        advanceTimeBy(60_000)
        assertEquals(emptyList<String>(), signalIds)
    }

    @Test
    fun `without permission the group is told nothing`() = runTest {
        phone.isAllowed = false
        val live = connected()
        live.share()
        assertFalse(live.isLocationAllowed)
        phone.isAllowed = true
        live.share()
        assertTrue(live.isLocationAllowed)
    }

    private companion object {
        const val RIDE = "6F9619FF-8B86-4D01-B42D-00CF4FC964F3"
        const val ME = "6f9619ff-8b86-4d01-b42d-00cf4fc964ff"
        const val FRIEND = "6f9619ff-8b86-4d01-b42d-00cf4fc964e1"
    }
}
