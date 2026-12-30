package com.swayamn72.velocity.crew

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.ClubForm
import com.swayamn72.velocity.app.ClubPage
import com.swayamn72.velocity.app.Plan
import com.swayamn72.velocity.app.RidePage
import com.swayamn72.velocity.app.RiderPage
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FieldColumn
import com.swayamn72.velocity.design.Forward
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Leave
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.PictureCard
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.design.sceneryOf
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.RideRow
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.scenery
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

@Serializable
data class Club(
    val id: String,
    val name: String,
    val about: String? = null,
    val area: String? = null,
    val ownerId: String,
    val ownerName: String? = null,
    val memberCount: Int,
    val myStatus: MemberStatus? = null,
    /** Only for the owner. */
    val requestCount: Int? = null,
) {
    val members get() = if (memberCount == 1) "1 member" else "$memberCount members"

    val subtitle
        get() = listOfNotNull(
            area, members,
            "waiting for the owner".takeIf { myStatus == MemberStatus.Requested },
            requestCount?.takeIf { it > 0 }?.let { "$it waiting" },
        ).joinToString(", ")

    /** The same club always gets the same picture. */
    val scenery get() = sceneryOf(id, hour = 12)
}

@Serializable
data class ClubMember(
    val userId: String,
    val name: String? = null,
    val photoId: String? = null,
    val status: MemberStatus,
) {
    val displayName get() = name ?: "Deleted rider"
}

/** To create or edit a club. */
@Serializable
data class ClubInfo(val name: String = "", val about: String = "", val area: String = "")

suspend fun ApiClient.followedRides(): List<RideSummary> = get("/me/following/rides")

suspend fun ApiClient.myClubs(): List<Club> = get("/me/clubs")

suspend fun ApiClient.club(id: String): Club = get("/clubs/$id")

suspend fun ApiClient.clubRides(id: String): List<RideSummary> = get("/clubs/$id/rides")

suspend fun ApiClient.clubMembers(id: String): List<ClubMember> = get("/clubs/$id/members")

suspend fun ApiClient.findClubs(name: String): List<Club> =
    send("POST", "/clubs/search", mapOf("name" to name))

/** Without an ID this makes a new club. */
suspend fun ApiClient.save(info: ClubInfo, club: String?): Club =
    if (club == null) send("POST", "/clubs", info) else send("PUT", "/clubs/$club", info)

suspend fun ApiClient.joinClub(id: String): Club = decode(request("POST", "/clubs/$id/join"))

suspend fun ApiClient.leaveClub(id: String) = run("POST", "/clubs/$id/leave")

suspend fun ApiClient.deleteClub(id: String) = run("DELETE", "/clubs/$id")

suspend fun ApiClient.setClubStatus(status: MemberStatus, rider: String, club: String): Club =
    send("PATCH", "/clubs/$club/members/$rider", mapOf("status" to status))

class ClubsViewModel(private val session: Session) : Loader() {
    var clubs by mutableStateOf<List<Club>?>(null)
        private set
    var rides by mutableStateOf(emptyList<RideSummary>())
        private set
    var query by mutableStateOf("")
        private set
    var found by mutableStateOf<List<Club>?>(null)
        private set

    fun load() = start {
        coroutineScope {
            val newRides = async { session.api.followedRides() }
            val newClubs = session.api.myClubs()
            rides = newRides.await()
            clubs = newClubs
        }
    }

    fun type(text: String) {
        query = text
        if (text.isEmpty()) found = null
    }

    fun search() {
        if (query.isNotBlank()) start(replace = true) { found = session.api.findClubs(query) }
    }
}

/** My clubs, the rides of riders I follow, and finding new clubs. */
fun LazyListScope.clubs(model: ClubsViewModel, open: (Address) -> Unit) {
    fun cards(clubs: List<Club>) = items(clubs, key = { it.id }) { club ->
        PictureCard(
            club.scenery, club.name, club.subtitle, Modifier.press { open(ClubPage(club.id)) },
            height = 160.dp,
        )
    }
    item(key = "search") { SearchField("Find a club", model.query, model::type, model::search) }
    val found = model.found
    val clubs = model.clubs
    if (found != null) {
        if (found.isEmpty()) item { Note("No clubs with this name.") }
        cards(found)
    } else if (clubs != null) {
        if (clubs.isEmpty()) {
            item {
                Nothing(
                    R.drawable.ic_users, "No clubs yet", "Search for a club, or create your own.",
                )
            }
        }
        cards(clubs)
        item { SectionTitle("Rides from riders you follow") }
        if (model.rides.isEmpty()) item { Note("Follow riders to see their rides here.") }
        items(model.rides, key = { "ride ${it.id}" }) { ride ->
            RideRow(ride) { open(RidePage(ride.id)) }
        }
    } else if (model.isLoading) {
        item { Waiting() }
    }
}

class ClubViewModel(private val session: Session, private val id: String) : Loader() {
    var club by mutableStateOf<Club?>(null)
        private set
    var rides by mutableStateOf(emptyList<RideSummary>())
        private set
    var members by mutableStateOf(emptyList<ClubMember>())
        private set

    val isOwner get() = club != null && club?.ownerId == session.profile?.id

    fun load() = start(replace = true) {
        val new = session.api.club(id)
        club = new
        if (new.myStatus == MemberStatus.Approved) {
            coroutineScope {
                val newRides = async { session.api.clubRides(id) }
                members = session.api.clubMembers(id)
                rides = newRides.await()
            }
        }
    }

    suspend fun join() {
        club = session.api.joinClub(id)
    }

    suspend fun leave() {
        session.api.leaveClub(id)
        load()
    }

    suspend fun set(status: MemberStatus, rider: ClubMember) {
        club = session.api.setClubStatus(status, rider.userId, id)
        members = session.api.clubMembers(id)
    }
}

@Composable
fun ClubScreen(session: Session, id: String, open: (Address) -> Unit, onBack: () -> Unit) {
    val model = viewModel { ClubViewModel(session, id) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    val club = model.club
    Page(
        club?.name ?: "Club", onBack,
        isRefreshing = model.isRefreshing, onRefresh = model::load,
        actions = {
            if (club?.myStatus == MemberStatus.Approved) {
                RoundButton(R.drawable.ic_ellipsis, "More", {
                    question = clubQuestion(session, club, model.isOwner, open, onBack) {
                        question = it
                    }
                })
            }
        },
        footer = if (club == null || club.myStatus in refused) null else ({
            when (club.myStatus) {
                MemberStatus.Approved ->
                    GoButton("Plan a club ride", { open(Plan(club.id, club.name)) })
                MemberStatus.Requested ->
                    AsyncGoButton("Take back request", kind = Go.Quiet) { model.leave() }
                else -> AsyncGoButton("Ask to join") { model.join() }
            }
        }),
    ) {
        if (club == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item {
            Scenery(
                club.scenery,
                Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(26.dp)),
            )
        }
        club.about?.let { item { Text(it) } }
        club.area?.let { item { ItemRow(R.drawable.ic_map_pin, it, Modifier.box()) } }
        item {
            ItemRow(
                R.drawable.ic_crown, "Owner", Modifier.box(), club.ownerName ?: "Deleted rider",
            )
        }
        when (club.myStatus) {
            MemberStatus.Approved -> inside(model, club, open) { question = it }
            MemberStatus.Requested -> item { Note("The owner will answer soon.") }
            in refused -> item { Note("The owner said no to your request for this club.") }
            else -> Unit
        }
    }
}

private val refused = setOf(MemberStatus.Declined, MemberStatus.Removed)

private fun LazyListScope.inside(
    model: ClubViewModel, club: Club, open: (Address) -> Unit, onAsk: (Question) -> Unit,
) {
    val waiting = model.members.filter { it.status == MemberStatus.Requested }
    if (waiting.isNotEmpty()) item { SectionTitle("Waiting to join") }
    items(waiting, key = { it.userId }) { rider ->
        Column(Modifier.box(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ItemRow(rider.displayName, start = { RiderPicture(rider.userId, rider.photoId) })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AsyncGoButton("Decline", Modifier.weight(1f), Go.Quiet) {
                    model.set(MemberStatus.Removed, rider)
                }
                AsyncGoButton("Approve", Modifier.weight(1f)) {
                    model.set(MemberStatus.Approved, rider)
                }
            }
        }
    }
    item { SectionTitle("Rides") }
    if (model.rides.isEmpty()) item { Note("No rides planned.") }
    items(model.rides, key = { "ride ${it.id}" }) { ride ->
        RideRow(ride) { open(RidePage(ride.id)) }
    }
    item { SectionTitle(club.members) }
    items(
        model.members.filter { it.status == MemberStatus.Approved }, key = { it.userId },
    ) { rider ->
        val isTheOwner = rider.userId == club.ownerId
        ItemRow(
            rider.displayName,
            Modifier.press {
                if (model.isOwner && !isTheOwner) onAsk(memberQuestion(model, rider, open))
                else open(RiderPage(rider.userId))
            }.box(padding = 10.dp),
            if (isTheOwner) "Owner" else null,
            start = { RiderPicture(rider.userId, rider.photoId) },
        ) { Forward() }
    }
}

private fun memberQuestion(
    model: ClubViewModel, rider: ClubMember, open: (Address) -> Unit,
) = Question(
    rider.displayName,
    choices = listOf(
        Question.Choice("View profile", R.drawable.ic_user, opens = true) {
            open(RiderPage(rider.userId))
        },
        Question.Choice("Remove from club", R.drawable.ic_minus) {
            model.set(MemberStatus.Removed, rider)
        },
    ),
)

private fun clubQuestion(
    session: Session, club: Club, isOwner: Boolean, open: (Address) -> Unit, onBack: () -> Unit,
    onAsk: (Question) -> Unit,
): Question {
    val delete = Question(
        "Delete this club?", "This can't be undone. Its rides stay.",
        listOf(
            Question.Choice("Delete club", kind = Go.Main) {
                session.api.deleteClub(club.id)
                onBack()
            },
        ),
    )
    val leave = Question(
        "Leave this club?", "You can ask to join again.",
        listOf(
            Question.Choice("Leave club", kind = Go.Main) {
                session.api.leaveClub(club.id)
                onBack()
            },
        ),
    )
    return Question(
        club.name,
        choices = if (isOwner) {
            listOf(
                Question.Choice("Edit club", R.drawable.ic_pencil, opens = true) {
                    open(ClubForm(club.id))
                },
                Question.Choice("Delete club", R.drawable.ic_trash_2, opens = true) {
                    onAsk(delete)
                },
            )
        } else {
            listOf(
                Question.Choice("Leave club", R.drawable.ic_log_out, opens = true) {
                    onAsk(leave)
                },
            )
        },
    )
}

/** Without an ID it makes a new club. */
@Composable
fun ClubFormScreen(
    session: Session, id: String?, onClose: () -> Unit, onSaved: (Club) -> Unit,
) {
    val model = viewModel {
        Loading {
            val old = id?.let { session.api.club(it) }
            ClubInfo(old?.name.orEmpty(), old?.about.orEmpty(), old?.area.orEmpty())
        }
    }
    LaunchedEffect(Unit) { if (model.result == null) model.load() }
    ErrorCard(model.error) { model.error = null }
    val info = model.result
    Page(
        if (id == null) "New club" else "Edit club", onClose, Leave.Close,
        footer = {
            AsyncGoButton("Save", enabled = !info?.name.isNullOrBlank()) {
                if (info != null) onSaved(session.api.save(info, id))
            }
        },
    ) {
        if (info == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item {
            FieldColumn {
                Named("Name") {
                    Field(
                        info.name, { model.result = info.copy(name = it) },
                        "Such as Coast Riders",
                        limit = 50,
                    )
                }
                Named("Area") {
                    Field(
                        info.area, { model.result = info.copy(area = it) },
                        "Such as Mumbai",
                        limit = 100,
                    )
                }
                Named("About the club") {
                    Field(
                        info.about, { model.result = info.copy(about = it) },
                        "What do you ride, and when?", lines = 3..8,
                        limit = 1000,
                    )
                }
                Note("Anyone can find the club. You approve everyone who wants to join.")
            }
        }
    }
}
