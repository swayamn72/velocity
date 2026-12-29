package com.swayamn72.velocity.community

import com.swayamn72.velocity.core.ApiClient
import kotlinx.serialization.Serializable

/** A rider in a list. */
@Serializable
data class RiderName(val userId: String, val name: String? = null, val username: String? = null) {
    val displayName get() = name ?: "Deleted rider"

    /** Such as "@kabir_390". */
    val handle get() = username?.let { "@$it" }
}

suspend fun ApiClient.following(): List<RiderName> = get("/me/following")

/** Fewer than two letters would only list strangers, so that finds nobody. */
suspend fun ApiClient.findRiders(typed: String): List<RiderName> {
    val text = typed.trim()
    if (text.count { it != '@' } < 2) return emptyList()
    return send("POST", "/riders/search", mapOf("text" to text))
}
