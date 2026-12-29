package com.swayamn72.velocity.rides

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.design.Stats
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.glassCard

/** Everything a rider did in finished rides. */
@Composable
fun TotalsCard(totals: Totals?) {
    Column(Modifier.glassCard(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("All your rides", style = MaterialTheme.typography.titleSmall)
                Text(
                    totals?.distanceM?.asDistance() ?: "–",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Box(
                Modifier.size(58.dp).background(Theme.colours.solid, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_motorbike),
                    contentDescription = null,
                    Modifier.size(30.dp),
                    tint = Theme.colours.onSolid,
                )
            }
        }
        HorizontalDivider()
        Stats(
            "Rides" to "${totals?.rides ?: "–"}",
            "Hosted" to "${totals?.hosted ?: "–"}",
            "Longest" to (totals?.longestM?.asDistance() ?: "–"),
        )
    }
}
