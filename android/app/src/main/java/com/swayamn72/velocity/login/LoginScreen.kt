package com.swayamn72.velocity.login

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.BuildConfig
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ServerAddress
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.BottomCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.cardSurface

/** The words on the bright sky of the picture. */
private val inkOnSky = Color(0xFF2A0F33)

@Composable
fun LoginScreen(session: Session) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color(0xFF150B1C))) {
        Scenery(R.drawable.login, Modifier.fillMaxSize())
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 44.dp)
                .changesServerWhenHeld(session),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Velocity", Modifier.semantics { heading() }, inkOnSky,
                style = Type.huge.copy(fontSize = 58.sp, letterSpacing = (-3.6).sp),
            )
            Text("Ride together", color = inkOnSky, style = Type.number)
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(10.dp)
                .fillMaxWidth()
                .cardSurface()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Your crew is waiting", style = Type.heading, textAlign = TextAlign.Center)
            AsyncGoButton("Continue with Google") {
                GoogleLogin.idToken(context)?.let { session.logIn(it) }
            }
            Note("You must be 18 or older.")
        }
    }
}

/** Hold the name of the app to use another test server. Does nothing in the released app. */
@Composable
fun Modifier.changesServerWhenHeld(session: Session): Modifier {
    if (!BuildConfig.DEBUG) return this
    var isAsking by remember { mutableStateOf(false) }
    if (isAsking) {
        var typed by remember { mutableStateOf(session.api.baseUrl) }
        val address = ServerAddress.parse(typed)
        BottomCard({ isAsking = false }) {
            Text("Test server", style = Type.heading)
            Field(typed, { typed = it }, "https address")
            AsyncGoButton("Save", enabled = address != null) {
                isAsking = false
                address?.let { session.changeServer(it) }
            }
            GoButton("Cancel", { isAsking = false }, kind = Go.Quiet)
        }
    }
    return combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onLongClickLabel = "Change the test server",
        onLongClick = { isAsking = true },
        onClick = {},
    )
}
