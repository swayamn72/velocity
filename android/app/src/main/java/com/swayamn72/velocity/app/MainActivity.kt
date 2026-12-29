package com.swayamn72.velocity.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.KeystoreTokenStore
import com.swayamn72.velocity.core.ServerAddress
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.VelocityTheme

/** Lives as long as the app, so turning the phone doesn't log anyone out. */
class VelocityApplication : Application() {
    val session by lazy {
        val server = ServerAddress(this)
        Session(ApiClient(server.current, KeystoreTokenStore(this)), server)
    }
}

/** The app starts here. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val session = (application as VelocityApplication).session
        setContent { VelocityTheme { RootScreen(session) } }
    }
}
