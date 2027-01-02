package com.swayamn72.velocity.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.swayamn72.velocity.crew.RiderRow
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asAgo
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.places.Point
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.rides.Member
import com.swayamn72.velocity.rides.shareText
import java.time.Instant
import kotlinx.coroutines.delay

/** How far everyone is from this rider, with the front of the group first. */
@Composable
fun GroupList(live: LiveRide, myId: String?, onClose: () -> Unit, onShow: (Point) -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(live) {
        while (true) {
            now = Instant.now()
            delay(5_000)
        }
    }
    BackHandler(onBack = onClose)
    // Riders on the route from front to back, and then the others.
    val riders = live.ride?.details?.members.orEmpty()
        .sortedWith(compareBy({ -(live.along[it.userId] ?: -1.0) }, { it.userId }))
    val myArrival = myId?.let { live.arrivalText(it, now) }
    Page(
        "Riders", onClose, Leave.Close,
        footer = if (myArrival == null) null else ({
            GoButton("Share my arrival time", { context.shareText(myArrival) }, kind = Go.Quiet)
        }),
    ) {
        live.track?.let { track ->
            item { Box(Modifier.box()) { GroupLine(live, track, myId, now) } }
        }
        items(riders, key = { it.userId }) { rider ->
            val point = live.locations[rider.userId]?.point
            RiderRow(
                live, rider, rider.userId == myId, now,
                Modifier.press(enabled = point != null) { point?.let(onShow) },
            )
        }
        item {
            Note(
                if (live.track == null) "Distances are in a straight line."
                else "Arrival times follow the planned route, without breaks.",
            )
        }
    }
}

@Composable
private fun RiderRow(
    live: LiveRide, rider: Member, isMe: Boolean, now: Instant, modifier: Modifier,
) {
    ItemRow(
        if (isMe) "You" else rider.displayName,
        modifier.box(),
        listOfNotNull(rider.role.label, live.status(rider.userId, isMe, now)).joinToString(", "),
        start = { RiderPicture(rider.userId, rider.photoId) },
    ) {
        live.arrival(rider.userId, now)?.let { arrival ->
            Column(horizontalAlignment = Alignment.End) {
                Text(arrival.asTime(), style = Type.strong)
                Note("Arrives")
            }
        }
    }
}

private fun LiveRide.status(rider: String, isMe: Boolean, now: Instant): String {
    val location = locations[rider] ?: return "Not sharing a location"
    return when {
        location.isOld(now) ->
            "No signal, last seen ${location.receivedAt.asAgo(now).replaceFirstChar { it.lowercase() }}"
        isMe -> "Sharing your location"
        else -> gap(rider)?.text ?: "On the map"
    }
}

private fun LiveRide.arrivalText(me: String, now: Instant): String? {
    val arrival = arrival(me, now) ?: return null
    val end = ride?.details?.end ?: return null
    return "I'm on my motorbike and should reach ${end.area ?: end.name} at about " +
        "${arrival.asTime()}, without breaks."
}
