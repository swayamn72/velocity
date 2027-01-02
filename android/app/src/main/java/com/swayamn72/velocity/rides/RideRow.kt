package com.swayamn72.velocity.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.design.Fact
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.PhotoCard
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.Tag
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.design.sceneryOf
import java.time.ZoneId

val RideFacts.scenery get() = sceneryOf(id, startsAt.atZone(ZoneId.systemDefault()).hour)

/** A ride in a list. */
@Composable
fun RideRow(ride: RideSummary, onClick: () -> Unit) {
    Row(
        Modifier.press(onClick = onClick).box(padding = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Scenery(ride.scenery, Modifier.size(68.dp).clip(RoundedCornerShape(20.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(ride.title, style = Type.strong)
            Note("${ride.startsAt.asRideDate()}, ${ride.riders}")
            ride.statusLabel?.let { Text(it, style = Type.tiny) }
        }
        Forward()
    }
}

/** A ride with a large photo. */
@Composable
fun RideCard(ride: RideSummary, modifier: Modifier = Modifier, onClick: () -> Unit) = PhotoCard(
    ride.scenery, ride.title, modifier.press(onClick = onClick),
    facts = listOfNotNull(
        ride.roadKm?.let { Fact(R.drawable.ic_route, "$it km") },
        Fact(R.drawable.ic_users, ride.placesLeft),
        ride.distanceKm?.let {
            Fact(R.drawable.ic_map_pin, "${it.coerceAtLeast(1)} km away")
        },
    ),
    height = 216.dp,
    top = {
        Tag(ride.startsAt.asRideDate(), hasDot = true)
        ride.statusLabel?.let { Tag(it, isWhite = true) }
    },
)
