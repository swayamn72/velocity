package com.swayamn72.velocity.garage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.BlockedRiders
import com.swayamn72.velocity.app.Moderation
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Choices
import com.swayamn72.velocity.core.Look
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.core.rememberNotificationRequest
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.SwitchRow
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.live.CrashRule
import com.swayamn72.velocity.rides.myRides
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(session: Session, open: (Address) -> Unit, onBack: () -> Unit) {
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    val choices = session.choices
    Page("Settings", onBack) {
        item {
            Named("Look") {
                ChipPicker(choices.look, Look.entries, { it.label }) { choices.look = it }
            }
        }
        item { CrashSwitch(choices) }
        item { ReminderSwitch(session) }
        item {
            OpenRow(R.drawable.ic_user_x, "Blocked riders") { open(BlockedRiders) }
        }
        if (session.profile?.isModerator == true) {
            item { OpenRow(R.drawable.ic_shield, "Review reports") { open(Moderation) } }
        }
        item {
            ItemRow(
                R.drawable.ic_log_out, "Log out",
                Modifier.press {
                    question = Question(
                        "Log out?",
                        choices = listOf(
                            Question.Choice("Log out", kind = Go.Main) { session.logOut() },
                        ),
                    )
                }.box(),
            )
        }
        item {
            ItemRow(
                R.drawable.ic_trash_2, "Delete account",
                Modifier.press {
                    question = Question(
                        "Delete your account?",
                        "Your details are removed and rides you host are cancelled. This can't "
                            + "be undone.",
                        listOf(
                            Question.Choice("Delete account", kind = Go.Main) {
                                session.deleteAccount()
                            },
                        ),
                        "Keep it",
                    )
                }.box(),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                session.profile?.email?.let { Note("Logged in as $it") }
                Note(
                    "Map by OpenFreeMap and OpenMapTiles, with data from © OpenStreetMap "
                        + "contributors. Places and roads powered by Geoapify.",
                )
            }
        }
    }
}

@Composable
private fun CrashSwitch(choices: Choices) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.box(padding = 8.dp)) {
            SwitchRow(
                "Crash detection", choices[CrashRule.SETTING] == "on",
                { choices[CrashRule.SETTING] = if (it) "on" else null },
            )
        }
        Note(
            "During a live ride, asks if you're OK after a hard hit and a sudden stop. If you "
                + "don't answer in 30 seconds, the group is asked for help. It's experimental "
                + "and can miss a crash. It doesn't call emergency services.",
        )
    }
}

@Composable
private fun ReminderSwitch(session: Session) {
    val scope = rememberCoroutineScope()
    val askForNotifications = rememberNotificationRequest()
    val reminders = session.reminders
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.box(padding = 8.dp)) {
            SwitchRow("Ride reminders", reminders.isOnForRides, { isOn ->
                reminders.isOnForRides = isOn
                if (isOn) {
                    askForNotifications()
                    scope.launch {
                        try {
                            reminders.update(session.api.myRides())
                        } catch (_: ApiError) {
                            // The Ride tab sets them the next time it has signal.
                        }
                    }
                }
            })
        }
        Note("A day and an hour before each ride. This switch is only for this phone.")
    }
}
