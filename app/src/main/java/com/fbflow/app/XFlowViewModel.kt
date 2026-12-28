package com.fbflow.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.fbflow.app.automation.AccountCreationController
import com.fbflow.app.automation.BulkQueueController
import com.fbflow.app.automation.BulkWorkspaceCoordinator
import com.fbflow.app.data.AppPreferencesState
import com.fbflow.app.data.AutoCreateMode
import com.fbflow.app.data.BulkClientRepository
import com.fbflow.app.data.BulkOverlayRoute
import com.fbflow.app.data.ClientAccount
import com.fbflow.app.data.ClientAccountRepository
import com.fbflow.app.data.ClientStoreState
import com.fbflow.app.data.DefaultPasswordStatus
import com.fbflow.app.data.DefaultPasswordStore
import com.fbflow.app.data.PasswordSaveResult
import com.fbflow.app.data.UserPreferences
import com.fbflow.app.data.UsernameNormalizer
import com.fbflow.app.data.UsernameValidationResult
import com.fbflow.app.webview.XFlowUrls
import com.fbflow.app.webview.XWebViewController
import com.fbflow.app.webview.XWebViewProcessManager
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class XFlowTab {
  HOME,
  COOKIE,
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
  val autoCreateMode: AutoCreateMode = AutoCreateMode.HUB,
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
  val detectedUid: String = "",
  val activeSessionCookies: String = "",
  val isUidDialogVisible: Boolean = false,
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
  val bulkClientRepository: BulkClientRepository? = null,
) : ViewModel() {

  private val _uiState = MutableStateFlow(XFlowUiState())
  val uiState: StateFlow<XFlowUiState> = _uiState.asStateFlow()

  val accountCreationController =
    AccountCreationController(
      scope = viewModelScope,
      passwordStore = defaultPasswordStore,
      webViewController = webViewController,
      clientAccountRepository = clientAccountRepository,
      bulkClientRepository = bulkClientRepository,
    )

  val bulkWorkspace =
    BulkWorkspaceCoordinator(
      scope = viewModelScope,
      bulkRepository = bulkClientRepository,
      getClients = { _uiState.value.clients },
      getActiveSessionCredentials = {
        val cookies = webViewController.readSessionCookies()
        val uid = webViewController.extractFacebookUid(cookies)
        Triple(_uiState.value.activeClientId, uid, cookies)
      },
    )

  val bulkQueueController =
    BulkQueueController(
      scope = viewModelScope,
      bulkRepository = bulkClientRepository,
      clientAccountRepository = clientAccountRepository,
      webViewController = webViewController,
      onRequestOpenOtpScreen = {
        _uiState.update { it.copy(isClientManagerOpen = true, isAutoAccountCreateOpen = false) }
        bulkWorkspace.navigateTo(BulkOverlayRoute.OTP_VERIFICATION)
      },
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

    webViewController.onPageLoadStartedListener = { url ->
      accountCreationController.onWebViewPageStarted(url)
    }
    webViewController.onPageLoadFinishedListener = { url ->
      accountCreationController.onWebViewPageFinished(url)
      bulkQueueController.onWebViewPageFinished(url)
    }
    webViewController.onUrlVisitedListener = { url ->
      accountCreationController.onWebViewUrlVisited(url)
      bulkQueueController.onWebViewUrlVisited(url)
    }
    webViewController.onPageLoadErrorListener = { desc ->
      accountCreationController.onWebViewLoadError(desc)
      bulkQueueController.onWebViewLoadError(desc)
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
      val cookies = webViewController.readSessionCookies()
      val uid = webViewController.extractFacebookUid(cookies)
      if (cookies.isNotBlank() || uid.isNotBlank()) {
        _uiState.update {
          it.copy(
            detectedUid = uid.ifBlank { it.detectedUid },
            activeSessionCookies = cookies.ifBlank { it.activeSessionCookies },
          )
        }
      }
      viewModelScope.launch {
        if (activeClient != null) {
          updateActiveClientSession(
            clientId = activeClient.id,
            lastVisitedUrl = url,
            isConnected = isConnected,
          )
          if (isConnected && (uid.isNotBlank() || cookies.isNotBlank())) {
            bulkClientRepository?.saveClientSessionCredentials(activeClient.id, uid, cookies)
          }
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
      XFlowTab.COOKIE -> {
        refreshCookieState()
        _uiState.update {
          it.copy(
            currentTab = XFlowTab.COOKIE,
            isDrawerOpen = false,
            isSettingsOpen = false,
            isClientManagerOpen = false,
            isClientEditorOpen = false,
            isAutoAccountCreateOpen = false,
          )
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

  private fun resolveCurrentUid(): String {
    val liveCookies = webViewController.readSessionCookies()
    val liveUid = webViewController.extractFacebookUid(liveCookies)
    if (liveUid.isNotBlank()) return liveUid
    val ui = _uiState.value
    if (ui.detectedUid.isNotBlank()) return ui.detectedUid
    val metaUid = ui.activeClientId?.let { bulkWorkspace.state.value.clientMetaMap[it]?.uid }.orEmpty()
    if (metaUid.isNotBlank()) return metaUid
    val normalizedHandle = UsernameNormalizer.normalize(ui.effectiveUsername)
    return if (normalizedHandle.isNotBlank() && normalizedHandle.all { it.isDigit() }) normalizedHandle else ""
  }

  fun onProfileSingleTap() {
    hasUserNavigatedInSession = true
    val current = _uiState.value
    val uid = resolveCurrentUid()
    val normalized = UsernameNormalizer.normalize(current.effectiveUsername)
    val profileTarget = uid.ifBlank { normalized }
    val alreadyOnProfile = current.currentTab == XFlowTab.PROFILE && !current.isSettingsOpen
    _uiState.update {
      it.copy(
        currentTab = XFlowTab.PROFILE,
        isDrawerOpen = false,
        isSettingsOpen = false,
        isClientManagerOpen = false,
        isClientEditorOpen = false,
        isAutoAccountCreateOpen = false,
        detectedUid = uid.ifBlank { it.detectedUid },
      )
    }
    if (!alreadyOnProfile) {
      webViewController.navigateToProfile(profileTarget)
    }
  }

  fun onProfileDoubleTap(context: Context) {
    refreshCookieState()
    val uid = resolveCurrentUid()
    if (uid.isNotBlank()) {
      copyUidToClipboard(context, uid)
    }
    _uiState.update {
      it.copy(
        isDrawerOpen = false,
        detectedUid = uid.ifBlank { it.detectedUid },
        isUidDialogVisible = true,
      )
    }
  }

  fun dismissUidDialog() {
    _uiState.update { it.copy(isUidDialogVisible = false) }
  }

  fun refreshCookieState() {
    val cookies = webViewController.readSessionCookies()
    val uid = webViewController.extractFacebookUid(cookies)
    _uiState.update {
      it.copy(
        activeSessionCookies = cookies,
        detectedUid = uid.ifBlank { if (cookies.isBlank()) "" else it.detectedUid },
      )
    }
    val activeClient = _uiState.value.activeClient
    if (activeClient != null && (uid.isNotBlank() || cookies.isNotBlank())) {
      viewModelScope.launch {
        bulkClientRepository?.saveClientSessionCredentials(activeClient.id, uid, cookies)
      }
    }
  }

  fun copyUidToClipboard(context: Context, explicitUid: String? = null) {
    val uid = explicitUid?.takeIf { it.isNotBlank() } ?: resolveCurrentUid()
    if (uid.isBlank()) return
    try {
      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      if (clipboard == null) {
        Toast.makeText(context, context.getString(R.string.toast_clipboard_failed), Toast.LENGTH_SHORT).show()
        return
      }
      val clip = ClipData.newPlainText("Facebook UID", uid)
      clipboard.setPrimaryClip(clip)
      Toast.makeText(context, context.getString(R.string.toast_uid_copied), Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
      Toast.makeText(context, context.getString(R.string.toast_clipboard_failed), Toast.LENGTH_SHORT).show()
    }
  }

  fun copyFullCookieToClipboard(context: Context) {
    val cookies = _uiState.value.activeSessionCookies.ifBlank { webViewController.readSessionCookies() }
    if (cookies.isBlank()) return
    try {
      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      if (clipboard == null) {
        Toast.makeText(context, context.getString(R.string.toast_clipboard_failed), Toast.LENGTH_SHORT).show()
        return
      }
      val clip = ClipData.newPlainText("Facebook Cookie", cookies)
      clipboard.setPrimaryClip(clip)
      Toast.makeText(context, context.getString(R.string.toast_cookie_copied), Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
      Toast.makeText(context, context.getString(R.string.toast_clipboard_failed), Toast.LENGTH_SHORT).show()
    }
  }

  fun importCookies(context: Context, rawCookieString: String) {
    webViewController.importSessionCookies(rawCookieString) { appliedCount ->
      if (appliedCount > 0) {
        refreshCookieState()
        Toast.makeText(
            context,
            context.getString(R.string.toast_cookies_imported, appliedCount),
            Toast.LENGTH_SHORT,
          )
          .show()
      } else {
        Toast.makeText(context, context.getString(R.string.toast_cookies_invalid), Toast.LENGTH_SHORT).show()
      }
    }
  }

  fun clearCookies(context: Context) {
    webViewController.clearSessionCookies {
      _uiState.update { it.copy(activeSessionCookies = "", detectedUid = "") }
      Toast.makeText(context, context.getString(R.string.toast_cookies_cleared), Toast.LENGTH_SHORT).show()
    }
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
      val clip = ClipData.newPlainText("Facebook Username", handle)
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

  fun openAutoAccountCreate(initialMode: AutoCreateMode = AutoCreateMode.HUB) {
    defaultPasswordStore?.refreshStatus()
    accountCreationController.ensureGeneratedPassword()
    accountCreationController.closeLiveWebViewSheet()
    bulkWorkspace.clearRoute()
    _uiState.update {
      it.copy(
        isDrawerOpen = false,
        isSettingsOpen = false,
        isClientManagerOpen = false,
        isAutoAccountCreateOpen = true,
        autoCreateMode = initialMode,
        isClientEditorOpen = false,
      )
    }
  }

  fun selectAutoCreateMode(mode: AutoCreateMode) {
    if (mode == AutoCreateMode.SINGLE) {
      accountCreationController.ensureGeneratedPassword()
    }
    _uiState.update { it.copy(autoCreateMode = mode) }
  }

  fun closeAutoAccountCreate() {
    accountCreationController.closeLiveWebViewSheet()
    _uiState.update {
      it.copy(
        isAutoAccountCreateOpen = false,
        autoCreateMode = AutoCreateMode.HUB,
      )
    }
  }

  fun openClientEditorFromAutoCreate() {
    val autoState = accountCreationController.state.value
    accountCreationController.closeLiveWebViewSheet()
    if (!autoState.createdClientId.isNullOrBlank()) {
      openClientManager()
      _uiState.update { it.copy(isAutoAccountCreateOpen = false) }
      return
    }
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

    if (clientAccountRepository != null) {
      viewModelScope.launch {
        try {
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
          _uiState.update { it.copy(isClientEditorOpen = false, editingClient = null) }
        } catch (_: IllegalStateException) {
          // Slot limit reached; keep editor open so user doesn't lose input.
        }
      }
    } else {
      _uiState.update { it.copy(isClientEditorOpen = false, editingClient = null) }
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
      bulkWorkspace.deleteClientMeta(client.id)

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

    viewModelScope.launch {
      if (clientAccountRepository != null) {
        clientAccountRepository.setActiveClient(client.id)
      } else {
        fallbackStoreState.update { it.copy(activeClientId = client.id) }
      }

      Toast.makeText(
          context,
          context.getString(R.string.client_switched_toast, client.clientName),
          Toast.LENGTH_SHORT,
        )
        .show()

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

    viewModelScope.launch {
      if (clientAccountRepository != null) {
        clientAccountRepository.setActiveClient(null)
      } else {
        fallbackStoreState.update { it.copy(activeClientId = null) }
      }

      Toast.makeText(context, context.getString(R.string.client_primary_toast), Toast.LENGTH_SHORT)
        .show()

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
    if (bulkQueueController.state.value.isLiveVerificationOpen) {
      bulkQueueController.closeLiveVerification()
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
    if (bulkWorkspace.handleBack()) {
      return true
    }
    if (state.isAutoAccountCreateOpen) {
      if (state.autoCreateMode != AutoCreateMode.HUB) {
        selectAutoCreateMode(AutoCreateMode.HUB)
      } else {
        closeAutoAccountCreate()
      }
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

  fun saveClientProfileUpdates(
    client: ClientAccount,
    displayName: String,
    username: String,
    bio: String,
    photoUri: String,
    markComplete: Boolean,
  ) {
    val trimmedName = displayName.trim().ifBlank { client.clientName }
    val normalizedHandle = UsernameNormalizer.normalize(username).ifBlank { client.username }
    viewModelScope.launch {
      clientAccountRepository?.updateClient(
        clientId = client.id,
        clientName = trimmedName,
        username = normalizedHandle,
        email = client.email,
        notes = client.notes,
      )
      bulkWorkspace.saveClientProfileSetup(
        client = client.copy(clientName = trimmedName, username = normalizedHandle),
        bio = bio,
        photoUri = photoUri,
        markComplete = markComplete,
      )
    }
  }

  class Factory(
    private val userPreferences: UserPreferences,
    private val clientAccountRepository: ClientAccountRepository,
    private val defaultPasswordStore: DefaultPasswordStore? = null,
    private val bulkClientRepository: BulkClientRepository? = null,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return XFlowViewModel(
        userPreferences = userPreferences,
        clientAccountRepository = clientAccountRepository,
        defaultPasswordStore = defaultPasswordStore,
        bulkClientRepository = bulkClientRepository,
      ) as T
    }
  }
}
