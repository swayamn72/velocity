package com.swayamn72.velocity.design

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Profile

/** The name is only read to riders who can't see the icon. */
enum class Tab(val label: String, @param:DrawableRes val icon: Int) {
    Home("Home", R.drawable.ic_house),
    Explore("Explore", R.drawable.ic_compass),
    Crew("Crew", R.drawable.ic_users),
    Profile("Profile", R.drawable.ic_circle_user_round),
}

/** Which tab is open, and how to open another one. */
class Tabs(val selected: Tab, val open: (Tab) -> Unit, val plan: () -> Unit)

val LocalTabs = staticCompositionLocalOf { Tabs(Tab.Home, {}, {}) }

/** What is behind the tabs must end this far above them, without the edge of the phone. */
val TabBarSpace = 96.dp

/** The tabs. They float over the first page of each tab. */
@Composable
fun TabBar(modifier: Modifier = Modifier) {
    val tabs = LocalTabs.current
    Row(
        modifier
            .testTag("tabs")
            .navigationBarsPadding()
            .padding(start = 34.dp, end = 34.dp, bottom = 14.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .lifted(CircleShape)
            .background(Theme.colours.bar, CircleShape)
            .border(1.dp, DarkColours.line, CircleShape)
            .height(68.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabButton(Tab.Home, tabs)
        TabButton(Tab.Explore, tabs)
        Box(
            Modifier
                .padding(horizontal = 6.dp)
                .press(name = "Plan or join a ride", onClick = tabs.plan)
                .size(50.dp)
                .background(Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Symbol(R.drawable.ic_plus, size = 24.dp, tint = LightColours.ink) }
        TabButton(Tab.Crew, tabs)
        TabButton(Tab.Profile, tabs)
    }
}

@Composable
private fun RowScope.TabButton(tab: Tab, tabs: Tabs) {
    val isOn = tabs.selected == tab
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .press(role = Role.Tab, name = tab.label) { tabs.open(tab) }
            .semantics { selected = isOn },
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Symbol(
            tab.icon, Modifier.padding(top = 9.dp).alpha(if (isOn) 1f else 0.62f), 23.dp,
            Color.White,
        )
        Box(Modifier.size(4.dp).background(if (isOn) Color.White else Color.Transparent, CircleShape))
    }
}
