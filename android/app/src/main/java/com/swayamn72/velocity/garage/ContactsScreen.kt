package com.swayamn72.velocity.garage

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.ContactForm
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FormPage
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.box

/** Who to call if this rider asks for help. */
@Composable
fun ContactsScreen(session: Session, open: (Address) -> Unit, onBack: () -> Unit) {
    val contacts = session.profile?.emergencyContacts.orEmpty()
    val free = (1..3).firstOrNull { slot -> contacts.none { it.slot == slot } }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    Page(
        "Emergency contacts", onBack,
        footer = if (free == null) null else ({
            GoButton("Add a contact", { open(ContactForm(free)) })
        }),
    ) {
        items(contacts, key = { it.slot }) { contact ->
            ItemRow(R.drawable.ic_phone, contact.name, Modifier.box(), contact.phone) {
                RoundButton(R.drawable.ic_trash_2, "Remove ${contact.name}", {
                    question = Question(
                        "Remove ${contact.name}?",
                        choices = listOf(
                            Question.Choice("Remove", kind = Go.Main) {
                                session.removeContact(contact)
                            },
                        ),
                    )
                })
            }
        }
        if (contacts.isEmpty()) {
            item {
                Nothing(
                    R.drawable.ic_phone, "Nobody yet",
                    "Add up to three people, such as your family.",
                )
            }
        }
        item { Note("The host of your ride sees these only if you ask for help.") }
    }
}

@Composable
fun ContactFormScreen(session: Session, slot: Int, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("+91 ") }
    FormPage(
        "Emergency contact", onClose, canSave = name.isNotBlank() && phone.length > 8,
        save = { session.setContact(slot, name.trim(), phone) },
    ) {
        Named("Name") {
            Field(
                name, { name = it }, "Such as Mother",
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                limit = 50,
            )
        }
        Named("Phone with country code") {
            Field(
                phone, { phone = it }, "Phone",
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone),
                limit = 30,
            )
        }
    }
}
