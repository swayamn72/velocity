package com.swayamn72.velocity

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Reply
import com.swayamn72.velocity.core.TokenStore
import com.swayamn72.velocity.places.LocationFinder
import com.swayamn72.velocity.places.Point
import java.io.File
import java.io.IOException
import okhttp3.Request
import okio.Buffer

class MemoryTokenStore(var token: String?) : TokenStore {
    override suspend fun load() = token

    override suspend fun save(token: String) {
        this.token = token
    }

    override suspend fun delete() {
        token = null
    }
}

/** A phone in Bandra. */
object InBandra : LocationFinder {
    override suspend fun here() = Point(19.0596, 72.8295)
}

val Request.text: String get() = Buffer().also { body?.writeTo(it) }.readUtf8()
val Request.path: String get() = url.encodedPath

/** Plays the part of the backend, with made-up riders and rides. */
class FakeServer(
    private val isNew: Boolean = false,
    loggedIn: Boolean = true,
    /** The hosted ride is on the road. */
    private val isLive: Boolean = false,
    private val isModerator: Boolean = false,
) {
    var isOffline = false
    val tokens = MemoryTokenStore(if (loggedIn) "saved" else null)
    val requests = mutableListOf<Request>()
    val api = ApiClient("https://test.invalid", tokens, { answer(it) })

    /** The last thing that was sent there, or nothing. */
    fun sent(method: String, path: String): String? =
        requests.lastOrNull { it.method == method && it.path.endsWith(path) }?.text

    private fun answer(request: Request): Reply {
        requests += request
        if (isOffline) throw IOException("no signal")
        val path = request.path
        if (path.startsWith("/photos/")) {
            return Reply(200, File("src/main/res/drawable-nodpi/ride_rain.jpg").readBytes())
        }
        if (request.text.contains("hospital")) {
            return Reply(200, Demo.nearbyPlaces.replace("Hill Road Fuel", "City Hospital"))
        }
        val json = json(request.method, path) ?: return Reply(404, NOT_FOUND)
        return Reply(200, if (isLive) json.replace(PLANNED, LIVE) else json)
    }

    private fun json(method: String, path: String): String? = when (path) {
        "/auth/refresh", "/auth/google" -> """{"access_token": "a", "refresh_token": "b"}"""
        "/me" -> when {
            isNew && method == "GET" -> Demo.newRider
            isModerator ->
                Demo.rider.replace("\"age_confirmed\"", "\"is_moderator\": true, \"age_confirmed\"")
            else -> Demo.rider
        }
        "/me/badges" -> Demo.badges
        "/me/level" ->
            """
            {"level": 7, "xp": 2456, "from_xp": 2100, "next_xp": 2800,
             "last_ride": {"title": "Lavasa loop", "end_area": "Lavasa", "distance": 128,
                           "hosting": 0, "new_place": 25}}
            """
        "/me/totals" ->
            """{"rides": 14, "hosted": 5, "distance_m": 1284000, "longest_m": 212000}"""
        "/me/rides" -> "[${Demo.joinedRide}, ${Demo.hostedRide}, ${Demo.finishedRide}]"
        "/me/following/rides" -> "[${Demo.joinedRide}]"
        "/me/invites" -> "[${Demo.invitedRide}]"
        "/me/following", "/me/followers", "/riders/search" -> Demo.riders
        "/me/reminders" -> Demo.reminders
        "/me/clubs", "/clubs/search" -> "[${Demo.club}]"
        "/maps/search" -> Demo.foundPlaces
        "/maps/name" ->
            """{"name": "12 Hill Road", "address": "12 Hill Road, Bandra", "area": "Bandra"}"""
        "/maps/nearby" -> Demo.nearbyPlaces
        "/rides/search" -> """{"rides": [${Demo.openRide}, ${Demo.joinedRide}], "next": null}"""
        "/posts" ->
            if (method == "POST") Demo.newPost else "[${Demo.ridePost}, ${Demo.textPost}]"
        "/blocks", "/moderation/suspensions" -> "[]"
        "/moderation/reports" -> Demo.reports
        "/rides", "/clubs" -> if (path == "/rides") Demo.hostedRide else Demo.club
        else -> part(method, path)
    }

    /** For addresses with the number of a ride, a club or a rider in them. */
    private fun part(method: String, path: String): String? = when {
        path.contains("/expenses") -> Demo.costs
        method == "GET" && path.endsWith("/signals") -> "[]"
        method != "GET" && NO_ANSWER.any(path::endsWith) -> ""
        method == "DELETE" -> ""
        // The finished ride took another road, which we don't have.
        path.endsWith("F5/route") -> "{}"
        path.endsWith("/route") -> Demo.route
        path.endsWith("/comments") -> Demo.comments
        path.startsWith("/posts/") -> Demo.ridePost
        path.endsWith("/invites") -> if (method == "POST") "" else Demo.rideInvites
        path.endsWith("/contacts") ->
            """[{"slot": 1, "name": "Father", "phone": "+919876500000"}]"""
        path.endsWith("/requests") -> Demo.requests
        path.endsWith("/rides") -> "[${Demo.hostedRide}]"
        path.startsWith("/clubs/") && path.endsWith("/members") -> Demo.clubMembers
        path.startsWith("/clubs/") -> Demo.club
        path.startsWith("/riders/") -> Demo.otherRider
        path.endsWith("F7/join") -> Demo.invitedRide
            .replace("\"my_status\": null, \"invited\": true", "\"my_status\": \"approved\"")
            .replace("\"details\": null", "\"details\": ${Demo.invitedDetails}")
        path.endsWith("F7") || path == "/invites/K7M2QX9RTP" -> Demo.invitedRide
        path.endsWith("F6/join") ->
            Demo.openRide.replace("\"my_status\": null", "\"my_status\": \"requested\"")
        path.endsWith("F6") -> Demo.openRide
        path.endsWith("F5") -> Demo.finishedRide
        path.endsWith("F4") -> Demo.joinedRide
        path.endsWith("F3/start") -> Demo.hostedRide.replace("scheduled", "live")
        path.contains("F3") -> Demo.hostedRide
        else -> null
    }

    companion object {
        const val HOSTED = "6F9619FF-8B86-4D01-B42D-00CF4FC964F3"
        const val INVITED = "6F9619FF-8B86-4D01-B42D-00CF4FC964F7"
        private const val NOT_FOUND = """{"error": "not_found"}"""
        private val NO_ANSWER = listOf("/logout", "/follow", "/like", "/signals", "/close")

        /** Only the hosted ride looks like this. */
        private const val PLANNED = "\"status\": \"scheduled\", \"visibility\": \"invite_only\",\n         \"start_area\": \"Bandra\""
        private val LIVE = PLANNED.replace("scheduled", "live")
    }
}
