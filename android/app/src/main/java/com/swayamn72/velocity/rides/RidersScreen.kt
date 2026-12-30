package com.swayamn72.velocity.rides

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.Answers
import com.swayamn72.velocity.app.Report
import com.swayamn72.velocity.app.RiderPage
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.safety.blockQuestion

class RidersViewModel(private val session: Session, private val id: String) : Loader() {
    var ride by mutableStateOf<Ride?>(null)
        private set

    val isHost get() = ride?.hostId == session.profile?.id

    fun load() = start { ride = session.api.ride(id) }

    suspend fun setRole(role: Role, rider: Member) {
        ride = session.api.setRole(role, rider.userId, id)
    }

    suspend fun setClosedChannel(isIn: Boolean, rider: Member) {
        ride = session.api.setClosedChannel(isIn, rider.userId, id)
    }

    suspend fun remove(rider: Member) {
        ride = session.api.setStatus(MemberStatus.Removed, rider.userId, id)
    }
}

/** The riders in a ride, with what this rider can do about each of them. */
@Composable
fun RidersScreen(session: Session, ride: String, open: (Address) -> Unit, onBack: () -> Unit) {
    val model = viewModel { RidersViewModel(session, ride) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    val now = model.ride
    Page("Riders", onBack, isRefreshing = model.isRefreshing, onRefresh = model::load) {
        if (now == null && model.isLoading) item { Waiting() }
        items(now?.details?.members.orEmpty(), key = { it.userId }) { member ->
            val isMe = member.userId == session.profile?.id
            val asks = Modifier.press {
                question = options(session, model, member, open, onBack) { question = it }
            }
            val facts = listOfNotNull(member.role.label, member.bike, member.distanceM?.asDistance())
            ItemRow(
                if (isMe) "You" else member.displayName,
                (if (isMe) Modifier else asks).box(padding = 10.dp),
                facts.joinToString(", ").ifEmpty { null },
                start = { RiderPicture(member.userId, member.photoId) },
            ) {
                if (member.inClosedChannel == true) Symbol(R.drawable.ic_lock, size = 18.dp)
                if (!isMe) Symbol(R.drawable.ic_ellipsis, size = 20.dp)
            }
        }
        if (now != null && model.isHost && !now.isOver) {
            item {
                Note(
                    "The closed channel is a second walkie-talkie channel. Only you and the "
                        + "riders you add can hear it.",
                )
            }
        }
    }
}

private fun options(
    session: Session, model: RidersViewModel, rider: Member, open: (Address) -> Unit,
    onBack: () -> Unit, onAsk: (Question) -> Unit,
): Question {
    val ride = model.ride
    val name = rider.displayName
    val choices = buildList {
        add(
            Question.Choice("View profile", R.drawable.ic_user, opens = true) {
                open(RiderPage(rider.userId))
            },
        )
        if (ride != null && rider.answers != null) {
            add(
                Question.Choice("View join answers", R.drawable.ic_info, opens = true) {
                    open(Answers(ride.id, rider.userId))
                },
            )
        }
        if (ride != null && model.isHost && !ride.isOver) {
            for (role in listOf(Role.Lead, Role.Sweep, Role.Rider)) {
                if (role == rider.role) continue
                val label = role.label?.lowercase() ?: "normal rider"
                add(Question.Choice("Make $label", role.icon) { model.setRole(role, rider) })
            }
            val isIn = rider.inClosedChannel == true
            add(
                Question.Choice(
                    if (isIn) "Take out of closed channel" else "Add to closed channel",
                    R.drawable.ic_lock,
                ) { model.setClosedChannel(!isIn, rider) },
            )
            add(
                Question.Choice("Remove from ride", R.drawable.ic_minus, opens = true) {
                    onAsk(removeQuestion(model, rider))
                },
            )
        }
        add(
            Question.Choice("Report", R.drawable.ic_flag, opens = true) {
                open(Report(rider.userId, name, ride = ride?.id))
            },
        )
        add(
            Question.Choice("Block", R.drawable.ic_user_x, opens = true) {
                onAsk(
                    blockQuestion(session, rider.userId, name) {
                        // If the blocked rider hosts this ride, I'm out of it now.
                        if (rider.role == Role.Host) onBack() else model.load()
                    },
                )
            },
        )
    }
    return Question(name, choices = choices)
}

private fun removeQuestion(model: RidersViewModel, rider: Member) = Question(
    "Remove ${rider.displayName}?", "They can't see the ride or the group any more.",
    listOf(Question.Choice("Remove", kind = Go.Main) { model.remove(rider) }),
)

/** What a rider wrote when they asked to join. Only for the host. */
@Composable
fun AnswersScreen(session: Session, ride: String, rider: String, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.ride(ride) } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val member = model.result?.details?.members?.find { it.userId == rider }
    Page(member?.displayName ?: "Join answers", onBack) {
        if (member == null && model.isLoading) item { Waiting() }
        member?.answers?.let { answers ->
            item { Column(Modifier.box()) { JoinAnswersText(answers) } }
        }
    }
}
