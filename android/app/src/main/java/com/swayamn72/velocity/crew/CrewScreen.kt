package com.swayamn72.velocity.crew

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.ClubForm
import com.swayamn72.velocity.app.WritePost
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.BigHeader
import com.swayamn72.velocity.design.ChipPicker
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.TabPage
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
    TabPage(
        isRefreshing = model.isRefreshing,
        onRefresh = {
            when (section) {
                Section.Posts -> feed.load()
                Section.Friends -> friends.load()
                Section.Clubs -> clubs.load()
            }
        },
    ) {
        item(key = "header") {
            BigHeader("Your crew") {
                when (section) {
                    Section.Posts -> RoundButton(R.drawable.ic_pencil, "New post", {
                        feed.leaveToWrite()
                        open(WritePost)
                    })
                    Section.Clubs -> RoundButton(R.drawable.ic_plus, "New club", { open(ClubForm()) })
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
