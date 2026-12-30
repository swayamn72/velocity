package com.swayamn72.velocity.rides

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.crew.RiderName
import com.swayamn72.velocity.places.Point
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// Everything the app asks the backend about rides.

suspend fun ApiClient.myRides(): List<RideSummary> = get("/me/rides")

suspend fun ApiClient.totals(): Totals = get("/me/totals")

suspend fun ApiClient.ride(id: String): Ride = get("/rides/$id")

suspend fun ApiClient.create(ride: RideRequest): Ride = send("POST", "/rides", ride)

suspend fun ApiClient.edit(id: String, changes: RideRequest): Ride =
    send("PATCH", "/rides/$id", changes)

enum class RideAction(val path: String) { Start("start"), End("end"), Cancel("cancel") }

suspend fun ApiClient.change(id: String, action: RideAction): Ride =
    decode(request("POST", "/rides/$id/${action.path}"))

// Searching

@Serializable
private data class Search(
    val lat: Double,
    val lng: Double,
    val radiusKm: Int,
    val pace: Pace? = null,
    val experience: Experience? = null,
    val engineCc: Int? = null,
    val after: JsonObject? = null,
)

/** `next` marks where the page ended. We send it back exactly as it came. */
@Serializable
data class SearchPage(val rides: List<RideSummary>, val next: JsonObject? = null)

suspend fun ApiClient.findRides(
    near: Point,
    radiusKm: Int,
    match: RideMatch = RideMatch(),
    engineCc: Int? = null,
    after: JsonObject? = null,
): SearchPage {
    val search =
        Search(near.lat, near.lng, radiusKm, match.pace, match.experience, engineCc, after)
    return decode(request("POST", "/rides/search", encode(search)))
}

// Joining

/** The ride behind an invite code. It has no details, even for riders who are in it. */
suspend fun ApiClient.invite(code: InviteCode): Ride = get("/invites/${code.text}")

@Serializable
private data class Join(val bikeId: String? = null, val answers: JoinAnswers? = null)

/** With a code this also works for private rides. */
suspend fun ApiClient.askToJoin(
    id: String,
    code: InviteCode? = null,
    bikeId: String? = null,
    answers: JoinAnswers? = null,
): Ride {
    val path = if (code == null) "/rides/$id" else "/invites/${code.text}"
    return decode(request("POST", "$path/join", encode(Join(bikeId, answers))))
}

suspend fun ApiClient.leave(id: String) = run("POST", "/rides/$id/leave")

suspend fun ApiClient.myInvites(): List<RideSummary> = get("/me/invites")

suspend fun ApiClient.declineInvite(ride: String) = run("DELETE", "/me/invites/$ride")

// For the host

suspend fun ApiClient.requests(ride: String): List<Member> = get("/rides/$ride/requests")

suspend fun ApiClient.setStatus(status: MemberStatus, rider: String, ride: String): Ride =
    send("PATCH", "/rides/$ride/members/$rider", mapOf("status" to status))

/** The second walkie-talkie channel. Only the host chooses who is in it. */
suspend fun ApiClient.setClosedChannel(isIn: Boolean, rider: String, ride: String): Ride =
    send("PATCH", "/rides/$ride/members/$rider", mapOf("closed_channel" to isIn))

suspend fun ApiClient.setRole(role: Role, rider: String, ride: String): Ride =
    send("PATCH", "/rides/$ride/members/$rider", mapOf("role" to role))

/** Someone the host invited, who hasn't joined yet. */
@Serializable
data class RideInvite(
    val userId: String,
    val name: String? = null,
    val username: String? = null,
    val status: Status,
) {
    @Serializable
    enum class Status {
        @SerialName("open") Open,
        @SerialName("declined") Declined,
    }

    val rider get() = RiderName(userId, name, username)
}

suspend fun ApiClient.invites(ride: String): List<RideInvite> = get("/rides/$ride/invites")

suspend fun ApiClient.inviteRider(rider: String, ride: String) {
    request("POST", "/rides/$ride/invites", encode(mapOf("user_id" to rider)))
}

suspend fun ApiClient.withdrawInvite(rider: String, ride: String) =
    run("DELETE", "/rides/$ride/invites/$rider")
