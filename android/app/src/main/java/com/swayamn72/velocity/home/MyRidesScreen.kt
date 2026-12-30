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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.RidePage
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.rides.RideRow
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.myInvites
import com.swayamn72.velocity.rides.myRides
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class MyRidesViewModel(private val session: Session) : Loader() {
    var rides by mutableStateOf<List<RideSummary>?>(null)
        private set
    var invites by mutableStateOf(emptyList<RideSummary>())
        private set

    fun load() = start {
        coroutineScope {
            val mine = async { session.api.myRides() }
            invites = session.api.myInvites()
            rides = mine.await()
        }
    }
}

/** Every ride this rider is in, was in, or has asked to join. */
@Composable
fun MyRidesScreen(session: Session, open: (Address) -> Unit, onBack: () -> Unit) {
    val model = viewModel { MyRidesViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val rides = model.rides
    Page("My rides", onBack, isRefreshing = model.isRefreshing, onRefresh = model::load) {
        if (rides == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item { WeekStrip(rides) }
        section("Invitations", model.invites, open)
        section("Live now", rides.filter { it.status == RideStatus.Live }, open)
        section(
            "Upcoming",
            rides.filter { it.status == RideStatus.Scheduled }.sortedBy { it.startsAt },
            open,
        )
        section("Past", rides.filter { it.isOver }, open)
        if (rides.isEmpty() && model.invites.isEmpty()) {
            item {
                Nothing(
                    R.drawable.ic_route, "No rides yet",
                    "Tap + to plan one, or to join with a code.",
                )
            }
        }
    }
}

private fun LazyListScope.section(
    title: String, rides: List<RideSummary>, open: (Address) -> Unit,
) {
    if (rides.isEmpty()) return
    item(key = title) { SectionTitle(title) }
    items(rides, key = { "$title ${it.id}" }) { ride -> RideRow(ride) { open(RidePage(ride.id)) } }
}

/** This week, with a dot on the days that have a ride. */
@Composable
fun WeekStrip(rides: List<RideSummary>, today: LocalDate = LocalDate.now()) {
    val locale = LocalLocale.current.platformLocale
    val zone = ZoneId.systemDefault()
    val start = today.with(WeekFields.of(locale).dayOfWeek(), 1)
    val rideDays = rides.filter { it.status != RideStatus.Cancelled }
        .map { it.startsAt.atZone(zone).toLocalDate() }.toSet()
    Row(Modifier.box(padding = 6.dp)) {
        for (offset in 0L..6L) {
            val day = start.plusDays(offset)
            val hasRide = day in rideDays
            val spoken = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) +
                if (hasRide) ", ride" else ""
            val isToday = day == today
            Column(
                Modifier
                    .weight(1f)
                    .background(
                        if (isToday) Theme.colours.field else Color.Transparent,
                        RoundedCornerShape(16.dp),
                    )
                    .padding(vertical = 7.dp)
                    .clearAndSetSemantics { contentDescription = spoken },
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Note(day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale))
                Text("${day.dayOfMonth}", style = Type.strong)
                Box(
                    Modifier.size(7.dp).background(
                        if (hasRide) Theme.colours.accent else Color.Transparent, CircleShape,
                    ),
                )
            }
        }
    }
}
