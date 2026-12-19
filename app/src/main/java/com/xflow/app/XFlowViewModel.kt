package com.xflow.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.xflow.app.automation.AccountCreationController
import com.xflow.app.data.AppPreferencesState
import com.xflow.app.data.ClientAccount
import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.ClientStoreState
import com.xflow.app.data.DefaultPasswordStatus
import com.xflow.app.data.DefaultPasswordStore
import com.xflow.app.data.PasswordSaveResult
import com.xflow.app.data.UserPreferences
import com.xflow.app.data.UsernameNormalizer
import com.xflow.app.data.UsernameValidationResult
import com.xflow.app.webview.XFlowUrls
import com.xflow.app.webview.XWebViewController
import com.xflow.app.webview.XWebViewProcessManager
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class XFlowTab {
  HOME,
  TWO_FACTOR,
  PROFILE,
}

enum class PendingUsernameAction {
  NONE,
  OPEN_PROFILE,
  COPY_USERNAME,
}

data class XFlowUiState(
  val currentTab: XFlowTab = XFlowTab.HOME,
  val isDrawerOpen: Boolean = false,
  val isSettingsOpen: Boolean = false,
  val isClientManagerOpen: Boolean = false,
  val isClientEditorOpen: Boolean = false,
  val isAutoAccountCreateOpen: Boolean = false,
  val isDefaultPasswordDialogOpen: Boolean = false,
  val defaultPasswordStatus: DefaultPasswordStatus = DefaultPasswordStatus(),
  val defaultPasswordInitialValue: String = "",
  val defaultPasswordSaveError: String? = null,
  val prefillClientName: String = "",
  val prefillUsername: String = "",
  val prefillEmail: String = "",
  val editingClient: ClientAccount? = null,
  val username: String = "",
  val isUsernameDialogVisible: Boolean = false,
  val usernameInputError: UsernameValidationResult? = null,
  val pendingAction: PendingUsernameAction = PendingUsernameAction.NONE,
  val clients: List<ClientAccount> = emptyList(),
  val activeClientId: String? = null,
  val appPreferences: AppPreferencesState = AppPreferencesState(),
) {
  val activeClient: ClientAccount?
    get() = clients.firstOrNull { it.id == activeClientId }

  val effectiveUsername: String
    get() = activeClient?.username?.ifBlank { username } ?: username
}

class XFlowViewModel(
  private val userPreferences: UserPreferences,
  private val clientAccountRepository: ClientAccountRepository? = null,
  val webViewController: XWebViewController = XWebViewController(),
  private val defaultPasswordStore: DefaultPasswordStore? = null,
) : ViewModel() {

  private val _uiState = MutableStateFlow(XFlowUiState())
  val uiState: StateFlow<XFlowUiState> = _uiState.asStateFlow()

  val accountCreationController =
    AccountCreationController(
      scope = viewModelScope,
      passwordStore = defaultPasswordStore,
      webViewController = webViewController,
    )

  private val fallbackStoreState = MutableStateFlow(ClientStoreState())

  @Volatile private var hasSavedInSession = false
  @Volatile private var hasUserNavigatedInSession = false
  @Volatile private var hasRestoredFromBundle = false

  init {
    val repoFlow = clientAccountRepository?.state ?: fallbackStoreState
    webViewController.applyPreferences(repoFlow.value.appPreferences)

    defaultPasswordStore?.let { store ->
      viewModelScope.launch {
        store.status.collect { status ->
          _uiState.update { it.copy(defaultPasswordStatus = status) }
        }
      }
    }

    webViewController.onPageLoadFinishedListener = { url ->
      accountCreationController.onWebViewPageFinished(url)
    }

    viewModelScope.launch {
      repoFlow.collect { store ->
        webViewController.applyPreferences(store.appPreferences)
        _uiState.update {
          it.copy(
            clients = store.clients,
            activeClientId = store.activeClientId,
            appPreferences = store.appPreferences,
          )
        }
      }
    }

    webViewController.onSessionPageCommitted = { url, isConnected ->
      val currentUi = _uiState.value
      val activeTabName = currentUi.currentTab.name
      val activeClient = currentUi.activeClient
      viewModelScope.launch {
        if (activeClient != null) {
          updateActiveClientSession(
            clientId = activeClient.id,
            lastVisitedUrl = url,
            isConnected = isConnected,
          )
        } else {
          userPreferences.saveLastSession(url, activeTabName)
        }
      }
    }

    viewModelScope.launch {
      val repoState = clientAccountRepository?.refreshFromDisk() ?: fallbackStoreState.value
      val activeClient = repoState.activeClient
      val savedUsername = userPreferences.usernameFlow.first()

      if (
        !hasRestoredFromBundle &&
          !hasUserNavigatedInSession &&
          repoState.appPreferences.restoreLastPageEnabled
      ) {
        if (activeClient != null) {
          val initialUrl =
            activeClient.lastVisitedUrl.takeIf {
              it.isNotBlank() && XFlowUrls.isAllowedInAppUrl(it)
            } ?: XFlowUrls.HOME
          webViewController.setPendingInitialUrl(initialUrl)
        } else {
          val (savedUrl, savedTabName) = userPreferences.lastSessionFlow.first()
          if (savedUrl.isNotBlank() && XFlowUrls.isAllowedInAppUrl(savedUrl)) {
            val candidateTab =
              XFlowTab.entries.firstOrNull { it.name == savedTabName } ?: XFlowTab.HOME
            val restoredTab =
              if (candidateTab == XFlowTab.PROFILE && savedUsername.isEmpty()) {
                XFlowTab.HOME
              } else {
                candidateTab
              }
            _uiState.update { it.copy(currentTab = restoredTab) }
            webViewController.setPendingInitialUrl(savedUrl)
          }
        }
      }
    }

    viewModelScope.launch {
      userPreferences.usernameFlow.collect { storedUsername ->
        if (storedUsername.isNotEmpty() || !hasSavedInSession) {
          _uiState.update { it.copy(username = storedUsername) }
        }
      }
    }
  }

  fun onTabSelected(tab: XFlowTab) {
    hasUserNavigatedInSession = true
    when (tab) {
      XFlowTab.HOME -> {
        val alreadyOnHome =
          _uiState.value.currentTab == XFlowTab.HOME &&
            !_uiState.value.isSettingsOpen &&
            !_uiState.value.isClientManagerOpen &&
            !_uiState.value.isClientEditorOpen &&
            !_uiState.value.isAutoAccountCreateOpen
        _uiState.update {
          it.copy(
            currentTab = XFlowTab.HOME,
            isDrawerOpen = false,
            isSettingsOpen = false,
            isClientManagerOpen = false,
            isClientEditorOpen = false,
            isAutoAccountCreateOpen = false,
          )
        }
        if (!alreadyOnHome) {
          webViewController.navigateToHome()
        }
      }
      XFlowTab.TWO_FACTOR -> {
        val alreadyOnTwoFactor =
          _uiState.value.currentTab == XFlowTab.TWO_FACTOR && !_uiState.value.isSettingsOpen
        _uiState.update {
          it.copy(
            currentTab = XFlowTab.TWO_FACTOR,
            isDrawerOpen = false,
            isSettingsOpen = false,
            isClientManagerOpen = false,
            isClientEditorOpen = false,
            isAutoAccountCreateOpen = false,
          )
        }
        if (!alreadyOnTwoFactor) {
          webViewController.navigateToTwoFactor()
        }
      }
      XFlowTab.PROFILE -> onProfileSingleTap()
    }
  }

  fun onHomeDoubleTap() {
    hasUserNavigatedInSession = true
    if (_uiState.value.appPreferences.doubleTapHomeReloadEnabled) {
      webViewController.reloadCurrentPage()
    }
  }

  fun onProfileSingleTap() {
    hasUserNavigatedInSession = true
    val current = _uiState.value
    val normalized = UsernameNormalizer.normalize(current.effectiveUsername)
    if (normalized.isEmpty()) {
      _uiState.update {
        it.copy(
          isDrawerOpen = false,
          isUsernameDialogVisible = true,
          usernameInputError = null,
          pendingAction = PendingUsernameAction.OPEN_PROFILE,
        )
      }
      return
    }
    val alreadyOnProfile = current.currentTab == XFlowTab.PROFILE && !current.isSettingsOpen
    _uiState.update {
      it.copy(
        currentTab = XFlowTab.PROFILE,
        isDrawerOpen = false,
        isSettingsOpen = false,
        isClientManagerOpen = false,
        isClientEditorOpen = false,
        isAutoAccountCreateOpen = false,
      )
    }
    if (!alreadyOnProfile) {
      webViewController.navigateToProfile(normalized)
    }
  }

  fun onProfileDoubleTap(context: Context) {
    val normalized = UsernameNormalizer.normalize(_uiState.value.effectiveUsername)
    if (normalized.isEmpty()) {
      _uiState.update {
        it.copy(
          isDrawerOpen = false,
          isUsernameDialogVisible = true,
          usernameInputError = null,
          pendingAction = PendingUsernameAction.COPY_USERNAME,
        )
      }
      return
    }
    copyUsernameToClipboard(context, normalized)
  }

  fun onDrawerCopyUsername(context: Context) {
    val normalized = UsernameNormalizer.normalize(_uiState.value.effectiveUsername)
    if (normalized.isEmpty()) {
      _uiState.update {
        it.copy(
          isDrawerOpen = false,
          isUsernameDialogVisible = true,
          usernameInputError = null,
          pendingAction = PendingUsernameAction.COPY_USERNAME,
        )
      }
      return
    }
    copyUsernameToClipboard(context, normalized)
  }

  fun onDrawerOpenProfile() {
    closeDrawer()
    onProfileSingleTap()
  }

  private fun copyUsernameToClipboard(context: Context, normalizedUsername: String) {
    val handle = UsernameNormalizer.toDisplayHandle(normalizedUsername)
    if (handle.isBlank()) return
    try {
      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      if (clipboard == null) {
        Toast.makeText(context, context.getString(R.string.toast_clipboard_failed), Toast.LENGTH_SHORT)
          .show()
        return
      }
      val clip = ClipData.newPlainText("X Username", handle)
      clipboard.setPrimaryClip(clip)
      Toast.makeText(context, context.getString(R.string.toast_username_copied), Toast.LENGTH_SHORT)
        .show()
    } catch (_: Exception) {
      Toast.makeText(context, context.getString(R.string.toast_clipboard_failed), Toast.LENGTH_SHORT)
        .show()
    }
  }

  // region Navigation Drawer & Overlay Screens

  fun openDrawer() {
    _uiState.update { it.copy(isDrawerOpen = true) }
  }

  fun closeDrawer() {
    _uiState.update { it.copy(isDrawerOpen = false) }
  }

  fun openSettings() {
    _uiState.update {
      it.copy(
        isDrawerOpen = false,
        isSettingsOpen = true,
        isClientManagerOpen = false,
        isClientEditorOpen = false,
      )
    }
  }

  fun closeSettings() {
    _uiState.update { it.copy(isSettingsOpen = false) }
  }

  fun updateAppPreferences(transform: (AppPreferencesState) -> AppPreferencesState) {
    if (clientAccountRepository != null) {
      viewModelScope.launch { clientAccountRepository.updateAppPreferences(transform) }
    } else {
      fallbackStoreState.update { it.copy(appPreferences = transform(it.appPreferences)) }
    }
  }

  fun openClientManager() {
    clientAccountRepository?.refreshFromDisk()
    _uiState.update {
      it.copy(
        isDrawerOpen = false,
        isSettingsOpen = false,
        isClientManagerOpen = true,
        isClientEditorOpen = false,
        editingClient = null,
      )
    }
  }

  fun closeClientManager() {
    _uiState.update {
      it.copy(
        isClientManagerOpen = false,
        isClientEditorOpen = false,
        editingClient = null,
      )
    }
  }

  fun openAutoAccountCreate() {
    defaultPasswordStore?.refreshStatus()
    accountCreationController.closeLiveWebViewSheet()
    _uiState.update {
      it.copy(
        isDrawerOpen = false,
        isSettingsOpen = false,
        isAutoAccountCreateOpen = true,
        isClientEditorOpen = false,
      )
    }
  }

  fun closeAutoAccountCreate() {
    accountCreationController.closeLiveWebViewSheet()
    _uiState.update { it.copy(isAutoAccountCreateOpen = false) }
  }

  fun openClientEditorFromAutoCreate() {
    val autoState = accountCreationController.state.value
    accountCreationController.closeLiveWebViewSheet()
    _uiState.update {
      it.copy(
        isAutoAccountCreateOpen = false,
        isClientManagerOpen = true,
        isClientEditorOpen = true,
        editingClient = null,
        prefillClientName = autoState.profileDraft.displayName.trim(),
        prefillUsername = autoState.profileDraft.normalizedUsername,
        prefillEmail = autoState.email.trim(),
      )
    }
  }

  fun openDefaultPasswordDialog() {
    val store = defaultPasswordStore
    if (store == null) {
      _uiState.update {
        it.copy(
          isDefaultPasswordDialogOpen = true,
          defaultPasswordInitialValue = "",
          defaultPasswordSaveError = null,
        )
      }
      return
    }
    viewModelScope.launch {
      val current = store.loadPassword().orEmpty()
      _uiState.update {
        it.copy(
          isDefaultPasswordDialogOpen = true,
          defaultPasswordInitialValue = current,
          defaultPasswordSaveError = null,
        )
      }
    }
  }

  fun dismissDefaultPasswordDialog() {
    _uiState.update {
      it.copy(
        isDefaultPasswordDialogOpen = false,
        defaultPasswordInitialValue = "",
        defaultPasswordSaveError = null,
      )
    }
  }

  fun saveDefaultPassword(rawPassword: String, context: Context) {
    val store = defaultPasswordStore
    if (store == null) {
      _uiState.update {
        it.copy(defaultPasswordSaveError = "Secure storage unavailable.")
      }
      return
    }
    viewModelScope.launch {
      when (val result = store.savePassword(rawPassword)) {
        is PasswordSaveResult.Saved -> {
          _uiState.update {
            it.copy(
              defaultPasswordStatus = result.status,
              isDefaultPasswordDialogOpen = false,
              defaultPasswordInitialValue = "",
              defaultPasswordSaveError = null,
            )
          }
          Toast.makeText(
              context,
              context.getString(R.string.toast_default_password_saved),
              Toast.LENGTH_SHORT,
            )
            .show()
        }
        PasswordSaveResult.Empty -> {
          _uiState.update {
            it.copy(defaultPasswordSaveError = context.getString(R.string.dialog_default_password_error_empty))
          }
        }
        PasswordSaveResult.TooShort -> {
          _uiState.update {
            it.copy(defaultPasswordSaveError = context.getString(R.string.dialog_default_password_error_short))
          }
        }
        is PasswordSaveResult.Failed -> {
          _uiState.update { it.copy(defaultPasswordSaveError = result.reason) }
        }
      }
    }
  }

  fun clearDefaultPassword(context: Context) {
    val store = defaultPasswordStore ?: return
    viewModelScope.launch {
      val cleared = store.clearPassword()
      _uiState.update {
        it.copy(
          defaultPasswordStatus = cleared,
          isDefaultPasswordDialogOpen = false,
          defaultPasswordInitialValue = "",
          defaultPasswordSaveError = null,
        )
      }
      Toast.makeText(
          context,
          context.getString(R.string.toast_default_password_cleared),
          Toast.LENGTH_SHORT,
        )
        .show()
    }
  }

  fun openAddClient() {
    _uiState.update {
      it.copy(
        isClientEditorOpen = true,
        editingClient = null,
        prefillClientName = "",
        prefillUsername = "",
        prefillEmail = "",
      )
    }
  }

  fun openEditClient(client: ClientAccount) {
    _uiState.update {
      it.copy(
        isClientEditorOpen = true,
        editingClient = client,
        prefillClientName = "",
        prefillUsername = "",
        prefillEmail = "",
      )
    }
  }

  fun closeClientEditor() {
    _uiState.update {
      it.copy(
        isClientEditorOpen = false,
        editingClient = null,
        prefillClientName = "",
        prefillUsername = "",
        prefillEmail = "",
      )
    }
  }

  fun saveClient(clientName: String, username: String, email: String, notes: String) {
    val editing = _uiState.value.editingClient
    val trimmedName = clientName.trim()
    val normalizedHandle = UsernameNormalizer.normalize(username)
    val trimmedEmail = email.trim()
    val trimmedNotes = notes.trim()
    if (trimmedName.isEmpty() || normalizedHandle.isEmpty()) return

    _uiState.update { it.copy(isClientEditorOpen = false, editingClient = null) }

    if (clientAccountRepository != null) {
      viewModelScope.launch {
        if (editing != null) {
          clientAccountRepository.updateClient(
            clientId = editing.id,
            clientName = trimmedName,
            username = normalizedHandle,
            email = trimmedEmail,
            notes = trimmedNotes,
          )
        } else {
          clientAccountRepository.addClient(
            clientName = trimmedName,
            username = normalizedHandle,
            email = trimmedEmail,
            notes = trimmedNotes,
          )
        }
      }
    } else {
      fallbackStoreState.update { store ->
        if (editing != null) {
          store.copy(
            clients =
              store.clients.map { existing ->
                if (existing.id == editing.id) {
                  existing.copy(
                    clientName = trimmedName,
                    username = normalizedHandle,
                    email = trimmedEmail,
                    notes = trimmedNotes,
                    updatedAtMillis = System.currentTimeMillis(),
                  )
                } else {
                  existing
                }
              }
          )
        } else {
          val usedSlots = store.clients.map { it.processSlot }.toSet()
          val slot =
            (1..ClientAccountRepository.MAX_ISOLATED_SLOTS).firstOrNull { it !in usedSlots }
              ?: ((store.clients.size % ClientAccountRepository.MAX_ISOLATED_SLOTS) + 1)
          val client =
            ClientAccount(
              id = UUID.randomUUID().toString(),
              clientName = trimmedName,
              username = normalizedHandle,
              email = trimmedEmail,
              notes = trimmedNotes,
              processSlot = slot,
              webviewDataSuffix = ClientAccountRepository.suffixForSlot(slot),
            )
          store.copy(clients = store.clients + client)
        }
      }
    }
  }

  fun removeClient(client: ClientAccount, context: Context, activity: Activity? = null) {
    val wasActive = _uiState.value.activeClientId == client.id
    viewModelScope.launch {
      if (clientAccountRepository != null) {
        clientAccountRepository.removeClient(client.id)
      } else {
        fallbackStoreState.update { store ->
          store.copy(
            clients = store.clients.filterNot { it.id == client.id },
            activeClientId = if (store.activeClientId == client.id) null else store.activeClientId,
          )
        }
      }

      if (wasActive) {
        val switchedProcess =
          activity != null &&
            XWebViewProcessManager.switchToProcessForSlot(
              activity = activity,
              targetSlot = 0,
              activeClientId = null,
            )
        if (!switchedProcess) {
          val fallbackHome =
            userPreferences.lastSessionFlow.first().first.takeIf {
              it.isNotBlank() && XFlowUrls.isAllowedInAppUrl(it)
            } ?: XFlowUrls.HOME
          webViewController.loadUrl(fallbackHome, force = true, twoFactorContext = false)
        }
      }
    }
  }

  fun switchClient(client: ClientAccount, context: Context, activity: Activity? = null) {
    hasUserNavigatedInSession = true
    persistCurrentSessionSyncOrAsync()
    Toast.makeText(
        context,
        context.getString(R.string.client_switched_toast, client.clientName),
        Toast.LENGTH_SHORT,
      )
      .show()

    viewModelScope.launch {
      if (clientAccountRepository != null) {
        clientAccountRepository.setActiveClient(client.id)
      } else {
        fallbackStoreState.update { it.copy(activeClientId = client.id) }
      }

      _uiState.update {
        it.copy(
          currentTab = XFlowTab.HOME,
          isDrawerOpen = false,
          isClientManagerOpen = false,
          isClientEditorOpen = false,
        )
      }
      val switchedProcess =
        activity != null &&
          XWebViewProcessManager.switchToProcessForSlot(
            activity = activity,
            targetSlot = client.processSlot,
            activeClientId = client.id,
          )
      if (!switchedProcess) {
        val targetUrl =
          client.lastVisitedUrl.takeIf { it.isNotBlank() && XFlowUrls.isAllowedInAppUrl(it) }
            ?: XFlowUrls.HOME
        webViewController.loadUrl(targetUrl, force = true, twoFactorContext = false)
      }
    }
  }

  fun switchToPrimarySession(context: Context, activity: Activity? = null) {
    hasUserNavigatedInSession = true
    persistCurrentSessionSyncOrAsync()
    Toast.makeText(context, context.getString(R.string.client_primary_toast), Toast.LENGTH_SHORT)
      .show()

    viewModelScope.launch {
      if (clientAccountRepository != null) {
        clientAccountRepository.setActiveClient(null)
      } else {
        fallbackStoreState.update { it.copy(activeClientId = null) }
      }

      _uiState.update {
        it.copy(
          currentTab = XFlowTab.HOME,
          isDrawerOpen = false,
          isClientManagerOpen = false,
          isClientEditorOpen = false,
        )
      }
      val switchedProcess =
        activity != null &&
          XWebViewProcessManager.switchToProcessForSlot(
            activity = activity,
            targetSlot = 0,
            activeClientId = null,
          )
      if (!switchedProcess) {
        val targetUrl =
          userPreferences.lastSessionFlow.first().first.takeIf {
            it.isNotBlank() && XFlowUrls.isAllowedInAppUrl(it)
          } ?: XFlowUrls.HOME
        webViewController.loadUrl(targetUrl, force = true, twoFactorContext = false)
      }
    }
  }

  // endregion

  fun showUsernameDialog(pendingAction: PendingUsernameAction = PendingUsernameAction.NONE) {
    _uiState.update {
      it.copy(
        isUsernameDialogVisible = true,
        usernameInputError = null,
        pendingAction = pendingAction,
      )
    }
  }

  fun dismissUsernameDialog() {
    _uiState.update {
      it.copy(
        isUsernameDialogVisible = false,
        usernameInputError = null,
        pendingAction = PendingUsernameAction.NONE,
      )
    }
  }

  fun saveUsername(rawInput: String, context: Context) {
    val validation = UsernameNormalizer.validate(rawInput)
    if (validation !is UsernameValidationResult.Valid) {
      _uiState.update { it.copy(usernameInputError = validation) }
      return
    }

    val pending = _uiState.value.pendingAction
    val wasOnProfile = _uiState.value.currentTab == XFlowTab.PROFILE
    hasSavedInSession = true
    _uiState.update {
      it.copy(
        username = validation.normalizedUsername,
        isUsernameDialogVisible = false,
        usernameInputError = null,
        pendingAction = PendingUsernameAction.NONE,
      )
    }
    when (pending) {
      PendingUsernameAction.OPEN_PROFILE -> {
        _uiState.update { it.copy(currentTab = XFlowTab.PROFILE, isSettingsOpen = false) }
        webViewController.navigateToProfile(validation.normalizedUsername)
      }
      PendingUsernameAction.COPY_USERNAME -> {
        copyUsernameToClipboard(context, validation.normalizedUsername)
      }
      PendingUsernameAction.NONE -> {
        if (wasOnProfile) {
          webViewController.navigateToProfile(validation.normalizedUsername)
        }
      }
    }
    viewModelScope.launch {
      userPreferences.saveUsername(validation.normalizedUsername)
    }
  }

  fun handleSystemBack(): Boolean {
    val state = _uiState.value
    if (state.isDefaultPasswordDialogOpen) {
      dismissDefaultPasswordDialog()
      return true
    }
    if (accountCreationController.state.value.isLiveWebViewSheetOpen) {
      accountCreationController.closeLiveWebViewSheet()
      return true
    }
    if (state.isClientEditorOpen) {
      closeClientEditor()
      return true
    }
    if (state.isAutoAccountCreateOpen) {
      closeAutoAccountCreate()
      return true
    }
    if (state.isClientManagerOpen) {
      closeClientManager()
      return true
    }
    if (state.isSettingsOpen) {
      closeSettings()
      return true
    }
    if (state.isDrawerOpen) {
      closeDrawer()
      return true
    }
    if (webViewController.goBackInHistory()) {
      return true
    }
    if (state.currentTab != XFlowTab.HOME) {
      onTabSelected(XFlowTab.HOME)
      return true
    }
    return false
  }

  fun onSaveInstanceState(outState: Bundle) {
    outState.putString(KEY_SAVED_TAB, _uiState.value.currentTab.name)
    val webViewBundle = Bundle()
    webViewController.saveWebViewState(webViewBundle)
    outState.putBundle(KEY_SAVED_WEBVIEW_STATE, webViewBundle)
    onAppBackgrounded()
  }

  fun onRestoreInstanceState(savedState: Bundle?) {
    if (savedState == null) return
    hasRestoredFromBundle = true
    val savedTabName = savedState.getString(KEY_SAVED_TAB)
    val restoredTab = XFlowTab.entries.firstOrNull { it.name == savedTabName }
    if (restoredTab != null) {
      _uiState.update { it.copy(currentTab = restoredTab) }
    }
    val webViewBundle = savedState.getBundle(KEY_SAVED_WEBVIEW_STATE)
    webViewController.restoreSavedWebViewState(webViewBundle)
  }

  fun onAppResumed() {
    clientAccountRepository?.refreshFromDisk()
    defaultPasswordStore?.refreshStatus()
  }

  fun onAppBackgrounded() {
    persistCurrentSessionSyncOrAsync()
  }

  private fun persistCurrentSessionSyncOrAsync() {
    webViewController.flushCookies()
    val urlToSave = webViewController.currentUrl
    val isConnected = webViewController.isXSessionConnected()
    val currentUi = _uiState.value
    val activeClient = currentUi.activeClient
    val tabName = currentUi.currentTab.name
    if (urlToSave.isNotBlank() && XFlowUrls.isAllowedInAppUrl(urlToSave)) {
      viewModelScope.launch {
        if (activeClient != null) {
          updateActiveClientSession(
            clientId = activeClient.id,
            lastVisitedUrl = urlToSave,
            isConnected = isConnected,
          )
        } else {
          userPreferences.saveLastSession(urlToSave, tabName)
        }
      }
    }
  }

  private suspend fun updateActiveClientSession(
    clientId: String,
    lastVisitedUrl: String,
    isConnected: Boolean,
  ) {
    if (clientAccountRepository != null) {
      clientAccountRepository.updateClientSessionState(
        clientId = clientId,
        lastVisitedUrl = lastVisitedUrl,
        isConnected = isConnected,
      )
    } else {
      fallbackStoreState.update { store ->
        store.copy(
          clients =
            store.clients.map { client ->
              if (client.id == clientId) {
                client.copy(lastVisitedUrl = lastVisitedUrl, isConnected = isConnected)
              } else {
                client
              }
            }
        )
      }
    }
  }

  override fun onCleared() {
    super.onCleared()
    webViewController.flushCookies()
    webViewController.destroy()
  }

  companion object {
    private const val KEY_SAVED_TAB = "xflow_saved_tab"
    private const val KEY_SAVED_WEBVIEW_STATE = "xflow_saved_webview_state"
  }

  class Factory(
    private val userPreferences: UserPreferences,
    private val clientAccountRepository: ClientAccountRepository,
    private val defaultPasswordStore: DefaultPasswordStore? = null,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return XFlowViewModel(
        userPreferences = userPreferences,
        clientAccountRepository = clientAccountRepository,
        defaultPasswordStore = defaultPasswordStore,
      ) as T
    }
  }
}
