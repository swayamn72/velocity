package com.swayamn72.velocity.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import com.swayamn72.velocity.core.Alerts
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.KeystoreTokenStore
import com.swayamn72.velocity.core.Look
import com.swayamn72.velocity.core.PhoneAlarms
import com.swayamn72.velocity.core.ServerAddress
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.VelocityTheme
import com.swayamn72.velocity.live.AndroidRidePhone
import com.swayamn72.velocity.places.AndroidLocation
import com.swayamn72.velocity.rides.InviteCode

/** Lives as long as the app, so turning the phone doesn't log anyone out. */
class VelocityApplication : Application() {
    val session by lazy {
        val server = ServerAddress(this)
        Session(
            ApiClient(server.current, KeystoreTokenStore(this)),
            server,
            AndroidLocation(this),
            Choices(getSharedPreferences(Choices.FILE, MODE_PRIVATE)),
            { AndroidRidePhone(this) },
            alarms = PhoneAlarms(this),
        )
    }

    override fun onCreate() {
        super.onCreate()
        Alerts.makeChannels(this)
    }
}

/** The app starts here. */
class MainActivity : ComponentActivity() {
    private val session get() = (application as VelocityApplication).session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only the first time, not when the phone is turned.
        if (savedInstanceState == null) openInvite(intent)
        setContent {
            val isDark = when (session.choices.look) {
                Look.Automatic -> isSystemInDarkTheme()
                Look.Light -> false
                Look.Dark -> true
            }
            // The clock and the battery above our pages have to stay readable.
            LaunchedEffect(isDark) {
                val clear = SystemBarStyle.auto(0, 0) { isDark }
                enableEdgeToEdge(clear, clear)
            }
            VelocityTheme(isDark) { RootScreen(session) }
        }
    }

    override fun onStart() {
        super.onStart()
        isOpen = true
    }

    override fun onStop() {
        super.onStop()
        isOpen = false
        // Android turns the microphone off for apps that aren't on the screen.
        session.live?.walkie?.release()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openInvite(intent)
    }

    private fun openInvite(intent: Intent) {
        InviteCode.fromLink(intent.dataString)?.let { session.inviteToOpen = it }
    }

    companion object {
        /** Whether the rider sees the app now. If not, they get notifications instead. */
        var isOpen = false
            private set
    }
}
