package app.dsh.mobile.data.wire

import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The `/api/remote.mux` WebSocket: every stream the app follows is a logical
 * stream on one socket. The socket opens with the first stream and is dropped
 * when the last one closes. Logical streams do not survive it: when it fails,
 * every flow ends with an [IOException] and its collector reopens.
 *
 * The host validates frame keys exactly, so frames carry no extra fields.
 */
class Mux(private val http: OkHttpClient, private val credential: () -> Credential, private val onState: (open: Boolean) -> Unit = {}) {
    private val streams = ConcurrentHashMap<String, SendChannel<JsonObject>>()
    private val lock = Any()
    private var socket: WebSocket? = null

    /** Open one logical stream; the flow emits each `item` value and ends on `end`. */
    fun open(endpoint: String, args: JsonObject): Flow<JsonObject> = callbackFlow {
        val id = UUID.randomUUID().toString()
        streams[id] = channel
        val ws = synchronized(lock) { socket ?: connect().also { socket = it } }
        ws.send(buildJsonObject {
            put("type", "open")
            put("streamId", id)
            put("endpoint", endpoint)
            put("payload", buildJsonObject { put("args", args) })
        }.toString())
        awaitClose {
            if (streams.remove(id) != null) ws.send(buildJsonObject { put("type", "cancel"); put("streamId", id) }.toString())
            synchronized(lock) {
                if (streams.isEmpty() && socket === ws) {
                    socket = null
                    ws.close(1000, null)
                }
            }
        }
    }

    private fun connect(): WebSocket {
        val held = credential()
        val url = held.api("remote.mux").replaceFirst("http", "ws")
        val request = Request.Builder().url(url).apply { held.headers.forEach { (name, value) -> header(name, value) } }.build()
        return http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = onState(true)

            override fun onMessage(webSocket: WebSocket, text: String) {
                val frame = runCatching { WireJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
                val id = (frame["streamId"] as? JsonPrimitive)?.content ?: return
                val target = streams[id] ?: return
                when ((frame["type"] as? JsonPrimitive)?.content) {
                    "item" -> (frame["value"] as? JsonObject)?.let { target.trySend(it) }
                    "end" -> { streams.remove(id); target.close() }
                    "error" -> {
                        streams.remove(id)
                        val error = frame["error"] as? JsonObject
                        val code = (error?.get("code") as? JsonPrimitive)?.content ?: "unknown"
                        target.close(if (code == "unpaired") UnpairedException() else RemoteException(code, (error?.get("message") as? JsonPrimitive)?.content ?: code))
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = drop(webSocket, IOException("Connection closed"))

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                drop(webSocket, if (response?.code == 401 || response?.code == 403) UnpairedException() else IOException(t.message ?: "Connection lost", t))
        })
    }

    private fun drop(ws: WebSocket, cause: Exception) {
        // A socket retired by its last stream closing owns none of the current streams.
        val current = synchronized(lock) { (socket === ws).also { if (it) socket = null } }
        if (!current) return
        onState(false)
        val open = streams.values.toList()
        streams.clear()
        open.forEach { it.close(cause) }
    }
}
