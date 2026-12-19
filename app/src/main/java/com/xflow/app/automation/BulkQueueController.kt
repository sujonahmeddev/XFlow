package com.xflow.app.automation

import android.content.Context
import com.xflow.app.data.AutomationInputValidator
import com.xflow.app.data.AutomationProfileDraft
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
import kotlinx.coroutines.Job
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
  val activeSendingOtp: Boolean = false,
  val activeResendCooldownSeconds: Int = 0,
  val otpInput: String = "",
  val otpErrorMessage: String? = null,
  val statusMessage: String = "",
  val lastError: String? = null,
  val isBusy: Boolean = false,
  val isCaptchaChallengeActive: Boolean = false,
  val isLiveVerificationOpen: Boolean = false,
  val resendStatusMessage: String? = null,
  val lastCompletedClientName: String? = null,
) {
  val isOtpInputActive: Boolean
    get() =
      activeOtpStatus == BulkOtpStatus.OTP_SENT ||
        activeOtpStatus == BulkOtpStatus.PENDING ||
        activeOtpStatus == BulkOtpStatus.VERIFYING ||
        activeOtpStatus == BulkOtpStatus.VERIFIED ||
        activeOtpStatus == BulkOtpStatus.FAILED
}

/**
 * Coordinates the persisted Bulk Account Creation Queue workflow:
 * - Processes strictly ONE client at a time (never keeps multiple concurrent OTP requests active)
 * - Uses each queue item's unique Android Keystore encrypted password
 * - Polls official X signup SPA transitions and only marks "OTP Sent" once confirmed by X
 * - Enforces a 30s resend cooldown and strict OTP isolation per client email
 * - Supports both Retry OTP and Retry Client on failed queue entries
 * - Auto-saves verified accounts to Client Account Manager and advances to the next READY client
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
  private var isPollingActive = false
  private var hasVerifiedOtpForActiveItem = false
  private var pollAttemptCount = 0
  private var pollJob: Job? = null
  private var cooldownJob: Job? = null
  private var verificationJob: Job? = null

  fun startOrNext(context: Context, specificItemId: String? = null) {
    val repo = bulkRepository ?: return
    // Never select a second item while an earlier client's flow is active.
    if (_state.value.isQueueRunning) {
      _state.update { it.copy(lastError = "Finish, pause, or cancel the active client first.") }
      return
    }
    // WebView cookies are shared across clients; an existing session cannot prove a new signup.
    if (webViewController.isXSessionConnected()) {
      _state.update { it.copy(lastError = "An X session is already active. A separate session is required before starting another client.") }
      return
    }
    verificationJob?.cancel()
    // Enforce single active OTP request lock
    if (_state.value.activeSendingOtp || isPollingActive) {
      return
    }
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          isBusy = false,
          activeSendingOtp = false,
          activeOtpStatus = BulkOtpStatus.REQUEST_FAILED,
          lastError = "No internet connection. Check your network and retry.",
          statusMessage = "Paused due to network error.",
        )
      }
      return
    }

    // Claim the in-memory lock before launching the database operation; repeated taps
    // must not select two READY clients concurrently.
    _state.update { it.copy(isQueueRunning = true, isBusy = true) }
    scope.launch {
      val item =
        if (specificItemId != null) {
          repo.getQueueItemEntity(specificItemId)?.let { entity ->
            repo.updateQueueItemState(
              itemId = entity.id,
              queueStatus = BulkQueueStatus.PROCESSING,
              otpStatus = BulkOtpStatus.SENDING_OTP,
              lastError = "",
            )
          }
        } else {
          repo.getNextReadyQueueItem()?.let { next ->
            repo.updateQueueItemState(
              itemId = next.id,
              queueStatus = BulkQueueStatus.PROCESSING,
              otpStatus = BulkOtpStatus.SENDING_OTP,
              lastError = "",
            )
          }
        }

      if (item == null) {
        _state.update {
          it.copy(
            isQueueRunning = false,
            isBusy = false,
            activeSendingOtp = false,
            activeQueueItemId = null,
            activeEmail = "",
            activeOtpStatus = BulkOtpStatus.NOT_STARTED,
            otpInput = "",
            statusMessage = "No READY clients remaining in the queue.",
          )
        }
        return@launch
      }

      if (_state.value.isPaused) {
        repo.updateQueueItemState(itemId = item.id, queueStatus = BulkQueueStatus.PAUSED)
        return@launch
      }
      cancelCooldownTimer()
      pollAttemptCount = 0
      isPollingActive = true
      awaitingSignupPageLoad = true
      hasVerifiedOtpForActiveItem = false

      // Reset OTP buffer strictly when activating a client so OTPs never leak across clients
      _state.update {
        it.copy(
          isQueueRunning = true,
          isPaused = false,
          activeQueueItemId = item.id,
          activeClientNumber = item.clientNumber,
          activeEmail = item.email,
          activeOtpStatus = BulkOtpStatus.SENDING_OTP,
          activeSendingOtp = true,
          activeResendCooldownSeconds = 0,
          otpInput = "",
          otpErrorMessage = null,
          resendStatusMessage = null,
          lastError = null,
          isBusy = true,
          isCaptchaChallengeActive = false,
          statusMessage = "Sending OTP request via X signup for Client #${item.clientNumber} (${item.email})…",
        )
      }

      scheduleLoadTimeout(item.id)
      webViewController.loadUrl(
        XAccountAutomationBridge.X_SIGNUP_URL,
        force = true,
        twoFactorContext = false,
      )
    }
  }

  fun sendOtpForActiveClient(context: Context, forceResend: Boolean = false) {
    val current = _state.value
    val activeId = current.activeQueueItemId ?: return
    if (current.isPaused || current.activeSendingOtp || isPollingActive) return
    if (forceResend && current.activeResendCooldownSeconds > 0 && current.activeOtpStatus != BulkOtpStatus.REQUEST_FAILED) {
      _state.update {
        it.copy(resendStatusMessage = "Please wait ${current.activeResendCooldownSeconds}s before resending OTP.")
      }
      return
    }
    if (
      !forceResend &&
        (current.activeOtpStatus == BulkOtpStatus.OTP_SENT ||
          current.activeOtpStatus == BulkOtpStatus.PENDING)
    ) {
      _state.update {
        it.copy(resendStatusMessage = "OTP already requested for ${current.activeEmail}. Enter the code below.")
      }
      return
    }
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          activeOtpStatus = BulkOtpStatus.REQUEST_FAILED,
          resendStatusMessage = "No internet connection. Unable to send OTP.",
          lastError = "No internet connection.",
        )
      }
      return
    }

    val webView = webViewController.webView
    if (
      webView != null &&
        XAccountAutomationBridge.isTrustedAccountHost(webView.url) &&
        webView.url.orEmpty().contains("/i/flow/signup", ignoreCase = true)
    ) {
      pollAttemptCount = 0
      isPollingActive = true
      _state.update {
        it.copy(
          isQueueRunning = true,
          activeSendingOtp = true,
          activeOtpStatus = BulkOtpStatus.SENDING_OTP,
          isBusy = true,
          otpErrorMessage = null,
          resendStatusMessage = "Sending OTP request for ${it.activeEmail}…",
        )
      }
      if (forceResend) {
        XAccountAutomationBridge.runResendOtpClick(webView) { clicked ->
          if (clicked) {
            cancelPolling()
            startResendCooldown()
            scope.launch {
              bulkRepository?.updateQueueItemState(
                itemId = activeId,
                queueStatus = BulkQueueStatus.WAITING_OTP,
                otpStatus = BulkOtpStatus.PENDING,
                lastError = "",
              )
            }
            _state.update {
              it.copy(
                activeSendingOtp = false,
                isBusy = false,
                activeOtpStatus = BulkOtpStatus.PENDING,
                resendStatusMessage = "Resend action clicked; delivery is not confirmed. Check inbox.",
              )
            }
          } else {
            runAutofillPollForItem(activeId)
          }
        }
      } else {
        runAutofillPollForItem(activeId)
      }
    } else {
      startOrNext(context, specificItemId = activeId)
    }
  }

  fun retryOtpForItem(item: BulkQueueItemUi, context: Context) {
    val isDifferentItem = _state.value.activeQueueItemId != item.id
    if (isDifferentItem && (_state.value.isQueueRunning || _state.value.isPaused || _state.value.activeSendingOtp || isPollingActive)) {
      _state.update {
        it.copy(lastError = "Finish or pause the active client's OTP request first.")
      }
      return
    }
    _state.update {
      it.copy(
        activeQueueItemId = item.id,
        activeClientNumber = item.clientNumber,
        activeEmail = item.email,
        otpInput = if (isDifferentItem) "" else it.otpInput,
        otpErrorMessage = null,
        resendStatusMessage = null,
        activeOtpStatus = BulkOtpStatus.NOT_STARTED,
        activeResendCooldownSeconds = 0,
      )
    }
    sendOtpForActiveClient(context, forceResend = true)
  }

  fun pauseQueue() {
    verificationJob?.cancel()
    _state.update { it.copy(isPaused = true, isQueueRunning = false) }
    awaitingSignupPageLoad = false
    cancelPolling()
    val repo = bulkRepository ?: return
    scope.launch {
      repo.pauseActiveQueueItems()
      _state.update {
        it.copy(
          isQueueRunning = false,
          isPaused = true,
          isBusy = false,
          activeSendingOtp = false,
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
    if (_state.value.isQueueRunning || _state.value.isPaused || _state.value.activeSendingOtp || isPollingActive) {
      return
    }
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
    if (_state.value.activeQueueItemId == itemId) verificationJob?.cancel()
    val repo = bulkRepository ?: return
    scope.launch {
      repo.updateQueueItemState(
        itemId = itemId,
        queueStatus = BulkQueueStatus.CANCELLED,
        lastError = "",
      )
      if (_state.value.activeQueueItemId == itemId) {
        awaitingSignupPageLoad = false
        cancelPolling()
        cancelCooldownTimer()
        _state.update {
          it.copy(
            activeQueueItemId = null,
            activeEmail = "",
            activeOtpStatus = BulkOtpStatus.NOT_STARTED,
            activeSendingOtp = false,
            activeResendCooldownSeconds = 0,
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
    val isDifferentItem = _state.value.activeQueueItemId != item.id
    if (isDifferentItem && (_state.value.isQueueRunning || _state.value.isPaused)) {
      _state.update { it.copy(lastError = "Finish or cancel the active client before switching.") }
      return
    }
    _state.update {
      it.copy(
        activeQueueItemId = item.id,
        activeClientNumber = item.clientNumber,
        activeEmail = item.email,
        activeOtpStatus = if (isDifferentItem) item.otpStatus else it.activeOtpStatus,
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
      it.copy(
        otpInput = value,
        otpErrorMessage = null,
        resendStatusMessage = null,
        activeOtpStatus =
          if (it.activeOtpStatus == BulkOtpStatus.OTP_SENT && value.isNotBlank()) {
            BulkOtpStatus.PENDING
          } else {
            it.activeOtpStatus
          },
      )
    }
  }

  fun openLiveVerification() {
    _state.update { it.copy(isLiveVerificationOpen = true) }
  }

  fun closeLiveVerification() {
    _state.update { it.copy(isLiveVerificationOpen = false) }
  }

  fun onWebViewPageFinished(url: String) {
    if (!awaitingSignupPageLoad && !isPollingActive) return
    val activeId = _state.value.activeQueueItemId ?: return
    if (!XAccountAutomationBridge.isTrustedAccountHost(url)) {
      awaitingSignupPageLoad = false
      cancelPolling()
      failItem(activeId, "Blocked automation outside official X domain.", BulkOtpStatus.REQUEST_FAILED)
      return
    }
    if (awaitingSignupPageLoad) {
      awaitingSignupPageLoad = false
      pollJob?.cancel()
      pollAttemptCount = 0
      pollJob =
        scope.launch {
          delay(500L)
          if (isPollingActive) runAutofillPollForItem(activeId)
        }
    }
  }

  fun onWebViewUrlVisited(url: String) {
    if (!isPollingActive) return
    val activeId = _state.value.activeQueueItemId ?: return
    if (XAccountAutomationBridge.isOfficialSignupUrl(url) && awaitingSignupPageLoad) {
      awaitingSignupPageLoad = false
      pollJob?.cancel()
      pollAttemptCount = 0
      pollJob =
        scope.launch {
          delay(500L)
          if (isPollingActive) runAutofillPollForItem(activeId)
        }
    }
  }

  fun onWebViewLoadError(description: String) {
    if (!awaitingSignupPageLoad && !isPollingActive) return
    val activeId = _state.value.activeQueueItemId ?: return
    awaitingSignupPageLoad = false
    cancelPolling()
    failItem(
      activeId,
      "X signup page failed to load (${description.ifBlank { "network error" }}). Tap Retry OTP.",
      BulkOtpStatus.REQUEST_FAILED,
    )
  }

  private fun scheduleLoadTimeout(itemId: String) {
    pollJob?.cancel()
    pollJob =
      scope.launch {
        delay(LOAD_TIMEOUT_MS)
        if (awaitingSignupPageLoad && isPollingActive && _state.value.activeQueueItemId == itemId) {
          awaitingSignupPageLoad = false
          cancelPolling()
          failItem(
            itemId,
            "X signup page timed out while loading. Check connection and tap Retry OTP.",
            BulkOtpStatus.REQUEST_FAILED,
          )
        }
      }
  }

  private fun runAutofillPollForItem(itemId: String) {
    val repo = bulkRepository ?: return
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      cancelPolling()
      failItem(
        itemId,
        "Official X signup page is not loaded. Open Live View or tap Retry OTP.",
        BulkOtpStatus.REQUEST_FAILED,
      )
      return
    }
    pollAttemptCount += 1
    scope.launch {
      val item = repo.getQueueItemEntity(itemId) ?: run {
        cancelPolling()
        return@launch
      }
      val decryptedPassword = repo.decryptQueueItemPassword(itemId)
      if (decryptedPassword.isNullOrEmpty()) {
        cancelPolling()
        failItem(itemId, "Could not decrypt this client's generated password.", BulkOtpStatus.REQUEST_FAILED)
        return@launch
      }
      val profileDraft =
        AutomationProfileDraft(
          displayName = item.displayName,
          username = item.username,
          birthYear = item.birthYear,
          birthMonth = item.birthMonth,
          birthDay = item.birthDay,
        )
      XAccountAutomationBridge.runOtpSendRequest(
        webView = webView,
        profile = profileDraft,
        email = item.email,
        defaultPassword = decryptedPassword,
        clickPrimaryWhenReady = true,
      ) { result ->
        handleAutofillResult(itemId, result)
      }
    }
  }

  private fun scheduleNextPoll(itemId: String, delayMs: Long = POLL_INTERVAL_MS) {
    pollJob?.cancel()
    pollJob =
      scope.launch {
        delay(delayMs)
        if (isPollingActive && _state.value.activeQueueItemId == itemId) {
          runAutofillPollForItem(itemId)
        }
      }
  }

  private fun handleAutofillResult(itemId: String, result: AutomationInspectionResult) {
    if (_state.value.activeQueueItemId != itemId || _state.value.isPaused) return
    val repo = bulkRepository ?: return
    when {
      !result.isAllowedHost -> {
        cancelPolling()
        failItem(itemId, "Blocked automation outside official X domain.", BulkOtpStatus.REQUEST_FAILED)
      }
      result.isLoginPage && !result.hasNameField && !result.hasBirthDateSelects -> {
        cancelPolling()
        failItem(
          itemId,
          "X opened the Login Page instead of the Signup Page. Open Live View and navigate to Signup.",
          BulkOtpStatus.REQUEST_FAILED,
        )
      }
      hasVerifiedOtpForActiveItem && result.isAllowedHost && result.hasAuthenticatedHomeIndicators -> {
        cancelPolling()
        completeActiveItemAndAdvance(itemId)
      }
      result.hasCaptchaChallenge -> {
        cancelPolling()
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.FAILED,
            otpStatus = BulkOtpStatus.REQUEST_FAILED,
            lastError = "Human verification/CAPTCHA required before OTP.",
          )
          _state.update {
            it.copy(
              isBusy = false,
              activeSendingOtp = false,
              activeOtpStatus = BulkOtpStatus.REQUEST_FAILED,
              isCaptchaChallengeActive = true,
              statusMessage = "Complete verification in Live View, then tap Retry OTP.",
              lastError = "Manual verification required before continuing.",
            )
          }
        }
      }
      result.pageErrorText.isNotBlank() -> {
        cancelPolling()
        failItem(itemId, result.pageErrorText, BulkOtpStatus.REQUEST_FAILED)
      }
      // ONLY confirm OTP Sent when X actually exposes the OTP input or confirmation text!
      result.hasOtpField || result.otpConfirmationDetected -> {
        cancelPolling()
        startResendCooldown()
        scope.launch {
          repo.updateQueueItemState(
            itemId = itemId,
            queueStatus = BulkQueueStatus.WAITING_OTP,
            otpStatus = BulkOtpStatus.PENDING,
            lastError = "",
          )
          _state.update {
            it.copy(
              isBusy = false,
              activeSendingOtp = false,
              isCaptchaChallengeActive = false,
              activeOtpStatus = BulkOtpStatus.PENDING,
              resendStatusMessage = null,
              lastError = null,
              statusMessage = "X shows the OTP step. Check the inbox; delivery is not confirmed.",
            )
          }
        }
      }
      result.clickedCreateAccount || result.clickedUseEmail || result.clickedPrimaryAction -> {
        if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          scheduleNextPoll(itemId, delayMs = STEP_TRANSITION_DELAY_MS)
        } else {
          cancelPolling()
          failItem(
            itemId,
            "X did not confirm the OTP screen yet. Check Live View and tap Retry OTP.",
            BulkOtpStatus.REQUEST_FAILED,
          )
        }
      }
      else -> {
        if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          scheduleNextPoll(itemId, delayMs = POLL_INTERVAL_MS)
        } else {
          cancelPolling()
          failItem(
            itemId,
            "Could not complete OTP request automatically. Open Live View or tap Retry OTP.",
            BulkOtpStatus.REQUEST_FAILED,
          )
        }
      }
    }
  }

  fun submitOtpForActiveClient(context: Context, expectedItemId: String) {
    val current = _state.value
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
      _state.update {
        it.copy(
          activeOtpStatus = BulkOtpStatus.FAILED,
          otpErrorMessage = "Invalid OTP format. Check the code and retry.",
        )
      }
      return
    }
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          activeOtpStatus = BulkOtpStatus.FAILED,
          otpErrorMessage = "No internet connection. Check network and retry.",
        )
      }
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(
          activeOtpStatus = BulkOtpStatus.FAILED,
          otpErrorMessage = "Open Live View on X first so OTP can be submitted safely.",
        )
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
    if (_state.value.activeQueueItemId != itemId || _state.value.isPaused) return
    val repo = bulkRepository ?: return
    when {
      !result.isAllowedHost -> {
        scope.launch {
          repo.updateQueueItemState(itemId, otpStatus = BulkOtpStatus.FAILED, lastError = "Untrusted host.")
          _state.update {
            it.copy(
              isBusy = false,
              activeOtpStatus = BulkOtpStatus.FAILED,
              otpErrorMessage = "Blocked submission outside X.",
            )
          }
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
              activeOtpStatus = BulkOtpStatus.PENDING,
              isCaptchaChallengeActive = true,
              otpErrorMessage = "Complete the CAPTCHA/verification on X Live View, then continue.",
            )
          }
        }
      }
      !result.filledOtp -> {
        scope.launch {
          repo.updateQueueItemState(itemId, otpStatus = BulkOtpStatus.FAILED)
          _state.update {
            it.copy(
              isBusy = false,
              activeOtpStatus = BulkOtpStatus.FAILED,
              otpErrorMessage = "OTP input field was not found yet. Open Live View or tap Retry OTP.",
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
              activeOtpStatus = BulkOtpStatus.FAILED,
              otpErrorMessage = "Verification failed: ${result.pageErrorText}",
            )
          }
        }
      }
      !result.clickedPrimaryAction -> {
        failItem(itemId, "Could not submit the code. Open Live View and retry.", BulkOtpStatus.FAILED)
      }
      else -> {
        val webView = webViewController.webView
        if (webView == null) {
          failItem(itemId, "Verification was not confirmed. Open Live View and retry.", BulkOtpStatus.FAILED)
          return
        }
        verificationJob?.cancel()
        verificationJob = scope.launch {
          val observed = OtpVerificationObserver.observe(webView)
          if (_state.value.activeQueueItemId != itemId || _state.value.isPaused) return@launch
          when (observed?.let { OtpVerificationObserver.classify(it) }) {
            OtpVerificationObserver.Outcome.VERIFIED -> {
              hasVerifiedOtpForActiveItem = true
              repo.updateQueueItemState(
                itemId = itemId,
                queueStatus = BulkQueueStatus.PROCESSING,
                otpStatus = BulkOtpStatus.VERIFIED,
                lastError = "",
              )
              if (_state.value.activeQueueItemId != itemId || _state.value.isPaused) return@launch
              _state.update {
                it.copy(isBusy = false, activeOtpStatus = BulkOtpStatus.VERIFIED,
                  otpInput = "", otpErrorMessage = null,
                  statusMessage = "Verification step confirmed. Continuing signup…")
              }
              applyGeneratedPasswordAndCheck(itemId)
            }
            OtpVerificationObserver.Outcome.CHALLENGE -> {
              _state.update { it.copy(isBusy = false, activeOtpStatus = BulkOtpStatus.FAILED,
                isCaptchaChallengeActive = true,
                otpErrorMessage = "Complete the challenge in Live View, then retry.") }
            }
            OtpVerificationObserver.Outcome.ERROR ->
              failItem(itemId, "Verification failed: ${observed?.pageErrorText.orEmpty()}", BulkOtpStatus.FAILED)
            else -> failItem(itemId, "Verification was not confirmed. Check Live View and retry.", BulkOtpStatus.FAILED)
          }
        }
      }
    }
  }

  fun resendOtpForActiveClient(context: Context) {
    sendOtpForActiveClient(context = context, forceResend = true)
  }

  fun checkAndFinalizeActiveClient(context: Context) {
    val activeId = _state.value.activeQueueItemId ?: return
    if (!networkChecker(context)) {
      _state.update { it.copy(lastError = "No internet connection. Try again.") }
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(lastError = "Open Live View on X to finish verification before completing.")
      }
      return
    }
    _state.update { it.copy(isBusy = true, lastError = null) }
    XAccountAutomationBridge.inspectCurrentPage(webView) { result ->
      when {
        result.hasAuthenticatedHomeIndicators && result.isAllowedHost -> {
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
          result.hasAuthenticatedHomeIndicators && result.isAllowedHost -> {
            completeActiveItemAndAdvance(itemId)
          }
          result.hasCaptchaChallenge -> {
            _state.update {
              it.copy(
                isBusy = false,
                isCaptchaChallengeActive = true,
                lastError = "Complete verification challenge in Live View.",
              )
            }
          }
          result.pageErrorText.isNotBlank() -> failItem(itemId, result.pageErrorText, BulkOtpStatus.FAILED)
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
    if (!hasVerifiedOtpForActiveItem || _state.value.activeQueueItemId != itemId || _state.value.isPaused) {
      _state.update { it.copy(isBusy = false, lastError = "Signup completion and verification have not been confirmed for this client.") }
      return
    }
    val repo = bulkRepository ?: return
    val clientRepo = clientAccountRepository
    cancelCooldownTimer()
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
          activeSendingOtp = false,
          isQueueRunning = false,
          activeQueueItemId = nextReady?.id,
          activeClientNumber = nextReady?.clientNumber ?: 0,
          activeEmail = nextReady?.email.orEmpty(),
          activeOtpStatus = if (nextReady != null) BulkOtpStatus.NOT_STARTED else BulkOtpStatus.VERIFIED,
          activeResendCooldownSeconds = 0,
          otpInput = "",
          otpErrorMessage = null,
          lastError = null,
          isCaptchaChallengeActive = false,
          lastCompletedClientName = createdAccount?.clientName ?: entity.email,
          statusMessage =
            if (nextReady != null) {
              "Client #${entity.clientNumber} completed! Next ready: Client #${nextReady.clientNumber} (${nextReady.email}). Tap Send OTP or Start."
            } else {
              "Client #${entity.clientNumber} completed! All queue clients are finished."
            },
        )
      }
    }
  }

  private fun failItem(
    itemId: String,
    reason: String,
    otpStatus: BulkOtpStatus = BulkOtpStatus.REQUEST_FAILED,
  ) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.updateQueueItemState(
        itemId = itemId,
        queueStatus = BulkQueueStatus.FAILED,
        otpStatus = otpStatus,
        lastError = reason,
      )
      _state.update {
        it.copy(
          isBusy = false,
          activeSendingOtp = false,
          isQueueRunning = false,
          activeOtpStatus = otpStatus,
          lastError = reason,
          statusMessage = "Client #${it.activeClientNumber} failed. Tap Retry OTP or Retry Client.",
        )
      }
    }
  }

  private fun cancelPolling() {
    isPollingActive = false
    pollJob?.cancel()
    pollJob = null
  }

  private fun startResendCooldown() {
    cooldownJob?.cancel()
    _state.update { it.copy(activeResendCooldownSeconds = RESEND_COOLDOWN_SECONDS) }
    cooldownJob =
      scope.launch {
        for (sec in (RESEND_COOLDOWN_SECONDS - 1) downTo 0) {
          delay(1_000L)
          _state.update { it.copy(activeResendCooldownSeconds = sec) }
        }
      }
  }

  private fun cancelCooldownTimer() {
    cooldownJob?.cancel()
    cooldownJob = null
  }

  companion object {
    private const val MAX_POLL_ATTEMPTS = 18
    private const val POLL_INTERVAL_MS = 650L
    private const val STEP_TRANSITION_DELAY_MS = 900L
    private const val LOAD_TIMEOUT_MS = 18_000L
    private const val RESEND_COOLDOWN_SECONDS = 30
  }
}
