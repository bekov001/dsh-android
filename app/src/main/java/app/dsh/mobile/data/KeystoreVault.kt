package app.dsh.mobile.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.dsh.mobile.data.wire.Credential
import app.dsh.mobile.data.wire.CredentialVault
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The credential, encrypted with an AES-GCM key that never leaves the Android
 * Keystore. The device id grants full control of the host, so it is not kept
 * in plain preferences.
 */
class KeystoreVault(context: Context) : CredentialVault {
    private val prefs = context.getSharedPreferences("dsh-credential", Context.MODE_PRIVATE)

    override fun load(): Credential? = runCatching {
        val stored = Base64.decode(prefs.getString(KEY, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, stored, 0, IV)) }
        Json.decodeFromString(Credential.serializer(), String(cipher.doFinal(stored, IV, stored.size - IV)))
    }.getOrNull()

    override fun save(credential: Credential?) {
        if (credential == null) {
            prefs.edit().remove(KEY).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(Json.encodeToString(Credential.serializer(), credential).toByteArray())
        prefs.edit().putString(KEY, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val KEY = "sealed"
        const val ALIAS = "dsh-credential"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
