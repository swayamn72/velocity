package com.swayamn72.velocity.live

import androidx.compose.material3.Text
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.Channel
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

sealed interface SocketMessage {
    data class Text(val text: String) : SocketMessage

    /** From the walkie-talkie. */
    class Sound(val data: ByteArray) : SocketMessage
}

/** An open connection to the backend. The tests use a pretend one. */
interface LiveSocket {
    /** A message that gets lost doesn't matter, because the connection then ends too. */
    fun send(message: SocketMessage)

    /** Waits for the next message. Fails when the connection is lost. */
    suspend fun receive(): SocketMessage

    fun close()
}

/** The real one. Its messages arrive on other threads, and wait here until they are read. */
class PhoneSocket(request: Request) : LiveSocket {
    private val arrived = Channel<SocketMessage>(Channel.UNLIMITED)
    private val socket = http.newWebSocket(
        request,
        object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                arrived.trySend(SocketMessage.Text(text))
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                arrived.trySend(SocketMessage.Sound(bytes.toByteArray()))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(NORMAL, null)
                arrived.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                arrived.close(t)
            }
        },
    )

    override fun send(message: SocketMessage) {
        when (message) {
            is SocketMessage.Text -> socket.send(message.text)
            is SocketMessage.Sound -> socket.send(message.data.toByteString())
        }
    }

    override suspend fun receive(): SocketMessage = arrived.receive()

    override fun close() {
        socket.close(NORMAL, null)
        arrived.close()
    }

    private companion object {
        const val NORMAL = 1000

        /** Asks the backend for an answer now and then. Without it, a phone that loses signal
         * might not notice for minutes. */
        val http = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()
    }
}
