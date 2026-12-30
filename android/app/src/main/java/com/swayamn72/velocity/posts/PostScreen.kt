package com.swayamn72.velocity.posts

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.Report
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.AsyncGoButton
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FormPage
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asAgo
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.rides.MemberStatus
import com.swayamn72.velocity.rides.RideStatus
import com.swayamn72.velocity.rides.RideSummary
import com.swayamn72.velocity.rides.myRides
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class PostViewModel(private val session: Session, private val id: String) : Loader() {
    var post by mutableStateOf<Post?>(null)
    var comments by mutableStateOf<List<Comment>?>(null)
        private set

    fun load() = start(replace = true) {
        coroutineScope {
            val newComments = async { session.api.comments(id) }
            post = session.api.post(id)
            comments = newComments.await()
        }
    }

    suspend fun send(text: String) {
        session.api.comment(text, id)
        load()
    }

    suspend fun delete(comment: Comment) {
        session.api.deleteComment(comment.id)
        load()
    }
}

/** One post with its comments. */
@Composable
fun PostScreen(session: Session, id: String, open: (Address) -> Unit, onBack: () -> Unit) {
    val model = viewModel { PostViewModel(session, id) }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    val post = model.post
    val comments = model.comments
    Page(
        "Post", onBack, isRefreshing = model.isRefreshing, onRefresh = model::load,
        footer = { CommentField(model::send) },
    ) {
        if (post == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item {
            PostCard(
                session, post, open,
                onChange = { if (it == null) onBack() else model.post = it },
                onHide = { onBack() },
            )
        }
        item { SectionTitle("Comments") }
        if (comments != null && comments.isEmpty()) item { Note("No comments yet.") }
        items(comments.orEmpty(), key = { it.id }) { comment ->
            CommentRow(comment) { question = commentQuestion(session, model, post, comment, open) }
        }
    }
}

@Composable
private fun CommentRow(comment: Comment, onMore: () -> Unit) {
    Row(Modifier.box(padding = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RiderPicture(comment.authorId, comment.authorPhotoId, size = 38.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(comment.authorName ?: "Rider", Modifier.alignByBaseline(), style = Type.strong)
                Note(comment.createdAt.asAgo(), Modifier.alignByBaseline())
            }
            Text(comment.text)
        }
        MoreButton("Options for this comment", onMore)
    }
}

private fun commentQuestion(
    session: Session, model: PostViewModel, post: Post, comment: Comment, open: (Address) -> Unit,
): Question {
    val me = session.profile?.id
    val name = comment.authorName ?: "Rider"
    val choices = buildList {
        if (comment.authorId != me) {
            add(
                Question.Choice("Report", R.drawable.ic_flag, opens = true) {
                    open(Report(comment.authorId, name, quote = comment.text))
                },
            )
        }
        if (comment.authorId == me || post.authorId == me) {
            add(
                Question.Choice("Delete comment", R.drawable.ic_trash_2) { model.delete(comment) },
            )
        }
    }
    return Question("Comment by $name", choices = choices)
}

@Composable
private fun CommentField(send: suspend (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Field(
            text, { text = it }, "Write a comment", Modifier.weight(1f), lines = 1..4,
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            limit = 500,
        )
        AsyncGoButton("Send", Modifier.width(96.dp), enabled = text.isNotBlank()) {
            send(text.trim())
            text = ""
        }
    }
}

@Composable
fun NewPostScreen(session: Session, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var ride by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept, so that trying again after a bad connection doesn't upload it twice.
    var uploaded by remember { mutableStateOf<String?>(null) }
    val picker = rememberPhotoPicker { uploaded = null }
    val photo = picker.photo
    val rides by produceState(emptyList<RideSummary>()) {
        value = try {
            session.api.myRides()
                .filter { it.status == RideStatus.Ended && it.myStatus == MemberStatus.Approved }
                .take(8)
        } catch (_: ApiError) {
            emptyList()
        }
    }
    ErrorCard(picker.error) { picker.error = null }
    FormPage(
        "New post", onClose, saveLabel = "Post",
        canSave = (text.isNotBlank() || photo != null) && !picker.isLoading,
        save = {
            if (photo != null && uploaded == null) uploaded = session.api.upload(photo)
            session.api.create(NewPost(text.trim().ifEmpty { null }, uploaded, ride))
        },
    ) {
        Field(
            text, { text = it }, "How was the ride?", lines = 4..10,
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            limit = 1000,
        )
        if (photo != null) {
            Image(
                photo.picture, "Your photo",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)),
                contentScale = ContentScale.FillWidth,
            )
        }
        if (picker.isLoading) Waiting()
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GoButton(
                if (photo == null) "Add a photo" else "Change photo", picker.pick,
                Modifier.weight(1f), Go.Quiet, R.drawable.ic_image_plus,
            )
            if (photo != null) {
                RoundButton(R.drawable.ic_trash_2, "Remove photo", {
                    picker.clear()
                    uploaded = null
                }, size = 54.dp)
            }
        }
        if (rides.isNotEmpty()) {
            Named("About this ride") {
                ChipPicker(
                    ride, listOf(null) + rides.map { it.id },
                    { id -> rides.find { it.id == id }?.title ?: "No ride" },
                ) { ride = it }
            }
        }
        Note(
            "All riders on Velocity can see your post. The hidden details in a photo, such as "
                + "where it was taken, are removed.",
        )
    }
}
