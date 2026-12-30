package com.swayamn72.velocity.posts

import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.InstantSerializer
import com.swayamn72.velocity.design.asDistance
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class Post(
    val id: String,
    val authorId: String,
    val authorName: String? = null,
    val authorPhotoId: String? = null,
    val text: String? = null,
    val photoId: String? = null,
    val rideTitle: String? = null,
    /** How far the author rode. */
    val rideDistanceM: Int? = null,
    val likes: Int,
    val comments: Int,
    val iLike: Boolean,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
) {
    val displayName get() = authorName ?: "Rider"

    /** Such as "Lavasa loop, 128 km". */
    val ride: String?
        get() = rideTitle?.let { listOfNotNull(it, rideDistanceM?.asDistance()).joinToString(", ") }

    /** What the rider sees at once, before the backend has answered. */
    fun withLike(on: Boolean): Post {
        if (on == iLike) return this
        return copy(iLike = on, likes = likes + if (on) 1 else -1)
    }
}

@Serializable
data class Comment(
    val id: String,
    val authorId: String,
    val authorName: String? = null,
    val authorPhotoId: String? = null,
    val text: String,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
)

@Serializable
data class NewPost(
    val text: String? = null,
    val photoId: String? = null,
    val rideId: String? = null,
)

/** The backend sends 20 at a time. */
const val POSTS_PER_PAGE = 20

/** Newest first. To get the next page, send the last post of the page before. */
suspend fun ApiClient.posts(following: Boolean = false, before: String? = null): List<Post> {
    val next = before?.let { "&before=$it" }.orEmpty()
    return get("/posts?following=$following$next")
}

suspend fun ApiClient.post(id: String): Post = get("/posts/$id")

suspend fun ApiClient.create(post: NewPost): Post = send("POST", "/posts", post)

suspend fun ApiClient.deletePost(id: String) = run("DELETE", "/posts/$id")

suspend fun ApiClient.setLike(on: Boolean, post: String) =
    run(if (on) "PUT" else "DELETE", "/posts/$post/like")

suspend fun ApiClient.comments(post: String): List<Comment> = get("/posts/$post/comments")

suspend fun ApiClient.comment(text: String, post: String) {
    request("POST", "/posts/$post/comments", encode(mapOf("text" to text)))
}

suspend fun ApiClient.deleteComment(id: String) = run("DELETE", "/comments/$id")
