package com.xflow.app.automation

import android.content.Context
import com.xflow.app.data.AccountCreationError
import com.xflow.app.data.AccountCreationStage
import com.xflow.app.data.AccountCreationUiState
import com.xflow.app.data.AutomationInputValidator
import com.xflow.app.data.AutomationProfileDraft
import com.xflow.app.data.BulkClientRepository
import com.xflow.app.data.BulkOtpStatus
import com.xflow.app.data.ClientAccount
import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.ClientAccountStatus
import com.xflow.app.data.DefaultPasswordStore
import com.xflow.app.data.RandomPasswordGenerator
import com.xflow.app.data.SetupCompletionStatus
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

/**
 * Coordinates the Single Account Creation workflow:
 * - Generates a unique per-account Random Password ending with today's local day (-DD)
 * - Checks for duplicate emails before starting or requesting OTP
 * - Supports both explicit Send OTP button and automatic signup flow polling across React SPA steps
 * - Prevents unnecessary duplicate OTP requests for the same email while enforcing a 30s resend cooldown
 * - Never shows "OTP Sent" until X actually exposes the OTP field or confirmation banner
 * - Advances cleanly after OTP verification and auto-saves verified accounts into Client Account Manager
 */
class AccountCreationController(
  private val scope: CoroutineScope,
  private val passwordStore: DefaultPasswordStore?,
  private val webViewController: XWebViewController,
  private val clientAccountRepository: ClientAccountRepository? = null,
  private val bulkClientRepository: BulkClientRepository? = null,
  private val networkChecker: (Context) -> Boolean = { isNetworkAvailable(it) },
  private val onClientAutoCreated: (ClientAccount) -> Unit = {},
) {
  private val _state = MutableStateFlow(createInitialState())
  val state: StateFlow<AccountCreationUiState> = _state.asStateFlow()

  private var awaitingSignupPageLoad = false
  private var isPollingActive = false
  private var pollAttemptCount = 0
  private var pollJob: Job? = null
  private var cooldownJob: Job? = null

  private fun createInitialState(): AccountCreationUiState {
    val day = RandomPasswordGenerator.currentLocalDaySuffix()
    val generated =
      runCatching { RandomPasswordGenerator.generate(daySuffix = day) }.getOrDefault("")
    return AccountCreationUiState(
      generatedPassword = generated,
      passwordDaySuffix = day,
      profileDraft = AutomationProfileDraft.generateDefault(),
    )
  }

  fun ensureGeneratedPassword(): String {
    val current = _state.value.generatedPassword
    if (current.isNotBlank()) return current
    return regeneratePassword()
  }

  fun regeneratePassword(): String {
    val day = RandomPasswordGenerator.currentLocalDaySuffix()
    val prev = _state.value.generatedPassword
    val existing = if (prev.isNotBlank()) setOf(prev) else emptySet()
    val fresh =
      runCatching {
        RandomPasswordGenerator.generate(daySuffix = day, existingPasswords = existing)
      }.getOrNull()
    if (fresh.isNullOrBlank()) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          error = AccountCreationError.PasswordGenerationFailed,
        )
      }
      return ""
    }
    _state.update {
      it.copy(
        generatedPassword = fresh,
        passwordDaySuffix = day,
        error = if (it.error == AccountCreationError.PasswordGenerationFailed) null else it.error,
      )
    }
    return fresh
  }

  fun onEmailChanged(value: String) {
    val trimmedNew = value.trim()
    _state.update { current ->
      val emailChanged = !trimmedNew.equals(current.otpSentForEmail, ignoreCase = true)
      val resetOtp =
        emailChanged &&
          current.otpSentForEmail.isNotBlank() &&
          current.otpStatus != BulkOtpStatus.VERIFIED
      if (resetOtp) {
        cancelCooldownTimer()
      }
      current.copy(
        email = value,
        emailError = false,
        otpSentForEmail = if (resetOtp) "" else current.otpSentForEmail,
        otpStatus = if (resetOtp) BulkOtpStatus.NOT_STARTED else current.otpStatus,
        otpStatusMessage = if (resetOtp) "" else current.otpStatusMessage,
        otpResendCooldownSeconds = if (resetOtp) 0 else current.otpResendCooldownSeconds,
        error =
          if (
            current.error == AccountCreationError.EmailEmpty ||
              current.error == AccountCreationError.EmailInvalid ||
              current.error == AccountCreationError.DuplicateEmail
          ) null else current.error,
      )
    }
  }

  fun onOtpChanged(value: String) {
    _state.update {
      it.copy(
        otpCode = value,
        otpError = false,
        otpStatus =
          if (it.otpStatus == BulkOtpStatus.OTP_SENT && value.isNotBlank()) {
            BulkOtpStatus.PENDING
          } else {
            it.otpStatus
          },
        otpStatusMessage =
          if (it.otpStatus == BulkOtpStatus.FAILED) "" else it.otpStatusMessage,
        error =
          if (
            it.error == AccountCreationError.OtpEmpty ||
              it.error == AccountCreationError.OtpInvalid
          ) null else it.error,
      )
    }
  }

  fun onDisplayNameChanged(value: String) {
    _state.update { it.copy(profileDraft = it.profileDraft.copy(displayName = value)) }
  }

  fun onUsernameChanged(value: String) {
    _state.update { it.copy(profileDraft = it.profileDraft.copy(username = value)) }
  }

  fun regenerateProfileDraft() {
    _state.update { it.copy(profileDraft = AutomationProfileDraft.generateDefault()) }
  }

  fun openLiveWebViewSheet() {
    _state.update { it.copy(isLiveWebViewSheetOpen = true) }
  }

  fun closeLiveWebViewSheet() {
    _state.update { it.copy(isLiveWebViewSheetOpen = false) }
  }

  fun resetFlow() {
    awaitingSignupPageLoad = false
    isPollingActive = false
    pollAttemptCount = 0
    pollJob?.cancel()
    pollJob = null
    cancelCooldownTimer()
    _state.value = createInitialState()
  }

  fun startAccountCreation(context: Context) {
    sendOtpRequest(context = context, forceResend = false)
  }

  /**
   * Validates email/password/network, opens X signup if needed, fills the form across SPA transitions,
   * and triggers the supported X signup Next/Continue/Sign-up action to request an Email OTP.
   */
  fun sendOtpRequest(context: Context, forceResend: Boolean = false) {
    val current = _state.value
    val trimmedEmail = current.email.trim()
    if (trimmedEmail.isEmpty()) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          emailError = true,
          error = AccountCreationError.EmailEmpty,
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }
    if (!AutomationInputValidator.isValidEmail(trimmedEmail)) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          emailError = true,
          error = AccountCreationError.EmailInvalid,
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    // Duplicate email prevention against Client Account Manager
    val duplicateExists =
      clientAccountRepository?.state?.value?.clients?.any {
        it.email.equals(trimmedEmail, ignoreCase = true)
      } == true
    if (duplicateExists) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          emailError = true,
          error = AccountCreationError.DuplicateEmail,
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    // Duplicate OTP request guard for the exact same email
    if (current.otpSending || isPollingActive) {
      return
    }
    if (
      !forceResend &&
        current.otpSentForEmail.equals(trimmedEmail, ignoreCase = true) &&
        (current.otpStatus == BulkOtpStatus.OTP_SENT ||
          current.otpStatus == BulkOtpStatus.PENDING)
    ) {
      _state.update {
        it.copy(
          otpStatusMessage =
            "OTP already requested for $trimmedEmail. Enter the code or use Resend OTP after cooldown.",
        )
      }
      return
    }

    // Cooldown guard when resending
    if (forceResend && current.otpResendCooldownSeconds > 0 && current.otpStatus != BulkOtpStatus.REQUEST_FAILED) {
      _state.update {
        it.copy(
          otpStatusMessage =
            "Please wait ${current.otpResendCooldownSeconds}s before requesting another OTP.",
        )
      }
      return
    }

    // Ensure unique per-account generated password ending with -DD
    val passwordToUse = current.generatedPassword.ifBlank { regeneratePassword() }
    if (passwordToUse.isBlank()) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.REQUEST_FAILED,
          error = AccountCreationError.PasswordGenerationFailed,
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.REQUEST_FAILED,
          otpStatusMessage = "No internet connection. Check your network and retry.",
          error = AccountCreationError.NetworkError,
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    pollJob?.cancel()
    pollAttemptCount = 0
    isPollingActive = true

    _state.update {
      it.copy(
        stage = AccountCreationStage.OPENING_SIGNUP,
        generatedPassword = passwordToUse,
        otpStatus = BulkOtpStatus.SENDING_OTP,
        otpStatusMessage = "Sending OTP request via X signup for $trimmedEmail…",
        otpSending = true,
        createdClientId = null,
        createdClientName = null,
        error = null,
        emailError = false,
        otpError = false,
        isBusy = true,
        isVerificationChallengeActive = false,
        filledFieldsSummary = emptyList(),
        statusMessage = "Loading official X signup form…",
      )
    }

    val webView = webViewController.webView
    if (webView == null) {
      awaitingSignupPageLoad = true
      scheduleLoadTimeout()
      webViewController.loadUrl(
        XAccountAutomationBridge.X_SIGNUP_URL,
        force = true,
        twoFactorContext = false,
      )
      return
    }

    val currentUrl = webView.url.orEmpty()
    if (
      XAccountAutomationBridge.isTrustedAccountHost(currentUrl) &&
        currentUrl.contains("/i/flow/signup", ignoreCase = true)
    ) {
      if (forceResend) {
        // If already on the OTP step, try X's resend control first before falling back to full form flow
        XAccountAutomationBridge.runResendOtpClick(webView) { clicked ->
          if (clicked) {
            isPollingActive = false
            startResendCooldown()
            _state.update {
              it.copy(
                stage = AccountCreationStage.AWAITING_EMAIL_OTP,
                otpStatus = BulkOtpStatus.OTP_SENT,
                otpSentForEmail = trimmedEmail,
                otpSending = false,
                isBusy = false,
                error = null,
                otpStatusMessage = "OTP resend requested for $trimmedEmail. Check your email inbox.",
              )
            }
          } else {
            runAutofillPollStep()
          }
        }
      } else {
        runAutofillPollStep()
      }
    } else {
      awaitingSignupPageLoad = true
      scheduleLoadTimeout()
      webViewController.loadUrl(
        XAccountAutomationBridge.X_SIGNUP_URL,
        force = true,
        twoFactorContext = false,
      )
    }
  }

  fun onWebViewPageFinished(url: String) {
    if (!awaitingSignupPageLoad && !isPollingActive) return
    if (!XAccountAutomationBridge.isTrustedAccountHost(url)) {
      cancelPolling()
      awaitingSignupPageLoad = false
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.REQUEST_FAILED,
          otpStatusMessage = "Unexpected destination outside official X domain.",
          error = AccountCreationError.CreationFailed("Unexpected destination host."),
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }
    if (awaitingSignupPageLoad) {
      awaitingSignupPageLoad = false
      pollJob?.cancel()
      if (webViewController.isXSessionConnected()) {
        cancelPolling()
        completeAndSaveClient()
        return
      }
      pollAttemptCount = 0
      pollJob =
        scope.launch {
          delay(500L)
          if (isPollingActive) runAutofillPollStep()
        }
    }
  }

  fun onWebViewUrlVisited(url: String) {
    if (!isPollingActive) return
    if (url.contains("/home", ignoreCase = true) && webViewController.isXSessionConnected()) {
      cancelPolling()
      completeAndSaveClient()
    } else if (url.contains("/i/flow/signup", ignoreCase = true) && awaitingSignupPageLoad) {
      awaitingSignupPageLoad = false
      pollJob?.cancel()
      pollAttemptCount = 0
      pollJob =
        scope.launch {
          delay(500L)
          if (isPollingActive) runAutofillPollStep()
        }
    }
  }

  fun onWebViewLoadError(description: String) {
    if (!awaitingSignupPageLoad && !isPollingActive) return
    awaitingSignupPageLoad = false
    cancelPolling()
    _state.update {
      it.copy(
        stage = AccountCreationStage.ERROR,
        otpStatus = BulkOtpStatus.REQUEST_FAILED,
        otpStatusMessage = "Could not load X signup page (${description.ifBlank { "network error" }}). Tap Retry OTP.",
        error = AccountCreationError.NetworkError,
        isBusy = false,
        otpSending = false,
      )
    }
  }

  fun submitOtpVerification(context: Context) {
    val current = _state.value
    val cleanedOtp = current.otpCode.trim()
    if (cleanedOtp.isEmpty()) {
      _state.update {
        it.copy(
          otpError = true,
          error = AccountCreationError.OtpEmpty,
          isBusy = false,
        )
      }
      return
    }
    if (!AutomationInputValidator.isValidOtp(cleanedOtp)) {
      _state.update {
        it.copy(
          otpError = true,
          otpStatus = BulkOtpStatus.FAILED,
          error = AccountCreationError.OtpInvalid,
          otpStatusMessage = "Enter a valid verification code (digits/letters) and retry.",
          isBusy = false,
        )
      }
      return
    }
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.FAILED,
          otpStatusMessage = "No internet connection. Unable to verify OTP.",
          error = AccountCreationError.NetworkError,
          isBusy = false,
        )
      }
      return
    }

    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(
          otpStatus = BulkOtpStatus.FAILED,
          error = AccountCreationError.FormElementNotFound,
          otpStatusMessage = "Open Live View on X first so OTP can be submitted safely.",
          isBusy = false,
        )
      }
      return
    }

    cancelPolling()
    _state.update {
      it.copy(
        stage = AccountCreationStage.VERIFYING_OTP,
        otpStatus = BulkOtpStatus.VERIFYING,
        otpStatusMessage = "Verifying OTP with X…",
        error = null,
        otpError = false,
        isBusy = true,
      )
    }

    XAccountAutomationBridge.runOtpSubmission(webView, cleanedOtp) { result ->
      handleOtpSubmissionResult(result)
    }
  }

  fun resendOtp(context: Context) {
    val current = _state.value
    if (current.otpResendCooldownSeconds > 0 && current.otpStatus != BulkOtpStatus.REQUEST_FAILED) {
      _state.update {
        it.copy(
          otpStatusMessage = "Please wait ${current.otpResendCooldownSeconds}s before resending OTP.",
        )
      }
      return
    }
    sendOtpRequest(context = context, forceResend = true)
  }

  fun applyDefaultPasswordAndContinue(context: Context) {
    if (!networkChecker(context)) {
      _state.update {
        it.copy(stage = AccountCreationStage.ERROR, error = AccountCreationError.NetworkError, isBusy = false)
      }
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(error = AccountCreationError.FormElementNotFound, isBusy = false)
      }
      return
    }

    _state.update {
      it.copy(
        stage = AccountCreationStage.COMPLETING_ACCOUNT,
        error = null,
        isBusy = true,
      )
    }

    scope.launch {
      val passwordToApply =
        _state.value.generatedPassword.ifBlank { passwordStore?.loadPassword().orEmpty() }
      if (passwordToApply.isEmpty()) {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            error = AccountCreationError.PasswordGenerationFailed,
            isBusy = false,
          )
        }
        return@launch
      }
      XAccountAutomationBridge.runPasswordAndContinueStep(webView, passwordToApply) { result ->
        handlePasswordStepResult(result)
      }
    }
  }

  fun checkOrResumeCurrentStep(context: Context) {
    if (!networkChecker(context)) {
      _state.update {
        it.copy(stage = AccountCreationStage.ERROR, error = AccountCreationError.NetworkError, isBusy = false)
      }
      return
    }
    if (webViewController.isXSessionConnected()) {
      completeAndSaveClient()
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(
          error = AccountCreationError.FormElementNotFound,
          isBusy = false,
        )
      }
      return
    }

    _state.update { it.copy(isBusy = true, error = null) }
    XAccountAutomationBridge.inspectCurrentPage(webView) { result ->
      when {
        result.looksCompleted || webViewController.isXSessionConnected() -> completeAndSaveClient()
        result.hasCaptchaChallenge -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.VERIFICATION_REQUIRED,
              isVerificationChallengeActive = true,
              error = AccountCreationError.VerificationPending,
              isBusy = false,
            )
          }
        }
        result.hasOtpField || result.otpConfirmationDetected -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.AWAITING_EMAIL_OTP,
              otpStatus = BulkOtpStatus.PENDING,
              otpSentForEmail = it.email.trim(),
              otpStatusMessage = "Waiting for 6-digit OTP input for ${it.email.trim()}.",
              isVerificationChallengeActive = false,
              error = null,
              isBusy = false,
            )
          }
        }
        result.hasPasswordField -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.COMPLETING_ACCOUNT,
              isVerificationChallengeActive = false,
              error = null,
              isBusy = false,
            )
          }
        }
        result.pageErrorText.isNotBlank() -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = result.pageErrorText,
              error = AccountCreationError.CreationFailed(result.pageErrorText),
              isBusy = false,
            )
          }
        }
        else -> {
          isPollingActive = true
          pollAttemptCount = 0
          runAutofillPollStep()
        }
      }
    }
  }

  private fun scheduleLoadTimeout() {
    pollJob?.cancel()
    pollJob =
      scope.launch {
        delay(LOAD_TIMEOUT_MS)
        if (awaitingSignupPageLoad && isPollingActive) {
          awaitingSignupPageLoad = false
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "X signup page timed out while loading. Check connection and tap Retry OTP.",
              error = AccountCreationError.NetworkError,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
  }

  private fun runAutofillPollStep() {
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      cancelPolling()
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.REQUEST_FAILED,
          otpStatusMessage = "X signup page is unavailable. Open Live View and tap Retry OTP.",
          error = AccountCreationError.FormElementNotFound,
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    pollAttemptCount += 1
    _state.update {
      it.copy(
        stage = AccountCreationStage.AUTOFILLING_DETAILS,
        otpStatus = BulkOtpStatus.SENDING_OTP,
        otpSending = true,
        isBusy = true,
        error = null,
        statusMessage = "Detecting X signup form & preparing OTP request…",
      )
    }

    scope.launch {
      val snapshot = _state.value
      val passwordToFill =
        snapshot.generatedPassword.ifBlank { passwordStore?.loadPassword().orEmpty() }
      XAccountAutomationBridge.runOtpSendRequest(
        webView = webView,
        profile = snapshot.profileDraft,
        email = snapshot.email,
        defaultPassword = passwordToFill.ifBlank { null },
        clickPrimaryWhenReady = true,
      ) { result ->
        handleAutofillResult(result)
      }
    }
  }

  private fun scheduleNextPoll(delayMs: Long = POLL_INTERVAL_MS) {
    pollJob?.cancel()
    pollJob =
      scope.launch {
        delay(delayMs)
        if (isPollingActive) {
          runAutofillPollStep()
        }
      }
  }

  private fun handleAutofillResult(result: AutomationInspectionResult) {
    if (!result.isAllowedHost) {
      cancelPolling()
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.REQUEST_FAILED,
          error = AccountCreationError.CreationFailed("Blocked automation outside official X domain."),
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    val filled = buildList {
      if (result.filledName) add("Name")
      if (result.filledEmail) add("Email")
      if (result.filledUsername) add("Username")
      if (result.filledBirthDate) add("Birth Date")
      if (result.filledPassword) add("Generated Password")
    }

    when {
      result.looksCompleted || webViewController.isXSessionConnected() -> {
        cancelPolling()
        completeAndSaveClient()
      }
      result.hasCaptchaChallenge -> {
        cancelPolling()
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            otpStatus = BulkOtpStatus.REQUEST_FAILED,
            otpStatusMessage = "X requires human verification (CAPTCHA) before sending OTP. Complete it in Live View, then tap Retry OTP.",
            isVerificationChallengeActive = true,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = AccountCreationError.VerificationPending,
            isBusy = false,
            otpSending = false,
          )
        }
      }
      result.pageErrorText.isNotBlank() -> {
        cancelPolling()
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            otpStatus = BulkOtpStatus.REQUEST_FAILED,
            otpStatusMessage = result.pageErrorText,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = AccountCreationError.CreationFailed(result.pageErrorText),
            isBusy = false,
            otpSending = false,
          )
        }
      }
      // ONLY report OTP Sent when X actually shows the OTP field or confirmation banner!
      result.hasOtpField || result.otpConfirmationDetected -> {
        cancelPolling()
        startResendCooldown()
        val targetEmail = _state.value.email.trim()
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            otpStatus = BulkOtpStatus.OTP_SENT,
            otpSentForEmail = targetEmail,
            otpStatusMessage = "OTP Sent to $targetEmail. Enter the 6-digit code below and tap Verify & Continue.",
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = null,
            isBusy = false,
            otpSending = false,
          )
        }
      }
      result.hasPasswordField -> {
        cancelPolling()
        _state.update {
          it.copy(
            stage = AccountCreationStage.COMPLETING_ACCOUNT,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = null,
            isBusy = false,
            otpSending = false,
          )
        }
      }
      result.clickedCreateAccount || result.clickedUseEmail || result.clickedPrimaryAction -> {
        // SPA is transitioning to the next signup step; poll until OTP confirmation appears
        _state.update {
          it.copy(
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            otpStatusMessage = "Submitting signup step to X to request OTP…",
          )
        }
        if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          scheduleNextPoll(delayMs = STEP_TRANSITION_DELAY_MS)
        } else {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "X did not confirm the OTP screen yet. Open Live View to finish or tap Retry OTP.",
              error = AccountCreationError.OtpSendFailed,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
      result.pageStage == "LOADING" || !result.foundAnyField -> {
        if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          scheduleNextPoll(delayMs = POLL_INTERVAL_MS)
        } else {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Signup form did not finish loading in time. Check X in Live View or tap Retry OTP.",
              error = AccountCreationError.FormElementNotFound,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
      result.filledEmail && !result.hasContinueButton -> {
        // Form fields filled, waiting for X to enable Next/Continue button (e.g. validation or DOB)
        _state.update {
          it.copy(
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            otpStatusMessage = "Waiting for X to enable the Continue/Next button…",
          )
        }
        if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          scheduleNextPoll(delayMs = POLL_INTERVAL_MS)
        } else {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Email was filled, but X kept Continue disabled. Review fields in Live View and tap Retry OTP.",
              error = AccountCreationError.OtpSendFailed,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
      else -> {
        if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          scheduleNextPoll(delayMs = POLL_INTERVAL_MS)
        } else {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Could not complete OTP request automatically. Open Live View on X or tap Retry OTP.",
              filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
              error = AccountCreationError.OtpSendFailed,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
    }
  }

  private fun handleOtpSubmissionResult(result: AutomationInspectionResult) {
    when {
      !result.isAllowedHost -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            otpStatus = BulkOtpStatus.FAILED,
            error = AccountCreationError.CreationFailed("Blocked OTP submission outside official X domain."),
            isBusy = false,
          )
        }
      }
      result.hasCaptchaChallenge -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            otpStatus = BulkOtpStatus.PENDING,
            isVerificationChallengeActive = true,
            error = AccountCreationError.VerificationPending,
            otpStatusMessage = "Complete the verification challenge in Live View, then continue.",
            isBusy = false,
          )
        }
      }
      !result.filledOtp -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            otpStatus = BulkOtpStatus.FAILED,
            error = AccountCreationError.FormElementNotFound,
            otpStatusMessage = "OTP input field not visible on X yet. Open Live View or tap Retry OTP.",
            isBusy = false,
          )
        }
      }
      result.pageErrorText.isNotBlank() -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            otpStatus = BulkOtpStatus.FAILED,
            otpError = true,
            otpStatusMessage = "Verification failed: ${result.pageErrorText}",
            error = AccountCreationError.OtpInvalid,
            isBusy = false,
          )
        }
      }
      result.looksCompleted || webViewController.isXSessionConnected() -> completeAndSaveClient()
      else -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.COMPLETING_ACCOUNT,
            otpStatus = BulkOtpStatus.VERIFIED,
            otpStatusMessage = "OTP Verified! Continuing signup steps automatically…",
            error = null,
            otpError = false,
            isBusy = false,
          )
        }
        // Automatically advance to the password/next step after verification succeeds
        scope.launch {
          delay(650L)
          val wv = webViewController.webView ?: return@launch
          val pw = _state.value.generatedPassword.ifBlank { passwordStore?.loadPassword().orEmpty() }
          if (pw.isNotBlank() && XAccountAutomationBridge.isTrustedAccountHost(wv.url)) {
            XAccountAutomationBridge.runPasswordAndContinueStep(wv, pw) { stepResult ->
              handlePasswordStepResult(stepResult)
            }
          }
        }
      }
    }
  }

  private fun handlePasswordStepResult(result: AutomationInspectionResult) {
    when {
      result.looksCompleted || webViewController.isXSessionConnected() -> completeAndSaveClient()
      result.hasCaptchaChallenge -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            isVerificationChallengeActive = true,
            error = AccountCreationError.VerificationPending,
            isBusy = false,
          )
        }
      }
      result.pageErrorText.isNotBlank() -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            error = AccountCreationError.CreationFailed(result.pageErrorText),
            isBusy = false,
          )
        }
      }
      result.filledPassword -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.COMPLETING_ACCOUNT,
            filledFieldsSummary = (it.filledFieldsSummary + "Generated Password").distinct(),
            error = null,
            isBusy = false,
          )
        }
      }
      else -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            error = AccountCreationError.VerificationPending,
            isBusy = false,
          )
        }
      }
    }
  }

  private fun completeAndSaveClient() {
    awaitingSignupPageLoad = false
    cancelPolling()
    val snapshot = _state.value
    val email = snapshot.email.trim()
    val password = snapshot.generatedPassword
    val daySuffix = snapshot.passwordDaySuffix.ifBlank { RandomPasswordGenerator.currentLocalDaySuffix() }

    scope.launch {
      var detectedUsername: String? = null
      val webView = webViewController.webView
      if (webView != null && XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
        XAccountAutomationBridge.extractActiveUsername(webView) { handle ->
          detectedUsername = handle
        }
        delay(200L)
      }
      val finalUsername =
        UsernameNormalizer.normalize(detectedUsername.orEmpty())
          .ifBlank { snapshot.profileDraft.normalizedUsername }
          .ifBlank { "client_${daySuffix}" }
      val finalName = snapshot.profileDraft.displayName.trim().ifBlank { finalUsername }

      var savedClient: ClientAccount? = null
      val clientRepo = clientAccountRepository
      if (clientRepo != null && email.isNotEmpty()) {
        val existingByEmail =
          clientRepo.state.value.clients.firstOrNull {
            it.email.equals(email, ignoreCase = true)
          }
        savedClient =
          if (existingByEmail != null) {
            clientRepo.updateClient(
              clientId = existingByEmail.id,
              clientName = finalName,
              username = finalUsername,
              email = email,
              notes = existingByEmail.notes,
            ) ?: existingByEmail
          } else {
            clientRepo.addClient(
              clientName = finalName,
              username = finalUsername,
              email = email,
              notes = "Created via XFlow Single Auto Create (Day $daySuffix)",
            )
          }
        bulkClientRepository?.upsertClientMeta(
          clientId = savedClient.id,
          email = email,
          plainPassword = password.ifBlank { null },
          creationDateDay = daySuffix,
          accountStatus = ClientAccountStatus.CREATED,
          profileSetupStatus = SetupCompletionStatus.PENDING,
          twoFactorSetupStatus = SetupCompletionStatus.PENDING,
        )
        onClientAutoCreated(savedClient)
      }

      _state.update {
        it.copy(
          stage = AccountCreationStage.COMPLETED,
          otpStatus = BulkOtpStatus.VERIFIED,
          otpStatusMessage = "OTP Verified & Account Created!",
          createdClientId = savedClient?.id,
          createdClientName = savedClient?.clientName ?: finalName,
          isBusy = false,
          otpSending = false,
          isVerificationChallengeActive = false,
          hasCompletedOnce = true,
          error = null,
          emailError = false,
          otpError = false,
          statusMessage =
            if (savedClient != null) {
              "Account verified and automatically added to Client Account Manager (${savedClient.clientName})."
            } else {
              ""
            },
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
    _state.update { it.copy(otpResendCooldownSeconds = RESEND_COOLDOWN_SECONDS) }
    cooldownJob =
      scope.launch {
        for (sec in (RESEND_COOLDOWN_SECONDS - 1) downTo 0) {
          delay(1_000L)
          _state.update { it.copy(otpResendCooldownSeconds = sec) }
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
