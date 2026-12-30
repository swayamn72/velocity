package com.swayamn72.velocity.garage

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Profile
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.ProgressBar
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asDistance
import com.swayamn72.velocity.design.asNumber
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.posts.RiderPicture
import kotlinx.serialization.Serializable

/** XP is for riding, hosting and seeing new places. Never for speed. */
@Serializable
data class Level(
    val level: Int,
    val xp: Int,
    /** The XP where this level started, and where the next one starts. */
    val fromXp: Int,
    val nextXp: Int,
    val lastRide: RideXp? = null,
) {
    @Serializable
    data class RideXp(
        val title: String,
        val endArea: String? = null,
        val distance: Int,
        val hosting: Int,
        val newPlace: Int,
    )

    val name
        get() = when (level) {
            in Int.MIN_VALUE..2 -> "New rider"
            in 3..5 -> "Weekend rider"
            in 6..9 -> "Road regular"
            in 10..15 -> "Long hauler"
            in 16..24 -> "Explorer"
            else -> "Legend"
        }

    /** How far this level is done, from 0 to 1. */
    val progress: Float
        get() {
            if (nextXp <= fromXp) return 0f
            return ((xp - fromXp).toFloat() / (nextXp - fromXp)).coerceIn(0f, 1f)
        }
}

suspend fun ApiClient.level(): Level = get("/me/level")

/** Badges are for riding, hosting and seeing places. Never for speed. */
@Serializable
data class Badge(val kind: String, val goal: Int, val progress: Int) {
    val isEarned get() = progress >= goal

    /** Empty for a kind that this version of the app doesn't know. */
    val title: String?
        get() = when (kind) {
            "distance_km" -> (goal * 1000).asDistance()
            "rides" -> if (goal == 1) "First ride" else "$goal rides"
            "hosted" -> if (goal == 1) "First ride as host" else "Hosted $goal rides"
            "places" -> "$goal destinations"
            else -> null
        }

    @get:DrawableRes
    val icon: Int
        get() = when (kind) {
            "distance_km" -> R.drawable.ic_route
            "hosted" -> R.drawable.ic_crown
            "places" -> R.drawable.ic_map_pin
            else -> R.drawable.ic_motorbike
        }
}

suspend fun ApiClient.badges(): List<Badge> = get("/me/badges")

@Composable
fun LevelScreen(session: Session, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.level() } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val level = model.result
    Page("Level", onBack) {
        if (level == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item { LevelCard(level, session.profile) }
        level.lastRide?.let { ride ->
            item { SectionTitle("Last ride: ${ride.title}") }
            item { XpRow(R.drawable.ic_route, "Distance", "+${ride.distance} XP") }
            if (ride.hosting > 0) {
                item { XpRow(R.drawable.ic_crown, "Hosting", "+${ride.hosting} XP") }
            }
            if (ride.newPlace > 0) {
                val name = "New place: ${ride.endArea.orEmpty()}"
                item { XpRow(R.drawable.ic_map_pin, name, "+${ride.newPlace} XP") }
            }
        }
        item { SectionTitle("How you earn XP") }
        item { XpRow(R.drawable.ic_route, "Each kilometre, up to 300 a ride", "1 XP") }
        item { XpRow(R.drawable.ic_crown, "Hosting other riders", "40 XP") }
        item { XpRow(R.drawable.ic_map_pin, "A new destination", "25 XP") }
        item { Note("Finished rides of at least 5 km count. Speed never does.") }
    }
}

@Composable
private fun LevelCard(level: Level, me: Profile?) {
    val ink = Theme.colours.onGradient
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Theme.colours.gradient, RoundedCornerShape(30.dp))
                .padding(20.dp)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (me != null) RiderPicture(me.id, me.photoId, size = 96.dp)
            Text("Level ${level.level}", style = Type.big)
            Text(level.name, style = Type.strong)
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .height(12.dp)
                    .background(ink.copy(alpha = 0.18f), CircleShape),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(level.progress.coerceAtLeast(0.04f))
                        .fillMaxHeight()
                        .background(ink, CircleShape),
                )
            }
            Text("${level.xp.asNumber()} of ${level.nextXp.asNumber()} XP", style = Type.small)
        }
    }
}

@Composable
private fun XpRow(@DrawableRes icon: Int, name: String, xp: String) = ItemRow(
    icon, name, Modifier.box().semantics(mergeDescendants = true) {},
) { Text(xp, style = Type.strong) }

@Composable
fun BadgesScreen(session: Session, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.badges() } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    Page("Badges", onBack) {
        val badges = model.result?.filter { it.title != null }
        if (badges == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        val (earned, coming) = badges.partition { it.isEarned }
        items(earned.chunked(3)) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { Medal(it, Modifier.weight(1f)) }
                // The last row may have fewer than three.
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (coming.isNotEmpty()) item { SectionTitle("Next") }
        items(coming) { badge ->
            Column(
                Modifier.box().semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItemRow(badge.icon, badge.title.orEmpty()) {
                    Note("${badge.progress.asNumber()} of ${badge.goal.asNumber()}")
                }
                ProgressBar(badge.progress.toFloat() / badge.goal)
            }
        }
    }
}

@Composable
private fun Medal(badge: Badge, modifier: Modifier) {
    Column(
        modifier.padding(vertical = 6.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(84.dp).background(Theme.colours.gradient, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Symbol(badge.icon, size = 34.dp, tint = Theme.colours.onGradient) }
        Text(badge.title.orEmpty(), style = Type.small, textAlign = TextAlign.Center)
    }
}
