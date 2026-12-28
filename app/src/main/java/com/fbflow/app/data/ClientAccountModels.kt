package com.fbflow.app.data

import androidx.compose.ui.graphics.vector.ImageVector

data class ClientAccount(
  val id: String,
  val clientName: String,
  val username: String,
  val email: String = "",
  val notes: String = "",
  val processSlot: Int,
  val webviewDataSuffix: String,
  val isConnected: Boolean = false,
  val lastVisitedUrl: String = "https://m.facebook.com",
  val createdAtMillis: Long = System.currentTimeMillis(),
  val updatedAtMillis: Long = System.currentTimeMillis(),
) {
  val displayHandle: String
    get() = UsernameNormalizer.toDisplayHandle(username)

  val initials: String
    get() {
      val parts = clientName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
      return when {
        parts.size >= 2 ->
          "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
        parts.size == 1 -> parts[0].take(2).uppercase()
        username.isNotBlank() -> username.take(2).uppercase()
        else -> "FB"
      }
    }
}

data class AppPreferencesState(
  val jsEnabled: Boolean = true,
  val blockExternalRedirects: Boolean = false,
  val safeBrowsingEnabled: Boolean = true,
  val domStorageEnabled: Boolean = true,
  val wideViewportEnabled: Boolean = true,
  val restoreLastPageEnabled: Boolean = true,
  val mediaAutoplayAllowed: Boolean = true,
  val doubleTapHomeReloadEnabled: Boolean = true,
)

data class ClientStoreState(
  val clients: List<ClientAccount> = emptyList(),
  val activeClientId: String? = null,
  val appPreferences: AppPreferencesState = AppPreferencesState(),
) {
  val activeClient: ClientAccount?
    get() = clients.firstOrNull { it.id == activeClientId }
}

data class DrawerExtensionItem(
  val id: String,
  val title: String,
  val subtitle: String,
  val icon: ImageVector,
  val onClick: () -> Unit,
)

object ClientEmailValidator {
  private val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

  fun isValidOptionalEmail(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.isEmpty() || emailRegex.matches(trimmed)
  }
}
