package com.swayamn72.velocity.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.garage.BikeReminder
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.RideSummary
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Something the phone tells the rider by itself, at the right time. It needs no signal. */
@Serializable
data class Reminder(
    val id: String,
    val title: String,
    val text: String,
    @Serializable(InstantSerializer::class) val at: Instant,
)

/** One a day before and one an hour before, for the next rides the rider is in. */
fun remindersFor(rides: List<RideSummary>, now: Instant): List<Reminder> = rides
    .filter {
        it.status == RideStatus.Scheduled && it.myStatus == MemberStatus.Approved
            && it.startsAt > now
    }
    .sortedBy { it.startsAt }
    .take(15)
    .flatMap { ride ->
        val text = "${ride.title}, ${ride.startsAt.format("EEEE")} ${ride.startsAt.asTime()}"
        listOf(
            Reminder(
                "${ride.id}-day", "Ride tomorrow", text, ride.startsAt.minus(Duration.ofDays(1)),
            ),
            Reminder(
                "${ride.id}-hour", "Ride in one hour", text,
                ride.startsAt.minus(Duration.ofHours(1)),
            ),
        )
    }
    .filter { it.at > now }

/** At nine in the morning, a week before and on the day. */
fun remindersFor(
    dates: List<BikeReminder>, bikes: List<Bike>, now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Reminder> = dates
    .flatMap { due ->
        val bike = bikes.find { it.id == due.bikeId } ?: return@flatMap emptyList()
        listOf(7L to "in a week", 0L to "today").map { (days, time) ->
            Reminder(
                "${bike.id}-${due.kind.path}-$days", "${due.kind.label} due $time", bike.name,
                due.date.minusDays(days).atTime(9, 0).atZone(zone).toInstant(),
            )
        }
    }
    .filter { it.at > now }
    .sortedBy { it.at }
    .take(30)

/** Keeps the alarms of the phone the same as the rides and the due dates. */
class Reminders(
    private val choices: Choices,
    /** The tests have no phone. */
    private val alarms: Alarms = Alarms { _, _ -> },
) {
    /** Sets the alarms in the second list, after removing the ones in the first. */
    fun interface Alarms {
        fun replace(old: List<Reminder>, new: List<Reminder>)
    }

    /** Riders can turn the ones for rides off. They are on at first. */
    var isOnForRides: Boolean
        get() = choices[SETTING] != "off"
        set(value) {
            choices[SETTING] = if (value) null else "off"
            if (!value) replace(RIDES, emptyList())
        }

    /** Replaces the old ones, so changed and cancelled rides are right again. */
    fun update(rides: List<RideSummary>) {
        if (isOnForRides) replace(RIDES, remindersFor(rides, Instant.now()))
    }

    fun update(dates: List<BikeReminder>, bikes: List<Bike>) =
        replace(BIKES, remindersFor(dates, bikes, Instant.now()))

    fun clear() {
        replace(RIDES, emptyList())
        replace(BIKES, emptyList())
    }

    /** Android forgets all alarms when the phone is turned off. */
    fun setAgain() {
        for (list in listOf(RIDES, BIKES)) {
            alarms.replace(emptyList(), saved(list).filter { it.at > Instant.now() })
        }
    }

    private fun replace(list: String, new: List<Reminder>) {
        val old = saved(list)
        if (old == new) return
        choices[list] = if (new.isEmpty()) null else ApiClient.json.encodeToString(new)
        alarms.replace(old, new)
    }

    private fun saved(list: String): List<Reminder> = try {
        choices[list]?.let { ApiClient.json.decodeFromString<List<Reminder>>(it) }.orEmpty()
    } catch (_: SerializationException) {
        emptyList()
    }

    companion object {
        private const val SETTING = "ride_reminders"
        private const val RIDES = "reminders_rides"
        private const val BIKES = "reminders_bikes"
    }
}

/** The real alarms. They may come a few minutes late, which saves battery. */
class PhoneAlarms(private val context: Context) : Reminders.Alarms {
    private val manager = context.getSystemService(AlarmManager::class.java)

    override fun replace(old: List<Reminder>, new: List<Reminder>) {
        old.forEach { manager.cancel(message(it)) }
        new.forEach {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it.at.toEpochMilli(), message(it))
        }
    }

    private fun message(reminder: Reminder): PendingIntent {
        // The ID of the reminder is the name of the message, so each has its own.
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(reminder.id)
            .putExtra("title", reminder.title)
            .putExtra("text", reminder.text)
        return PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Android calls this when it is time, also when the app is closed. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.action ?: return
        val title = intent.getStringExtra("title") ?: return
        Alerts.show(context, Alerts.Kind.Reminders, id, title, intent.getStringExtra("text"))
    }
}

/** Android calls this after the phone was turned on. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val choices = Choices(context.getSharedPreferences(Choices.FILE, Context.MODE_PRIVATE))
        Reminders(choices, PhoneAlarms(context)).setAgain()
    }
}
