package app.dsh.mobile

import app.dsh.mobile.data.wire.RelayRetry
import app.dsh.mobile.data.wire.RelayRetry.Companion.repeatable
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test

class RelayRetryTest {
    /** Stands in for the relay: answers each request with the next scripted status, marked retryable when asked. */
    private class Relay(private val script: List<Pair<Int, Boolean>>) : Interceptor {
        val bodies = CopyOnWriteArrayList<String>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            bodies += Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val (status, retryable) = script.getOrElse(bodies.size - 1) { 200 to false }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("")
                .apply { if (retryable) header(RelayRetry.RETRYABLE_HEADER, "1") }
                .body("""{"ok":${status == 200},"code":"instance-offline"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private val url = "http://relay.invalid/remote/dsh-voice/transcribe"

    private fun send(request: Request, vararg script: Pair<Int, Boolean>): Pair<Int, List<String>> {
        val relay = Relay(script.toList())
        val http = OkHttpClient.Builder().addInterceptor(RelayRetry(listOf(1, 1, 1))).addInterceptor(relay).build()
        return http.newCall(request).execute().use { it.code } to relay.bodies
    }

    private fun post(repeatable: Boolean) = Request.Builder().url(url)
        .post("""{"dataBase64":"AAAA"}""".toRequestBody("application/json".toMediaType()))
        .apply { if (repeatable) repeatable() }.build()

    @Test
    fun `a repeatable request rides out a dropped relay stream with the same body`() {
        val (status, bodies) = send(post(repeatable = true), 503 to true, 502 to true)
        assertEquals(200, status)
        assertEquals(List(3) { """{"dataBase64":"AAAA"}""" }, bodies)
    }

    @Test
    fun `gets are repeated without a mark`() {
        val (status, bodies) = send(Request.Builder().url(url).build(), 503 to true)
        assertEquals(200, status)
        assertEquals(2, bodies.size)
    }

    @Test
    fun `a prompt is never sent twice`() {
        assertEquals(503 to 1, send(post(repeatable = false), 503 to true).let { it.first to it.second.size })
    }

    @Test
    fun `failures the relay does not mark, and rate limits, are handed back at once`() {
        assertEquals(503 to 1, send(post(repeatable = true), 503 to false).let { it.first to it.second.size })
        assertEquals(429 to 1, send(post(repeatable = true), 429 to true).let { it.first to it.second.size })
    }

    @Test
    fun `retries stop after the last delay`() {
        val (status, bodies) = send(post(repeatable = true), 503 to true, 503 to true, 503 to true, 503 to true)
        assertEquals(503, status)
        assertEquals(4, bodies.size)
    }
}
