package com.swayamn72.velocity.login

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncPillButton
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.glassCard
import kotlinx.coroutines.launch

/** The first thing after logging in for the first time. */
@Composable
fun SetupScreen(session: Session) {
    var name by rememberSaveable { mutableStateOf(session.profile?.name.orEmpty()) }
    var isAdult by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    GlowScreen(
        "Welcome",
        actions = { TextButton({ scope.launch { session.logOut() } }) { Text("Log out") } },
    ) {
        item {
            OutlinedTextField(
                name,
                { name = it.take(50) },
                Modifier.fillMaxWidth(),
                label = { Text("Your name") },
                singleLine = true,
            )
        }
        item {
            Row(
                Modifier
                    .glassCard(padding = 0.dp)
                    .toggleable(isAdult, role = Role.Switch) { isAdult = it }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("I am 18 or older", Modifier.weight(1f))
                Switch(isAdult, onCheckedChange = null)
            }
        }
        item { QuietText("Riders on Velocity must be adults.", Modifier.padding(horizontal = 6.dp)) }
        item {
            AsyncPillButton("Continue", enabled = isAdult && name.isNotBlank()) {
                session.save(name.trim(), confirmAge = true)
            }
        }
    }
}
