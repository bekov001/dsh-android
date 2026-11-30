package app.dsh.mobile.data.wire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlin.coroutines.resumeWithException

internal val WireJson = Json { ignoreUnknownKeys = true }
private val JSON = "application/json".toMediaType()

internal suspend fun OkHttpClient.execute(request: Request): Response = suspendCancellableCoroutine { continuation: CancellableContinuation<Response> ->
    val call = newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = continuation.resume(response)
    })
}

@Serializable
internal class Envelope<T>(val result: Outcome<T>)

@Serializable
internal class Outcome<T>(val ok: Boolean, val value: T? = null, val error: WireError? = null)

@Serializable
internal class WireError(val code: String = "unknown", val message: String = "")

/**
 * Unary calls: `POST <base>[/remote]/api/<endpoint>` with a `client-request`
 * envelope whose `args` are keyed by the host method's parameter names.
 */
class Rpc(private val http: OkHttpClient, private val credential: () -> Credential) {
    /**
     * @param value how to read the `value` of a successful result. The body is
     *   decoded straight off the socket, so a serializer that names only the
     *   fields it needs skips the rest without building a tree: `session/list`
     *   answers with megabytes of per-session projections.
     * @returns the decoded value, or null when the method returns nothing.
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun <T> call(endpoint: String, args: JsonObject, value: DeserializationStrategy<T>): T? {
        val held = credential()
        val body = buildJsonObject {
            put("type", "client-request")
            put("rpcId", UUID.randomUUID().toString())
            put("method", endpoint)
            put("payload", buildJsonObject { put("args", args) })
        }
        val request = Request.Builder().url(held.api(endpoint)).post(body.toString().toRequestBody(JSON))
            .apply { held.headers.forEach { (name, value) -> header(name, value) } }.build()
        return http.execute(request).use { response ->
            withContext(Dispatchers.IO) {
                if (response.code == 401) throw UnpairedException()
                if (!response.isSuccessful && response.header("Content-Type")?.contains("json") != true) {
                    throw IOException("Host answered ${response.code}")
                }
                val stream = response.body?.byteStream() ?: throw IOException("Empty response")
                @Suppress("UNCHECKED_CAST")
                val serializer = Envelope.serializer(value as KSerializer<T>)
                val result = try {
                    WireJson.decodeFromStream(serializer, stream).result
                } catch (e: SerializationException) {
                    throw IOException("Malformed response from the host", e)
                }
                if (result.ok) return@withContext result.value
                val error = result.error ?: WireError()
                if (error.code == "unpaired") throw UnpairedException()
                throw RemoteException(error.code, error.message.ifEmpty { error.code })
            }
        }
    }

    /** A call whose result the caller does not read. */
    suspend fun call(endpoint: String, args: JsonObject) {
        call(endpoint, args, JsonElement.serializer())
    }
}
