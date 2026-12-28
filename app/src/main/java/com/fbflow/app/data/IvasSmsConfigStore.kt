package com.fbflow.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fbflow.app.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.ivasConfigDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "xflow_ivas_sms_config")

data class BulkRunnerConfig(
  val maxParallelWorkers: Int = 1,
  val minDelaySeconds: Int = 8,
  val maxDelaySeconds: Int = 20,
  val smsTimeoutSeconds: Int = 90,
  val maxAttempts: Int = 3,
  val autoFetchIvasOtp: Boolean = true,
) {
  fun sanitized(): BulkRunnerConfig {
    val safeMin = minDelaySeconds.coerceIn(0, 120)
    val safeMax = maxDelaySeconds.coerceIn(safeMin, 300)
    return copy(
      maxParallelWorkers = maxParallelWorkers.coerceIn(1, 4),
      minDelaySeconds = safeMin,
      maxDelaySeconds = safeMax,
      smsTimeoutSeconds = smsTimeoutSeconds.coerceIn(30, 300),
      maxAttempts = maxAttempts.coerceIn(1, 5),
    )
  }
}

data class IvasApiStatus(
  val isConfigured: Boolean = false,
  val maskedKeyPreview: String = "",
  val rateLimitLimit: Int? = null,
  val rateLimitRemaining: Int? = null,
  val lastError: String? = null,
  val lastSyncedAtMillis: Long = 0L,
)

/**
 * Encrypts the user's iVAS SMS API key at rest via Android Keystore [SecretBox].
 * Also persists runner tuning (concurrency, jitter, timeout, max attempts) and
 * seen SMS message fingerprints (3-day TTL) so OTP codes are never reused across restarts.
 */
class IvasSmsConfigStore(
  private val dataStore: DataStore<Preferences>,
  private val secretBox: SecretBox = SecretBox(),
) {
  constructor(context: Context) : this(context.applicationContext.ivasConfigDataStore)

  val configFlow: Flow<BulkRunnerConfig> =
    dataStore.data.map { prefs ->
      BulkRunnerConfig(
        maxParallelWorkers = prefs[KEY_WORKERS] ?: 1,
        minDelaySeconds = prefs[KEY_MIN_DELAY] ?: 8,
        maxDelaySeconds = prefs[KEY_MAX_DELAY] ?: 20,
        smsTimeoutSeconds = prefs[KEY_SMS_TIMEOUT] ?: 90,
        maxAttempts = prefs[KEY_MAX_ATTEMPTS] ?: 3,
        autoFetchIvasOtp = (prefs[KEY_AUTO_FETCH] ?: 1) == 1,
      ).sanitized()
    }

  val apiKeyConfiguredFlow: Flow<Boolean> =
    dataStore.data.map { prefs ->
      !prefs[KEY_API_KEY_BLOB].isNullOrBlank() || BuildConfig.IVAS_API_KEY.isNotBlank()
    }

  suspend fun saveApiKey(rawKey: String): Boolean {
    val trimmed = rawKey.trim()
    if (trimmed.isEmpty()) {
      clearApiKey()
      return true
    }
    val encrypted = secretBox.encrypt(trimmed)
    if (encrypted.isBlank()) return false
    dataStore.edit { prefs ->
      prefs[KEY_API_KEY_BLOB] = encrypted
      prefs[KEY_API_KEY_MASKED] = maskKey(trimmed)
    }
    return true
  }

  suspend fun loadApiKey(): String? {
    val blob = dataStore.data.first()[KEY_API_KEY_BLOB].orEmpty()
    if (blob.isNotBlank()) return secretBox.decrypt(blob)
    return BuildConfig.IVAS_API_KEY.takeIf { it.isNotBlank() }
  }

  suspend fun getMaskedPreview(): String {
    val saved = dataStore.data.first()[KEY_API_KEY_MASKED].orEmpty()
    if (saved.isNotBlank()) return saved
    return BuildConfig.IVAS_API_KEY.takeIf { it.isNotBlank() }?.let(::maskKey).orEmpty()
  }

  suspend fun clearApiKey() {
    dataStore.edit { prefs ->
      prefs.remove(KEY_API_KEY_BLOB)
      prefs.remove(KEY_API_KEY_MASKED)
    }
  }

  suspend fun saveRunnerConfig(config: BulkRunnerConfig) {
    val safe = config.sanitized()
    dataStore.edit { prefs ->
      prefs[KEY_WORKERS] = safe.maxParallelWorkers
      prefs[KEY_MIN_DELAY] = safe.minDelaySeconds
      prefs[KEY_MAX_DELAY] = safe.maxDelaySeconds
      prefs[KEY_SMS_TIMEOUT] = safe.smsTimeoutSeconds
      prefs[KEY_MAX_ATTEMPTS] = safe.maxAttempts
      prefs[KEY_AUTO_FETCH] = if (safe.autoFetchIvasOtp) 1 else 0
    }
  }

  suspend fun loadRunnerConfig(): BulkRunnerConfig = configFlow.first()

  suspend fun loadSeenFingerprints(): MutableMap<String, Long> {
    val raw = dataStore.data.first()[KEY_SEEN_FINGERPRINTS].orEmpty()
    val result = mutableMapOf<String, Long>()
    if (raw.isBlank()) return result
    val cutoff = System.currentTimeMillis() - SEEN_TTL_MS
    try {
      val json = JSONObject(raw)
      val keys = json.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        val ts = json.optLong(k, 0L)
        if (ts >= cutoff) {
          result[k] = ts
        }
      }
    } catch (_: Exception) {
      // Ignore corrupt cache and start fresh
    }
    return result
  }

  suspend fun saveSeenFingerprints(map: Map<String, Long>) {
    val cutoff = System.currentTimeMillis() - SEEN_TTL_MS
    val pruned = JSONObject()
    map.entries
      .filter { it.value >= cutoff }
      .sortedByDescending { it.value }
      .take(MAX_SEEN_ENTRIES)
      .forEach { (k, v) -> pruned.put(k, v) }
    dataStore.edit { prefs ->
      prefs[KEY_SEEN_FINGERPRINTS] = pruned.toString()
    }
  }

  suspend fun clearSeenFingerprints() {
    dataStore.edit { prefs ->
      prefs.remove(KEY_SEEN_FINGERPRINTS)
    }
  }

  private fun maskKey(key: String): String {
    if (key.length <= 12) return "••••" + key.takeLast(4)
    return key.take(8) + "••••" + key.takeLast(4)
  }

  companion object {
    private val KEY_API_KEY_BLOB = stringPreferencesKey("ivas_api_key_enc_blob")
    private val KEY_API_KEY_MASKED = stringPreferencesKey("ivas_api_key_masked")
    private val KEY_WORKERS = intPreferencesKey("bulk_max_parallel_workers")
    private val KEY_MIN_DELAY = intPreferencesKey("bulk_min_delay_sec")
    private val KEY_MAX_DELAY = intPreferencesKey("bulk_max_delay_sec")
    private val KEY_SMS_TIMEOUT = intPreferencesKey("bulk_sms_timeout_sec")
    private val KEY_MAX_ATTEMPTS = intPreferencesKey("bulk_max_attempts")
    private val KEY_AUTO_FETCH = intPreferencesKey("bulk_auto_fetch_ivas_otp")
    private val KEY_SEEN_FINGERPRINTS = stringPreferencesKey("ivas_seen_otp_fps_json")
    private const val SEEN_TTL_MS = 3L * 24L * 60L * 60L * 1000L
    private const val MAX_SEEN_ENTRIES = 1_000
  }
}
