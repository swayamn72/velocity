package com.swayamn72.velocity.rides

import com.swayamn72.velocity.core.InstantSerializer
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.Point
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** The backend changes only the fields it gets. Empty fields are left out. */
@Serializable
data class RideRequest(
    val title: String? = null,
    val start: Place? = null,
    val end: Place? = null,
    val stops: List<Place>? = null,
    @Serializable(InstantSerializer::class) val startsAt: Instant? = null,
    val maxRiders: Int? = null,
    val visibility: Visibility? = null,
    val bikeId: String? = null,
    val pace: Pace? = null,
    val experience: Experience? = null,
    val minEngineCc: Int? = null,
    val joinForm: JoinForm? = null,
    val clubId: String? = null,
)

/** What the host fills in to create or edit a ride. */
data class RideDraft(
    val title: String = "",
    val start: Place? = null,
    val end: Place? = null,
    val stops: List<Place> = emptyList(),
    val startsAt: Instant = tomorrowMorning(),
    val maxRiders: Int = 10,
    val visibility: Visibility = Visibility.InviteOnly,
    val bikeId: String? = null,
    val pace: Pace = Pace.Relaxed,
    val experience: Experience = Experience.Anyone,
    val minEngineCc: Int = 0,
    val joinForm: JoinForm = JoinForm(),
    /** Its members can see the ride. */
    val clubId: String? = null,
) {
    val isComplete get() = title.length <= 80 && start != null && end != null

    /** Start, stops and destination, once both ends are chosen. */
    val route: List<Point>
        get() {
            val from = start ?: return emptyList()
            val to = end ?: return emptyList()
            return (listOf(from) + stops + to).map { it.point }
        }

    /** Everyone who may see the ride sees its name, so it never has the exact place. */
    val suggestedTitle: String
        get() = end?.area?.take(80) ?: "${startsAt.format("EEEE")} ride"

    /** Keeps the time of the day. A time that has passed becomes the next full quarter. */
    fun on(day: LocalDate, now: Instant = Instant.now()): RideDraft {
        val zone = ZoneId.systemDefault()
        val new = startsAt.atZone(zone).toLocalTime().atDate(day).atZone(zone).toInstant()
        return copy(startsAt = maxOf(new, quarterAfter(now)))
    }

    /** Stays on the same day, and never goes back before now. */
    fun later(minutes: Long, now: Instant = Instant.now()): RideDraft {
        val zone = ZoneId.systemDefault()
        val new = startsAt.plusSeconds(minutes * 60)
        val isSameDay = new.atZone(zone).toLocalDate() == startsAt.atZone(zone).toLocalDate()
        return if (isSameDay && (minutes > 0 || new >= now)) copy(startsAt = new) else this
    }

    /** Everything, for a new ride. */
    val asNewRide
        get() = RideRequest(
            title.trim().ifEmpty { suggestedTitle }, start, end, stops, startsAt, maxRiders, visibility, bikeId, pace,
            experience, minEngineCc, joinForm.cleaned.takeIf { !it.isEmpty }, clubId,
        )

    /** Only what is different, for an existing ride. */
    fun changesFrom(old: RideDraft): RideRequest {
        fun <T> changed(value: (RideDraft) -> T): T? = value(this).takeIf { it != value(old) }
        return RideRequest(
            title = changed { it.title.trim() },
            start = changed { it.start },
            end = changed { it.end },
            stops = changed { it.stops },
            startsAt = changed { it.startsAt },
            maxRiders = changed { it.maxRiders },
            visibility = changed { it.visibility },
            pace = changed { it.pace },
            experience = changed { it.experience },
            minEngineCc = changed { it.minEngineCc },
            joinForm = changed { it.joinForm.cleaned },
        )
    }

    companion object {
        const val MAX_STOPS = 10

        private fun quarterAfter(now: Instant): Instant {
            val quarter = 15 * 60L
            return Instant.ofEpochSecond((now.epochSecond + quarter - 1) / quarter * quarter)
        }

        fun of(ride: Ride, details: RideDetails) = RideDraft(
            title = ride.title,
            start = details.start,
            end = details.end,
            stops = details.stops,
            startsAt = ride.startsAt,
            maxRiders = ride.maxRiders,
            visibility = ride.visibility,
            pace = ride.pace,
            experience = ride.experience,
            minEngineCc = ride.minEngineCc,
            joinForm = ride.joinForm ?: JoinForm(),
        )

        private fun tomorrowMorning(): Instant =
            LocalDate.now().plusDays(1).atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant()
    }
}
