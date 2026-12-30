package com.swayamn72.velocity

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * What the pretend backend answers. The iPhone tests use the same riders and rides, see
 * ios/Velocity/Core/Demo.swift, so the pictures of both apps can be compared.
 */
object Demo {
    /** The next Sunday that isn't tomorrow, or some days after it. The time is in UTC. */
    private fun sunday(days: Long, time: String): String {
        val sunday = LocalDate.now().plusDays(2)
            .with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        return "${sunday.plusDays(days)}T${time}Z"
    }

    val newRider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "email": "asha@example.com",
         "photo_url": null, "age_confirmed": false, "bikes": [], "emergency_contacts": []}
    """

    val rider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "username": "asharides", "email": "asha@example.com",
         "photo_url": null, "age_confirmed": true,
         "bikes": [
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1",
            "make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452},
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F2",
            "make": "Ather", "model": "450X", "engine_cc": null}],
         "emergency_contacts": [{"slot": 1, "name": "Mother", "phone": "+919876543210"}]}
    """

    val hostedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F3", "title": "Lonavala",
         "status": "scheduled", "visibility": "invite_only",
         "start_area": "Bandra", "end_area": "Lonavala",
         "starts_at": "${sunday(0, "00:30:00.123456")}", "max_riders": 10, "rider_count": 3,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "host_name": "Asha",
         "end_lat": 18.75, "end_lng": 73.4, "road_km": 88,
         "my_status": "approved",
         "details": {
           "start": {"lat": 19.05495, "lng": 72.8294, "name": "12 Hill Road", "area": "Bandra"},
           "end": {"lat": 18.75436, "lng": 73.40632, "name": "Lonavala", "area": "Lonavala"},
           "stops": [{"lat": 18.78693, "lng": 73.34418, "name": "Chai at Khopoli", "area": null}],
           "invite_code": "K7M2QX9RTP", "request_count": 2,
           "members": [
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "role": "host", "in_closed_channel": true,
              "bike_make": "Royal Enfield", "bike_model": "Himalayan"},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "role": "sweep", "in_closed_channel": true,
              "bike_make": "KTM", "bike_model": "390 Adventure"},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "name": "Meera", "role": "rider", "in_closed_channel": false,
              "bike_make": null, "bike_model": null}]}}
    """

    val joinedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F4", "title": "Matheran",
         "status": "scheduled", "visibility": "public",
         "start_area": "Panvel", "end_area": "Matheran",
         "end_lat": 19.0, "end_lng": 73.25, "road_km": 80,
         "starts_at": "${sunday(7, "00:30:00")}", "max_riders": 15, "rider_count": 9,
         "pace": "steady", "experience": "some", "min_engine_cc": 250,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": "requested", "distance_km": 34, "details": null}
    """

    val openRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F6", "title": "Alibaug",
         "status": "scheduled", "visibility": "public",
         "start_area": "Panvel", "end_area": "Alibaug",
         "end_lat": 18.65, "end_lng": 72.85, "road_km": 95,
         "starts_at": "${sunday(6, "02:00:00")}", "max_riders": 8, "rider_count": 4,
         "pace": "relaxed", "experience": "anyone", "min_engine_cc": 0,
         "join_form": {"phone": true, "licence": true, "questions": ["Where will you meet us?"]},
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "host_name": "Meera",
         "my_status": null, "distance_km": 41, "details": null}
    """

    val invitedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F7", "title": "Breakfast at Karjat",
         "status": "scheduled", "visibility": "invite_only",
         "start_area": "Thane", "end_area": "Karjat",
         "end_lat": 18.9, "end_lng": 73.3, "road_km": 62,
         "starts_at": "${sunday(13, "00:30:00")}", "max_riders": 6, "rider_count": 2,
         "pace": "relaxed", "experience": "anyone", "min_engine_cc": 0,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": null, "invited": true, "details": null}
    """

    val invitedDetails = """
        {"start": {"lat": 19.2183, "lng": 72.9781, "name": "Thane station", "area": "Thane"},
         "end": {"lat": 18.9107, "lng": 73.3236, "name": "Karjat", "area": "Karjat"},
         "invite_code": null, "request_count": null, "members": []}
    """

    val riders = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "username": "kabir_390"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "username": "rohan",
          "photo_id": "6F9619FF-8B86-4D01-B42D-00CF4FC96461"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "username": null}]
    """

    val rideInvites = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "status": "open"}]
    """

    val finishedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F5", "title": "Lavasa loop",
         "status": "ended", "visibility": "public", "start_area": "Pune", "end_area": "Lavasa",
         "starts_at": "2026-12-20T01:00:00Z", "started_at": "2026-12-20T01:10:00Z",
         "ended_at": "2026-12-20T05:25:00Z", "max_riders": 12, "rider_count": 2,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": "approved",
         "details": {
           "start": {"lat": 18.5204, "lng": 73.8567, "name": "Shaniwar Wada", "area": "Pune"},
           "end": {"lat": 18.4097, "lng": 73.5066, "name": "Lavasa", "area": "Lavasa"},
           "invite_code": null, "request_count": null,
           "members": [
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "role": "host",
              "bike_make": "KTM", "bike_model": "390 Adventure", "distance_m": 131400},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "role": "rider",
              "bike_make": "Royal Enfield", "bike_model": "Himalayan", "distance_m": 128700}]}}
    """

    val ridePost = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96451", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2",
         "author_name": "Meera", "author_photo_id": null, "text": "Rain all the way up, and worth every minute.",
         "photo_id": "6F9619FF-8B86-4D01-B42D-00CF4FC96461", "ride_title": "Lavasa loop",
         "ride_distance_m": 128700, "likes": 42, "comments": 2, "i_like": false,
         "created_at": "2026-12-28T09:30:00.123Z"}
    """

    val textPost = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96452", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3",
         "author_name": "Rohan", "author_photo_id": null, "text": "First ride with a group. Thank you all!",
         "photo_id": null, "ride_title": null, "ride_distance_m": null, "likes": 7, "comments": 0,
         "i_like": true, "created_at": "2026-12-27T15:00:00Z"}
    """

    val newPost = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96453", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF",
         "author_name": "Asha", "author_photo_id": null, "text": "Chai at Khopoli",
         "photo_id": null, "ride_title": null, "ride_distance_m": null, "likes": 0, "comments": 0,
         "i_like": false, "created_at": "2026-12-28T10:00:00Z"}
    """

    val comments = """
        [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96471", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1",
          "author_name": "Kabir", "author_photo_id": null, "text": "That last bend, though!",
          "created_at": "2026-12-28T10:00:00Z"},
         {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96472", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4",
          "author_name": "Zoya", "author_photo_id": null, "text": "Take me along next time",
          "created_at": "2026-12-28T10:20:00Z"}]
    """

    val club = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964C1", "name": "Mumbai Coast Riders",
         "about": "Easy rides along the coast, every Sunday.", "area": "Mumbai",
         "owner_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "owner_name": "Asha",
         "member_count": 3, "my_status": "approved", "request_count": 1}
    """

    val clubMembers = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "status": "requested"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "status": "approved"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "status": "approved"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "name": "Meera", "status": "approved"}]
    """

    val otherRider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "username": "kabir_390", "rides": 31, "hosted": 12,
         "followers": 48, "following": 20, "i_follow": false,
         "bikes": [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964B1", "make": "KTM",
                    "model": "390 Adventure", "engine_cc": 373}]}
    """

    val badges = """
        [{"kind": "distance_km", "goal": 100, "progress": 100},
         {"kind": "distance_km", "goal": 1000, "progress": 1000},
         {"kind": "distance_km", "goal": 5000, "progress": 1284},
         {"kind": "rides", "goal": 10, "progress": 10},
         {"kind": "rides", "goal": 50, "progress": 14},
         {"kind": "hosted", "goal": 10, "progress": 5},
         {"kind": "places", "goal": 10, "progress": 8}]
    """

    val reminders = """
        [{"bike_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1", "kind": "service", "due_on": "2027-02-14"},
         {"bike_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1", "kind": "insurance", "due_on": "2027-06-30"}]
    """

    val reports = """
        [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964A1", "reason": "Kept overtaking inside the group and shouted at us.",
          "created_at": "2026-12-21T09:30:00Z", "reporter_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "reporter_name": "Meera",
          "reported_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "reported_name": "Zoya", "ride_title": "Lavasa loop",
          "reporters": 2}]
    """

    val costs = """
        {"total": 185000,
         "expenses": [
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964A3", "title": "Breakfast", "amount": 65000, "paid_by": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF",
            "paid_by_name": "Asha", "split_between": ["6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"]},
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964A2", "title": "Fuel", "amount": 120000, "paid_by": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1",
            "paid_by_name": "Kabir", "split_between": ["6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"]}],
         "payments": [{"from": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "from_name": "Asha", "to": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "to_name": "Kabir",
                       "amount": 27500}]}
    """

    val foundPlaces = """
        [{"lat": 18.75436, "lng": 73.40632, "name": "Lonavala", "address": "Pune District, Maharashtra", "area": "Lonavala"},
         {"lat": 18.78693, "lng": 73.34418, "name": "Khopoli", "address": "Raigad, Maharashtra", "area": "Khopoli"}]
    """

    val nearbyPlaces = """
        [{"lat": 19.0581, "lng": 72.8347, "name": "Hill Road Fuel", "address": "Hill Road, Bandra",
          "phone": "+91 22 5550 0101", "opening_hours": "24/7", "distance_m": 610},
         {"lat": 19.0668, "lng": 72.8335, "name": "Carter Road Pump", "address": "Khar West",
          "phone": null, "opening_hours": null, "distance_m": 1420},
         {"lat": 19.0472, "lng": 72.8392, "name": "Reclamation Fuel Station", "address": "Bandra Reclamation",
          "phone": "+91 22 5550 0102", "opening_hours": null, "distance_m": 1850}]
    """

    val route = """
        {"meters": 87970, "seconds": 9000,
         "legs": [{"meters": 75606, "seconds": 7500, "ends_at": 107},
                  {"meters": 12364, "seconds": 1500, "ends_at": 163}],
         "turns": [
           {"at": 0, "kind": "start", "text": "Go east on Hill Road.", "road": "Hill Road", "exit": null},
           {"at": 92, "kind": "left", "text": "Turn left onto Khopoli Road.", "road": "Khopoli Road", "exit": null},
           {"at": 107, "kind": "arrive", "text": "You have arrived.", "road": null, "exit": null},
           {"at": 140, "kind": "keep_right", "text": "Keep right.", "road": null, "exit": null},
           {"at": 163, "kind": "arrive", "text": "You have arrived.", "road": null, "exit": null}],
         "line": "mthsBwno{LmGwAkS|@Fwk@pLItKqDt[mCz@cAoMaf@sHoFjk@_c@aGgMjAy]rGuVnFcFb@eDsNsMyh@ciBzCiEoAsy@pRay@~[{]vBgHR{V~K_x@a_@kg@s}@moDa`@_gCoDsJkZe]S{RtNe|D~H]vMbCrz@q@|E}Abw@wp@nEkBviAsJzAyBq@gHz@cFpW{YdLeQnGkq@W}JsFuNwzAmgCYiEzA{HnwBylDlJaX`_@uv@n}@i_AbKyIrOaHf`@ge@foCwbCx_B}kAtVyb@vl@sg@fWs_@lGaGl`@mKtN}WjW}Cb_@g`@dGkCzVKlGoHpEiMtIoGtY}B~F{D~E_LtIsIhCoFt@cqBtA}Rk@yY`Foh@|ByH`KaPlW}\\hI_WpRg]tYqO|m@cRrf@{HbIwCbf@_@ndAwWzY}Bv]eKbYeUxI}Sl_@s[ht@uf@rVkZ~Wsq@xUkRrZ{f@vX{N`d@wh@zNo^zTic@zGsSvOsGjG|BrCmJo@eUlNmKh@yCtDwCdH{@pKlAEeCvBk@rOg@n@aCjSiApGdDwBhCpFkBjMh@jAUBuArChAkBdBvIr@p@vDoCn@Tz@hPw@VaBqDaC~D{IkCyEcGyB{J{Tme@iZgCiDvEkAxEb@n@[[uGxVmIbSUhe@uUoAmNgCkG|B}D`@oE_OaSMeEnBaFoBaInAiE_AeMfBwTfZyr@~E{Pf@sIcAuK"}
    """

    val requests = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "role": "rider",
          "bike_make": "Triumph", "bike_model": "Speed 400",
          "answers": {"phone": "+919876511111", "has_licence": true, "questions": [
            {"question": "Where will you meet us?", "answer": "At the Panvel fuel station"}]}},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "role": "rider",
          "bike_make": null, "bike_model": null}]
    """
}
