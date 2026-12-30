package com.swayamn72.velocity.live

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.rides.ride
import kotlinx.serialization.SerializationException

/**
 * Remembers the distance of each ride on this phone until the backend has it. A ride often ends
 * without signal, so it is sent again the next time the app starts.
 */
class DistanceLog(private val choices: Choices) {
    private var all: Map<String, DistanceMeter>
        get() = try {
            choices[KEY]?.let { ApiClient.json.decodeFromString<Map<String, DistanceMeter>>(it) }
                .orEmpty()
        } catch (_: SerializationException) {
            emptyMap()
        }
        set(value) {
            choices[KEY] =
                if (value.isEmpty()) null else ApiClient.json.encodeToString(value)
        }

    operator fun get(ride: String) = all[ride] ?: DistanceMeter()

    operator fun set(ride: String, distance: DistanceMeter) {
        if (distance.meters >= 1) all = all + (ride to distance)
    }

    /** Called when a ride is over, and when the app starts. */
    suspend fun sendAll(api: ApiClient) {
        for ((ride, distance) in all) {
            try {
                api.saveDistance(distance.meters.toInt(), ride)
                // Keep counting if this ride is still going on, or if more was added meanwhile.
                val isOver = api.ride(ride).isOver
                if (isOver && all[ride] == distance) all = all - ride
            } catch (error: ApiError) {
                // It can never be saved, such as after leaving the ride. Without signal it is
                // sent another time.
                val name = (error as? ApiError.Refused)?.name
                if (name == "not_found" || name == "wrong_ride_state") all = all - ride
            }
        }
    }

    companion object {
        const val KEY = "distances"
    }
}
