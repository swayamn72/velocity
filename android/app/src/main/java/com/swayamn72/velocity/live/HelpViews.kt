package com.swayamn72.velocity.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Contact
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asAgo
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.lifted
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.explore.openLink
import com.swayamn72.velocity.map.NearbyKind
import com.swayamn72.velocity.map.NearbyPlace
import com.swayamn72.velocity.map.googleMapsWay
import com.swayamn72.velocity.map.nearby
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.places.metersTo
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.voice.WalkieView
import java.time.Instant

/** At the top, while this rider needs help. */
@Composable
fun HelpBanner(state: LiveRide.Outgoing.State) {
    val (title, detail) = when (state) {
        LiveRide.Outgoing.State.Sending ->
            "Asking for help…" to "Keep Velocity open. It tries until it works."
        LiveRide.Outgoing.State.Sent ->
            "Help is asked for" to "The whole group can see where you are."
        LiveRide.Outgoing.State.Failed -> "The group wasn't told" to "Please call someone."
    }
    val help = Theme.colours.help
    val shape = RoundedCornerShape(28.dp)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(
            Modifier
                .fillMaxWidth()
                .lifted(shape, help)
                .background(help, shape)
                .padding(horizontal = 18.dp, vertical = 16.dp)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Symbol(R.drawable.ic_triangle_alert, size = 32.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Type.number)
                Text(detail, style = Type.small)
            }
        }
    }
}

/** What a rider who asked for help can do next. */
@Composable
fun MyHelpCard(session: Session, live: LiveRide, help: LiveRide.Outgoing) {
    val context = LocalContext.current
    var hospital by remember { mutableStateOf<NearbyPlace?>(null) }
    val me = live.myPoint
    LaunchedEffect(me == null) {
        if (me == null) return@LaunchedEffect
        hospital = try {
            session.api.nearby(NearbyKind.Hospital, me).firstOrNull()
        } catch (_: ApiError) {
            // Without signal the rider can still call.
            null
        }
    }
    val nearest = if (me == null) null else live.locations.values
        .filter { it.userId != session.profile?.id && !it.isOld(Instant.now()) }
        .map { it.userId to it.point.metersTo(me) }
        .minByOrNull { it.second }
    if (nearest != null) {
        val (rider, meters) = nearest
        ItemRow(
            "${live.name(rider)} is closest", Modifier.box(), "${meters.asDistance()} from you",
            start = { RiderPicture(rider, live.photo(rider), size = 46.dp) },
        )
    }
    hospital?.let { place ->
        ItemRow(
            R.drawable.ic_hospital, "Nearest hospital", Modifier.box(),
            "${place.name}, ${place.distanceM.asDistance()}",
        ) {
            RoundButton(
                R.drawable.ic_navigation, "Way to the hospital",
                { googleMapsWay(listOf(place.point))?.let(context::openLink) },
            )
        }
    }
    WalkieView(live)
    GoButton(
        "Call 112", { context.openLink("tel:112") }, kind = Go.Help, icon = R.drawable.ic_phone,
    )
    AsyncGoButton("I'm OK now", kind = Go.Quiet) { live.takeBack(help) }
}

/** Another rider needs fuel, a stop or help. */
@Composable
fun SignalCard(
    signal: Signal,
    name: String,
    /** Such as "1 km behind you". */
    away: String?,
    now: Instant,
    point: Point?,
    onShow: (Point) -> Unit,
    /** Only for the host. */
    onContacts: (() -> Unit)?,
    onHide: () -> Unit,
) {
    val colours = Theme.colours
    val context = LocalContext.current
    val isHelp = signal.kind == SignalKind.Help
    val shape = RoundedCornerShape(26.dp)
    CompositionLocalProvider(
        LocalContentColor provides if (isHelp) Color.White else colours.ink,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .lifted(shape)
                .background(if (isHelp) colours.help else colours.card, shape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .background(if (isHelp) Color.White else colours.main, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Symbol(
                        signal.kind.icon, size = 24.dp,
                        tint = if (isHelp) colours.help else colours.onMain,
                    )
                }
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(signal.kind.message(name), style = Type.strong)
                    val time = signal.createdAt.asAgo(now)
                    Text(
                        if (away == null) time
                        else "$away, ${time.replaceFirstChar { it.lowercase() }}",
                        style = Type.small,
                    )
                }
                Box(
                    Modifier.press(name = "Dismiss", onClick = onHide).size(44.dp),
                    contentAlignment = Alignment.Center,
                ) { Symbol(R.drawable.ic_x, size = 20.dp) }
            }
            if (isHelp) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (point != null) {
                        Action("Show", Modifier.weight(1f)) { onShow(point) }
                        Action("Way there", Modifier.weight(1f)) {
                            googleMapsWay(listOf(point))?.let(context::openLink)
                        }
                    }
                    if (onContacts != null) {
                        Action("Contacts", Modifier.weight(1f), onContacts)
                    }
                }
            }
        }
    }
}

@Composable
private fun Action(name: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .press(onClick = onClick)
            .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(18.dp))
            .heightIn(min = 46.dp)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Text(name, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** The people to call for a rider who asked for help. Only the host can see them. */
@Composable
fun RiderContactsScreen(
    session: Session, ride: String, rider: String, name: String, onBack: () -> Unit,
) {
    val context = LocalContext.current
    var contacts by remember { mutableStateOf<List<Contact>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(rider) {
        try {
            contacts = session.api.contactsOf(rider, ride)
        } catch (problem: ApiError) {
            error = problem
        }
    }
    ErrorCard(error) { error = null }
    val all = contacts
    Page("Contacts of $name", onBack, Leave.Close) {
        if (all == null) {
            item { if (error == null) Waiting() }
            return@Page
        }
        if (all.isEmpty()) {
            item {
                Nothing(R.drawable.ic_phone, "No contacts", "$name hasn't added anyone to call.")
            }
        }
        items(all, key = { it.slot }) { contact ->
            ItemRow(
                R.drawable.ic_phone, contact.name,
                Modifier.press { context.openLink("tel:${contact.phone}") }.box(), contact.phone,
            )
        }
    }
}
