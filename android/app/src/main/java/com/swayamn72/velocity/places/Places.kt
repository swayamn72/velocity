package com.swayamn72.velocity.places

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.RiderError
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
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

data class Point(val lat: Double, val lng: Double)

/** Finds places. The tests use made-up ones. */
interface PlaceFinder {
    suspend fun find(text: String): List<Place>

    /** Names a spot. Without internet it still works, but with a plain name. */
    suspend fun describe(point: Point): Place

    /** Where the phone is. Empty if that isn't allowed, or if it can't find out. */
    suspend fun here(): Point?
}

object NoPlaces : PlaceFinder {
    override suspend fun find(text: String) = emptyList<Place>()
    override suspend fun describe(point: Point) = Place(point.lat, point.lng, UNNAMED)
    override suspend fun here(): Point? = null
}

private const val UNNAMED = "Pin on the map"

/** Uses the address search that is built into the phone. It is free and needs no key. */
class AndroidPlaces(private val context: Context) : PlaceFinder {
    override suspend fun find(text: String): List<Place> = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) throw RiderError("This phone can't search for places.")
        try {
            // The newer way does the same, but doesn't exist on older phones.
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocationName(text, 10).orEmpty()
                .filter { it.hasLatitude() && it.hasLongitude() }
                .map { it.asPlace(Point(it.latitude, it.longitude)) }
                .distinct()
        } catch (_: IOException) {
            throw ApiError.Offline
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    override suspend fun describe(point: Point): Place = withContext(Dispatchers.IO) {
        val address = try {
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocation(point.lat, point.lng, 1)?.firstOrNull()
        } catch (_: IOException) {
            null
        }
        address?.asPlace(point) ?: Place(point.lat, point.lng, UNNAMED)
    }

    private fun Address.asPlace(point: Point): Place {
        val rough = subLocality ?: locality ?: subAdminArea ?: adminArea
        // For a house, Android gives only its number as the name. "3RVC+5X" is a plus code.
        val ownName = featureName?.takeIf { name -> name.any { it.isLetter() } && '+' !in name }
        val firstLine = if (maxAddressLineIndex >= 0) getAddressLine(0) else null
        val street = firstLine?.split(", ")?.filter { '+' !in it }?.take(2)?.joinToString(", ")
        val name = ownName ?: street?.ifBlank { null } ?: rough ?: UNNAMED
        return Place(point.lat, point.lng, name.take(200), rough?.take(200))
    }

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
