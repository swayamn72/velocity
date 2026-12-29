package com.swayamn72.velocity.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.AsyncPillButton
import com.swayamn72.velocity.design.ErrorDialog
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.PillKind
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.sectionTitle
import com.swayamn72.velocity.rides.Totals
import com.swayamn72.velocity.rides.TotalsCard
import com.swayamn72.velocity.rides.totals
import kotlinx.coroutines.launch

class ProfileViewModel(private val session: Session) : ViewModel() {
    var totals by mutableStateOf<Totals?>(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)

    fun load() {
        if (isLoading) return
        isLoading = true
        viewModelScope.launch {
            try {
                totals = session.api.totals()
                session.reload()
            } catch (problem: ApiError) {
                error = problem
            } finally {
                isLoading = false
            }
        }
    }
}

@Composable
fun ProfileScreen(session: Session) {
    val model = viewModel { ProfileViewModel(session) }
    LaunchedEffect(Unit) { model.load() }
    val profile = session.profile ?: return
    GlowScreen(
        "Profile",
        isRefreshing = model.isLoading && model.totals != null,
        onRefresh = model::load,
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Helmet(profile.id, 76.dp)
                Column {
                    Text(
                        profile.name.orEmpty(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    profile.username?.let { Text("@$it") }
                    profile.email?.let { QuietText(it) }
                }
            }
        }
        item { TotalsCard(model.totals) }
        if (profile.bikes.isNotEmpty()) {
            sectionTitle("Garage")
            item {
                GlassRows(
                    *profile.bikes.map { bike ->
                        @Composable {
                            TwoTexts("${bike.make} ${bike.model}", bike.engineCc?.let { "$it cc" })
                        }
                    }.toTypedArray(),
                )
            }
        }
        if (profile.emergencyContacts.isNotEmpty()) {
            sectionTitle("Emergency contacts")
            item {
                GlassRows(
                    *profile.emergencyContacts.map { contact ->
                        @Composable { TwoTexts(contact.name, contact.phone) }
                    }.toTypedArray(),
                )
            }
        }
        item { AsyncPillButton("Log out", kind = PillKind.Glass) { session.logOut() } }
    }
    ErrorDialog(model.error) { model.error = null }
}

@Composable
private fun TwoTexts(left: String, right: String?) {
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(left, Modifier.weight(1f))
        right?.let { QuietText(it) }
    }
}
