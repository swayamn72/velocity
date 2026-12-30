package com.swayamn72.velocity.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.key
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps the refresh token, so the rider stays logged in. */
interface TokenStore {
    suspend fun load(): String?
    suspend fun save(token: String)
    suspend fun delete()
}

/** The token is locked with a key that never leaves the phone's security hardware. */
class KeystoreTokenStore(private val context: Context) : TokenStore {
    private val file by lazy { context.getSharedPreferences("login", Context.MODE_PRIVATE) }

    override suspend fun load(): String? = withContext(Dispatchers.IO) {
        val saved = file.getString(NAME, null) ?: return@withContext null
        try {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(METHOD)
            val start = GCMParameterSpec(128, bytes, 0, IV_BYTES)
            cipher.init(Cipher.DECRYPT_MODE, key(), start)
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (_: GeneralSecurityException) {
            // The key is gone, for example after a repair. The rider has to log in again.
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override suspend fun save(token: String) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(METHOD)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(token.encodeToByteArray())
        file.edit(commit = true) { putString(NAME, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    override suspend fun delete() = withContext(Dispatchers.IO) {
        file.edit(commit = true) { remove(NAME) }
    }

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keys.getKey(NAME, null) as? SecretKey)?.let { return it }
        val uses = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val rules = KeyGenParameterSpec.Builder(NAME, uses)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply { init(rules) }
            .generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val METHOD = "AES/GCM/NoPadding"
        const val NAME = "refresh_token"
        const val IV_BYTES = 12
    }
}
