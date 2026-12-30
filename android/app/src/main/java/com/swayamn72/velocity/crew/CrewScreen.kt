package com.swayamn72.velocity.crew

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.ClubForm
import com.swayamn72.velocity.app.WritePost
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.BigTitle
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.FullCard
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.Scenery
import com.swayamn72.velocity.design.TabBar
import com.swayamn72.velocity.design.wide
import com.swayamn72.velocity.posts.FeedViewModel
import com.swayamn72.velocity.posts.feed

private enum class Section { Posts, Friends, Clubs }

/** The Crew tab: posts, friends and clubs. */
@Composable
fun CrewScreen(session: Session, open: (Address) -> Unit) {
    var section by rememberSaveable { mutableStateOf(Section.Posts) }
    val feed = viewModel { FeedViewModel(session) }
    val friends = viewModel { FriendsViewModel(session) }
    val clubs = viewModel { ClubsViewModel(session) }
    LaunchedEffect(section) {
        when (section) {
            Section.Posts -> feed.comeBack()
            Section.Friends -> friends.load()
            Section.Clubs -> clubs.load()
        }
    }
    val model = when (section) {
        Section.Posts -> feed
        Section.Friends -> friends
        Section.Clubs -> clubs
    }
    ErrorCard(model.error) { model.error = null }
    FullCard(
        header = {},
        isRefreshing = model.isRefreshing,
        onRefresh = {
            when (section) {
                Section.Posts -> feed.load()
                Section.Friends -> friends.load()
                Section.Clubs -> clubs.load()
            }
        },
        footer = { TabBar() },
    ) {
        item(key = "header") {
            Header {
                when (section) {
                    Section.Posts -> RoundButton(R.drawable.ic_pencil, "New post", {
                        feed.leaveToWrite()
                        open(WritePost)
                    }, size = 50.dp)
                    Section.Clubs ->
                        RoundButton(R.drawable.ic_plus, "New club", { open(ClubForm()) }, size = 50.dp)
                    Section.Friends -> Unit
                }
            }
        }
        item(key = "sections") {
            ChipPicker(section, Section.entries, { it.name }) { section = it }
        }
        when (section) {
            Section.Posts -> feed(session, feed, open)
            Section.Friends -> friends(friends, open)
            Section.Clubs -> clubs(clubs, open)
        }
    }
}

/** A picture that fades into the card, with the name of the tab over its end. */
@Composable
private fun Header(button: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Scenery(
            R.drawable.crew,
            Modifier
                .wide()
                .height(226.dp)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0.5f to Color.Black, 0.92f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 184.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BigTitle("Your crew", Modifier.weight(1f).semantics { heading() })
            button()
        }
    }
}
