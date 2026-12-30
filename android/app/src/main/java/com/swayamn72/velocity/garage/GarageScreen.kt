package com.swayamn72.velocity.garage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.BadgesPage
import com.swayamn72.velocity.app.BikePage
import com.swayamn72.velocity.app.Contacts
import com.swayamn72.velocity.app.EditProfile
import com.swayamn72.velocity.app.LevelPage
import com.swayamn72.velocity.app.NewBike
import com.swayamn72.velocity.app.Settings
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Bike
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Profile
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.BigTitle
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.FullCard
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.ProgressBar
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.Stats
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.TabBar
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asNumber
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.design.wide
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.rides.Totals
import com.swayamn72.velocity.rides.totals
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

class GarageViewModel(private val session: Session) : Loader() {
    var totals by mutableStateOf<Totals?>(null)
        private set
    var level by mutableStateOf<Level?>(null)
        private set
    var badges by mutableStateOf(emptyList<Badge>())
        private set
    var reminders by mutableStateOf(emptyList<BikeReminder>())
        private set

    /** Without signal the old numbers stay. They aren't worth an error message. */
    fun load() = start {
        supervisorScope {
            launch { quietly { session.reload() } }
            launch { quietly { totals = session.api.totals() } }
            launch { quietly { level = session.api.level() } }
            launch { quietly { badges = session.api.badges() } }
            launch {
                quietly {
                    reminders = session.api.reminders()
                    session.reminders.update(reminders, session.profile?.bikes.orEmpty())
                }
            }
        }
    }

    private suspend fun quietly(work: suspend () -> Unit) {
        try {
            work()
        } catch (_: ApiError) {
        }
    }
}

/** The Garage tab: this rider, their bikes, and what they did. */
@Composable
fun GarageScreen(session: Session, open: (Address) -> Unit) {
    val model = viewModel { GarageViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    val profile = session.profile ?: return
    val totals = model.totals
    FullCard(
        header = {},
        isRefreshing = model.isRefreshing,
        onRefresh = model::load,
        footer = { TabBar() },
    ) {
        item { Me(profile) { open(EditProfile) } }
        item {
            Scenery(R.drawable.garage_bike, Modifier.wide().height(190.dp))
        }
        items(profile.bikes, key = { it.id }) { bike ->
            ItemRow(
                R.drawable.ic_motorbike, bike.name,
                Modifier.press { open(BikePage(bike.id)) }.box(), nextDate(model.reminders, bike),
            ) { Forward() }
        }
        item {
            ItemRow(R.drawable.ic_plus, "Add a bike", Modifier.press { open(NewBike) }.box())
        }
        item { LevelRow(model.level) { open(LevelPage) } }
        item {
            Stats(
                "Distance" to (totals?.distanceM?.asDistance() ?: "–"),
                "Rides" to (totals?.rides?.toString() ?: "–"),
                "Hosted" to (totals?.hosted?.toString() ?: "–"),
            )
        }
        item {
            val earned = model.badges.count { it.isEarned }
            OpenRow(
                R.drawable.ic_medal, "Badges",
                if (model.badges.isEmpty()) null else "$earned earned",
            ) { open(BadgesPage) }
        }
        item {
            val contacts = when (val count = profile.emergencyContacts.size) {
                0 -> "Nobody yet"
                1 -> "1 person"
                else -> "$count people"
            }
            OpenRow(R.drawable.ic_phone, "Emergency contacts", contacts) { open(Contacts) }
        }
        item { OpenRow(R.drawable.ic_settings, "Settings") { open(Settings) } }
    }
}

@Composable
private fun Me(profile: Profile, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BigTitle(profile.name.orEmpty(), Modifier.semantics { heading() })
            profile.username?.let { Note("@$it") }
        }
        Box(Modifier.press(name = "Edit profile", onClick = onEdit)) {
            RiderPicture(profile.id, profile.photoId, size = 64.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .background(Theme.colours.gradient, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Symbol(R.drawable.ic_pencil, size = 13.dp, tint = Theme.colours.onGradient) }
        }
    }
}

@Composable
private fun LevelRow(level: Level?, onClick: () -> Unit) {
    Column(
        Modifier.press(onClick = onClick).box(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ItemRow(if (level == null) "Level" else "Level ${level.level}") {
            if (level != null) Note("${(level.nextXp - level.xp).asNumber()} XP to level ${level.level + 1}")
        }
        ProgressBar(level?.progress ?: 0f)
    }
}

/** Such as "Service due 14 February". */
private fun nextDate(reminders: List<BikeReminder>, bike: Bike): String {
    val next = reminders.filter { it.bikeId == bike.id }.minByOrNull { it.dueOn }
        ?: return "Add when its service is due"
    return "${next.kind.label} due ${next.date.format("dMMMM")}"
}
