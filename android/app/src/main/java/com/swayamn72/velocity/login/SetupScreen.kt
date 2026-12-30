package com.swayamn72.velocity.login

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.SwitchRow
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.rememberAsync

/** The first thing after logging in for the first time. */
@Composable
fun SetupScreen(session: Session) {
    var name by rememberSaveable { mutableStateOf(session.profile?.name.orEmpty()) }
    var isAdult by rememberSaveable { mutableStateOf(false) }
    val logOut = rememberAsync { session.logOut() }
    Page(
        "Welcome", onLeave = null,
        actions = { RoundButton(R.drawable.ic_log_out, "Log out", logOut.start) },
        footer = {
            AsyncGoButton("Continue", enabled = isAdult && name.isNotBlank()) {
                session.save(name.trim(), confirmAge = true)
            }
        },
    ) {
        item { Text("What do your friends call you?", style = Type.big) }
        item {
            Field(
                name, { name = it }, "Name",
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                limit = 50,
            )
        }
        item {
            Column(Modifier.box(padding = 8.dp)) {
                SwitchRow("I am 18 or older", isAdult, { isAdult = it })
            }
        }
        item { Note("Riders on Velocity must be adults.") }
    }
}
