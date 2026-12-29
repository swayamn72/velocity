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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.IconTile
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.Stats
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.glassCard
import com.swayamn72.velocity.design.sectionTitle
import kotlinx.coroutines.launch

/** Keeps the ride while the phone is turned or the app is in the background. */
class RideViewModel(private val session: Session, private val id: String) : ViewModel() {
    var ride by mutableStateOf<Ride?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)

    fun load() {
        if (isLoading) return
        isLoading = true
        viewModelScope.launch {
            try {
                ride = session.api.ride(id)
            } catch (problem: ApiError) {
                error = problem
            } finally {
                isLoading = false
            }
        }
    }
}

/** One ride. Riders in it also see the exact places and each other. */
@Composable
fun RideScreen(session: Session, id: String, onBack: () -> Unit) {
    val model = viewModel { RideViewModel(session, id) }
    LaunchedEffect(Unit) { model.load() }
    val ride = model.ride
    GlowScreen(
        "Ride",
        onBack = onBack,
        isRefreshing = model.isLoading && ride != null,
        onRefresh = model::load,
    ) {
        if (ride == null) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (model.isLoading) {
                        CircularProgressIndicator()
                    } else {
                        QuietText("Can't show this ride. Pull down to try again.")
                    }
                }
            }
            return@GlowScreen
        }
        item { RideHeader(ride) }
        item { RideNumbers(ride) }
        note(ride)?.let { text -> item { Text(text, Modifier.glassCard()) } }
        ride.details?.let { details ->
            sectionTitle("Places")
            item { RidePlaces(details) }
            sectionTitle("Riders")
            item {
                GlassRows(
                    *details.members.map { member -> @Composable { MemberRow(member) } }
                        .toTypedArray(),
                )
            }
        }
    }
    ErrorDialog(model.error) { model.error = null }
}

/** What someone who isn't in the ride should know. */
private fun note(ride: Ride): String? = when {
    ride.isOver -> null
    ride.invited -> "${ride.hostName ?: "The host"} invites you to this ride."
    ride.myStatus == MemberStatus.Requested -> "Waiting for the host to answer"
    ride.myStatus == MemberStatus.Declined || ride.myStatus == MemberStatus.Removed ->
        "The host said no to your request for this ride."
    else -> null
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
            "Pace" to ride.pace.label,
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
private fun MemberRow(member: Member) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Helmet(member.userId)
        Column(Modifier.weight(1f)) {
            Text(member.displayName, style = MaterialTheme.typography.titleMedium)
            member.bike?.let { QuietText(it) }
            member.distanceM?.let { QuietText(it.asDistance()) }
        }
        member.role.label?.let { QuietText(it) }
    }
}
