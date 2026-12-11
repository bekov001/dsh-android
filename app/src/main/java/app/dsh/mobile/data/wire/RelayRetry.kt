package app.dsh.mobile.data.wire

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Sends a request again when the dsh-market relay answers with a failure it
 * marks retryable (`x-relay-retryable: 1`).
 *
 * The relay gives that answer when its bridge to the computer could not carry
 * one stream: the computer's connector failed to reach DSH (`instance-offline`,
 * 503), its socket dropped (`connector-closed`, 502) or the stream stalled
 * (504). The same request usually goes through a moment later. Only requests
 * that are safe to send twice are repeated: GETs, and requests marked with
 * [repeatable]. A prompt is never repeated, since the computer may have taken
 * it before the stream failed. Rate limiting (429) is retryable for the relay
 * but means waiting, so it is handed back at once.
 */
class RelayRetry(private val delaysMs: List<Long> = listOf(500, 1_500, 3_000)) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var response = chain.proceed(request)
        if (!request.safeToRepeat()) return response
        for (delay in delaysMs) {
            if (!response.relayRetryable()) break
            response.close()
            try {
                Thread.sleep(delay)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Canceled", e)
            }
            if (chain.call().isCanceled()) throw IOException("Canceled")
            response = chain.proceed(request)
        }
        return response
    }

    private fun Request.safeToRepeat() = method == "GET" || tag(Repeatable::class.java) != null

    private fun Response.relayRetryable() = code in 502..504 && header(RETRYABLE_HEADER) == "1"

    private object Repeatable

    companion object {
        const val RETRYABLE_HEADER = "x-relay-retryable"

        /** Mark a request whose second copy does no harm, such as a transcription. */
        fun Request.Builder.repeatable(): Request.Builder = tag(Repeatable::class.java, Repeatable)

        /** The relay's own failure codes, which its JSON answer carries at the top level. */
        val RELAY_CODES = setOf("instance-offline", "connector-closed", "connector-replaced", "stream-stalled")
    }
}
