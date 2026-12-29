package com.swayamn72.velocity.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swayamn72.velocity.BuildConfig
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ServerAddress
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncPillButton
import kotlinx.coroutines.launch

private val nightSky = Color(0xFF150B1C)

@Composable
fun LoginScreen(session: Session) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(nightSky), contentAlignment = Alignment.BottomStart) {
        Image(
            painterResource(R.drawable.login),
            contentDescription = null,
            Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 0.76f to nightSky),
            ),
        )
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Velocity",
                Modifier.changesServerWhenHeld(session),
                color = Color.White,
                fontSize = 46.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Plan rides, ride together and find your riding community.",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(2.dp))
            AsyncPillButton("Continue with Google") {
                GoogleLogin.idToken(context)?.let { session.logIn(it) }
            }
        }
    }
}

/** Does nothing in the released app. */
@Composable
fun Modifier.changesServerWhenHeld(session: Session): Modifier {
    if (!BuildConfig.DEBUG) return this
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    if (isAsking) {
        var typed by remember { mutableStateOf(session.api.baseUrl) }
        val address = ServerAddress.parse(typed)
        AlertDialog(
            onDismissRequest = { isAsking = false },
            title = { Text("Test server") },
            text = {
                OutlinedTextField(
                    typed,
                    { typed = it },
                    label = { Text("https address") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        isAsking = false
                        if (address != null) scope.launch { session.changeServer(address) }
                    },
                    enabled = address != null,
                ) { Text("Save") }
            },
            dismissButton = { TextButton({ isAsking = false }) { Text("Cancel") } },
        )
    }
    return combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onLongClickLabel = "Change the test server",
        onLongClick = { isAsking = true },
        onClick = {},
    )
}
