package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.rides.Ride

enum class Tab(val label: String, @param:DrawableRes val icon: Int) {
    Ride("Ride", R.drawable.ic_route),
    Explore("Explore", R.drawable.ic_compass),
    Crew("Crew", R.drawable.ic_users),
    Garage("Garage", R.drawable.ic_motorbike),
}

/** Which tab is open, and how to open another one. */
class Tabs(val selected: Tab, val open: (Tab) -> Unit, val plan: () -> Unit)

val LocalTabs = staticCompositionLocalOf { Tabs(Tab.Ride, {}, {}) }

/** The tabs, at the bottom of the card on the first page of each tab. */
@Composable
fun TabBar() {
    val tabs = LocalTabs.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TabButton(Tab.Ride, tabs)
        TabButton(Tab.Explore, tabs)
        Box(
            Modifier
                .padding(horizontal = 4.dp)
                .press(name = "Plan or join a ride", onClick = tabs.plan)
                .size(58.dp)
                .background(Theme.colours.gradient, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Symbol(R.drawable.ic_plus, size = 28.dp, tint = Theme.colours.onGradient) }
        TabButton(Tab.Crew, tabs)
        TabButton(Tab.Garage, tabs)
    }
}

@Composable
private fun RowScope.TabButton(tab: Tab, tabs: Tabs) {
    val isOn = tabs.selected == tab
    val colour = if (isOn) Theme.colours.accent else Theme.colours.dim
    Column(
        Modifier
            .weight(1f)
            .press(role = Role.Tab) { tabs.open(tab) }
            .semantics { selected = isOn }
            .heightIn(min = 58.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Symbol(tab.icon, size = 23.dp, tint = colour)
        Text(
            tab.label,
            color = colour,
            style = if (isOn) Type.tab.copy(fontWeight = FontWeight.ExtraBold) else Type.tab,
            maxLines = 1,
        )
    }
}
