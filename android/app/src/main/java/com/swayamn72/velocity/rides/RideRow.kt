package com.swayamn72.velocity.rides

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.design.DottedLabel
import com.swayamn72.velocity.design.GradientCard
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.asRideDate
import com.swayamn72.velocity.design.asRideTime
import com.swayamn72.velocity.design.cardShape
import com.swayamn72.velocity.design.glassCard
import java.time.ZoneId

/** A ride in a list. */
@Composable
fun RideRow(ride: RideSummary, onClick: () -> Unit) {
    Row(
        Modifier.glassCard(padding = 0.dp).clickable(onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Scenery(
            ride.id,
            ride.startsAt.atZone(ZoneId.systemDefault()).hour,
            Modifier.size(66.dp).clip(RoundedCornerShape(18.dp)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(ride.title, style = MaterialTheme.typography.titleMedium)
            ride.statusLabel?.let {
                Text(
                    it,
                    color = Theme.colours.accent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(ride.startsAt.asRideDate(), style = MaterialTheme.typography.bodyMedium)
            ride.areas?.let { QuietText(it) }
            if (ride.status == RideStatus.Scheduled) ride.requirements?.let { QuietText(it) }
            QuietText(
                listOfNotNull(
                    ride.riders,
                    ride.duration?.asRideTime(),
                    ride.distanceKm?.let { "about ${it.coerceAtLeast(1)} km away" },
                ).joinToString(" · "),
            )
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Theme.colours.quietText)
    }
}

/** The ride this rider should look at first. */
@Composable
fun NextRideCard(ride: RideSummary, onClick: () -> Unit) {
    val ink = Theme.colours.onGradient
    GradientCard(Modifier.clip(cardShape).clickable(onClick = onClick)) {
        DottedLabel(if (ride.status == RideStatus.Live) "Live now" else "Next ride")
        Text(
            ride.title,
            color = ink,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(ride.startsAt.asRideDate(), color = ink, style = MaterialTheme.typography.titleSmall)
        ride.areas?.let { Text(it, color = ink, style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                ride.riders,
                Modifier.weight(1f),
                color = ink,
                style = MaterialTheme.typography.titleSmall,
            )
            Box(
                Modifier
                    .background(ink, CircleShape)
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "View ride",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
