package com.swayamn72.velocity.rides

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.crew.RiderName
import com.swayamn72.velocity.crew.RiderRow
import com.swayamn72.velocity.crew.SearchField
import com.swayamn72.velocity.crew.findRiders
import com.swayamn72.velocity.crew.following
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.Chip
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.InCard
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.WordButton
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.rememberAsync
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class InviteRidersViewModel(private val session: Session, private val ride: String) : Loader() {
    var query by mutableStateOf("")
        private set

    /** Empty until the host searches. */
    var found by mutableStateOf<List<RiderName>?>(null)
        private set
    var invites by mutableStateOf<List<RideInvite>?>(null)
        private set
    private var following by mutableStateOf(emptyList<RiderName>())
    private var members by mutableStateOf(emptySet<String>())

    /** Riders I follow who aren't in the list of invitations already. */
    val others get() = following.filter { rider -> inviteOf(rider) == null }

    fun inviteOf(rider: RiderName) = invites?.find { it.userId == rider.userId }

    fun isIn(rider: RiderName) = rider.userId in members

    fun load() = start {
        coroutineScope {
            val newInvites = async { session.api.invites(ride) }
            val newFollowing = async { session.api.following() }
            val newRide = async { session.api.ride(ride) }
            following = newFollowing.await()
            members = newRide.await().details?.members.orEmpty().map { it.userId }.toSet()
            invites = newInvites.await()
        }
    }

    fun type(text: String) {
        query = text
        if (text.isEmpty()) found = null
    }

    fun search() = start(replace = true) { found = session.api.findRiders(query) }

    suspend fun invite(rider: RiderName) {
        session.api.inviteRider(rider.userId, ride)
        invites = session.api.invites(ride)
    }

    suspend fun withdraw(rider: RiderName) {
        session.api.withdrawInvite(rider.userId, ride)
        invites = session.api.invites(ride)
    }
}

/** The host picks riders. They are in as soon as they say yes. */
@Composable
fun InviteRidersScreen(session: Session, ride: String, onBack: () -> Unit) {
    val model = viewModel { InviteRidersViewModel(session, ride) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val found = model.found
    val invites = model.invites
    Page("Invite riders", onBack, isRefreshing = model.isRefreshing, onRefresh = model::load) {
        item { SearchField("Name or @username", model.query, model::type, model::search) }
        if (found != null) {
            if (found.isEmpty()) item { Note("No riders with this name.") }
            riders(model, found)
        } else if (invites != null) {
            if (invites.isNotEmpty()) {
                item { SectionTitle("Invited") }
                riders(model, invites.map { it.rider })
            }
            item { SectionTitle("Riders you follow") }
            if (model.others.isEmpty()) item { Note("Search for a name or @username.") }
            riders(model, model.others)
            item {
                Note(
                    "Riders you invite are in as soon as they say yes. You don't have to approve "
                        + "them again.",
                )
            }
        } else if (model.isLoading) {
            item { Waiting() }
        }
    }
}

private fun LazyListScope.riders(model: InviteRidersViewModel, riders: List<RiderName>) =
    items(riders, key = { it.userId }) { RiderRow(model, it) }

@Composable
private fun RiderRow(model: InviteRidersViewModel, rider: RiderName) {
    ItemRow(
        rider.displayName, Modifier.box(padding = 10.dp), rider.handle,
        start = { Helmet(rider.userId) },
    ) {
        when {
            model.isIn(rider) -> Note("Joined")
            else -> when (model.inviteOf(rider)?.status) {
                RideInvite.Status.Declined -> Note("Can't come")
                RideInvite.Status.Open -> {
                    var question by remember { mutableStateOf<Question?>(null) }
                    Ask(question) { question = null }
                    InCard {
                        WordButton("Invited", {
                            question = Question(
                                rider.displayName,
                                choices = listOf(
                                    Question.Choice("Take back invitation", R.drawable.ic_x) {
                                        model.withdraw(rider)
                                    },
                                ),
                            )
                        })
                    }
                }
                null -> {
                    val invite = rememberAsync { model.invite(rider) }
                    Chip(
                        isOn = true, invite.start,
                        Modifier.semantics { contentDescription = "Invite ${rider.displayName}" },
                        Role.Button,
                    ) { Text("Invite") }
                }
            }
        }
    }
}
