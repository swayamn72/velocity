package com.swayamn72.velocity.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.community.RiderName
import com.swayamn72.velocity.community.findRiders
import com.swayamn72.velocity.community.following
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlassField
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.OptionMenu
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.rememberAsync
import com.swayamn72.velocity.design.sectionTitle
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
    val keyboard = LocalSoftwareKeyboardController.current
    val found = model.found
    val invites = model.invites
    GlowScreen(
        "Invite riders",
        onBack = onBack,
        isRefreshing = model.isRefreshing,
        onRefresh = model::load,
    ) {
        item {
            GlassRows({
                GlassField(
                    model.query,
                    model::type,
                    "Name or @username",
                    keyboard = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Search,
                    ),
                    actions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        model.search()
                    }),
                )
            })
        }
        if (found != null) {
            sectionTitle("Search results")
            if (found.isEmpty()) item { Footnote("No riders with this name.") }
            else item { RiderRows(model, found) }
        } else if (invites != null) {
            if (invites.isNotEmpty()) {
                sectionTitle("Invited")
                item { RiderRows(model, invites.map { it.rider }) }
            }
            sectionTitle("Riders you follow")
            if (model.others.isEmpty()) item { Footnote("Search for a name or @username.") }
            else item { RiderRows(model, model.others) }
            item {
                Footnote(
                    "Riders you invite are in as soon as they say yes. You don't have to "
                        + "approve them again.",
                )
            }
        } else if (model.isLoading) {
            item { LoadingRow() }
        }
    }
    ErrorDialog(model.error) { model.error = null }
}

@Composable
private fun RiderRows(model: InviteRidersViewModel, riders: List<RiderName>) {
    GlassRows(*riders.map { rider -> @Composable { RiderRow(model, rider) } }.toTypedArray())
}

@Composable
private fun RiderRow(model: InviteRidersViewModel, rider: RiderName) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Helmet(rider.userId)
        Column(Modifier.weight(1f)) {
            Text(rider.displayName, style = MaterialTheme.typography.titleMedium)
            rider.handle?.let { QuietText(it) }
        }
        when {
            model.isIn(rider) -> QuietText("Joined", Modifier.padding(end = 8.dp))
            else -> when (model.inviteOf(rider)?.status) {
                RideInvite.Status.Declined -> QuietText("Can't come", Modifier.padding(end = 8.dp))
                RideInvite.Status.Open -> {
                    var isOpen by remember { mutableStateOf(false) }
                    val withdraw = rememberAsync { model.withdraw(rider) }
                    Box {
                        TextButton({ isOpen = true }, enabled = !withdraw.isWorking) {
                            Text("Invited")
                        }
                        OptionMenu(
                            isOpen, { isOpen = false }, listOf("Take back invitation"), { it },
                        ) { withdraw.start() }
                    }
                }
                null -> {
                    val invite = rememberAsync { model.invite(rider) }
                    TextButton(invite.start, enabled = !invite.isWorking) { Text("Invite") }
                }
            }
        }
    }
}
