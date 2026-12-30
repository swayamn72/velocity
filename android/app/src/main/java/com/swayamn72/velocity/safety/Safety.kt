package com.swayamn72.velocity.safety

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Report
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FormPage
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.WordButton
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.rememberAsync
import kotlinx.serialization.Serializable

/** They can't see each other's posts, rides and profiles. */
suspend fun ApiClient.block(rider: String) {
    request("POST", "/blocks", encode(mapOf("user_id" to rider)))
}

suspend fun ApiClient.unblock(rider: String) = run("DELETE", "/blocks/$rider")

@Serializable
data class BlockedRider(val userId: String, val name: String? = null)

suspend fun ApiClient.blockedRiders(): List<BlockedRider> = get("/blocks")

@Serializable
private data class NewReport(
    val userId: String,
    val rideId: String? = null,
    val postId: String? = null,
    val reason: String,
)

suspend fun ApiClient.report(about: Report, reason: String) {
    val full = about.quote?.let { "$reason\n\nThey wrote: $it" } ?: reason
    request("POST", "/reports", encode(NewReport(about.rider, about.ride, about.post, full)))
}

/** Asks before it blocks someone. */
fun blockQuestion(session: Session, rider: String, name: String, onDone: suspend () -> Unit) =
    Question(
        "Block $name?",
        "You won't see each other's posts and rides. If one of you hosts a ride the other is in, "
            + "that rider is taken out of it.",
        listOf(
            Question.Choice("Block", kind = Go.Main) {
                session.api.block(rider)
                onDone()
            },
        ),
    )

@Composable
fun ReportScreen(session: Session, about: Report, onClose: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    FormPage(
        "Report ${about.name}", onClose, canSave = reason.isNotBlank(), saveLabel = "Send",
        save = { session.api.report(about, reason.trim()) },
    ) {
        Field(
            reason, { reason = it }, "What happened?", lines = 4..10,
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            limit = 450,
        )
        Note("${about.name} won't be told about your report.")
    }
}

@Composable
fun BlockedRidersScreen(session: Session, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.blockedRiders() } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val riders = model.result
    Page("Blocked riders", onBack) {
        if (riders == null && model.isLoading) item { Waiting() }
        items(riders.orEmpty(), key = { it.userId }) { rider ->
            val name = rider.name ?: "Deleted rider"
            ItemRow(
                name, Modifier.box(padding = 10.dp), start = { Helmet(rider.userId, size = 40.dp) },
            ) {
                val unblock = rememberAsync {
                    session.api.unblock(rider.userId)
                    model.load()
                }
                WordButton("Unblock", unblock.start, enabled = !unblock.isWorking)
            }
        }
        if (riders != null && riders.isEmpty()) {
            item {
                Nothing(
                    R.drawable.ic_shield, "Nobody is blocked",
                    "You can block riders on their posts and in rides.",
                )
            }
        }
    }
}
