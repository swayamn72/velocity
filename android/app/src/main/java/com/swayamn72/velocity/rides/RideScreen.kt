package com.swayamn72.velocity.rides

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncPillButton
import com.swayamn72.velocity.design.ConfirmDialog
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.IconTile
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.OptionMenu
import com.swayamn72.velocity.design.PillButton
import com.swayamn72.velocity.design.PillKind
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.Stats
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.ValueRow
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.glassCard
import com.swayamn72.velocity.design.sectionTitle
import com.swayamn72.velocity.places.Place

/** With a code, the rider may see a private ride that they aren't in yet. */
class RideViewModel(
    private val session: Session,
    private val id: String?,
    private val code: InviteCode?,
) : Loader() {
    var ride by mutableStateOf<Ride?>(null)
        private set

    /** This rider isn't in the ride any more, so there may be nothing left to see. */
    var isGone by mutableStateOf(false)
        private set

    val isHost get() = ride?.hostId == session.profile?.id

    fun load() = start {
        ride = if (code == null) {
            session.api.ride(id.orEmpty())
        } else {
            val outside = session.api.invite(code)
            val isInside = outside.myStatus == MemberStatus.Approved
            if (isInside) session.api.ride(outside.id) else outside
        }
    }

    fun change(action: RideAction) = update { session.api.change(it, action) }

    fun setRole(role: Role, rider: Member) = update { session.api.setRole(role, rider.userId, it) }

    fun remove(rider: Member) =
        update { session.api.setStatus(MemberStatus.Removed, rider.userId, it) }

    fun leave() = goAfter { session.api.leave(it) }

    fun declineInvite() = goAfter { session.api.declineInvite(it) }

    suspend fun askToJoin(bike: String?, answers: JoinAnswers? = null) {
        val ride = ride ?: return
        this.ride = session.api.askToJoin(ride.id, code, bike, answers)
    }

    private fun update(work: suspend (String) -> Ride) {
        val id = ride?.id ?: return
        start(replace = true) { ride = work(id) }
    }

    private fun goAfter(work: suspend (String) -> Unit) {
        val id = ride?.id ?: return
        start(replace = true) {
            work(id)
            isGone = true
        }
    }
}

/** Where the ride page can lead. */
class RideLinks(
    val back: () -> Unit,
    val edit: (String) -> Unit,
    val requests: (String) -> Unit,
    val invite: (String) -> Unit,
    val qrCode: (Ride, InviteCode) -> Unit,
)

private enum class Question(val title: String, val text: String) {
    Start("Start ride", "Riders will be able to share their location with the group."),
    End("End ride", "Location sharing stops for everyone."),
    Cancel("Cancel ride", "This can't be undone."),
    Leave("Leave ride", "To come back, you'll have to ask the host again."),
}

/**
 * One ride. What it shows depends on whether this rider is the host, is in the ride, or is
 * still outside.
 */
@Composable
fun RideScreen(session: Session, id: String?, code: InviteCode?, links: RideLinks) {
    val model = viewModel { RideViewModel(session, id, code) }
    // Runs again after coming back from another page.
    LaunchedEffect(Unit) { model.load() }
    LaunchedEffect(model.isGone) { if (model.isGone) links.back() }
    val list = rememberLazyListState()
    var question by rememberSaveable { mutableStateOf<Question?>(null) }
    var isAnswering by rememberSaveable { mutableStateOf(false) }
    var bike by rememberSaveable { mutableStateOf<String?>(null) }
    val ride = model.ride

    ErrorDialog(model.error) { model.error = null }
    question?.let { asked ->
        ConfirmDialog("${asked.title}?", asked.text, asked.title, { question = null }) {
            when (asked) {
                Question.Start -> model.change(RideAction.Start)
                Question.End -> model.change(RideAction.End)
                Question.Cancel -> model.change(RideAction.Cancel)
                Question.Leave -> model.leave()
            }
        }
    }
    val form = ride?.joinForm
    if (isAnswering && form != null) {
        JoinRequestScreen(session, form, ride.hostName ?: "the host", { isAnswering = false }) {
            model.askToJoin(bike, it)
            isAnswering = false
        }
        return
    }

    GlowScreen(
        "Ride",
        onBack = links.back,
        isRefreshing = model.isRefreshing,
        onRefresh = model::load,
        list = list,
        actions = {
            if (ride != null && model.isHost && ride.status == RideStatus.Scheduled) {
                TextButton({ links.edit(ride.id) }) { Text("Edit") }
            }
        },
    ) {
        if (ride == null) {
            item {
                if (model.isLoading) LoadingRow()
                else Footnote("Can't show this ride. Pull down to try again.")
            }
            return@GlowScreen
        }
        item { RideHeader(ride) }
        item { RideNumbers(ride) }
        if (model.isHost && ride.status == RideStatus.Scheduled) {
            item { PillButton("Start ride", { question = Question.Start }) }
        }
        ride.details?.let { details ->
            sectionTitle("Places")
            item { RidePlaces(details) }
            if (model.isHost && !ride.isOver) {
                sectionTitle("Host")
                item { HostTools(ride, details, links) }
                item { Footnote("People with the code can ask to join. You still approve them.") }
            }
            sectionTitle("Riders")
            item {
                GlassRows(
                    *details.members.map { member ->
                        @Composable { MemberRow(member, model, isMe = member.userId == session.profile?.id) }
                    }.toTypedArray(),
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (model.isHost) {
                    HostActions(ride) { question = it }
                } else if (!ride.isOver) {
                    RiderActions(ride, model, onLeave = { question = Question.Leave }) {
                        if (session.profile?.bikes.orEmpty().isNotEmpty()) {
                            GlassRows({ BikeRow(session, bike) { bike = it } })
                        }
                        AsyncPillButton(if (ride.invited) "Join ride" else "Ask to join") {
                            if (form == null) model.askToJoin(bike) else isAnswering = true
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HostTools(ride: Ride, details: RideDetails, links: RideLinks) {
    val context = LocalContext.current
    val code = details.inviteCode?.let(InviteCode::parse)
    GlassRows(
        { ValueRow("Invite riders") { links.invite(ride.id) } },
        { ValueRow("Requests to join", "${details.requestCount ?: 0}") { links.requests(ride.id) } },
        code?.let { { ValueRow("Invite code", it.text) } },
        code?.let { { ValueRow("Show QR code") { links.qrCode(ride, it) } } },
        code?.let { { ValueRow("Share invite") { context.shareInvite(ride, it) } } },
    )
}

@Composable
private fun HostActions(ride: Ride, onAsk: (Question) -> Unit) {
    when (ride.status) {
        RideStatus.Scheduled ->
            PillButton("Cancel ride", { onAsk(Question.Cancel) }, kind = PillKind.Glass)
        RideStatus.Live -> PillButton("End ride", { onAsk(Question.End) }, kind = PillKind.Solid)
        RideStatus.Ended, RideStatus.Cancelled -> Unit
    }
}

/** What someone other than the host can do. `join` is shown if they may ask. */
@Composable
private fun RiderActions(
    ride: Ride,
    model: RideViewModel,
    onLeave: () -> Unit,
    join: @Composable () -> Unit,
) {
    when (ride.myStatus) {
        MemberStatus.Approved -> PillButton("Leave ride", onLeave, kind = PillKind.Glass)
        MemberStatus.Requested -> {
            Text("Waiting for the host to answer", Modifier.glassCard())
            PillButton("Take back request", model::leave, kind = PillKind.Glass)
        }
        MemberStatus.Declined, MemberStatus.Removed ->
            Text("The host said no to your request for this ride.", Modifier.glassCard())
        MemberStatus.Left, null -> {
            if (ride.invited) {
                Text(
                    "${ride.hostName ?: "The host"} invites you to this ride.",
                    Modifier.glassCard(),
                )
            }
            if (ride.riderCount >= ride.maxRiders) {
                Text("This ride is full.", Modifier.glassCard())
            } else {
                join()
            }
            if (ride.invited) {
                PillButton("I can't come", model::declineInvite, kind = PillKind.Glass)
            }
            Footnote(
                if (ride.invited) "After joining, you'll see the exact places and the riders."
                else "If the host approves, you'll see the exact places and the riders.",
            )
        }
    }
}

@Composable
private fun RideHeader(ride: Ride) {
    Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ride.statusLabel?.let {
            Text(
                it,
                color = Theme.colours.accent,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            ride.title,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(ride.startsAt.asRideDate(), style = MaterialTheme.typography.titleMedium)
        ride.areas?.let { Text(it) }
        val host = "Hosted by ${ride.hostName ?: "a deleted rider"}"
        QuietText(listOfNotNull(host, ride.clubName).joinToString(" · "))
    }
}

@Composable
private fun RideNumbers(ride: Ride) {
    Column(Modifier.glassCard(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Stats(
            "Riders" to
                if (ride.isOver) "${ride.riderCount}" else "${ride.riderCount} of ${ride.maxRiders}",
            "Pace" to ride.pace.title,
            "Bikes" to if (ride.minEngineCc == 0) "Any" else "${ride.minEngineCc}+ cc",
        )
        if (ride.experience != Experience.Anyone) QuietText("Good for: ${ride.experience.label}")
    }
}

/** The exact places. Tapping one opens directions. */
@Composable
private fun RidePlaces(details: RideDetails) {
    val context = LocalContext.current
    val rows = buildList {
        add(Triple("Start", R.drawable.ic_map_pin, details.start))
        details.stops.forEachIndexed { index, stop ->
            add(Triple("Stop ${index + 1}", R.drawable.ic_coffee, stop))
        }
        add(Triple("Destination", R.drawable.ic_flag, details.end))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassRows(
            *rows.map { (label, icon, place) ->
                @Composable {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { context.openDirections(place) }
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconTile(icon)
                        Column {
                            Text(place.name, style = MaterialTheme.typography.titleMedium)
                            QuietText(label)
                        }
                    }
                }
            }.toTypedArray(),
        )
        QuietText("Tap a place for directions.", Modifier.padding(horizontal = 6.dp))
    }
}

/** In Google Maps, or in the browser if the phone doesn't have it. */
private fun Context.openDirections(place: Place) {
    val link = "https://www.google.com/maps/dir/?api=1&destination=${place.lat},${place.lng}"
    try {
        startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
    } catch (_: ActivityNotFoundException) {
        // A phone without maps and without a browser has nothing to open.
    }
}

@Composable
private fun MemberRow(member: Member, model: RideViewModel, isMe: Boolean) {
    var isShowingAnswers by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Helmet(member.userId)
        Column(Modifier.weight(1f)) {
            Text(member.displayName, style = MaterialTheme.typography.titleMedium)
            member.bike?.let { QuietText(it) }
            member.distanceM?.let { QuietText(it.asDistance()) }
        }
        member.role.label?.let { QuietText(it, Modifier.padding(end = 8.dp)) }
        if (model.isHost && !isMe) MemberMenu(member, model) { isShowingAnswers = true }
    }
    val answers = member.answers
    if (isShowingAnswers && answers != null) {
        AlertDialog(
            onDismissRequest = { isShowingAnswers = false },
            title = { Text(member.displayName) },
            text = { JoinAnswersText(answers) },
            confirmButton = { TextButton({ isShowingAnswers = false }) { Text("Done") } },
        )
    }
}

/** What the host can do about one rider. */
@Composable
private fun MemberMenu(member: Member, model: RideViewModel, onShowAnswers: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    var isRemoving by remember { mutableStateOf(false) }
    val actions: Map<String, () -> Unit> = buildMap {
        if (model.ride?.isOver == false) {
            for (role in listOf(Role.Lead, Role.Sweep, Role.Rider) - member.role) {
                put("Make ${role.label?.lowercase() ?: "normal rider"}") { model.setRole(role, member) }
            }
            put("Remove from ride") { isRemoving = true }
        }
        if (member.answers != null) put("View join answers", onShowAnswers)
    }
    if (actions.isEmpty()) return
    Box {
        IconButton({ isOpen = true }) {
            Icon(painterResource(R.drawable.ic_more), "Options for ${member.displayName}")
        }
        OptionMenu(isOpen, { isOpen = false }, actions.keys.toList(), { it }) {
            actions.getValue(it)()
        }
    }
    if (isRemoving) {
        ConfirmDialog(
            "Remove ${member.displayName}?",
            "They can't ask to join this ride again.",
            "Remove",
            { isRemoving = false },
        ) { model.remove(member) }
    }
}
