package com.swayamn72.velocity.live

import androidx.annotation.DrawableRes
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Contact
import com.swayamn72.velocity.core.InstantSerializer
import com.swayamn72.velocity.places.Place
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.rides.Ride
import com.swayamn72.velocity.voice.VoiceChannel
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a rider was when the backend last heard from them. */
@Serializable
data class LiveLocation(
    val userId: String,
    val lat: Double,
    val lng: Double,
    /** Direction in degrees, where 0 is north. Empty when standing still. */
    val heading: Int? = null,
    @Serializable(InstantSerializer::class) val receivedAt: Instant,
) {
    val point get() = Point(lat, lng)

    /** Probably without signal. The map shows these faded. */
    fun isOld(now: Instant) = Duration.between(receivedAt, now).seconds > 90
}

@Serializable
enum class SignalKind(val label: String, @param:DrawableRes val icon: Int) {
    @SerialName("fuel") Fuel("Fuel", R.drawable.ic_fuel),
    @SerialName("stop") Stop("Stop", R.drawable.ic_pause),
    @SerialName("help") Help("Help", R.drawable.ic_triangle_alert),
    ;

    fun message(name: String) = when (this) {
        Fuel -> "$name needs fuel"
        Stop -> "$name wants to stop"
        Help -> "$name needs help"
    }
}

@Serializable
data class Signal(
    val id: String,
    val userId: String,
    @SerialName("type") val kind: SignalKind,
    /** Only for help, and only if the phone knew where it was. */
    val lat: Double? = null,
    val lng: Double? = null,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
) {
    val point: Point?
        get() {
            val lat = lat ?: return null
            val lng = lng ?: return null
            return Point(lat, lng)
        }
}

/**
 * What the backend sends over the live connection. `type` stays text, so messages from a newer
 * backend are ignored and don't break the app.
 */
@Serializable
data class LiveMessage(
    val type: String,
    val locations: List<LiveLocation> = emptyList(),
    val signal: Signal? = null,
    /** A signal that was taken back. */
    val id: String? = null,
    /** The next three are for the walkie-talkie. */
    val channel: VoiceChannel? = null,
    val userId: String? = null,
    val by: String? = null,
)

@Serializable
private data class NewSignal(
    val id: String, val type: SignalKind, val lat: Double? = null, val lng: Double? = null,
)

suspend fun ApiClient.signals(ride: String): List<Signal> = get("/rides/$ride/signals")

/** Safe to repeat with the same id: the group is told only once. */
suspend fun ApiClient.sendSignal(id: String, kind: SignalKind, at: Point?, ride: String) {
    request("POST", "/rides/$ride/signals", encode(NewSignal(id, kind, at?.lat, at?.lng)))
}

suspend fun ApiClient.takeBackSignal(id: String, ride: String) =
    run("DELETE", "/rides/$ride/signals/$id")

/** Only for the host and the lead. Empty clears it. */
suspend fun ApiClient.setRegroup(place: Place?, ride: String): Ride =
    if (place == null) decode(request("DELETE", "/rides/$ride/regroup"))
    else send("PUT", "/rides/$ride/regroup", place)

suspend fun ApiClient.saveDistance(meters: Int, ride: String) {
    request("PUT", "/rides/$ride/my-distance", encode(mapOf("distance_m" to meters)))
}

/** Only for the host, after this rider asked for help. */
suspend fun ApiClient.contactsOf(rider: String, ride: String): List<Contact> =
    get("/rides/$ride/members/$rider/contacts")
