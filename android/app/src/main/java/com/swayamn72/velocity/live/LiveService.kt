package com.swayamn72.velocity.live

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.swayamn72.velocity.core.Alerts

/**
 * Android stops apps that aren't on the screen, except when they show a notification like this
 * one. It does nothing else: the ride itself is a [LiveRide].
 */
class LiveService : Service() {
    /** Keeps the phone awake enough to feel a crash with the screen off. */
    private val awake by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "velocity:ride")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = Alerts.build(
            this, Alerts.Kind.Live, intent?.getStringExtra(TITLE) ?: "Live ride",
            "Your group can see where you are.",
        )
        try {
            ServiceCompat.startForeground(
                this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (_: RuntimeException) {
            // The rider took the permission away, or the app is no longer on the screen.
            stopSelf()
            return START_NOT_STICKY
        }
        // No ride takes longer. It ends the wait even if something goes wrong.
        if (!awake.isHeld) awake.acquire(16 * 60 * 60 * 1000L)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    companion object {
        private const val TITLE = "title"

        fun start(context: Context, title: String) {
            val intent = Intent(context, LiveService::class.java).putExtra(TITLE, title)
            // Only started while the app is on the screen, so the ordinary way is allowed. With
            // the other one, Android closes the app if the ride is over at once.
            context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveService::class.java))
        }
    }
}
