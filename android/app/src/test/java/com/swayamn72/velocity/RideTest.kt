package com.swayamn72.velocity

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.rides.InviteCode
import com.swayamn72.velocity.rides.JoinAnswers
import com.swayamn72.velocity.rides.JoinForm
import com.swayamn72.velocity.rides.Pace
import com.swayamn72.velocity.rides.RideDraft
import com.swayamn72.velocity.rides.RideMatch
import com.swayamn72.velocity.rides.match
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RideTest {
    private val start = Place(19.0596, 72.8295, "12 Hill Road", "Bandra")
    private val old = RideDraft(
        title = "Coffee",
        start = start,
        end = start.copy(name = "Cafe"),
        startsAt = Instant.parse("2027-01-10T00:30:00Z"),
        joinForm = JoinForm(phone = true),
    )

    @Test
    fun anEditSendsOnlyWhatChanged() {
        fun sent(new: RideDraft) = ApiClient.json.encodeToString(new.changesFrom(old))
        assertEquals("{}", sent(old))
        assertEquals("""{"title":"Tea"}""", sent(old.copy(title = "Tea ")))
        assertEquals("""{"join_form":{}}""", sent(old.copy(joinForm = JoinForm())))
        assertEquals("""{"stops":[]}""",
            ApiClient.json.encodeToString(old.changesFrom(old.copy(stops = listOf(start)))))
        assertEquals("""{"starts_at":"2027-01-10T01:00:00Z","pace":"steady"}""",
            sent(old.copy(startsAt = Instant.parse("2027-01-10T01:00:00Z"), pace = Pace.Steady)))
    }

    @Test
    fun aRideNeedsTwoPlacesAndGetsAName() {
        assertTrue(old.isComplete)
        assertFalse(old.copy(end = null).isComplete)
        assertEquals("Coffee", old.asNewRide.title)
        // Everyone who can see the ride sees its name, so it says only the area.
        assertEquals("Bandra", old.copy(title = " ").asNewRide.title)
        assertEquals("Sunday ride",
            old.copy(title = "", end = start.copy(area = null)).asNewRide.title)
    }

    @Test
    fun theStartIsNeverInThePast() {
        val now = Instant.parse("2027-01-10T04:05:00Z")
        val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
        assertEquals(Instant.parse("2027-01-10T04:15:00Z"), old.on(today, now).startsAt)
        assertEquals(old.startsAt.plusSeconds(86_400), old.on(today.plusDays(1), now).startsAt)
        val zone = ZoneId.systemDefault()
        val later = old.startsAt.atZone(zone).toLocalDate().plusDays(1).atTime(9, 30)
        assertEquals(
            later.atZone(zone).toInstant(),
            old.on(later.toLocalDate(), now).at(later.toLocalTime(), now).startsAt,
        )
        val early = now.atZone(zone).toLocalTime().minusMinutes(5)
        assertEquals(
            "not before now", Instant.parse("2027-01-10T04:15:00Z"),
            old.on(today, now).at(early, now).startsAt,
        )
    }

    @Test
    fun inviteCodesCanBeTypedInManyWays() {
        for (typed in listOf("K7M2QX9RTP", "k7m2q x9rtp", " K7M2-QX9-RTP ")) {
            assertEquals("K7M2QX9RTP", InviteCode.parse(typed)?.text)
        }
        assertNull(InviteCode.parse("K7M2"))
        val code = InviteCode.parse("K7M2QX9RTP")!!
        assertEquals("velocity://join/K7M2QX9RTP", code.link)
        assertEquals(code, InviteCode.fromLink(code.link))
        for (other in listOf(null, "https://example.com/K7M2QX9RTP", "velocity://join/")) {
            assertNull(InviteCode.fromLink(other))
        }
    }

    @Test
    fun everyQuestionNeedsAnAnswer() {
        val form = JoinForm(phone = true, licence = true, questions = listOf("Where?"))
        assertEquals("Phone, licence, 1 question", form.label)
        val done = JoinAnswers.empty(form, "+91 98765-43210").copy(hasLicence = true)
            .withAnswer(0, "Panvel")
        assertTrue(done.isComplete(form))
        assertEquals("+919876543210", done.forBackend.phone)
        assertFalse(done.copy(hasLicence = false).isComplete(form))
        assertFalse(done.copy(phone = "+91 ").isComplete(form))
        assertFalse(done.copy(phone = "+91 98765432109876543210").isComplete(form))
        assertFalse(done.withAnswer(0, " ").isComplete(form))
        assertTrue(JoinForm().withQuestion(1, " ").isEmpty)
    }

    @Test
    fun thePhoneRemembersWhatSuitsTheRider() {
        val choices = Choices()
        assertEquals(RideMatch(), choices.match)
        choices.match = RideMatch(pace = Pace.Steady, bikeId = "b1")
        assertEquals(RideMatch(pace = Pace.Steady, bikeId = "b1"), choices.match)
        choices["ride_match"] = "something old"
        assertEquals(RideMatch(), choices.match)
    }
}
