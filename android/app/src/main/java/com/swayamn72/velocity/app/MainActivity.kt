package com.swayamn72.velocity.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.KeystoreTokenStore
import com.swayamn72.velocity.core.ServerAddress
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.VelocityTheme
import com.swayamn72.velocity.places.AndroidPlaces
import com.swayamn72.velocity.rides.InviteCode

/** Lives as long as the app, so turning the phone doesn't log anyone out. */
class VelocityApplication : Application() {
    val session by lazy {
        val server = ServerAddress(this)
        Session(
            ApiClient(server.current, KeystoreTokenStore(this)),
            server,
            AndroidPlaces(this),
            Choices(getSharedPreferences("choices", MODE_PRIVATE)),
        )
    }
}

/** The app starts here. */
class MainActivity : ComponentActivity() {
    private val session get() = (application as VelocityApplication).session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only the first time, not when the phone is turned.
        if (savedInstanceState == null) openInvite(intent)
        setContent { VelocityTheme { RootScreen(session) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openInvite(intent)
    }

    private fun openInvite(intent: Intent) {
        InviteCode.fromLink(intent.dataString)?.let { session.inviteToOpen = it }
    }
}
