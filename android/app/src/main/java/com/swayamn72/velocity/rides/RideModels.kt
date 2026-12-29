package com.swayamn72.velocity.rides

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.InstantSerializer
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RideStatus {
    @SerialName("scheduled") Scheduled,
    @SerialName("live") Live,
    @SerialName("ended") Ended,
    @SerialName("cancelled") Cancelled,
}

@Serializable
enum class MemberStatus {
    @SerialName("requested") Requested,
    @SerialName("approved") Approved,
    @SerialName("declined") Declined,
    @SerialName("removed") Removed,
    @SerialName("left") Left,
}

@Serializable
enum class Role(val label: String?) {
    @SerialName("host") Host("Host"),
    @SerialName("lead") Lead("Lead"),
    @SerialName("sweep") Sweep("Sweep"),

    /** Ordinary riders don't get a label. */
    @SerialName("rider") Rider(null),
}

@Serializable
enum class Pace(val label: String) {
    @SerialName("relaxed") Relaxed("Relaxed"),
    @SerialName("steady") Steady("Steady"),
}

@Serializable
enum class Experience(val label: String) {
    @SerialName("anyone") Anyone("Anyone"),
    @SerialName("some") Some("Some group rides"),
    @SerialName("experienced") Experienced("Experienced riders"),
}

/** What anyone who may see the ride can know. It has no exact places. */
interface RideFacts {
    val id: String
    val title: String
    val status: RideStatus
    val startArea: String?
    val endArea: String?
    val startsAt: Instant
    val startedAt: Instant?
    val endedAt: Instant?
    val maxRiders: Int
    val riderCount: Int
    val hostId: String
    val hostName: String?
    val clubName: String?
    val pace: Pace
    val experience: Experience

    /** 0 means any bike. */
    val minEngineCc: Int
    val myStatus: MemberStatus?

    /** The host invited me, and I haven't answered yet. */
    val invited: Boolean

    val isOver get() = status == RideStatus.Ended || status == RideStatus.Cancelled

    /** Such as "3 of 10 riders". */
    val riders: String
        get() = when {
            status != RideStatus.Ended -> "$riderCount of $maxRiders riders"
            riderCount == 1 -> "1 rider"
            else -> "$riderCount riders"
        }

    val areas get() = listOfNotNull(startArea, endArea).joinToString(" to ").ifEmpty { null }

    val statusLabel: String?
        get() = when {
            status == RideStatus.Live -> "Live now"
            status == RideStatus.Ended -> "Ended"
            status == RideStatus.Cancelled -> "Cancelled"
            myStatus == MemberStatus.Requested -> "Waiting for host"
            invited -> "You're invited"
            else -> null
        }

    /** How long it took. Empty until it has ended. */
    val duration: Duration?
        get() {
            val from = startedAt ?: return null
            val to = endedAt ?: return null
            return Duration.between(from, to).takeIf { it > Duration.ZERO }
        }
}

@Serializable
data class RideSummary(
    override val id: String,
    override val title: String,
    override val status: RideStatus,
    override val startArea: String? = null,
    override val endArea: String? = null,
    @Serializable(InstantSerializer::class) override val startsAt: Instant,
    @Serializable(InstantSerializer::class) override val startedAt: Instant? = null,
    @Serializable(InstantSerializer::class) override val endedAt: Instant? = null,
    override val maxRiders: Int,
    override val riderCount: Int,
    override val hostId: String,
    override val hostName: String? = null,
    override val clubName: String? = null,
    override val pace: Pace = Pace.Relaxed,
    override val experience: Experience = Experience.Anyone,
    override val minEngineCc: Int = 0,
    override val myStatus: MemberStatus? = null,
    override val invited: Boolean = false,
) : RideFacts

/** The same facts, plus the private details if this rider is in the ride. */
@Serializable
data class Ride(
    override val id: String,
    override val title: String,
    override val status: RideStatus,
    override val startArea: String? = null,
    override val endArea: String? = null,
    @Serializable(InstantSerializer::class) override val startsAt: Instant,
    @Serializable(InstantSerializer::class) override val startedAt: Instant? = null,
    @Serializable(InstantSerializer::class) override val endedAt: Instant? = null,
    override val maxRiders: Int,
    override val riderCount: Int,
    override val hostId: String,
    override val hostName: String? = null,
    override val clubName: String? = null,
    override val pace: Pace = Pace.Relaxed,
    override val experience: Experience = Experience.Anyone,
    override val minEngineCc: Int = 0,
    override val myStatus: MemberStatus? = null,
    override val invited: Boolean = false,
    val details: RideDetails? = null,
) : RideFacts

/** Only for the host and approved riders. */
@Serializable
data class RideDetails(
    val start: Place,
    val end: Place,
    /** On the way, in order. */
    val stops: List<Place> = emptyList(),
    /** Only for the host. */
    val inviteCode: String? = null,
    val members: List<Member>,
)

@Serializable
data class Place(val lat: Double, val lng: Double, val name: String, val area: String? = null)

@Serializable
data class Member(
    val userId: String,
    val name: String? = null,
    val role: Role,
    val bikeMake: String? = null,
    val bikeModel: String? = null,
    /** Empty until their phone has sent it. */
    val distanceM: Int? = null,
) {
    val displayName get() = name ?: "Deleted rider"
    val bike get() = if (bikeMake != null && bikeModel != null) "$bikeMake $bikeModel" else null
}

/** Everything a rider did in finished rides. */
@Serializable
data class Totals(val rides: Int, val hosted: Int, val distanceM: Int, val longestM: Int)

// What the app asks the backend about rides.

suspend fun ApiClient.myRides(): List<RideSummary> = get("/me/rides")

suspend fun ApiClient.myInvites(): List<RideSummary> = get("/me/invites")

suspend fun ApiClient.totals(): Totals = get("/me/totals")

suspend fun ApiClient.ride(id: String): Ride = get("/rides/$id")
