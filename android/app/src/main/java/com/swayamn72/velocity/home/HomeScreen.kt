package com.swayamn72.velocity.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.OptionMenu
import com.swayamn72.velocity.design.PillButton
import com.swayamn72.velocity.design.PillKind
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.glassCard
import com.swayamn72.velocity.design.rememberAsync
import com.swayamn72.velocity.design.sectionTitle
import com.swayamn72.velocity.rides.InviteCode
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.NextRideCard
import com.swayamn72.velocity.rides.RideRow
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.Totals
import com.swayamn72.velocity.rides.TotalsCard
import com.swayamn72.velocity.rides.myInvites
import com.swayamn72.velocity.rides.myRides
import com.swayamn72.velocity.rides.scanInvite
import com.swayamn72.velocity.rides.totals
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class HomeViewModel(private val session: Session) : Loader() {
    var rides by mutableStateOf<List<RideSummary>?>(null)
        private set
    var invites by mutableStateOf(emptyList<RideSummary>())
        private set
    var totals by mutableStateOf<Totals?>(null)
        private set

    /** A live ride, or else the first one that this rider is really in. */
    val next: RideSummary?
        get() {
            val mine = rides.orEmpty().filter { it.myStatus == MemberStatus.Approved }
            return mine.find { it.status == RideStatus.Live }
                ?: mine.filter { it.status == RideStatus.Scheduled }.minByOrNull { it.startsAt }
        }

    fun load() = start {
        // All at once, so the screen is ready sooner.
        coroutineScope {
            val newRides = async { session.api.myRides() }
            val newInvites = async { session.api.myInvites() }
            val newTotals = async { session.api.totals() }
            rides = newRides.await()
            invites = newInvites.await()
            totals = newTotals.await()
        }
    }
}

/** The rides this rider is in or has asked to join. */
@Composable
fun HomeScreen(
    session: Session,
    onOpenRide: (String) -> Unit,
    onOpenInvite: (InviteCode) -> Unit,
    onNewRide: () -> Unit,
    onTypeCode: () -> Unit,
) {
    val model = viewModel { HomeViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    val rides = model.rides
    val next = model.next
    val others = rides.orEmpty().filter { it.id != next?.id }
    val firstName = session.profile?.name?.substringBefore(' ')
    GlowScreen(
        if (firstName == null) "My rides" else "Hi, $firstName",
        isRefreshing = model.isRefreshing,
        onRefresh = model::load,
    ) {
        item { WeekStrip(rides.orEmpty()) }
        if (next != null) item { NextRideCard(next) { onOpenRide(next.id) } }
        item { NewAndJoin(onNewRide, onTypeCode, onOpenInvite) }
        if (rides == null && model.isLoading) item { LoadingRow() }
        if (rides != null && rides.isEmpty()) {
            item {
                Column(Modifier.glassCard()) {
                    Text("No rides yet", style = MaterialTheme.typography.titleMedium)
                    QuietText("Create a ride, or join one with an invite code.")
                }
            }
        }
        section("Invitations", model.invites, onOpenRide)
        item { TotalsCard(model.totals) }
        section("Also live", others.filter { it.status == RideStatus.Live }, onOpenRide)
        section(
            "Upcoming",
            others.filter { it.status == RideStatus.Scheduled }.sortedBy { it.startsAt },
            onOpenRide,
        )
        section("Past", others.filter { it.isOver }, onOpenRide)
    }
    ErrorDialog(model.error) { model.error = null }
}

@Composable
private fun NewAndJoin(
    onNewRide: () -> Unit,
    onTypeCode: () -> Unit,
    onOpenInvite: (InviteCode) -> Unit,
) {
    val context = LocalContext.current
    var isOpen by remember { mutableStateOf(false) }
    val scan = rememberAsync { scanInvite(context)?.let(onOpenInvite) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("New ride", onNewRide, Modifier.weight(1f), PillKind.Solid)
        Box(Modifier.weight(1f)) {
            PillButton("Join", { isOpen = true }, kind = PillKind.Glass, isWorking = scan.isWorking)
            OptionMenu(
                isOpen, { isOpen = false }, listOf("Scan a QR code", "Type a code"), { it },
            ) { if (it == "Type a code") onTypeCode() else scan.start() }
        }
    }
}

private fun LazyListScope.section(
    title: String,
    rides: List<RideSummary>,
    onOpenRide: (String) -> Unit,
) {
    if (rides.isEmpty()) return
    sectionTitle(title)
    items(rides, key = { "$title ${it.id}" }) { ride -> RideRow(ride) { onOpenRide(ride.id) } }
}

/** This week, with a dot on the days that have a ride. */
@Composable
fun WeekStrip(rides: List<RideSummary>, today: LocalDate = LocalDate.now()) {
    val locale = LocalLocale.current.platformLocale
    val zone = ZoneId.systemDefault()
    val start = today.with(WeekFields.of(locale).dayOfWeek(), 1)
    val rideDays = rides.filter { it.status != RideStatus.Cancelled }
        .map { it.startsAt.atZone(zone).toLocalDate() }.toSet()
    Row(Modifier.glassCard(padding = 6.dp)) {
        for (offset in 0L..6L) {
            val day = start.plusDays(offset)
            val hasRide = day in rideDays
            val spoken = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) +
                if (hasRide) ", ride" else ""
            Column(
                Modifier
                    .weight(1f)
                    .background(
                        if (day == today) Theme.colours.text.copy(alpha = 0.13f) else Color.Transparent,
                        RoundedCornerShape(19.dp),
                    )
                    .padding(vertical = 7.dp)
                    .clearAndSetSemantics { contentDescription = spoken },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QuietText(day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale))
                Text("${day.dayOfMonth}", fontWeight = FontWeight.Bold)
                Box(
                    Modifier.size(6.dp).background(
                        if (hasRide) Theme.colours.accent else Color.Transparent,
                        CircleShape,
                    ),
                )
            }
        }
    }
}
