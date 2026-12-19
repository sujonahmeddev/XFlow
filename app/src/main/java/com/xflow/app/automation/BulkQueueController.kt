package com.xflow.app.automation

import android.content.Context
import com.xflow.app.data.AutomationInputValidator
import com.xflow.app.data.BulkClientRepository
import com.xflow.app.data.BulkOtpStatus
import com.xflow.app.data.BulkQueueItemUi
import com.xflow.app.data.BulkQueueStatus
import com.xflow.app.data.ClientAccount
import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.ClientAccountStatus
import com.xflow.app.data.UsernameNormalizer
import com.xflow.app.webview.AutomationInspectionResult
import com.xflow.app.webview.XAccountAutomationBridge
import com.xflow.app.webview.XWebViewController
import com.xflow.app.webview.isNetworkAvailable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BulkAutomationState(
  val isQueueRunning: Boolean = false,
  val isPaused: Boolean = false,
  val activeQueueItemId: String? = null,
  val activeClientNumber: Int = 0,
  val activeEmail: String = "",
  val activeOtpStatus: BulkOtpStatus = BulkOtpStatus.NOT_STARTED,
  val otpInput: String = "",
  val otpErrorMessage: String? = null,
  val statusMessage: String = "",
  val lastError: String? = null,
  val isBusy: Boolean = false,
  val isCaptchaChallengeActive: Boolean = false,
  val isLiveVerificationOpen: Boolean = false,
  val resendStatusMessage: String? = null,
  val lastCompletedClientName: String? = null,
)

/**
 * Coordinates the persisted Bulk Account Creation Queue workflow.
 * - Uses each queue item's unique Android Keystore encrypted password (never Default Password).
 * - Strictly isolates OTP input to the single activeQueueItemId and clears it on any item switch.
 * - Never bypasses CAPTCHA/verification and only marks COMPLETED after verified X session state.
 * - Automatically creates/links the ClientAccount record and advances to the next READY client.
 */
class BulkQueueController(
  private val scope: CoroutineScope,
  private val bulkRepository: BulkClientRepository?,
  private val clientAccountRepository: ClientAccountRepository?,
  private val webViewController: XWebViewController,
  private val networkChecker: (Context) -> Boolean = { isNetworkAvailable(it) },
  private val onRequestOpenOtpScreen: () -> Unit = {},
  private val onClientAutoCreated: (ClientAccount) -> Unit = {},
) {
  private val _state = MutableStateFlow(BulkAutomationState())
  val state: StateFlow<BulkAutomationState> = _state.asStateFlow()

  private var awaitingSignupPageLoad = false

  fun startOrNext(context: Context, specificItemId: String? = null) {
    val repo = bulkRepository ?: return
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          isBusy = false,
          lastError = "No internet connection. Check your network and retry.",
          statusMessage = "Paused due to network error.",
        )
      }
      return
    }

    scope.launch {
      val item =
        if (specificItemId != null) {
          repo.getQueueItemEntity(specificItemId)?.let { entity ->
            repo.updateQueueItemState(
              itemId = entity.id,
              queueStatus = BulkQueueStatus.PROCESSING,
              otpStatus = BulkOtpStatus.PENDING,
              lastError = "",
            )
          }
        } else {
          repo.getNextReadyQueueItem()?.let { next ->
            repo.updateQueueItemState(
              itemId = next.id,
              queueStatus = BulkQueueStatus.PROCESSING,
              otpStatus = BulkOtpStatus.PENDING,
              lastError = "",
            )
          }
        }

      if (item == null) {
        _state.update {
          it.copy(
            isQueueRunning = false,
            isBusy = false,
            activeQueueItemId = null,
            activeEmail = "",
            otpInput = "",
            statusMessage = "No READY clients remaining in the queue.",
          )
        }
        return@launch
      }

      // Reset OTP buffer strictly when activating a client so OTPs never leak across clients
      _state.update {
        it.copy(
          isQueueRunning = true,
          isPaused = false,
          activeQueueItemId = item.id,
          activeClientNumber = item.clientNumber,
          activeEmail = item.email,
          otpInput = "",
          otpErrorMessage = null,
          resendStatusMessage = null,
          lastError = null,
          isBusy = true,
          isCaptchaChallengeActive = false,
          statusMessage = "Opening X signup for Client #${item.clientNumber} (${item.email})…",
        )
      }

      // Clear any previous signup/session cookies? No — preserve primary/active slot cookies untouched.
      awaitingSignupPageLoad = true
      webViewController.loadUrl(
        XAccountAutomationBridge.X_SIGNUP_URL,
        force = true,
        twoFactorContext = false,
      )
    }
  }

  fun pauseQueue() {
    awaitingSignupPageLoad = false
    val repo = bulkRepository ?: return
    scope.launch {
      repo.pauseActiveQueueItems()
      _state.update {
        it.copy(
          isQueueRunning = false,
          isPaused = true,
          isBusy = false,
          statusMessage = "Queue paused. Progress is safely saved.",
        )
      }
    }
  }

  fun resumeQueue(context: Context) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.resumePausedQueueItems()
      _state.update { it.copy(isPaused = false, lastError = null) }
      startOrNext(context)
    }
  }

  fun retryItem(item: BulkQueueItemUi, context: Context) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.updateQueueItemState(
        itemId = item.id,
        queueStatus = BulkQueueStatus.READY,
        otpStatus = BulkOtpStatus.NOT_STARTED,
        lastError = "",
        incrementRetry = true,
      )
      startOrNext(context, specificItemId = item.id)
    }
  }

  fun cancelItem(itemId: String) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.updateQueueItemState(
        itemId = itemId,
        queueStatus = BulkQueueStatus.CANCELLED,
        lastError = "",
      )
      if (_state.value.activeQueueItemId == itemId) {
        awaitingSignupPageLoad = false
        _state.update {
          it.copy(
            activeQueueItemId = null,
            activeEmail = "",
            otpInput = "",
            isBusy = false,
            isQueueRunning = false,
            statusMessage = "Cancelled active queue item.",
          )
        }
      }
    }
  }

  fun openOtpForItem(item: BulkQueueItemUi) {
    // Switching OTP item clears any previous client's OTP immediately
    val isDifferentItem = _state.value.activeQueueItemId != item.id
    _state.update {
      it.copy(
        activeQueueItemId = item.id,
        activeClientNumber = item.clientNumber,
        activeEmail = item.email,
        otpInput = if (isDifferentItem) "" else it.otpInput,
        otpErrorMessage = null,
        resendStatusMessage = null,
        lastError = item.lastError.ifBlank { null },
      )
    }
    onRequestOpenOtpScreen()
  }

  fun onOtpInputChanged(value: String) {
    _state.update {
      it.copy(otpInput = value, otpErrorMessage = null, resendStatusMessage = null)
    }
  }

  fun openLiveVerification() {
    _state.update { it.copy(isLiveVerificationOpen = true) }
  }

  fun closeLiveVerification() {
    _state.update { it.copy(isLiveVerificationOpen = false) }
  }

  fun onWebViewPageFinished(url: String) {
    if (!awaitingSignupPageLoad) return
    val activeId = _state.value.activeQueueItemId ?: return
    if (!XAccountAutomationBridge.isTrustedAccountHost(url)) {
      awaitingSignupPageLoad = false
      failItem(activeId, "Blocked automation outside official X domain.")
      return
    }
    awaitingSignupPageLoad = false
    scope.launch {
      delay(450L)
      runAutofillForItem(activeId)
    }
  }

  private fun runAutofillForItem(itemId: String) {
    val repo = bulkRepository ?: return
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      failItem(itemId, "Official X signup page is not loaded. Tap Open Live Verification to inspect.")
      return
    }
    scope.launch {
      val item = repo.getQueueItemEntity(itemId) ?: return@launch
      val decryptedPassword = repo.decryptQueueItemPassword(itemId)
      if (decryptedPassword.isNullOrEmpty()) {
        failItem(itemId, "Could not decrypt this client's generated password.")
        return@launch
      }
      val profileDraft =
        com.xflow.app.data.AutomationProfileDraft(
          displayName = item.displayName,
          username = item.username,
          birthYear = item.birthYear,
          birthMonth = item.birthMonth,
          birthDay = item.birthDay,
        )
      XAccountAutomationBridge.runDetailsAutofill(
        webView = webView,
        profile = profileDraft,
        email = item.email,
        defaultPassword = decryptedPassword,
      ) { result ->
        handleAutofillResult(itemId, result)
      }
    }
  }

  private fun handleAutofillResult(itemId: String, result: AutomationInspectionResult) {
    val repo = bulkRepository ?: return
    when {
      !result.isAllowedHost -> failItem(itemId, "Blocked automation outside official X domain.")
      result.hasCaptchaChallenge -> {
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.WAITING_OTP,
            otpStatus = BulkOtpStatus.PENDING,
            lastError = "Manual verification or CAPTCHA required.",
          )
          _state.update {
            it.copy(
              isBusy = false,
              isCaptchaChallengeActive = true,
              statusMessage = "Verification/CAPTCHA required. Complete it in Live Verification, then continue.",
              lastError = "Manual verification required before continuing.",
            )
          }
        }
      }
      result.pageErrorText.isNotBlank() -> failItem(itemId, result.pageErrorText)
      result.hasOtpField || result.foundAnyField -> {
        scope.launch {
          if (result.clickedPrimaryAction && !result.hasOtpField) {
            repo.updateQueueItemState(
              itemId = itemId,
              queueStatus = BulkQueueStatus.OTP_SENT,
              otpStatus = BulkOtpStatus.OTP_SENT,
              lastError = "",
            )
          }
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.WAITING_OTP,
            otpStatus = BulkOtpStatus.PENDING,
            lastError = "",
          )
          _state.update {
            it.copy(
              isBusy = false,
              isCaptchaChallengeActive = false,
              activeOtpStatus = BulkOtpStatus.PENDING,
              statusMessage =
                if (result.clickedPrimaryAction) {
                  "OTP send requested! Waiting for OTP for ${_state.value.activeEmail}."
                } else {
                  "Waiting for manual Email OTP for ${_state.value.activeEmail}."
                },
            )
          }
          onRequestOpenOtpScreen()
        }
      }
      result.clickedPrimaryAction -> {
        scope.launch {
          delay(550L)
          runAutofillForItem(itemId)
        }
      }
      else -> {
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.WAITING_OTP,
            otpStatus = BulkOtpStatus.PENDING,
            lastError = "Signup form not detected yet. Open Live Verification to continue.",
          )
          _state.update {
            it.copy(
              isBusy = false,
              statusMessage = "Open Live Verification to finish entering email/details on X.",
              lastError = "Supported signup form fields were not detected yet.",
            )
          }
        }
      }
    }
  }

  fun submitOtpForActiveClient(context: Context, expectedItemId: String) {
    val current = _state.value
    // Enforce strict OTP isolation: never apply an OTP to a mismatched client ID
    if (current.activeQueueItemId != expectedItemId) {
      _state.update {
        it.copy(otpErrorMessage = "Active client changed. Re-enter OTP for the selected client.")
      }
      return
    }
    val cleanedOtp = current.otpInput.trim()
    if (cleanedOtp.isEmpty()) {
      _state.update { it.copy(otpErrorMessage = "Please enter the email verification OTP.") }
      return
    }
    if (!AutomationInputValidator.isValidOtp(cleanedOtp)) {
      _state.update { it.copy(otpErrorMessage = "Invalid OTP format. Check the code and retry.") }
      return
    }
    if (!networkChecker(context)) {
      _state.update { it.copy(otpErrorMessage = "No internet connection. Check network and retry.") }
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(otpErrorMessage = "Open Live Verification on X first so OTP can be submitted safely.")
      }
      return
    }

    val repo = bulkRepository ?: return
    _state.update {
      it.copy(
        isBusy = true,
        otpErrorMessage = null,
        activeOtpStatus = BulkOtpStatus.VERIFYING,
      )
    }
    scope.launch {
      repo.updateQueueItemState(
        itemId = expectedItemId,
        queueStatus = BulkQueueStatus.VERIFYING,
        otpStatus = BulkOtpStatus.VERIFYING,
      )
      XAccountAutomationBridge.runOtpSubmission(webView, cleanedOtp) { result ->
        handleOtpResult(expectedItemId, result)
      }
    }
  }

  private fun handleOtpResult(itemId: String, result: AutomationInspectionResult) {
    val repo = bulkRepository ?: return
    when {
      !result.isAllowedHost -> {
        scope.launch {
          repo.updateQueueItemState(itemId, otpStatus = BulkOtpStatus.FAILED, lastError = "Untrusted host.")
          _state.update { it.copy(isBusy = false, otpErrorMessage = "Blocked submission outside X.") }
        }
      }
      result.hasCaptchaChallenge -> {
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.WAITING_OTP,
            otpStatus = BulkOtpStatus.PENDING,
            lastError = "Verification challenge required.",
          )
          _state.update {
            it.copy(
              isBusy = false,
              isCaptchaChallengeActive = true,
              otpErrorMessage = "Complete the CAPTCHA/verification on X Live View, then continue.",
            )
          }
        }
      }
      !result.filledOtp -> {
        scope.launch {
          repo.updateQueueItemState(itemId, otpStatus = BulkOtpStatus.PENDING)
          _state.update {
            it.copy(
              isBusy = false,
              otpErrorMessage = "OTP input field was not found yet. Check Live Verification.",
            )
          }
        }
      }
      result.pageErrorText.isNotBlank() -> {
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            otpStatus = BulkOtpStatus.FAILED,
            lastError = result.pageErrorText,
          )
          _state.update {
            it.copy(
              isBusy = false,
              otpErrorMessage = "OTP rejected or expired. Re-enter the latest code and retry.",
            )
          }
        }
      }
      result.looksCompleted || webViewController.isXSessionConnected() -> {
        completeActiveItemAndAdvance(itemId)
      }
      else -> {
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.PROCESSING,
            otpStatus = BulkOtpStatus.VERIFIED,
            lastError = "",
          )
          _state.update {
            it.copy(
              isBusy = false,
              otpInput = "",
              otpErrorMessage = null,
              statusMessage = "OTP submitted! Applying generated password & checking completion…",
            )
          }
          applyGeneratedPasswordAndCheck(itemId)
        }
      }
    }
  }

  fun resendOtpForActiveClient(context: Context) {
    if (!networkChecker(context)) {
      _state.update { it.copy(resendStatusMessage = "No internet connection.") }
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update { it.copy(resendStatusMessage = "Open Live Verification on X to resend OTP.") }
      return
    }
    XAccountAutomationBridge.runResendOtpClick(webView) { clicked ->
      _state.update {
        it.copy(
          activeOtpStatus = if (clicked) BulkOtpStatus.OTP_SENT else it.activeOtpStatus,
          resendStatusMessage =
            if (clicked) "Resend requested on X. Check the client's email inbox."
            else "Resend button not visible right now. Open Live Verification on X.",
        )
      }
    }
  }

  fun checkAndFinalizeActiveClient(context: Context) {
    val activeId = _state.value.activeQueueItemId ?: return
    if (!networkChecker(context)) {
      _state.update { it.copy(lastError = "No internet connection. Try again.") }
      return
    }
    if (webViewController.isXSessionConnected()) {
      completeActiveItemAndAdvance(activeId)
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(lastError = "Open Live Verification on X to finish verification before completing.")
      }
      return
    }
    _state.update { it.copy(isBusy = true, lastError = null) }
    XAccountAutomationBridge.inspectCurrentPage(webView) { result ->
      when {
        result.looksCompleted || webViewController.isXSessionConnected() -> {
          completeActiveItemAndAdvance(activeId)
        }
        result.hasCaptchaChallenge -> {
          _state.update {
            it.copy(
              isBusy = false,
              isCaptchaChallengeActive = true,
              lastError = "CAPTCHA/verification is still pending on X.",
            )
          }
        }
        result.hasPasswordField -> {
          applyGeneratedPasswordAndCheck(activeId)
        }
        else -> {
          _state.update {
            it.copy(
              isBusy = false,
              lastError = "Account creation is not verified complete yet. Finish verification on X first.",
            )
          }
        }
      }
    }
  }

  private fun applyGeneratedPasswordAndCheck(itemId: String) {
    val repo = bulkRepository ?: return
    val webView = webViewController.webView ?: return
    if (!XAccountAutomationBridge.isTrustedAccountHost(webView.url)) return

    scope.launch {
      val password = repo.decryptQueueItemPassword(itemId) ?: return@launch
      XAccountAutomationBridge.runPasswordAndContinueStep(webView, password) { result ->
        when {
          result.looksCompleted || webViewController.isXSessionConnected() -> {
            completeActiveItemAndAdvance(itemId)
          }
          result.hasCaptchaChallenge -> {
            _state.update {
              it.copy(
                isBusy = false,
                isCaptchaChallengeActive = true,
                lastError = "Complete verification challenge in Live Verification.",
              )
            }
          }
          result.pageErrorText.isNotBlank() -> failItem(itemId, result.pageErrorText)
          else -> {
            _state.update {
              it.copy(
                isBusy = false,
                statusMessage = "Password step updated. Finish any remaining prompt on X, then tap Verify Completion.",
              )
            }
          }
        }
      }
    }
  }

  private fun completeActiveItemAndAdvance(itemId: String) {
    val repo = bulkRepository ?: return
    val clientRepo = clientAccountRepository
    scope.launch {
      val entity = repo.getQueueItemEntity(itemId) ?: return@launch
      var detectedUsername: String? = null
      val webView = webViewController.webView
      if (webView != null && XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
        XAccountAutomationBridge.extractActiveUsername(webView) { handle ->
          detectedUsername = handle
        }
        delay(200L)
      }
      val finalUsername =
        UsernameNormalizer.normalize(detectedUsername.orEmpty()).ifBlank { entity.username }

      var linkedClientId = entity.linkedClientId
      var createdAccount: ClientAccount? = null
      if (clientRepo != null) {
        val existingByEmail =
          clientRepo.state.value.clients.firstOrNull {
            it.email.equals(entity.email, ignoreCase = true)
          }
        createdAccount =
          if (existingByEmail != null) {
            clientRepo.updateClient(
              clientId = existingByEmail.id,
              clientName = entity.displayName.ifBlank { existingByEmail.clientName },
              username = finalUsername.ifBlank { existingByEmail.username },
              email = entity.email,
              notes = existingByEmail.notes,
            ) ?: existingByEmail
          } else {
            clientRepo.addClient(
              clientName = entity.displayName.ifBlank { finalUsername.ifBlank { "Client #${entity.clientNumber}" } },
              username = finalUsername.ifBlank { "client${entity.clientNumber}" },
              email = entity.email,
              notes = "Created via XFlow Bulk Queue (#${entity.clientNumber})",
            )
          }
        linkedClientId = createdAccount.id
        onClientAutoCreated(createdAccount)
      }

      if (linkedClientId != null) {
        repo.linkQueueItemToClient(
          queueItemId = itemId,
          clientId = linkedClientId,
          finalUsername = finalUsername,
        )
      } else {
        repo.updateQueueItemState(
          itemId = itemId,
          queueStatus = BulkQueueStatus.COMPLETED,
          otpStatus = BulkOtpStatus.VERIFIED,
          accountCreationStatus = ClientAccountStatus.CREATED,
          username = finalUsername,
          lastError = "",
        )
      }

      val nextReady = repo.getNextReadyQueueItem()
      _state.update {
        it.copy(
          isBusy = false,
          isQueueRunning = false,
          activeQueueItemId = nextReady?.id,
          activeClientNumber = nextReady?.clientNumber ?: 0,
          activeEmail = nextReady?.email.orEmpty(),
          otpInput = "",
          otpErrorMessage = null,
          lastError = null,
          isCaptchaChallengeActive = false,
          lastCompletedClientName = createdAccount?.clientName ?: entity.email,
          statusMessage =
            if (nextReady != null) {
              "Client #${entity.clientNumber} completed! Next ready: Client #${nextReady.clientNumber} (${nextReady.email})."
            } else {
              "Client #${entity.clientNumber} completed! All queue clients are finished."
            },
        )
      }
    }
  }

  private fun failItem(itemId: String, reason: String) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.updateQueueItemState(
        itemId = itemId,
        queueStatus = BulkQueueStatus.FAILED,
        lastError = reason,
      )
      _state.update {
        it.copy(
          isBusy = false,
          isQueueRunning = false,
          lastError = reason,
          statusMessage = "Client #${it.activeClientNumber} failed. Review error or tap Retry.",
        )
      }
    }
  }
}
