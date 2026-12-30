package com.swayamn72.velocity

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.swayamn72.velocity.core.Alerts
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.PhoneAlarms
import com.swayamn72.velocity.core.Profile
import com.swayamn72.velocity.core.Reminder
import com.swayamn72.velocity.core.ReminderReceiver
import com.swayamn72.velocity.core.Reminders
import com.swayamn72.velocity.core.remindersFor
import com.swayamn72.velocity.garage.BikeReminder
import com.swayamn72.velocity.rides.Costs
import com.swayamn72.velocity.rides.Ride
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.Rupees
import com.swayamn72.velocity.rides.recap
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Costs, the picture to share, and what the phone reminds the rider of. */
@RunWith(RobolectricTestRunner::class)
class AfterRideTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val rides =
        ApiClient.json.decodeFromString<List<RideSummary>>("[${Demo.hostedRide}, ${Demo.joinedRide}]")
    private val bikes = ApiClient.json.decodeFromString<Profile>(Demo.rider).bikes
    private val dates = ApiClient.json.decodeFromString<List<BikeReminder>>(Demo.reminders)

    @Test
    fun amountsBecomeExactPaise() {
        for ((typed, paise) in listOf("120" to 12_000, "1,200.5" to 120_050, " 0.29 " to 29)) {
            assertEquals(typed, paise, Rupees.paise(typed))
        }
        for (typed in listOf("", "0", "-5", "1.234", "ten", "10000001", "1.")) {
            assertNull(typed, Rupees.paise(typed))
        }
        assertEquals("\u20b91,200.50", Rupees.text(120_050))
    }

    @Test
    fun theBalanceSaysWhatIStillPayOrGet() {
        val costs = ApiClient.json.decodeFromString<Costs>(Demo.costs)
        assertEquals(-27_500, costs.balance("6F9619FF-8B86-4D01-B42D-00CF4FC964FF"))
        assertEquals(27_500, costs.balance("6F9619FF-8B86-4D01-B42D-00CF4FC964E1"))
        assertEquals(0, costs.balance("someone else"))
    }

    @Test
    fun theSharedPictureHasNoSpeed() {
        val ride = ApiClient.json.decodeFromString<Ride>(Demo.finishedRide)
        assertEquals(listOf("Distance", "Time", "Riders"), ride.recap(128_700).map { it.first })
        assertEquals(listOf("Time", "Riders"), ride.recap(null).map { it.first })
    }

    @Test
    fun onlyRidesIAmInGetReminders() {
        val ride = rides.first()
        fun kinds(now: Instant) = remindersFor(rides, now).map { it.id.removePrefix(ride.id) }
        assertEquals(listOf("-day", "-hour"), kinds(ride.startsAt.minus(Duration.ofDays(3))))
        assertEquals(listOf("-hour"), kinds(ride.startsAt.minus(Duration.ofHours(5))))
        assertEquals(emptyList<String>(), kinds(ride.startsAt.minus(Duration.ofMinutes(5))))
    }

    @Test
    fun dueDatesComeAWeekBeforeAndOnTheDay() {
        val india = ZoneId.of("Asia/Kolkata")
        fun times(now: String) =
            remindersFor(dates, bikes, Instant.parse(now), india).map { "${it.title} ${it.at}" }
        assertEquals(
            listOf(
                "Service due in a week 2027-02-07T03:30:00Z",
                "Service due today 2027-02-14T03:30:00Z",
                "Insurance due in a week 2027-06-23T03:30:00Z",
                "Insurance due today 2027-06-30T03:30:00Z",
            ),
            times("2027-01-01T00:00:00Z"),
        )
        assertEquals(1, times("2027-06-25T00:00:00Z").size)
        assertEquals("a bike that was removed", 0, remindersFor(dates, emptyList(), Instant.EPOCH).size)
    }

    @Test
    fun alarmsFollowTheRides() {
        var alarms = emptyList<Reminder>()
        var changes = 0
        val reminders = Reminders(Choices()) { old, new ->
            alarms = alarms - old.toSet() + new
            changes++
        }
        reminders.update(rides)
        assertEquals(2, alarms.size)
        reminders.update(rides)
        assertEquals("nothing new, so nothing to do", 1, changes)
        reminders.update(dates, bikes)
        val withoutRides = alarms.size - 2
        reminders.update(emptyList())
        assertEquals("the ride was cancelled", withoutRides, alarms.size)
        reminders.isOnForRides = false
        reminders.update(rides)
        assertEquals(withoutRides, alarms.size)
        reminders.clear()
        assertEquals(0, alarms.size)
    }

    @Test
    fun thePhoneShowsTheReminder() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        val at = Instant.now().plusSeconds(3600)
        val reminder = Reminder("r1", "Ride in one hour", "Lonavala, Sunday 6:00 AM", at)
        val other = reminder.copy(id = "r2")
        PhoneAlarms(app).replace(emptyList(), listOf(reminder, other))
        PhoneAlarms(app).replace(listOf(other), emptyList())
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(at.toEpochMilli(), alarm.triggerAtMs)

        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Alerts.makeChannels(app)
        val message = Intent(app, ReminderReceiver::class.java).setAction(reminder.id)
            .putExtra("title", reminder.title).putExtra("text", reminder.text)
        ReminderReceiver().onReceive(app, message)
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        assertEquals(1, shown.size)
        assertTrue(shown.single().extras.getString("android.title") == reminder.title)
    }
}
