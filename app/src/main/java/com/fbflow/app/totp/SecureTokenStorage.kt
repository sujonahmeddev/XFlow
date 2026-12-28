package com.fbflow.app.totp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.totpDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "xflow_totp_preferences")

interface TokenCipher {
  fun encrypt(plaintext: String): String

  fun decrypt(encoded: String): String?
}

class AndroidKeystoreTokenCipher(
  private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : TokenCipher {

  override fun encrypt(plaintext: String): String {
    if (plaintext.isEmpty()) return ""
    val key =
      getOrCreateSecretKey()
        ?: throw IllegalStateException(
          "Android Keystore encryption unavailable; refusing to store TOTP secret unencrypted"
        )
    return try {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, key)
      val iv = cipher.iv
      val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
      val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
      val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
      "$PREFIX_GCM$ivB64:$ctB64"
    } catch (e: Exception) {
      throw IllegalStateException("Failed to encrypt TOTP secret with Android Keystore", e)
    }
  }

  override fun decrypt(encoded: String): String? {
    if (encoded.isEmpty()) return ""
    if (encoded.startsWith(PREFIX_FALLBACK)) {
      return decodePlainFallback(encoded)
    }
    if (!encoded.startsWith(PREFIX_GCM)) return null
    val payload = encoded.removePrefix(PREFIX_GCM)
    val parts = payload.split(":")
    if (parts.size != 2) return null

    return try {
      val key = getOrCreateSecretKey() ?: return null
      val iv = Base64.decode(parts[0], Base64.NO_WRAP)
      val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
      val plaintextBytes = cipher.doFinal(ciphertext)
      String(plaintextBytes, StandardCharsets.UTF_8)
    } catch (_: Exception) {
      null
    }
  }

  private fun getOrCreateSecretKey(): SecretKey? {
    return try {
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val existing = keyStore.getKey(keyAlias, null) as? SecretKey
      if (existing != null) return existing

      val keyGenerator =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec =
        KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
          )
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setKeySize(256)
          .build()
      keyGenerator.init(spec)
      keyGenerator.generateKey()
    } catch (_: Exception) {
      null
    }
  }

  private fun encodePlainFallback(plaintext: String): String {
    val encoded = Base64.encodeToString(plaintext.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
    return "$PREFIX_FALLBACK$encoded"
  }

  private fun decodePlainFallback(encoded: String): String? {
    return try {
      val b64 = encoded.removePrefix(PREFIX_FALLBACK)
      String(Base64.decode(b64, Base64.NO_WRAP), StandardCharsets.UTF_8)
    } catch (_: Exception) {
      null
    }
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_KEY_ALIAS = "xflow_totp_aes_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val PREFIX_GCM = "v1:gcm:"
    private const val PREFIX_FALLBACK = "v1:b64:"
  }
}

class SecureTokenStorage(
  private val dataStore: DataStore<Preferences>,
  private val cipher: TokenCipher = AndroidKeystoreTokenCipher(),
) {

  val tokenFlow: Flow<String> =
    dataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { preferences ->
        val stored = preferences[KEY_ENCRYPTED_TOTP_TOKEN].orEmpty()
        if (stored.isEmpty()) "" else cipher.decrypt(stored).orEmpty()
      }

  suspend fun saveToken(rawToken: String) {
    val clean = rawToken.trim()
    dataStore.edit { preferences ->
      if (clean.isEmpty()) {
        preferences.remove(KEY_ENCRYPTED_TOTP_TOKEN)
      } else {
        preferences[KEY_ENCRYPTED_TOTP_TOKEN] = cipher.encrypt(clean)
      }
    }
  }

  suspend fun clearToken() {
    dataStore.edit { preferences -> preferences.remove(KEY_ENCRYPTED_TOTP_TOKEN) }
  }

  companion object {
    private val KEY_ENCRYPTED_TOTP_TOKEN = stringPreferencesKey("encrypted_totp_token")

    fun create(context: Context): SecureTokenStorage =
      SecureTokenStorage(context.applicationContext.totpDataStore)
  }
}
