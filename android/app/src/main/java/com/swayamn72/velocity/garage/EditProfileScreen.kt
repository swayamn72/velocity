package com.swayamn72.velocity.garage

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.swayamn72.velocity.R
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Chip
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FormPage
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.posts.RiderPicture
import com.swayamn72.velocity.posts.rememberPhotoPicker
import com.swayamn72.velocity.posts.upload

private val usernamePattern = Regex("[a-z0-9_]{3,20}")

/** Without the @ and with small letters. */
fun cleanUsername(typed: String) = typed.trim().lowercase().removePrefix("@")

fun isUsername(text: String) = usernamePattern.matches(text)

/** Photo, name and username. */
@Composable
fun EditProfileScreen(session: Session, onClose: () -> Unit) {
    val profile = session.profile ?: return
    var name by rememberSaveable { mutableStateOf(profile.name.orEmpty()) }
    var username by rememberSaveable { mutableStateOf(profile.username.orEmpty()) }
    var removesPhoto by rememberSaveable { mutableStateOf(false) }
    // It is only ever shown small.
    val picker = rememberPhotoPicker(longestSide = 800) { removesPhoto = false }
    val photo = picker.photo
    val clean = cleanUsername(username)
    // A username can be changed, but not given up.
    val isFine = isUsername(clean) || (clean.isEmpty() && profile.username == null)
    val hasPhoto = photo != null || (profile.photoId != null && !removesPhoto)
    ErrorCard(picker.error) { picker.error = null }
    FormPage(
        "Edit profile", onClose,
        canSave = name.isNotBlank() && isFine && !picker.isLoading,
        save = {
            // First, because the username may be taken.
            session.save(name.trim(), clean.ifEmpty { null })
            if (photo != null) session.setPhoto(session.api.upload(photo))
            else if (removesPhoto) session.setPhoto(null)
        },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (photo != null) {
                Image(
                    photo.picture, "Your new photo", Modifier.size(124.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
            } else {
                RiderPicture(
                    profile.id, if (removesPhoto) null else profile.photoId, size = 124.dp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(isOn = false, picker.pick, role = Role.Button) {
                    Symbol(R.drawable.ic_image_plus, size = 20.dp)
                    Text(if (hasPhoto) "Change photo" else "Add a photo")
                }
                if (hasPhoto) {
                    RoundButton(R.drawable.ic_trash_2, "Remove photo", {
                        picker.clear()
                        removesPhoto = true
                    })
                }
            }
        }
        Named("Name") {
            Field(
                name, { name = it }, "Name",
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                limit = 50,
            )
        }
        Named("Username") {
            Field(
                username, { username = it }, "Username",
                keyboard = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                ),
                limit = 21,
            )
        }
        Note(
            "Friends can find you by your name or username. A username has 3 to 20 letters, "
                + "numbers or _. All riders can see your photo.",
        )
    }
}
