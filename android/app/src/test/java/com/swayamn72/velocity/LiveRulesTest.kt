package com.swayamn72.velocity

import com.swayamn72.velocity.live.CrashRule
import com.swayamn72.velocity.live.DistanceMeter
import com.swayamn72.velocity.live.Fix
import com.swayamn72.velocity.live.Gap
import com.swayamn72.velocity.live.GroupWatch
import com.swayamn72.velocity.live.Guide
import com.swayamn72.velocity.live.LiveLocation
import com.swayamn72.velocity.live.RouteTrack
import com.swayamn72.velocity.live.SharingRule
import com.swayamn72.velocity.map.Route
import com.swayamn72.velocity.map.googleMapsWay
import com.swayamn72.velocity.places.Point
import java.time.Instant
import kotlin.math.roundToInt
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of a live ride, without a phone or a backend. */
class LiveRulesTest {
    private val start = Instant.parse("2027-01-10T00:30:00Z")

    private fun after(seconds: Double) = start.plusMillis((seconds * 1000).toLong())

    // The road

    /** Straight north for about 11 km, with a point every 1.1 km. */
    private val north = (0..10).map { Point(19 + it * 0.01, 72.8) }

    private fun track(line: List<Point>, seconds: Double = 1000.0) = RouteTrack.of(line, seconds)

    @Test
    fun `progress is measured along the road`() {
        val track = track(north)!!
        assertEquals(11_119.0, track.meters, 20.0)
        val half = track.position(Point(19.05, 72.801))!!.along
        assertEquals(track.meters / 2, half, 20.0)
        assertEquals(500.0, track.secondsLeft(half), 2.0)
        assertEquals(0.0, track.secondsLeft(track.meters + 50), 0.0)
        assertNull("4 km off the road", track.position(Point(19.05, 72.84)))
        assertNotNull("a parallel road", track.position(Point(19.05, 72.82)))
        assertNull(track(north.take(1)))
        assertNull(track(listOf(north[0], north[0])))
    }

    @Test
    fun `a road there and back is followed in order`() {
        val track = track(north + north.reversed().drop(1), 2000.0)!!
        val there = listOf(0.0, 0.03, 0.06, 0.09)
        var last: Double? = null
        val seen = (there + there.reversed()).map { step ->
            track.position(Point(19 + step, 72.8), last)!!.along.also { last = it }
        }
        assertEquals(seen.sorted(), seen)
        assertTrue(seen[0] < 1)
        assertEquals(track.meters, seen[7], 1.0)
    }

    /** Google's short form of a road, the opposite of [Route.pointsIn]. */
    private fun shortForm(line: List<Point>): String = buildString {
        var last = listOf(0, 0)
        for (point in line) {
            val new = listOf(point.lat, point.lng).map { (it * 100_000).roundToInt() }
            for ((from, to) in last.zip(new)) {
                val step = to - from
                var bits = if (step < 0) (step shl 1).inv() else step shl 1
                while (bits >= 0x20) {
                    append(((bits and 0x1F or 0x20) + 63).toChar())
                    bits = bits shr 5
                }
                append((bits + 63).toChar())
            }
            last = new
        }
    }

    /** North for 11 km, with a stop halfway and a turn 2.2 km after the start. */
    private fun guide(): Guide {
        val route = Route(
            line = shortForm(north), meters = 11_119.0, seconds = 1000.0,
            legs = listOf(Route.Leg(5560.0, 500.0, 5), Route.Leg(5559.0, 500.0, 10)),
            turns = listOf(
                Route.Turn(0, "start", "Go north."),
                Route.Turn(2, "left", "Turn left onto Hill Road."),
            ),
        )
        return Guide.of(route, listOf("Chai", "Lonavala"))!!
    }

    @Test
    fun `turns are said before they come and only once`() {
        val guide = guide()
        assertEquals(2, guide.progress.stopsLeft)
        assertNull("the turn is still far away", guide.moved(north[0]))
        assertEquals("left", guide.progress.step?.kind)
        assertEquals(2224.0, guide.progress.metersToStep, 5.0)

        val near = Point(19.0155, 72.8)
        assertEquals(
            listOf("In 500 metres. Turn left onto Hill Road.", null, "Turn left onto Hill Road."),
            listOf(near, near, Point(19.0195, 72.8)).map(guide::moved),
        )
        assertNull(guide.moved(Point(19.022, 72.8)))
        assertEquals("Stop at Chai.", guide.progress.step?.text)
        assertEquals("Chai", guide.progress.stop?.name)
        assertEquals(280.0, guide.progress.secondsToStop, 3.0)
        assertFalse(guide.progress.isOffRoad)
    }

    @Test
    fun `the guide knows the stops and wrong turns`() {
        val guide = guide()
        assertNull(guide.moved(Point(19.06, 72.8)))
        assertEquals("Lonavala", guide.progress.stop?.name)
        assertEquals(true, guide.progress.stop?.isLast)
        assertEquals(1, guide.progress.stopsLeft)
        assertNull(guide.moved(Point(19.07, 72.803)))
        assertTrue("300 metres from the road", guide.progress.isOffRoad)
    }

    @Test
    fun `the way in Google Maps goes through the stops`() {
        assertNull(googleMapsWay(emptyList()))
        val link = googleMapsWay(north.take(3))!!.toHttpUrl()
        assertEquals("19.02,72.8", link.queryParameter("destination"))
        assertEquals("19.0,72.8|19.01,72.8", link.queryParameter("waypoints"))
        // Google allows nine places on the way.
        val many = googleMapsWay(north + north)!!.toHttpUrl()
        assertEquals(9, many.queryParameter("waypoints")!!.split("|").size)
    }

    @Test
    fun `the gap says who is in front`() {
        assertEquals(Gap.Ahead(800.0), Gap.of(100.0, 900.0, 700.0))
        assertEquals(Gap.Behind(800.0), Gap.of(900.0, 100.0, 700.0))
        assertEquals(Gap.Away(700.0), Gap.of(null, 100.0, 700.0))
        assertEquals(Gap.Together, Gap.of(100.0, 120.0, 20.0))
    }

    // The group

    private fun at(rider: String, lat: Double, time: Instant) =
        LiveLocation(rider, lat, 72.8, null, time)

    /** `c` is about 5.5 km behind the other two. */
    private fun spreadOut(time: Instant) =
        listOf(at("a", 19.0, time), at("b", 19.001, time), at("c", 18.95, time))

    @Test
    fun `only someone who stays far away is separated`() {
        val watch = GroupWatch()
        assertTrue("it may be just a red light", watch.update(spreadOut(start), start).isEmpty())
        val later = after(61.0)
        val far = watch.update(spreadOut(later), later)
        assertEquals(setOf("c"), far.keys)
        assertEquals(5500.0, far.getValue("c"), 500.0)

        // Back with the group, and then away again: the wait starts over.
        val together = listOf(at("a", 19.0, later), at("c", 19.0, later))
        assertTrue(watch.update(together, later).isEmpty())
        assertTrue(watch.update(spreadOut(later), later).isEmpty())
    }

    @Test
    fun `a rider without signal is not called separated`() {
        val watch = GroupWatch()
        val later = after(200.0)
        assertTrue(watch.update(spreadOut(start), start).isEmpty())
        val locations = listOf(at("a", 19.0, later), at("b", 19.0, later), at("c", 18.95, start))
        assertTrue(watch.update(locations, later).isEmpty())
    }

    // Distance and sharing

    private fun fix(
        second: Double, lat: Double = 19.0, speed: Double = 0.0, accuracy: Double = 5.0,
    ) = Fix(Point(lat, 72.8), accuracy, speed, 90.0, after(second))

    private fun distance(fixes: List<Fix>) = fixes.fold(DistanceMeter(), DistanceMeter::plus)

    @Test
    fun `distance adds up real movement`() {
        // 100 steps of about 11 metres, one a second.
        val ridden = distance((0..100).map { fix(it.toDouble(), 19 + it * 0.0001) })
        assertEquals(1100.0, ridden.meters, 50.0)
    }

    @Test
    fun `distance ignores drift and jumps`() {
        val standing = distance((0 until 600).map { fix(it.toDouble(), 19 + it % 2 * 0.0001) })
        assertEquals("standing still", 0.0, standing.meters, 0.0)
        val jumped = standing.plus(fix(601.0, 20.0))
        assertEquals("111 km in ten minutes is a GPS mistake", 0.0, jumped.meters, 0.0)
        assertEquals(0.0, jumped.plus(fix(602.0, 20.001, accuracy = 400.0)).meters, 0.0)
    }

    private fun sent(fixes: List<Fix>): Int {
        val rule = SharingRule()
        return fixes.count { rule.shouldSend(it, it.time) }
    }

    @Test
    fun `moving sends every 3 seconds and standing every 30`() {
        assertEquals(20, sent((0 until 60).map { fix(it.toDouble(), speed = 15.0) }))
        // The position drifts by a few metres, as GPS does.
        assertEquals(2, sent((0 until 60).map { fix(it.toDouble(), 19 + it % 2 * 0.00005) }))
    }

    @Test
    fun `bad readings are not sent`() {
        assertEquals(0, sent(listOf(fix(0.0, accuracy = -1.0), fix(0.0, accuracy = 500.0))))
        assertFalse(SharingRule().shouldSend(fix(-60.0), start))
    }

    @Test
    fun `the first reading after reconnecting is sent at once`() {
        val rule = SharingRule()
        assertTrue(rule.shouldSend(fix(0.0), start))
        assertFalse(rule.shouldSend(fix(1.0), after(1.0)))
        rule.reset()
        assertTrue(rule.shouldSend(fix(1.0), after(1.0)))
    }

    // Crashes

    /** Plays a ride: the speed for each second, and hits as second and force. */
    private fun crashes(speeds: List<Double>, hits: Map<Int, Double>): Int {
        val rule = CrashRule()
        return speeds.withIndex().count { (second, speed) ->
            val time = after(second.toDouble())
            hits[second]?.let { rule.hit(it, time) }
            rule.moved(speed, time)
        }
    }

    private val riding = List(20) { 15.0 }
    private val standing = List(60) { 0.0 }

    @Test
    fun `a hard hit and then standing still is a crash`() =
        assertEquals(1, crashes(riding + standing, mapOf(19 to 6.0)))

    @Test
    fun `a pothole is not a crash`() =
        assertEquals(0, crashes(riding + riding + riding + standing, mapOf(10 to 6.0)))

    @Test
    fun `hard braking is not a crash`() =
        assertEquals(0, crashes(riding + standing, mapOf(19 to 1.2)))

    @Test
    fun `dropping the phone at a break is not a crash`() =
        assertEquals(0, crashes(riding + standing, mapOf(50 to 8.0)))

    @Test
    fun `unknown speed is not standing still`() =
        assertEquals(0, crashes(riding + List(30) { -1.0 }, mapOf(19 to 6.0)))
}
