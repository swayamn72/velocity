package com.swayamn72.velocity.live

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.swayamn72.velocity.app.MainActivity
import com.swayamn72.velocity.core.Alerts
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.voice.PhoneAudio
import java.time.Instant
import kotlin.math.sqrt

/** GPS, the motion sensor, the voice and the notifications of a real phone. */
class AndroidRidePhone(private val context: Context) : RidePhone {
    override val audio = PhoneAudio(context)
    private val speaker by lazy { Speaker(context) }
    private val locations = context.getSystemService(LocationManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var listener: LocationListener? = null
    private var feeler: SensorEventListener? = null

    override fun follow(title: String, onFix: (Fix) -> Unit): Boolean {
        if (listener != null) return true
        val isAllowed =
            ContextCompat.checkSelfPermission(context, ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
        if (!isAllowed || LocationManager.GPS_PROVIDER !in locations.allProviders) return false
        // Not a short form, because older phones need all of its functions.
        val new = object : LocationListener {
            override fun onLocationChanged(location: Location) = onFix(location.asFix())
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        // Once a second. The ride itself decides how many of them it sends.
        locations.requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 1000, 0f, new, Looper.getMainLooper(),
        )
        listener = new
        LiveService.start(context, title)
        return true
    }

    override fun feel(onHit: (Double) -> Unit) {
        if (feeler != null) return
        // Without the pull of the earth.
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) ?: return
        val new = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val (x, y, z) = event.values
                val force = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
                if (force >= CrashRule.HARD_HIT) onHit(force.toDouble())
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        // About 50 times a second.
        sensors.registerListener(new, sensor, SensorManager.SENSOR_DELAY_GAME)
        feeler = new
    }

    override fun stop() {
        listener?.let { locations.removeUpdates(it) }
        listener = null
        feeler?.let { sensors.unregisterListener(it) }
        feeler = null
        LiveService.stop(context)
    }

    override fun say(text: String) = speaker.say(text)

    override fun beQuiet() = speaker.stop()

    override fun alert(text: String, id: String) {
        if (!MainActivity.isOpen) Alerts.show(context, Alerts.Kind.Signals, id, text)
    }

    private fun Location.asFix(): Fix {
        // The clock of the phone can be wrong. How old the reading is, is always right.
        val age = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000
        return Fix(
            Point(latitude, longitude),
            accuracy = if (hasAccuracy()) accuracy.toDouble() else -1.0,
            speed = if (hasSpeed()) speed.toDouble() else -1.0,
            course = if (hasBearing()) bearing.toDouble() else -1.0,
            time = Instant.now().minusMillis(age),
        )
    }
}
