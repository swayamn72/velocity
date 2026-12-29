package com.swayamn72.velocity.rides

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Footnote
import com.swayamn72.velocity.design.GlassField
import com.swayamn72.velocity.design.GlassRows
import com.swayamn72.velocity.design.GlowScreen
import com.swayamn72.velocity.design.QuietText
import com.swayamn72.velocity.design.SaveButton
import com.swayamn72.velocity.design.SwitchRow
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.ValueRow
import com.swayamn72.velocity.design.sectionTitle
import kotlinx.serialization.Serializable

/** What the host asks riders before they join. Nothing sensitive, such as a licence number. */
@Serializable
data class JoinForm(
    val phone: Boolean = false,
    /** The rider confirms that they have a valid licence. */
    val licence: Boolean = false,
    val questions: List<String> = emptyList(),
) {
    /** Without the questions that were left empty. */
    val cleaned get() = copy(questions = questions.map { it.trim() }.filter { it.isNotEmpty() })

    val isEmpty get() = cleaned == JoinForm()

    /** Such as "Phone, licence, 2 questions". */
    val label: String
        get() {
            val count = cleaned.questions.size
            return listOfNotNull(
                "phone".takeIf { phone },
                "licence".takeIf { licence },
                if (count == 1) "1 question" else "$count questions".takeIf { count > 0 },
            ).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Off" }
        }

    fun withQuestion(index: Int, text: String) = copy(
        questions = List(MAX_QUESTIONS) { if (it == index) text.take(120) else question(it) },
    )

    fun question(index: Int) = questions.getOrElse(index) { "" }

    companion object {
        const val MAX_QUESTIONS = 3
    }
}

/** What a rider filled in. Only the host sees it. */
@Serializable
data class JoinAnswers(
    val phone: String?,
    val hasLicence: Boolean,
    val questions: List<Answer>,
) {
    @Serializable
    data class Answer(val question: String, val answer: String)

    fun isComplete(form: JoinForm) =
        (!form.phone || phone.orEmpty().count { it.isDigit() } in 8..15) &&
            (!form.licence || hasLicence) &&
            questions.all { it.answer.isNotBlank() }

    /** People write numbers with spaces and dashes. The backend wants only + and digits. */
    val forBackend get() = copy(phone = phone?.filter { it == '+' || it.isDigit() })

    fun withAnswer(index: Int, text: String) = copy(
        questions = questions.mapIndexed { at, old ->
            if (at == index) old.copy(answer = text.take(300)) else old
        },
    )

    companion object {
        /** Empty answers to everything the host asks. */
        fun empty(form: JoinForm, phone: String?) = JoinAnswers(
            phone = if (form.phone) phone ?: "+91 " else null,
            hasLicence = false,
            questions = form.questions.map { Answer(it, "") },
        )
    }
}

/** The host chooses what to ask. */
@Composable
fun JoinFormEditor(form: JoinForm, onChange: (JoinForm) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    GlowScreen("Join form", onBack = onBack) {
        item {
            GlassRows(
                { SwitchRow("Phone number", form.phone) { onChange(form.copy(phone = it)) } },
                { SwitchRow("Valid licence", form.licence) { onChange(form.copy(licence = it)) } },
            )
        }
        item {
            Footnote("Riders confirm that they have a valid licence. They don't enter its number.")
        }
        sectionTitle("Your own questions")
        item {
            GlassRows(
                *Array(JoinForm.MAX_QUESTIONS) { index ->
                    @Composable {
                        GlassField(
                            form.question(index),
                            { onChange(form.withQuestion(index, it)) },
                            "Question ${index + 1}, if you like",
                            singleLine = false,
                        )
                    }
                },
            )
        }
        item {
            Footnote(
                "Such as: Where will you meet us? Don't ask for health details, ID numbers "
                    + "or passwords.",
            )
        }
        item {
            Footnote(
                "You see the answers before you approve someone. They are deleted 30 days "
                    + "after the ride.",
            )
        }
    }
}

/** A rider answers the host's questions and asks to join. */
@Composable
fun JoinRequestScreen(
    session: Session,
    form: JoinForm,
    hostName: String,
    onBack: () -> Unit,
    send: suspend (JoinAnswers) -> Unit,
) {
    var answers by remember {
        mutableStateOf(JoinAnswers.empty(form, session.choices.myPhone))
    }
    BackHandler(onBack = onBack)
    GlowScreen(
        "Ask to join",
        onBack = onBack,
        actions = {
            SaveButton("Send", answers.isComplete(form)) {
                answers.phone?.let { session.choices.myPhone = it }
                send(answers.forBackend)
            }
        },
    ) {
        item {
            GlassRows(
                { ValueRow("Name", session.profile?.name) },
                if (!form.phone) null else ({
                    GlassField(
                        answers.phone.orEmpty(),
                        { answers = answers.copy(phone = it.take(30)) },
                        "Phone with country code",
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                }),
                if (!form.licence) null else ({
                    SwitchRow("I have a valid licence", answers.hasLicence) {
                        answers = answers.copy(hasLicence = it)
                    }
                }),
            )
        }
        item {
            Footnote("Only $hostName sees your answers. They are deleted 30 days after the ride.")
        }
        answers.questions.forEachIndexed { index, item ->
            sectionTitle(item.question)
            item(key = "answer $index") {
                GlassRows({
                    GlassField(
                        item.answer,
                        { answers = answers.withAnswer(index, it) },
                        "Your answer",
                        singleLine = false,
                    )
                })
            }
        }
    }
}

/** The answers of one rider, for the host. */
@Composable
fun JoinAnswersText(answers: JoinAnswers) {
    val links = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        answers.phone?.let { phone ->
            Text(
                "Call $phone",
                Modifier.clickable { links.openUri("tel:$phone") },
                color = Theme.colours.accent,
            )
        }
        if (answers.hasLicence) Text("Says they have a valid licence")
        answers.questions.forEach {
            Column {
                QuietText(it.question)
                Text(it.answer)
            }
        }
    }
}
