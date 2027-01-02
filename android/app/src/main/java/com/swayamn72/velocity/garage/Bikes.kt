package com.swayamn72.velocity.garage

import android.app.Service
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.getSelectedDate
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.core.rememberNotificationRequest
import com.swayamn72.velocity.crew.save
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.BottomCard
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FormPage
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.OnLight
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.SwitchRow
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.bikePictureOf
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import com.swayamn72.velocity.design.press
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BikeReminder(
    val bikeId: String,
    val kind: Kind,
    /** A day without a time, such as "2027-03-01", so it is the same day everywhere. */
    val dueOn: String,
) {
    @Serializable
    enum class Kind(val path: String, val label: String, @param:DrawableRes val icon: Int) {
        @SerialName("service") Service("service", "Service", R.drawable.ic_wrench),
        @SerialName("insurance") Insurance("insurance", "Insurance", R.drawable.ic_shield),
        @SerialName("pollution")
        Pollution("pollution", "Pollution certificate", R.drawable.ic_check),
        @SerialName("registration")
        Registration("registration", "Registration", R.drawable.ic_motorbike),
    }

    val date: LocalDate get() = LocalDate.parse(dueOn)
}

suspend fun ApiClient.reminders(): List<BikeReminder> = get("/me/reminders")

/** Without a date the reminder is removed. */
suspend fun ApiClient.remind(bike: String, kind: BikeReminder.Kind, on: LocalDate?) {
    val path = "/me/bikes/$bike/reminders/${kind.path}"
    if (on == null) run("DELETE", path)
    else request("PUT", path, encode(mapOf("due_on" to on.toString())))
}

/** One bike, and when its service and papers are due. */
@Composable
fun BikeScreen(session: Session, id: String, onBack: () -> Unit) {
    val bike = session.profile?.bikes?.find { it.id == id } ?: return
    val model = viewModel {
        Loading {
            session.api.reminders()
                .also { session.reminders.update(it, session.profile?.bikes.orEmpty()) }
        }
    }
    val askForNotifications = rememberNotificationRequest()
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    var editing by remember { mutableStateOf<BikeReminder.Kind?>(null) }
    val mine = model.result?.filter { it.bikeId == id }
    editing?.let { kind ->
        ReminderCard(kind, mine?.find { it.kind == kind }?.date, { editing = null }) { date ->
            session.api.remind(id, kind, date)
            if (date != null) askForNotifications()
            model.load()
        }
    }
    Page(
        bike.name, onBack,
        actions = {
            RoundButton(R.drawable.ic_trash_2, "Remove bike", {
                question = Question(
                    "Remove this bike?", "Its due dates are removed too.",
                    listOf(
                        Question.Choice("Remove", kind = Go.Main) {
                            session.removeBike(bike)
                            onBack()
                        },
                    ),
                )
            })
        },
    ) {
        item {
            OnLight {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color.White)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(bikePictureOf(bike.id)), null, Modifier.height(190.dp))
                }
            }
        }
        item {
            ItemRow(
                R.drawable.ic_gauge, bike.engineCc?.let { "$it cc" } ?: "Electric", Modifier.box(),
            )
        }
        if (mine == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item { SectionTitle("Due dates") }
        items(BikeReminder.Kind.entries) { kind ->
            val date = mine.find { it.kind == kind }?.date
            ItemRow(kind.icon, kind.label, Modifier.press { editing = kind }.box()) {
                Text(
                    date?.format("dMMMyyyy") ?: "Add",
                    color = if (date == null) Theme.colours.dim else Theme.colours.ink,
                    style = Type.strong,
                )
            }
        }
        item { Note("Your phone reminds you a week before, and on the day.") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderCard(
    kind: BikeReminder.Kind,
    old: LocalDate?,
    onClose: () -> Unit,
    save: suspend (LocalDate?) -> Unit,
) {
    // A due date can be years away, which only a calendar makes easy.
    val calendar = rememberDatePickerState(old ?: LocalDate.now())
    BottomCard(onClose) {
        Text("${kind.label} due", style = Type.heading)
        DatePicker(
            calendar, title = null, headline = null, showModeToggle = false,
            colors = DatePickerDefaults.colors(containerColor = Color.Transparent),
        )
        AsyncGoButton("Save") {
            save(calendar.getSelectedDate())
            onClose()
        }
        if (old != null) {
            AsyncGoButton("Remove reminder", kind = Go.Quiet) {
                save(null)
                onClose()
            }
        }
        GoButton("Cancel", onClose, kind = Go.Quiet)
    }
}

@Composable
fun NewBikeScreen(session: Session, onClose: () -> Unit) {
    var make by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var engine by rememberSaveable { mutableStateOf("") }
    var isElectric by rememberSaveable { mutableStateOf(false) }
    val cc = engine.toIntOrNull()?.takeIf { it in 1..10_000 }
    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
    FormPage(
        "Add a bike", onClose,
        canSave = make.isNotBlank() && model.isNotBlank() && (isElectric || cc != null),
        save = { session.addBike(make.trim(), model.trim(), if (isElectric) null else cc) },
    ) {
        Named("Make") {
            Field(make, { make = it }, "Such as Royal Enfield", keyboard = words, limit = 50)
        }
        Named("Model") {
            Field(model, { model = it }, "Such as Himalayan", keyboard = words, limit = 50)
        }
        if (!isElectric) {
            Named("Engine size in cc") {
                Field(
                    engine, { engine = it }, "Such as 452",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                    limit = 5,
                )
            }
        }
        Column(Modifier.box(padding = 8.dp)) {
            SwitchRow("Electric", isElectric, { isElectric = it })
        }
    }
}
