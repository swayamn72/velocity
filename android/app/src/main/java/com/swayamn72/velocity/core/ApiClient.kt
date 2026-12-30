package com.swayamn72.velocity.core

import androidx.compose.runtime.remember
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

class Reply(val status: Int, val bytes: ByteArray) {
    constructor(status: Int, body: String) : this(status, body.encodeToByteArray())

    val body get() = bytes.decodeToString()
}

/** Sends one request. Tests replace this, so they don't need a real backend. */
fun interface Transport {
    suspend fun send(request: Request): Reply
}

/**
 * Talks to the backend. It adds the access token to each request, and gets a new one when it has
 * expired, so the rest of the app never has to think about tokens.
 */
class ApiClient(
    /** Only a test version of the app changes it, see [ServerAddress]. */
    var baseUrl: String,
    private val tokens: TokenStore,
    private val transport: Transport = OkHttpTransport(),
) {
    /** Called when the backend no longer accepts this phone's login. */
    var onLoggedOut: () -> Unit = {}

    /** Only kept in memory, because it lasts just 15 minutes. */
    @Volatile
    private var accessToken: String? = null
    private val refreshing = Mutex()

    suspend fun hasLogin(): Boolean = tokens.load() != null

    // Login

    suspend fun logIn(googleIdToken: String) {
        val login = GoogleLoginRequest(idToken = googleIdToken, platform = "android")
        remember(decode(send("POST", "/auth/google", json(encode(login)), token = null).body))
    }

    /** The phone forgets the login even if the backend can't be reached. */
    suspend fun logOut() {
        try {
            run("POST", "/auth/logout")
        } catch (_: ApiError) {
        }
        forget()
    }

    suspend fun forget() {
        accessToken = null
        tokens.delete()
    }

    // Requests for a logged-in rider

    suspend inline fun <reified T> get(path: String): T = decode(request("GET", path))

    suspend inline fun <reified B, reified T> send(method: String, path: String, body: B): T =
        decode(request(method, path, encode(body)))

    /** For requests that have no reply. */
    suspend fun run(method: String, path: String) {
        request(method, path)
    }

    suspend fun request(method: String, path: String, body: String? = null): String =
        authorized(method, path, body?.let(::json)).body

    /** Something that isn't JSON, such as a photo. */
    suspend fun data(path: String): ByteArray = authorized("GET", path, null).bytes

    suspend fun upload(path: String, jpeg: ByteArray): String =
        authorized("POST", path, jpeg.toRequestBody(jpegType)).body

    /**
     * For the live connection. It can't renew the access token by itself, so ask the backend for
     * something else just before.
     */
    fun liveRequest(path: String): Request {
        val token = accessToken ?: throw ApiError.Unexpected
        return Request.Builder().url(baseUrl + path).header("Authorization", "Bearer $token").build()
    }

    private fun json(text: String) = text.toRequestBody(jsonType)

    private suspend fun authorized(method: String, path: String, body: RequestBody?): Reply {
        val token = accessToken ?: refresh(expired = null)
        return try {
            send(method, path, body, token)
        } catch (error: ApiError.Refused) {
            if (error != ApiError.NotLoggedIn) throw error
            send(method, path, body, refresh(expired = token))
        }
    }

    /** If several requests need a new token at once, the first one gets it for all of them. */
    private suspend fun refresh(expired: String?): String = refreshing.withLock {
        accessToken?.takeIf { it != expired }?.let { return it }
        // Leaving the screen must not stop this halfway, or the new token would be lost.
        withContext(NonCancellable) {
            val saved = tokens.load() ?: throw ApiError.NotLoggedIn
            try {
                val body = json(encode(RefreshRequest(saved)))
                val new = decode<Tokens>(send("POST", "/auth/refresh", body, token = null).body)
                remember(new)
                new.accessToken
            } catch (error: ApiError.Refused) {
                if (error == ApiError.NotLoggedIn) {
                    forget()
                    onLoggedOut()
                }
                throw error
            }
        }
    }

    private suspend fun remember(new: Tokens) {
        tokens.save(new.refreshToken)
        accessToken = new.accessToken
    }

    // Sending

    private suspend fun send(
        method: String, path: String, body: RequestBody?, token: String?,
    ): Reply {
        val request = Request.Builder().url(baseUrl + path).apply {
            // OkHttp wants a body for these methods, even an empty one.
            val needsBody = method in setOf("POST", "PUT", "PATCH")
            method(method, body ?: if (needsBody) noBody else null)
            if (token != null) header("Authorization", "Bearer $token")
        }.build()
        val reply = try {
            transport.send(request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            throw ApiError.Offline
        }
        if (reply.status in 200..299) return reply
        throw try {
            ApiError.Refused(json.decodeFromString<Refusal>(reply.body).error)
        } catch (_: SerializationException) {
            if (reply.status >= 500) ApiError.Unavailable else ApiError.Unexpected
        }
    }

    inline fun <reified T> encode(body: T): String = json.encodeToString(body)

    inline fun <reified T> decode(text: String): T = decode(serializer<T>(), text)

    fun <T> decode(type: KSerializer<T>, text: String): T = try {
        json.decodeFromString(type, text)
    } catch (_: IllegalArgumentException) {
        throw ApiError.Unexpected
    }

    companion object {
        /** The backend writes `photo_id` where Kotlin writes `photoId`. */
        @OptIn(ExperimentalSerializationApi::class)
        val json = Json {
            namingStrategy = JsonNamingStrategy.SnakeCase
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        private val jsonType = "application/json".toMediaType()
        private val jpegType = "image/jpeg".toMediaType()
        private val noBody = ByteArray(0).toRequestBody()
    }
}

/** The real connection. */
class OkHttpTransport : Transport {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()

    override suspend fun send(request: Request): Reply {
        val response = http.newCall(request).answer()
        return withContext(Dispatchers.IO) {
            response.use { Reply(it.code, it.body.bytes()) }
        }
    }

    /** Waits without holding a thread. Leaving the screen stops the request. */
    private suspend fun Call.answer(): Response = suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) =
                waiting.resume(response) { _, late, _ -> late.close() }
        })
    }
}
