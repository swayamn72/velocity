package com.swayamn72.velocity.rides

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Choices
import kotlinx.serialization.Serializable

/** Which rides suit this rider. Empty means all. It stays on the phone. */
@Serializable
data class RideMatch(
    val pace: Pace? = null,
    val experience: Experience? = null,
    val bikeId: String? = null,
)

var Choices.match: RideMatch
    get() = try {
        this["ride_match"]?.let { ApiClient.json.decodeFromString<RideMatch>(it) }
    } catch (_: IllegalArgumentException) {
        // Saved by another version of the app.
        null
    } ?: RideMatch()
    set(value) {
        this["ride_match"] = ApiClient.json.encodeToString(value)
    }
