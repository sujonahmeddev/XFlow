package com.fbflow.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class DefaultPasswordStatus(
  val isConfigured: Boolean = false,
  val length: Int = 0,
  val updatedAtMillis: Long = 0L,
)

data class EncryptedPayload(
  val iv: ByteArray,
  val ciphertext: ByteArray,
)

interface SecretCipherProvider {
  fun encrypt(plaintext: ByteArray): EncryptedPayload

  fun decrypt(payload: EncryptedPayload): ByteArray
}

class AndroidKeystoreCipherProvider(
  private val keyAlias: String = KEY_ALIAS,
) : SecretCipherProvider {

  private fun getOrCreateKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(keyAlias, null) as? SecretKey
    if (existing != null) {
      return existing
    }
    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec =
      KeyGenParameterSpec.Builder(
          keyAlias,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  override fun encrypt(plaintext: ByteArray): EncryptedPayload {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
    val iv = cipher.iv
    val ciphertext = cipher.doFinal(plaintext)
    return EncryptedPayload(iv = iv, ciphertext = ciphertext)
  }

  override fun decrypt(payload: EncryptedPayload): ByteArray {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    val spec = GCMParameterSpec(GCM_TAG_BITS, payload.iv)
    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
    return cipher.doFinal(payload.ciphertext)
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "xflow_default_account_password_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }
}

sealed interface PasswordSaveResult {
  data class Saved(val status: DefaultPasswordStatus) : PasswordSaveResult

  data object Empty : PasswordSaveResult

  data object TooShort : PasswordSaveResult

  data class Failed(val reason: String) : PasswordSaveResult
}

/**
 * Stores the global Account Automation Default Password encrypted via Android Keystore (AES-256-GCM).
 * Completely independent of Client Account Manager records and WebView sessions.
 * Uses process-local + cross-process file locks so all multi-process client slots stay in sync.
 * Never logs or persists plaintext passwords.
 */
class DefaultPasswordStore(
  private val storageFile: File,
  private val cipherProvider: SecretCipherProvider = AndroidKeystoreCipherProvider(),
) {
  private val lockFile = File(storageFile.parentFile ?: File("."), "${storageFile.name}.lock")
  private val _status = MutableStateFlow(readStatusSafely())
  val status: StateFlow<DefaultPasswordStatus> = _status.asStateFlow()

  fun refreshStatus(): DefaultPasswordStatus {
    val fresh = readStatusSafely()
    _status.value = fresh
    return fresh
  }

  suspend fun savePassword(rawPassword: String): PasswordSaveResult =
    withContext(Dispatchers.IO) {
      if (rawPassword.isEmpty()) {
        return@withContext PasswordSaveResult.Empty
      }
      if (rawPassword.length < MIN_PASSWORD_LENGTH) {
        return@withContext PasswordSaveResult.TooShort
      }
      val bytes = rawPassword.toByteArray(Charsets.UTF_8)
      try {
        val encrypted = cipherProvider.encrypt(bytes)
        val now = System.currentTimeMillis()
        val payloadJson =
          JSONObject().apply {
            put("v", STORAGE_VERSION)
            put("iv", Base64.encodeToString(encrypted.iv, Base64.NO_WRAP))
            put("ct", Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP))
            put("len", rawPassword.length)
            put("updatedAt", now)
          }
        withLock {
          writeAtomically(payloadJson.toString())
        }
        val nextStatus = DefaultPasswordStatus(isConfigured = true, length = rawPassword.length, updatedAtMillis = now)
        _status.value = nextStatus
        PasswordSaveResult.Saved(nextStatus)
      } catch (_: Exception) {
        PasswordSaveResult.Failed("Unable to encrypt password securely on this device.")
      } finally {
        bytes.fill(0)
      }
    }

  suspend fun loadPassword(): String? =
    withContext(Dispatchers.IO) {
      loadPasswordBlocking()
    }

  fun loadPasswordBlocking(): String? {
    val json = withLock { readJsonUnlocked() } ?: return null
    val ivEncoded = json.optString("iv")
    val ctEncoded = json.optString("ct")
    if (ivEncoded.isBlank() || ctEncoded.isBlank()) return null
    return try {
      val iv = Base64.decode(ivEncoded, Base64.NO_WRAP)
      val ciphertext = Base64.decode(ctEncoded, Base64.NO_WRAP)
      val decrypted = cipherProvider.decrypt(EncryptedPayload(iv = iv, ciphertext = ciphertext))
      try {
        String(decrypted, Charsets.UTF_8).takeIf { it.isNotEmpty() }
      } finally {
        decrypted.fill(0)
      }
    } catch (_: Exception) {
      null
    }
  }

  suspend fun clearPassword(): DefaultPasswordStatus =
    withContext(Dispatchers.IO) {
      withLock {
        if (storageFile.exists()) {
          storageFile.delete()
        }
      }
      val emptyStatus = DefaultPasswordStatus(isConfigured = false, length = 0, updatedAtMillis = 0L)
      _status.value = emptyStatus
      emptyStatus
    }

  private fun readStatusSafely(): DefaultPasswordStatus {
    return try {
      val json = withLock { readJsonUnlocked() } ?: return DefaultPasswordStatus()
      val hasPayload = json.optString("iv").isNotBlank() && json.optString("ct").isNotBlank()
      if (!hasPayload) {
        DefaultPasswordStatus()
      } else {
        DefaultPasswordStatus(
          isConfigured = true,
          length = json.optInt("len", 0),
          updatedAtMillis = json.optLong("updatedAt", 0L),
        )
      }
    } catch (_: Exception) {
      DefaultPasswordStatus()
    }
  }

  private fun readJsonUnlocked(): JSONObject? {
    if (!storageFile.exists() || storageFile.length() == 0L) return null
    return try {
      JSONObject(storageFile.readText(Charsets.UTF_8))
    } catch (_: Exception) {
      null
    }
  }

  private fun writeAtomically(content: String) {
    val parent = storageFile.parentFile
    if (parent != null && !parent.exists()) {
      parent.mkdirs()
    }
    val tempFile = File(parent, "${storageFile.name}.tmp")
    tempFile.writeText(content, Charsets.UTF_8)
    if (!tempFile.renameTo(storageFile)) {
      storageFile.writeText(content, Charsets.UTF_8)
      tempFile.delete()
    }
  }

  private inline fun <T> withLock(block: () -> T): T {
    val parent = lockFile.parentFile
    if (parent != null && !parent.exists()) {
      parent.mkdirs()
    }
    val jvmLock = inProcessLocks.getOrPut(lockFile.absolutePath) { ReentrantLock() }
    return jvmLock.withLock {
      RandomAccessFile(lockFile, "rw").use { raf ->
        raf.channel.lock().use {
          block()
        }
      }
    }
  }

  companion object {
    const val MIN_PASSWORD_LENGTH = 8
    private const val STORAGE_VERSION = 1
    private val inProcessLocks = ConcurrentHashMap<String, ReentrantLock>()

    fun create(context: Context): DefaultPasswordStore {
      val appCtx = context.applicationContext
      val file = File(appCtx.filesDir, "xflow_default_password.enc")
      return DefaultPasswordStore(storageFile = file)
    }
  }
}
