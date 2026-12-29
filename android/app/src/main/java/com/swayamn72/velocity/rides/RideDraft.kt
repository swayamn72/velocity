package com.swayamn72.velocity.rides

import com.swayamn72.velocity.core.InstantSerializer
import com.swayamn72.velocity.places.Place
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
) {
    val isComplete get() = title.isNotBlank() && start != null && end != null

    /** Everything, for a new ride. */
    val asNewRide
        get() = RideRequest(
            title.trim(), start, end, stops, startsAt, maxRiders, visibility, bikeId, pace,
            experience, minEngineCc, joinForm.cleaned.takeIf { !it.isEmpty },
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
