package com.swayamn72.velocity.safety

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.InstantSerializer
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.WordButton
import com.swayamn72.velocity.design.asTime
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.rememberAsync
import com.swayamn72.velocity.posts.RemotePhoto
import java.time.Instant
import kotlinx.serialization.Serializable

/** Reports from riders, for moderators only. The backend refuses everyone else. */
@Serializable
data class RiderReport(
    val id: String,
    val reason: String,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    val reporterName: String? = null,
    val reportedId: String,
    val reportedName: String? = null,
    val rideTitle: String? = null,
    /** If the report is about a post. */
    val hasPost: Boolean = false,
    val postText: String? = null,
    val postPhotoId: String? = null,
    /** How many different riders ever reported this one. */
    val reporters: Int,
)

@Serializable
data class SuspendedRider(val userId: String, val name: String? = null)

@Serializable
private data class Decision(val suspend: Boolean, val deletePost: Boolean)

class ModerationViewModel(private val api: ApiClient) : Loader() {
    var reports by mutableStateOf<List<RiderReport>?>(null)
        private set
    var suspended by mutableStateOf(emptyList<SuspendedRider>())
        private set

    fun load() = start {
        suspended = api.get("/moderation/suspensions")
        reports = api.get("/moderation/reports")
    }

    suspend fun close(report: RiderReport, suspend: Boolean = false, deletePost: Boolean = false) {
        api.request(
            "POST", "/moderation/reports/${report.id}/close",
            api.encode(Decision(suspend, deletePost)),
        )
        load()
    }

    suspend fun letBackIn(rider: SuspendedRider) {
        api.run("DELETE", "/moderation/suspensions/${rider.userId}")
        load()
    }
}

@Composable
fun ModerationScreen(session: Session, onBack: () -> Unit) {
    val model = viewModel { ModerationViewModel(session.api) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    val reports = model.reports
    Page("Reports", onBack, isRefreshing = model.isRefreshing, onRefresh = model::load) {
        if (reports == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        if (reports.isEmpty()) {
            item { Nothing(R.drawable.ic_check, "Nothing to review", "All reports are closed.") }
        }
        items(reports, key = { it.id }) { report ->
            ReportBox(report) { question = decide(model, report) { question = it } }
        }
        if (model.suspended.isNotEmpty()) item { SectionTitle("Suspended") }
        items(model.suspended, key = { it.userId }) { rider ->
            val letBackIn = rememberAsync { model.letBackIn(rider) }
            ItemRow(
                rider.name ?: "No name", Modifier.box(padding = 10.dp),
                start = { Helmet(rider.userId, size = 40.dp) },
            ) { WordButton("Let back in", letBackIn.start, enabled = !letBackIn.isWorking) }
        }
    }
}

@Composable
private fun ReportBox(report: RiderReport, onDecide: () -> Unit) {
    Column(Modifier.box(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(report.reportedName ?: "No name", style = Type.strong)
        Text(report.reason)
        if (report.hasPost) {
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(Theme.colours.accent, CircleShape),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.postText?.let { Text(it) }
                    report.postPhotoId?.let { photo ->
                        RemotePhoto(
                            photo, "Photo in the reported post",
                            Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                    }
                }
            }
        }
        Note(report.details)
        GoButton("Decide", onDecide, kind = Go.Quiet)
    }
}

private val RiderReport.details: String
    get() = listOfNotNull(
        "From ${reporterName ?: "a deleted rider"}",
        "${createdAt.format("dMMMyyyy")}, ${createdAt.asTime()}",
        rideTitle,
        if (reporters > 1) "reported by $reporters riders" else null,
    ).joinToString(", ")

private fun decide(
    model: ModerationViewModel, report: RiderReport, onAsk: (Question) -> Unit,
) = Question(
    "Report about ${report.reportedName ?: "a rider"}",
    choices = buildList {
        add(Question.Choice("No action") { model.close(report) })
        if (report.hasPost) {
            add(
                Question.Choice("Delete post", R.drawable.ic_trash_2) {
                    model.close(report, deletePost = true)
                },
            )
        }
        add(
            Question.Choice("Suspend this rider", R.drawable.ic_user_x, opens = true) {
                onAsk(
                    Question(
                        "Suspend this rider?",
                        "They are logged out and can't log in again. Rides they host are cancelled.",
                        listOf(
                            Question.Choice("Suspend", kind = Go.Main) {
                                model.close(report, suspend = true)
                            },
                        ),
                    ),
                )
            },
        )
    },
)
