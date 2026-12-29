package com.swayamn72.velocity.rides

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncPillButton
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.LoadingRow
import com.swayamn72.velocity.design.PillKind
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.glassCard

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
    val waiting = model.waiting
    GlowScreen("Requests", onBack = onBack, isRefreshing = model.isRefreshing, onRefresh = model::load) {
        if (waiting == null && model.isLoading) item { LoadingRow() }
        if (waiting != null && waiting.isEmpty()) item { Footnote("Nobody is waiting.") }
        items(waiting.orEmpty(), key = { it.userId }) { rider ->
            Column(Modifier.glassCard(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Helmet(rider.userId, 58.dp)
                    Column {
                        Text(
                            rider.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        rider.bike?.let { QuietText(it) }
                    }
                }
                rider.answers?.let { JoinAnswersText(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncPillButton("Approve", Modifier.weight(1f)) {
                        model.answer(rider, MemberStatus.Approved)
                    }
                    AsyncPillButton("Decline", Modifier.weight(1f), PillKind.Glass) {
                        model.answer(rider, MemberStatus.Declined)
                    }
                }
            }
        }
    }
    ErrorDialog(model.error) { model.error = null }
}
