package com.swayamn72.velocity.places

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/**
 * A spot on the map. `area` is a rough description, such as "Bandra", which people who haven't
 * joined can see. The rest is only for riders in the ride.
 */
@Serializable
data class Place(val lat: Double, val lng: Double, val name: String, val area: String? = null) {
    val point get() = Point(lat, lng)
}

@Serializable
data class Point(val lat: Double, val lng: Double)

/** Metres between two points, straight through the air. */
fun Point.metersTo(other: Point): Double {
    val lat = (other.lat - this.lat) * METERS_PER_DEGREE
    val lng = (other.lng - this.lng) * METERS_PER_DEGREE * cos(Math.toRadians(this.lat))
    return hypot(lat, lng)
}

internal const val METERS_PER_DEGREE = 111_195.0

/** Finds out where the phone is. The tests use a made-up place. */
interface LocationFinder {
    /** Empty if that isn't allowed, or if it can't find out. */
    suspend fun here(): Point?
}

object NoLocation : LocationFinder {
    override suspend fun here(): Point? = null
}

class AndroidLocation(private val context: Context) : LocationFinder {
    override suspend fun here(): Point? {
        fun may(permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PERMISSION_GRANTED

        val mayBeExact = may(ACCESS_FINE_LOCATION)
        if (!mayBeExact && !may(ACCESS_COARSE_LOCATION)) return null
        val manager = context.getSystemService(LocationManager::class.java)
        // The first one is the best. Older phones allow GPS only for the exact location.
        val source = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (mayBeExact) add(LocationManager.GPS_PROVIDER)
        }.firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null
        val found = withTimeoutOrNull(20_000) { manager.locate(source) }
            ?: manager.getLastKnownLocation(source)
        return found?.let { Point(it.latitude, it.longitude) }
    }

    /** Only called after the check above. */
    @Suppress("MissingPermission")
    private suspend fun LocationManager.locate(source: String): Location? =
        suspendCancellableCoroutine { waiting ->
            val stop = CancellationSignal()
            waiting.invokeOnCancellation { stop.cancel() }
            LocationManagerCompat.getCurrentLocation(
                this, source, stop, ContextCompat.getMainExecutor(context),
            ) { found -> if (waiting.isActive) waiting.resume(found) }
        }
}
