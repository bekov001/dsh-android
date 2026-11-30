package app.dsh.mobile.data.wire

import kotlinx.serialization.Serializable

/**
 * What the app holds after connecting: the host origin and either a paired
 * device id (the normal phone path, served under `/remote`) or a loopback
 * browser-session cookie (a host reached directly, e.g. over `adb reverse`).
 */
@Serializable
data class Credential(val base: String, val device: String? = null, val cookie: String? = null) {
    private val prefix get() = if (device != null) "/remote" else ""

    fun api(endpoint: String) = url("/api/$endpoint")

    /** Any host route, e.g. a plugin's `/dsh-voice/status`; a paired phone reaches it through `/remote`. */
    fun url(path: String) = "$base$prefix$path"

    val headers: Map<String, String>
        get() = when {
            device != null -> mapOf("x-dsh-remote-device" to device)
            cookie != null -> mapOf("Cookie" to cookie)
            else -> emptyMap()
        }
}

/** Where the credential is kept between launches. */
interface CredentialVault {
    fun load(): Credential?
    fun save(credential: Credential?)
}

/** A failure the host reported in an RPC or stream envelope. */
class RemoteException(val code: String, message: String) : Exception(message)

/** The host no longer accepts this credential; the user must connect again. */
class UnpairedException : Exception("This phone is no longer paired. Connect again from Remote access.")
