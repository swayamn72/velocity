package com.swayamn72.velocity

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Reply
import com.swayamn72.velocity.core.TokenStore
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

val Request.text: String get() = Buffer().also { body?.writeTo(it) }.readUtf8()

/** Plays the part of the backend, with made-up riders and rides. */
class FakeServer(private val isNew: Boolean = false, loggedIn: Boolean = true) {
    var isOffline = false
    val tokens = MemoryTokenStore(if (loggedIn) "saved" else null)
    val requests = mutableListOf<Request>()
    val api = ApiClient("https://test.invalid", tokens, { answer(it) })

    private fun answer(request: Request): Reply {
        requests += request
        if (isOffline) throw IOException("no signal")
        val body = when (request.url.encodedPath) {
            "/auth/refresh", "/auth/google" -> """{"access_token": "a", "refresh_token": "b"}"""
            "/auth/logout" -> ""
            "/me" -> if (isNew && request.method == "GET") {
                rider.replace("\"age_confirmed\": true", "\"age_confirmed\": false")
            } else {
                rider
            }
            "/me/rides" -> "[$joined, ${hosted.replace("DETAILS", "null")}, $finished]"
            "/me/invites" -> "[$invited]"
            "/me/totals" ->
                """{"rides": 14, "hosted": 5, "distance_m": 1284000, "longest_m": 212000}"""
            "/rides/hosted" -> hosted.replace("DETAILS", details)
            "/rides/invited" -> invited
            else -> return Reply(404, """{"error": "not_found"}""")
        }
        return Reply(200, body)
    }

    private val rider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha Rao", "username": "asharides",
         "email": "asha@example.com", "photo_url": null, "age_confirmed": true,
         "is_moderator": false,
         "bikes": [{"id": "b1", "make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452},
                   {"id": "b2", "make": "Ather", "model": "450X", "engine_cc": null}],
         "emergency_contacts": [{"slot": 1, "name": "Mother", "phone": "+919876543210"}]}
    """
    private val hosted = """
        {"id": "hosted", "title": "Sunday coffee run", "status": "scheduled",
         "visibility": "invite_only", "start_area": "Bandra", "end_area": "Lonavala",
         "starts_at": "2027-01-10T00:30:00.123456Z", "max_riders": 10, "rider_count": 3,
         "pace": "relaxed", "experience": "anyone", "min_engine_cc": 0, "join_form": null,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "host_name": "Asha",
         "my_status": "approved", "invited": false, "details": DETAILS}
    """
    private val details = """
        {"start": {"lat": 19.0596, "lng": 72.8295, "name": "12 Hill Road", "area": "Bandra"},
         "end": {"lat": 18.7546, "lng": 73.4062, "name": "Tiger Point Cafe", "area": "Lonavala"},
         "stops": [{"lat": 18.7866, "lng": 73.3458, "name": "Khopoli breakfast", "area": null}],
         "regroup": null, "invite_code": "K7M2QX9RTP", "request_count": 2,
         "members": [
           {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "role": "host",
            "bike_make": "Royal Enfield", "bike_model": "Himalayan", "distance_m": null},
           {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "role": "sweep",
            "bike_make": "KTM", "bike_model": "390 Adventure", "distance_m": null},
           {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "name": "Meera", "role": "rider",
            "bike_make": null, "bike_model": null, "distance_m": null}]}
    """
    private val joined = """
        {"id": "joined", "title": "Coast road to Alibaug", "status": "scheduled",
         "visibility": "public", "start_area": "Panvel", "end_area": "Alibaug",
         "starts_at": "2027-01-16T01:00:00Z", "max_riders": 15, "rider_count": 9,
         "pace": "steady", "experience": "some", "min_engine_cc": 250, "host_id": "kabir",
         "host_name": "Kabir", "my_status": "requested", "invited": false}
    """
    private val finished = """
        {"id": "finished", "title": "Lavasa loop", "status": "ended", "visibility": "public",
         "start_area": "Pune", "end_area": "Lavasa", "starts_at": "2026-12-20T01:00:00Z",
         "started_at": "2026-12-20T01:10:00Z", "ended_at": "2026-12-20T05:25:00Z",
         "max_riders": 12, "rider_count": 2, "pace": "relaxed", "experience": "anyone",
         "min_engine_cc": 0, "host_id": "kabir", "host_name": "Kabir", "my_status": "approved",
         "invited": false}
    """
    private val invited = """
        {"id": "invited", "title": "Breakfast at Karjat", "status": "scheduled",
         "visibility": "invite_only", "start_area": "Thane", "end_area": "Karjat",
         "starts_at": "2027-01-23T00:30:00Z", "max_riders": 6, "rider_count": 2,
         "pace": "relaxed", "experience": "anyone", "min_engine_cc": 0, "host_id": "kabir",
         "host_name": "Kabir", "my_status": null, "invited": true, "details": null}
    """
}
