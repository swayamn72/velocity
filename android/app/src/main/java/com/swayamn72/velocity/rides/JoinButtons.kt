package com.swayamn72.velocity.rides

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.Theme

/** How a rider gets into a ride: which bike they bring, and what the host asks. */
@Composable
fun JoinButtons(
    session: Session,
    ride: RideFacts,
    code: InviteCode? = null,
    onAsked: suspend (Ride) -> Unit,
    onDecline: (() -> Unit)? = null,
) {
    var question by remember(ride.id) { mutableStateOf<Question?>(null) }
    var bike by remember(ride.id) { mutableStateOf<String?>(null) }
    var isAnswering by remember(ride.id) { mutableStateOf(false) }
    val form = ride.joinForm
    val bikes = session.profile?.bikes.orEmpty()

    suspend fun ask(answers: JoinAnswers?) =
        onAsked(session.api.askToJoin(ride.id, code, bike, answers))

    fun choice(name: String, id: String?) = Question.Choice(name, opens = form != null) {
        bike = id
        if (form == null) ask(null) else isAnswering = true
    }

    Ask(question) { question = null }
    if (isAnswering && form != null) {
        Dialog(
            { isAnswering = false },
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            JoinRequestScreen(
                session, form, ride.hostName ?: "the host", { isAnswering = false },
            ) {
                ask(it)
                isAnswering = false
            }
        }
    }
    if (ride.riderCount >= ride.maxRiders) {
        Text("This ride is full.", color = Theme.colours.dim)
    } else {
        AsyncGoButton(if (ride.invited) "Join ride" else "Ask to join") {
            // Riders with one bike don't have to choose.
            if (bikes.size > 1) {
                question = Question(
                    "Which bike?",
                    choices = bikes.map { choice("${it.make} ${it.model}", it.id) } +
                        choice("Not decided", null),
                )
            } else {
                bike = bikes.firstOrNull()?.id
                if (form == null) ask(null) else isAnswering = true
            }
        }
    }
    if (ride.invited && onDecline != null) {
        AsyncGoButton("I can't come", kind = Go.Quiet) {
            session.api.declineInvite(ride.id)
            onDecline()
        }
    }
}
