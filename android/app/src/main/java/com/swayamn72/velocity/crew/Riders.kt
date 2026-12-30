package com.swayamn72.velocity.crew

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.Followers
import com.swayamn72.velocity.app.RiderPage
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Bike
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.BigTitle
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.OpenRow
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Stats
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.posts.RiderPicture
import kotlinx.serialization.Serializable

/** A rider in a list. */
@Serializable
data class RiderName(
    val userId: String,
    val name: String? = null,
    val username: String? = null,
    val photoId: String? = null,
) {
    val displayName get() = name ?: "Deleted rider"

    /** Such as "@kabir_390". */
    val handle get() = username?.let { "@$it" }
}

/** What riders can see about each other. */
@Serializable
data class Rider(
    val id: String,
    val name: String? = null,
    val username: String? = null,
    val photoId: String? = null,
    val rides: Int,
    val hosted: Int,
    val followers: Int,
    val following: Int,
    val iFollow: Boolean,
    val bikes: List<Bike>,
)

suspend fun ApiClient.rider(id: String): Rider = get("/riders/$id")

suspend fun ApiClient.setFollowing(follow: Boolean, rider: String) =
    run(if (follow) "PUT" else "DELETE", "/riders/$rider/follow")

suspend fun ApiClient.following(): List<RiderName> = get("/me/following")

suspend fun ApiClient.followers(): List<RiderName> = get("/me/followers")

/** Fewer than two letters would only list strangers, so that finds nobody. */
suspend fun ApiClient.findRiders(typed: String): List<RiderName> {
    val text = typed.trim()
    if (text.count { it != '@' } < 2) return emptyList()
    return send("POST", "/riders/search", mapOf("text" to text))
}

/** Searches when the rider taps the button on the keyboard. */
@Composable
fun SearchField(hint: String, text: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    Field(
        text, onChange, hint,
        keyboard = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        onEnter = {
            keyboard?.hide()
            onSearch()
        },
        icon = R.drawable.ic_search,
        canClear = true,
    )
}

/** A rider in a list, with something to do on the right. */
@Composable
fun RiderRow(
    rider: RiderName, modifier: Modifier = Modifier, end: @Composable () -> Unit = { Forward() },
) = ItemRow(
    rider.displayName, modifier.box(padding = 10.dp), rider.handle,
    start = { RiderPicture(rider.userId, rider.photoId) }, end,
)

class FriendsViewModel(private val session: Session) : Loader() {
    var following by mutableStateOf<List<RiderName>?>(null)
        private set
    var query by mutableStateOf("")
        private set

    /** Empty until the rider searches. */
    var found by mutableStateOf<List<RiderName>?>(null)
        private set

    fun load() = start { following = session.api.following() }

    fun type(text: String) {
        query = text
        if (text.isEmpty()) found = null
    }

    fun search() = start(replace = true) { found = session.api.findRiders(query) }
}

/** Finding other riders, and the ones I follow. */
fun LazyListScope.friends(model: FriendsViewModel, open: (Address) -> Unit) {
    fun rows(riders: List<RiderName>) = items(riders, key = { it.userId }) { rider ->
        RiderRow(rider, Modifier.press { open(RiderPage(rider.userId)) })
    }
    item(key = "search") {
        SearchField("Name or @username", model.query, model::type, model::search)
    }
    val found = model.found
    val following = model.following
    if (found != null) {
        if (found.isEmpty()) item { Note("No riders with this name.") }
        rows(found)
    } else if (following != null) {
        item { OpenRow(R.drawable.ic_heart, "Your followers") { open(Followers) } }
        item { SectionTitle("Riders you follow") }
        if (following.isEmpty()) {
            item { Note("Search for a name or @username to find your friends.") }
        }
        rows(following)
    } else if (model.isLoading) {
        item { Waiting() }
    }
}

/** Riders who follow me. */
@Composable
fun FollowersScreen(session: Session, open: (Address) -> Unit, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.followers() } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val riders = model.result
    Page("Your followers", onBack) {
        if (riders == null && model.isLoading) item { Waiting() }
        items(riders.orEmpty(), key = { it.userId }) { rider ->
            RiderRow(rider, Modifier.press { open(RiderPage(rider.userId)) })
        }
        if (riders != null && riders.isEmpty()) {
            item {
                Nothing(
                    R.drawable.ic_users, "Nobody yet", "Riders who follow you show up here.",
                )
            }
        }
    }
}

/** Another rider's public profile. */
@Composable
fun RiderScreen(session: Session, id: String, onBack: () -> Unit) {
    val model = viewModel { Loading { session.api.rider(id) } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val rider = model.result
    val isMe = id == session.profile?.id
    Page(
        rider?.name ?: "Rider", onBack,
        footer = if (rider == null || isMe) null else ({
            AsyncGoButton(
                if (rider.iFollow) "Unfollow" else "Follow",
                kind = if (rider.iFollow) Go.Quiet else Go.Main,
            ) {
                session.api.setFollowing(!rider.iFollow, id)
                model.load()
            }
        }),
    ) {
        if (rider == null) {
            item {
                if (model.isLoading) Waiting()
                else Nothing(
                    R.drawable.ic_user, "Can't show this rider", "Please try again later.",
                )
            }
            return@Page
        }
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RiderPicture(id, rider.photoId, size = 92.dp)
                Column {
                    BigTitle(rider.name ?: "Deleted rider")
                    rider.username?.let { Text("@$it", color = Theme.colours.dim) }
                }
            }
        }
        item {
            Stats(
                "Rides" to "${rider.rides}", "Hosted" to "${rider.hosted}",
                "Followers" to "${rider.followers}",
            )
        }
        items(rider.bikes, key = { it.id }) {
            ItemRow(R.drawable.ic_motorbike, it.name, Modifier.box())
        }
        if (!isMe) {
            item {
                Note(
                    "Following shows you their upcoming rides. They can see that you follow them.",
                )
            }
        }
    }
}
