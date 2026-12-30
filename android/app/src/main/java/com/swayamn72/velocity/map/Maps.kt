package com.swayamn72.velocity.map

import androidx.annotation.DrawableRes
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.Point
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Places and roads. Our own backend asks a map company for them, so the app never talks to that
// company and it never learns who asks. See "Maps" in docs/api.md.

/** A place that was found by its name or by a pin on the map. */
@Serializable
data class FoundPlace(
    val lat: Double,
    val lng: Double,
    val name: String,
    val address: String? = null,
    val area: String? = null,
) {
    val place get() = Place(lat, lng, name, area)
}

/** Something a rider may need on the road. */
@Serializable
enum class NearbyKind(val label: String, @param:DrawableRes val icon: Int) {
    @SerialName("fuel") Fuel("Fuel", R.drawable.ic_fuel),
    @SerialName("food") Food("Food", R.drawable.ic_utensils),
    @SerialName("repair") Repair("Repair", R.drawable.ic_wrench),
    @SerialName("hospital") Hospital("Hospital", R.drawable.ic_hospital),
}

@Serializable
data class NearbyPlace(
    val lat: Double,
    val lng: Double,
    val name: String,
    val address: String? = null,
    val phone: String? = null,
    val openingHours: String? = null,
    val distanceM: Double,
) {
    val id get() = "$lat,$lng,$name"
    val point get() = Point(lat, lng)

    /** For the phone app. Empty if there is nothing to call. */
    val callLink
        get() = phone.orEmpty().filter { it == '+' || it in '0'..'9' }.ifEmpty { null }
            ?.let { "tel:$it" }
}

/** The road through all places of a ride. */
@Serializable
data class Route(
    /** The points of the road, in Google's short form. */
    val line: String,
    val meters: Double,
    /** For a normal day, without breaks. */
    val seconds: Double,
    val legs: List<Leg> = emptyList(),
    val turns: List<Turn> = emptyList(),
) {
    /** From one place to the next. */
    @Serializable
    data class Leg(
        val meters: Double,
        val seconds: Double,
        /** The number of the point of the road where it ends. */
        val endsAt: Int,
    )

    @Serializable
    data class Turn(
        /** The number of the point of the road where it is. */
        val at: Int,
        /** Stays text, so a new kind from the backend doesn't break the app. */
        val kind: String,
        /** A whole sentence, such as "Turn left onto Khopoli Road." */
        val text: String,
    )

    val points: List<Point> by lazy { pointsIn(line) }

    companion object {
        /**
         * Reads Google's "encoded polyline" format: each point is the difference from the one
         * before, in units of 0.00001 degrees, 5 bits per letter.
         */
        fun pointsIn(text: String): List<Point> {
            val points = mutableListOf<Point>()
            var lat = 0
            var lng = 0
            var first: Int? = null
            var value = 0
            var shift = 0
            for (letter in text) {
                val bits = letter.code - 63
                if (bits !in 0..63 || shift > 30) return points
                value = value or ((bits and 0x1F) shl shift)
                shift += 5
                if (bits >= 0x20) continue
                val number = if (value and 1 == 0) value shr 1 else (value shr 1).inv()
                value = 0
                shift = 0
                val before = first
                if (before == null) {
                    first = number
                } else {
                    lat += before
                    lng += number
                    first = null
                    points += Point(lat / 100_000.0, lng / 100_000.0)
                }
            }
            return points
        }
    }
}

@Serializable
private data class PlaceSearch(val text: String, val near: Point? = null)

@Serializable
private data class NearbySearch(val kind: NearbyKind, val lat: Double, val lng: Double)

@Serializable
private data class PlaceName(val name: String, val area: String? = null)

/** Up to 8 places. Every search costs a little, so wait until the rider stops typing. */
suspend fun ApiClient.places(text: String, near: Point?): List<FoundPlace> =
    decode(request("POST", "/maps/search", encode(PlaceSearch(text, near))))

/** What is at a pin on the map. Without internet it still gives a place, with a plain name. */
suspend fun ApiClient.placeAt(point: Point): Place {
    val found = try {
        decode<PlaceName>(request("POST", "/maps/name", encode(point)))
    } catch (_: ApiError) {
        null
    }
    return Place(point.lat, point.lng, found?.name ?: "Pin on the map", found?.area)
}

suspend fun ApiClient.nearby(kind: NearbyKind, point: Point): List<NearbyPlace> =
    decode(request("POST", "/maps/nearby", encode(NearbySearch(kind, point.lat, point.lng))))

/**
 * Routes that were loaded since the app started. They work without signal, and going back to a
 * ride shows its road at once.
 */
private val known = ConcurrentHashMap<List<Point>, Route>()

suspend fun ApiClient.routeThrough(places: List<Point>): Route =
    known[places] ?: decode<Route>(request("POST", "/maps/route", encode(mapOf("places" to places))))
        .also { known[places] = it }

/** The road that everyone in the ride follows. Only for riders who are in it. */
suspend fun ApiClient.routeOf(ride: String, places: List<Point>): Route =
    known[places] ?: get<Route>("/rides/$ride/route").also { known[places] = it }

/**
 * Our own directions don't know the traffic of the moment. Google Maps does, so riders can open
 * the same way there. The way starts where the rider is.
 */
fun googleMapsWay(places: List<Point>): String? {
    val end = places.lastOrNull() ?: return null
    // Google allows 9 places on the way.
    val between = places.dropLast(1).takeLast(9).joinToString("|") { "${it.lat},${it.lng}" }
    val link = "https://www.google.com/maps/dir/?api=1" +
        "&destination=${end.lat},${end.lng}&travelmode=two-wheeler"
    return if (between.isEmpty()) link
    else link + "&waypoints=" + URLEncoder.encode(between, "UTF-8")
}
