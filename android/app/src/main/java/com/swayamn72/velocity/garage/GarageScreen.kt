package com.swayamn72.velocity.garage

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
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
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.crew.Passport
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OnLight
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.ProgressBar
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.TabPage
import com.swayamn72.velocity.design.Tile
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asNumber
import com.swayamn72.velocity.design.bikePictureOf
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.press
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

/** The Profile tab: this rider, what they did, and their bikes. */
@Composable
fun GarageScreen(session: Session, open: (Address) -> Unit) {
    val model = viewModel { GarageViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    val profile = session.profile ?: return
    TabPage(isRefreshing = model.isRefreshing, onRefresh = model::load) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Rider passport", Modifier.weight(1f).semantics { heading() },
                    style = Type.heading,
                )
                RoundButton(R.drawable.ic_settings, "Settings", { open(Settings) })
            }
        }
        item {
            val level = model.level
            val totals = model.totals
            Passport(
                profile.id, profile.photoId, profile.name.orEmpty(),
                listOfNotNull(
                    level?.let { "Level ${it.level}, ${it.name}" }, profile.username?.let { "@$it" },
                ),
                listOf(
                    (totals?.distanceM?.asDistance() ?: "–") to "ridden",
                    (totals?.rides?.toString() ?: "–") to if (totals?.rides == 1) "ride" else "rides",
                    (totals?.hosted?.toString() ?: "–") to "hosted",
                ),
                // Tapping it explains the levels.
                Modifier.press { open(LevelPage) },
                onEdit = { open(EditProfile) },
            ) {
                ProgressBar(level?.progress ?: 0f)
                if (level != null) {
                    Note("${(level.nextXp - level.xp).asNumber()} XP to level ${level.level + 1}")
                }
            }
        }
        itemsIndexed(profile.bikes, key = { _, bike -> bike.id }) { index, bike ->
            val due = nextDate(model.reminders, bike)
            if (index == 0) BikeCard(bike, due) { open(BikePage(bike.id)) }
            else ItemRow(
                R.drawable.ic_motorbike, bike.name,
                Modifier.press { open(BikePage(bike.id)) }.box(), due,
            ) { Forward() }
        }
        item { OpenRow(R.drawable.ic_plus, "Add a bike") { open(NewBike) } }
        item { Badges(model.badges) { open(BadgesPage) } }
        item {
            val contacts = when (val count = profile.emergencyContacts.size) {
                0 -> "Nobody yet"
                1 -> "1 person"
                else -> "$count people"
            }
            OpenRow(R.drawable.ic_phone, "Emergency contacts", contacts) { open(Contacts) }
        }
    }
}

/** White in both modes, because the picture is. */
@Composable
private fun BikeCard(bike: Bike, due: String, onClick: () -> Unit) {
    OnLight {
        Column(
            Modifier
                .press(onClick = onClick)
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Color.White)
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ItemRow(bike.name, detail = due) { Forward() }
            Image(
                painterResource(bikePictureOf(bike.id)), null,
                Modifier.padding(top = 4.dp).height(168.dp),
            )
        }
    }
}

/** Three that this rider has, and the next one. */
@Composable
private fun Badges(all: List<Badge>, onClick: () -> Unit) {
    val badges = all.filter { it.title != null }
    val earned = badges.filter { it.isEarned }.takeLast(3)
    val next = badges.filter { !it.isEarned }.take(4 - earned.size)
    if (earned.isEmpty() && next.isEmpty()) {
        return OpenRow(R.drawable.ic_medal, "Badges", onClick = onClick)
    }
    Row(
        Modifier.press(name = "Badges", onClick = onClick).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        earned.forEach { Tile(it.icon, it.title.orEmpty(), Modifier.weight(1f), Type.tiny) }
        next.forEach {
            Tile(R.drawable.ic_lock, it.title.orEmpty(), Modifier.weight(1f).alpha(0.5f), Type.tiny)
        }
    }
}

/** Such as "Service due 14 February". */
private fun nextDate(reminders: List<BikeReminder>, bike: Bike): String {
    val next = reminders.filter { it.bikeId == bike.id }.minByOrNull { it.dueOn }
        ?: return "Add when its service is due"
    return "${next.kind.label} due ${next.date.format("dMMMM")}"
}
