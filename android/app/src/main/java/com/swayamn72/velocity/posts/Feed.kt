package com.swayamn72.velocity.posts

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.PostPage
import com.swayamn72.velocity.app.Report
import com.swayamn72.velocity.app.RiderPage
import com.swayamn72.velocity.core.ApiError
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Nothing
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.Symbol
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.asAgo
import com.swayamn72.velocity.design.press
import com.swayamn72.velocity.safety.blockQuestion
import kotlinx.coroutines.launch

/** Posts of everyone, or only of riders I follow. Newest first. */
class FeedViewModel(private val session: Session) : Loader() {
    var posts by mutableStateOf<List<Post>?>(null)
        private set
    var onlyFollowing by mutableStateOf(false)
        private set
    private var hasMore = false

    /** The post that was opened. It may have changed when the rider comes back. */
    private var opened: String? = null
    private var isOld = true

    fun load() = start(replace = true) {
        val page = session.api.posts(onlyFollowing)
        posts = page
        hasMore = page.size == POSTS_PER_PAGE
        isOld = false
    }

    fun show(onlyFollowing: Boolean) {
        this.onlyFollowing = onlyFollowing
        posts = null
        load()
    }

    fun loadMore() {
        val last = posts?.lastOrNull() ?: return
        if (!hasMore) return
        hasMore = false
        viewModelScope.launch {
            try {
                val page = session.api.posts(onlyFollowing, before = last.id)
                if (posts?.lastOrNull()?.id == last.id) {
                    posts = posts.orEmpty() + page
                    hasMore = page.size == POSTS_PER_PAGE
                }
            } catch (_: ApiError) {
                // Scrolling again tries again.
                hasMore = true
            }
        }
    }

    fun leaveFor(post: String) {
        opened = post
    }

    /** The rider writes a new post, so the list is old afterwards. */
    fun leaveToWrite() {
        isOld = true
    }

    /** Only loads what may have changed, so the list doesn't jump to the top. */
    fun comeBack() {
        val id = opened
        opened = null
        if (posts == null || isOld) {
            load()
        } else if (id != null) {
            viewModelScope.launch {
                try {
                    change(id, session.api.post(id))
                } catch (error: ApiError) {
                    // It was deleted, or its author was blocked.
                    if (error is ApiError.Refused) load()
                }
            }
        }
    }

    /** Without a new version the post is gone. */
    fun change(id: String, new: Post?) {
        posts = posts?.mapNotNull { if (it.id == id) new else it }
    }

    /** After blocking someone, everything they wrote goes. */
    fun hide(author: String) {
        posts = posts?.filter { it.authorId != author }
    }
}

fun LazyListScope.feed(session: Session, model: FeedViewModel, open: (Address) -> Unit) {
    item {
        ChipPicker(
            model.onlyFollowing, listOf(false, true),
            { if (it) "Riders you follow" else "Everyone" }, model::show,
        )
    }
    val posts = model.posts
    items(posts.orEmpty(), key = { it.id }) { post ->
        PostCard(
            session, post, open,
            onChange = { model.change(post.id, it) },
            onHide = model::hide,
            onOpen = {
                model.leaveFor(post.id)
                open(PostPage(post.id))
            },
        )
        if (post.id == posts?.lastOrNull()?.id) LaunchedEffect(post.id) { model.loadMore() }
    }
    if (posts != null && posts.isEmpty()) {
        item {
            Nothing(
                R.drawable.ic_camera, "No posts yet",
                if (model.onlyFollowing) "Follow riders to see their posts here."
                else "Write the first one.",
            )
        }
    } else if (posts == null && model.isLoading) {
        item { Waiting() }
    }
}

@Composable
fun PostCard(
    session: Session,
    post: Post,
    open: (Address) -> Unit,
    /** Gets the new version, or nothing if the post was deleted. */
    onChange: (Post?) -> Unit,
    /** Gets the rider who was blocked. */
    onHide: (String) -> Unit,
    /** Shows the comments. Empty if they are already on the screen. */
    onOpen: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var question by remember { mutableStateOf<Question?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    Ask(question) { question = null }
    ErrorCard(error) { error = null }

    /** The heart changes at once. It goes back if the backend can't be reached. */
    fun like() {
        onChange(post.withLike(!post.iLike))
        scope.launch {
            try {
                session.api.setLike(!post.iLike, post.id)
            } catch (problem: ApiError) {
                onChange(post)
                error = problem
            }
        }
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Theme.colours.box),
    ) {
        post.photoId?.let {
            RemotePhoto(
                it, "Photo by ${post.displayName}", Modifier.fillMaxWidth().aspectRatio(4f / 3),
            )
        }
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ItemRow(
                post.displayName, Modifier.press { open(RiderPage(post.authorId)) },
                listOfNotNull(post.ride, post.createdAt.asAgo()).joinToString(", "),
                start = { RiderPicture(post.authorId, post.authorPhotoId, size = 42.dp) },
            ) {
                MoreButton("Options for this post") {
                    question = postQuestion(session, post, open, onChange, onHide) { question = it }
                }
            }
            post.text?.let { Text(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Count(
                    R.drawable.ic_heart, post.likes,
                    "${if (post.iLike) "Unlike" else "Like"}, ${post.likes} likes",
                    if (post.iLike) Theme.colours.accent else Theme.colours.ink, ::like,
                )
                if (onOpen != null) {
                    Count(
                        R.drawable.ic_message_circle, post.comments, "Comments, ${post.comments}",
                        Theme.colours.ink, onOpen,
                    )
                }
            }
        }
    }
}

@Composable
private fun Count(
    @DrawableRes icon: Int, number: Int, name: String, colour: Color, onClick: () -> Unit,
) {
    Row(
        Modifier.press(name = name, onClick = onClick).defaultMinSize(48.dp, 48.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon, size = 22.dp, tint = colour)
        Text("$number", Modifier.clearAndSetSemantics {}, style = Type.strong)
    }
}

/** Three dots at the end of a row. */
@Composable
fun MoreButton(name: String, onClick: () -> Unit) = Box(
    Modifier.press(name = name, onClick = onClick).size(48.dp), contentAlignment = Alignment.Center,
) { Symbol(R.drawable.ic_ellipsis, size = 20.dp) }

private fun postQuestion(
    session: Session, post: Post, open: (Address) -> Unit, onChange: (Post?) -> Unit,
    onHide: (String) -> Unit, onAsk: (Question) -> Unit,
): Question {
    if (post.authorId == session.profile?.id) {
        return Question(
            "Delete this post?", "Its likes and comments go too.",
            listOf(
                Question.Choice("Delete post", kind = Go.Main) {
                    session.api.deletePost(post.id)
                    onChange(null)
                },
            ),
        )
    }
    return Question(
        "Post by ${post.displayName}",
        choices = listOf(
            Question.Choice("Report", R.drawable.ic_flag, opens = true) {
                open(Report(post.authorId, post.displayName, post = post.id))
            },
            Question.Choice("Block ${post.displayName}", R.drawable.ic_user_x, opens = true) {
                onAsk(
                    blockQuestion(session, post.authorId, post.displayName) {
                        onHide(post.authorId)
                    },
                )
            },
        ),
    )
}
