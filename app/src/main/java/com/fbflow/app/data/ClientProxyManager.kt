package com.fbflow.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.proxyDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "fbflow_proxy_config")

data class ClientProxyConfig(
  val enabled: Boolean = false,
  val host: String = "",
  val port: Int = 0,
  val username: String = "",
  val password: String = "",
) {
  val isUsable: Boolean
    get() = enabled && host.isNotBlank() && port in 1..65535

  /**
   * Builds a per-client sticky proxy username using the standard rotating GB proxy convention:
   * `{baseUser}-country-{iso}-session-{sanitizedClientKey}` (when [phoneNumber] resolves to a
   * country ISO via [InternationalPhoneNormalizer]).
   */
  fun usernameForClient(clientKey: String, phoneNumber: String? = null): String {
    if (username.isBlank()) return username
    val parts = mutableListOf(username)
    val countryIso =
      phoneNumber
        ?.takeIf { it.isNotBlank() }
        ?.let { InternationalPhoneNormalizer.parse(it).countryIso.lowercase() }
        ?.takeIf { it.length == 2 }
    if (countryIso != null) {
      parts.add("country-$countryIso")
    }
    val cleanKey = clientKey.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(24)
    if (cleanKey.isNotBlank()) {
      parts.add("session-$cleanKey")
    }
    return parts.joinToString("-")
  }

  /**
   * Returns a formatted HTTP proxy URL (`http://user:pass@host:port`) isolated for [clientKey]
   * and auto-targeted to [phoneNumber]'s country ISO, or `null` when proxy is disabled.
   */
  fun proxyUrlForClient(clientKey: String, phoneNumber: String? = null): String? {
    if (!isUsable) return null
    val resolvedUser = usernameForClient(clientKey, phoneNumber)
    val auth =
      when {
        resolvedUser.isNotBlank() && password.isNotBlank() -> "$resolvedUser:$password@"
        resolvedUser.isNotBlank() -> "$resolvedUser@"
        else -> ""
      }
    return "http://$auth$host:$port"
  }

  companion object {
    /**
     * Parses common proxy strings:
     * - `host:port:username:password`
     * - `host:port`
     * - `http://username:password@host:port`
     */
    fun parse(raw: String, enabled: Boolean = true): ClientProxyConfig? {
      val trimmed = raw.trim().removePrefix("http://").removePrefix("https://")
      if (trimmed.isEmpty()) return null

      if ('@' in trimmed) {
        val (creds, hostPort) = trimmed.split('@', limit = 2)
        val hp = hostPort.split(':', limit = 2)
        val port = hp.getOrNull(1)?.toIntOrNull() ?: return null
        val cp = creds.split(':', limit = 2)
        return ClientProxyConfig(
          enabled = enabled,
          host = hp[0].trim(),
          port = port,
          username = cp.getOrNull(0)?.trim().orEmpty(),
          password = cp.getOrNull(1)?.trim().orEmpty(),
        )
      }

      val parts = trimmed.split(':')
      if (parts.size < 2) return null
      val port = parts[1].toIntOrNull() ?: return null
      return ClientProxyConfig(
        enabled = enabled,
        host = parts[0].trim(),
        port = port,
        username = parts.getOrNull(2)?.trim().orEmpty(),
        password = parts.getOrNull(3)?.trim().orEmpty(),
      )
    }
  }
}

/**
 * Stores the user's GB/rotating proxy configuration in DataStore with the password encrypted
 * via Android Keystore [SecretBox].
 */
class ClientProxyStore(
  private val dataStore: DataStore<Preferences>,
  private val secretBox: SecretBox = SecretBox(),
) {
  constructor(context: Context) : this(context.applicationContext.proxyDataStore)

  val configFlow: Flow<ClientProxyConfig> =
    dataStore.data.map { prefs ->
      val encryptedPassword = prefs[KEY_PASSWORD_BLOB].orEmpty()
      val password = if (encryptedPassword.isNotBlank()) secretBox.decrypt(encryptedPassword).orEmpty() else ""
      ClientProxyConfig(
        enabled = prefs[KEY_ENABLED] ?: false,
        host = prefs[KEY_HOST].orEmpty(),
        port = prefs[KEY_PORT]?.toIntOrNull() ?: 0,
        username = prefs[KEY_USERNAME].orEmpty(),
        password = password,
      )
    }

  suspend fun saveConfig(config: ClientProxyConfig) {
    val encryptedPassword =
      if (config.password.isNotBlank()) secretBox.encrypt(config.password) else ""
    dataStore.edit { prefs ->
      prefs[KEY_ENABLED] = config.enabled
      prefs[KEY_HOST] = config.host.trim()
      prefs[KEY_PORT] = config.port.toString()
      prefs[KEY_USERNAME] = config.username.trim()
      if (encryptedPassword.isNotBlank()) {
        prefs[KEY_PASSWORD_BLOB] = encryptedPassword
      } else {
        prefs.remove(KEY_PASSWORD_BLOB)
      }
    }
  }

  suspend fun loadConfig(): ClientProxyConfig = configFlow.first()

  suspend fun clear() {
    dataStore.edit { it.clear() }
  }

  companion object {
    private val KEY_ENABLED = booleanPreferencesKey("proxy_enabled")
    private val KEY_HOST = stringPreferencesKey("proxy_host")
    private val KEY_PORT = stringPreferencesKey("proxy_port")
    private val KEY_USERNAME = stringPreferencesKey("proxy_username")
    private val KEY_PASSWORD_BLOB = stringPreferencesKey("proxy_password_blob")
  }
}
