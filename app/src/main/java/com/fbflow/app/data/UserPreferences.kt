package com.fbflow.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.xflowDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "xflow_preferences")

sealed interface UsernameValidationResult {
  data class Valid(val normalizedUsername: String) : UsernameValidationResult

  data object Empty : UsernameValidationResult

  data object Invalid : UsernameValidationResult
}

object UsernameNormalizer {
  private val validHandleRegex = Regex("^[A-Za-z0-9_.]{1,50}$")

  fun normalize(raw: String): String {
    var cleaned = raw.trim()
    while (cleaned.startsWith("@")) {
      cleaned = cleaned.removePrefix("@").trimStart()
    }
    return cleaned.trim()
  }

  fun validate(raw: String): UsernameValidationResult {
    val normalized = normalize(raw)
    if (normalized.isEmpty()) return UsernameValidationResult.Empty
    if (!validHandleRegex.matches(normalized)) return UsernameValidationResult.Invalid
    return UsernameValidationResult.Valid(normalized)
  }

  fun toDisplayHandle(username: String): String {
    val normalized = normalize(username)
    return if (normalized.isEmpty()) "" else "@$normalized"
  }

  fun toProfileUrl(username: String): String? {
    val result = validate(username)
    return if (result is UsernameValidationResult.Valid) {
      "https://www.facebook.com/${result.normalizedUsername}"
    } else {
      null
    }
  }
}

class UserPreferences(private val dataStore: DataStore<Preferences>) {

  val usernameFlow: Flow<String> =
    dataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { preferences ->
        val stored = preferences[KEY_X_USERNAME].orEmpty()
        UsernameNormalizer.normalize(stored)
      }

  val lastSessionFlow: Flow<Pair<String, String>> =
    dataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { preferences ->
        val url = preferences[KEY_LAST_VISITED_URL].orEmpty()
        val tab = preferences[KEY_LAST_TAB].orEmpty()
        url to tab
      }

  suspend fun saveUsername(rawUsername: String): UsernameValidationResult {
    val validation = UsernameNormalizer.validate(rawUsername)
    if (validation is UsernameValidationResult.Valid) {
      dataStore.edit { preferences -> preferences[KEY_X_USERNAME] = validation.normalizedUsername }
    }
    return validation
  }

  suspend fun clearUsername() {
    dataStore.edit { preferences -> preferences.remove(KEY_X_USERNAME) }
  }

  suspend fun saveLastSession(url: String, tabName: String) {
    val trimmedUrl = url.trim()
    if (trimmedUrl.isEmpty()) return
    dataStore.edit { preferences ->
      preferences[KEY_LAST_VISITED_URL] = trimmedUrl
      preferences[KEY_LAST_TAB] = tabName
    }
  }

  companion object {
    private val KEY_X_USERNAME = stringPreferencesKey("x_username")
    private val KEY_LAST_VISITED_URL = stringPreferencesKey("last_visited_url")
    private val KEY_LAST_TAB = stringPreferencesKey("last_tab")

    fun create(context: Context): UserPreferences = UserPreferences(context.applicationContext.xflowDataStore)
  }
}
