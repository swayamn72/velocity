package com.swayamn72.velocity.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.box

class RequestsViewModel(private val session: Session, private val ride: String) : Loader() {
    var waiting by mutableStateOf<List<Member>?>(null)
        private set

    fun load() = start { waiting = session.api.requests(ride) }

    suspend fun answer(rider: Member, status: MemberStatus) {
        session.api.setStatus(status, rider.userId, ride)
        waiting = waiting?.filter { it.userId != rider.userId }
    }
}

/** The host decides who gets in. */
@Composable
fun RequestsScreen(session: Session, ride: String, onBack: () -> Unit) {
    val model = viewModel { RequestsViewModel(session, ride) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val waiting = model.waiting
    Page("Want to join", onBack, isRefreshing = model.isRefreshing, onRefresh = model::load) {
        if (waiting == null && model.isLoading) item { Waiting() }
        if (waiting != null && waiting.isEmpty()) {
            item {
                Nothing(
                    R.drawable.ic_check, "Nobody is waiting",
                    "Share the invite of your ride to get more riders.",
                )
            }
        }
        items(waiting.orEmpty(), key = { it.userId }) { rider ->
            Column(Modifier.box(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ItemRow(
                    rider.displayName, detail = rider.bike,
                    start = { Helmet(rider.userId, size = 54.dp) },
                )
                rider.answers?.let { JoinAnswersText(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsyncGoButton("Decline", Modifier.weight(1f), Go.Quiet) {
                        model.answer(rider, MemberStatus.Declined)
                    }
                    AsyncGoButton("Approve", Modifier.weight(1f)) {
                        model.answer(rider, MemberStatus.Approved)
                    }
                }
            }
        }
    }
}
