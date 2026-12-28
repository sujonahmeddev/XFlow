package com.fbflow.app.automation

import android.content.Context
import com.fbflow.app.data.AccountCreationError
import com.fbflow.app.data.AccountCreationStage
import com.fbflow.app.data.AccountCreationUiState
import com.fbflow.app.data.AutomationInputValidator
import com.fbflow.app.data.AutomationProfileDraft
import com.fbflow.app.data.BulkClientRepository
import com.fbflow.app.data.BulkOtpStatus
import com.fbflow.app.data.ClientAccount
import com.fbflow.app.data.ClientAccountRepository
import com.fbflow.app.data.ClientAccountStatus
import com.fbflow.app.data.DefaultPasswordStore
import com.fbflow.app.data.RandomPasswordGenerator
import com.fbflow.app.data.SetupCompletionStatus
import com.fbflow.app.data.SingleOtpUiStatus
import com.fbflow.app.data.UsernameNormalizer
import com.fbflow.app.data.XSignupPageState
import com.fbflow.app.webview.AutomationInspectionResult
import com.fbflow.app.webview.XAccountAutomationBridge
import com.fbflow.app.webview.XWebViewController
import com.fbflow.app.webview.isNetworkAvailable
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
  private var awaitingLiveViewInspect = false
  private var isPollingActive = false
  private var pollAttemptCount = 0
  private var lastPolledStage = ""
  private var sameStageCount = 0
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
    val normalizedNew = AutomationInputValidator.normalizePhoneNumber(value)
    _state.update { current ->
      val normalizedPrev = AutomationInputValidator.normalizePhoneNumber(current.otpSentForEmail)
      val phoneChanged = normalizedNew != normalizedPrev
      val resetOtp =
        phoneChanged &&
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

  fun openLiveWebViewSheet(context: Context? = null) {
    val current = _state.value
    val currentUrl = webViewController.webView?.url ?: webViewController.currentUrl
    val shouldNavigateToSignup =
      !XAccountAutomationBridge.isOfficialSignupUrl(currentUrl) ||
        current.detectedPageState == XSignupPageState.LOGIN_PAGE ||
        current.detectedPageState == XSignupPageState.UNSUPPORTED_PAGE

    _state.update {
      it.copy(
        isLiveWebViewSheetOpen = true,
        currentWebViewUrl = currentUrl,
      )
    }

    if (shouldNavigateToSignup) {
      navigateToOfficialSignup(context = context, forceReload = true)
    } else if (webViewController.webView != null) {
      inspectLiveWebViewPage(prepareForm = true)
    }
  }

  fun openSignupPage(context: Context? = null) {
    _state.update { it.copy(isLiveWebViewSheetOpen = true) }
    navigateToOfficialSignup(context = context, forceReload = true)
  }

  fun retrySignupNavigation(context: Context? = null) {
    navigateToOfficialSignup(context = context, forceReload = true)
  }

  fun refreshLiveWebView() {
    val view = webViewController.webView
    if (view == null) {
      navigateToOfficialSignup(context = null, forceReload = true)
      return
    }
    awaitingLiveViewInspect = true
    _state.update {
      it.copy(
        isWebViewPageLoading = true,
        detectedPageState = XSignupPageState.LOADING,
        singleOtpStatus =
          if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.SIGNUP_PAGE_LOADING,
        navigationErrorMessage = "",
        hasLoginRedirectError = false,
      )
    }
    webViewController.reloadCurrentPage(bypassDebounce = true)
  }

  private fun navigateToOfficialSignup(context: Context?, forceReload: Boolean) {
    if (context != null && !networkChecker(context)) {
      _state.update {
        it.copy(
          isSignupPageReady = false,
          isWebViewPageLoading = false,
          detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
          navigationErrorMessage = "No internet connection. Connect and tap Retry Navigation.",
          error = AccountCreationError.NetworkError,
        )
      }
      return
    }
    awaitingLiveViewInspect = true
    _state.update {
      it.copy(
        detectedPageState = XSignupPageState.LOADING,
        singleOtpStatus =
          if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.SIGNUP_PAGE_LOADING,
        currentWebViewUrl = XAccountAutomationBridge.X_SIGNUP_URL,
        isSignupPageReady = false,
        hasLoginRedirectError = false,
        navigationErrorMessage = "",
        isWebViewPageLoading = true,
        error =
          if (it.error == AccountCreationError.LoginPageDetected ||
            it.error == AccountCreationError.SignupPageUnavailable
          ) null else it.error,
        statusMessage = "Opening official Facebook signup page…",
      )
    }
    webViewController.loadUrl(
      url = XAccountAutomationBridge.X_SIGNUP_URL,
      force = forceReload,
      twoFactorContext = false,
    )
  }

  fun closeLiveWebViewSheet() {
    _state.update { it.copy(isLiveWebViewSheetOpen = false) }
  }

  fun resetFlow() {
    awaitingSignupPageLoad = false
    awaitingLiveViewInspect = false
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
    val rawPhone = current.email.trim()
    if (rawPhone.isEmpty()) {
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
    if (!AutomationInputValidator.isValidPhoneNumber(rawPhone)) {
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
    val trimmedEmail = AutomationInputValidator.normalizePhoneNumber(rawPhone)

    // Duplicate phone number prevention against Client Account Manager
    val duplicateExists =
      clientAccountRepository?.state?.value?.clients?.any {
        val existingNorm = AutomationInputValidator.normalizePhoneNumber(it.email)
        existingNorm.isNotEmpty() && existingNorm == trimmedEmail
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

    // Duplicate OTP request guard for the exact same phone number
    if (current.otpSending || isPollingActive) {
      return
    }
    if (
      !forceResend &&
        AutomationInputValidator.normalizePhoneNumber(current.otpSentForEmail) == trimmedEmail &&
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
    lastPolledStage = ""
    sameStageCount = 0
    isPollingActive = true

    _state.update {
      it.copy(
        stage = AccountCreationStage.OPENING_SIGNUP,
        generatedPassword = passwordToUse,
        otpStatus = BulkOtpStatus.SENDING_OTP,
        otpStatusMessage = "Sending OTP request via Facebook signup for $trimmedEmail…",
        otpSending = true,
        createdClientId = null,
        createdClientName = null,
        error = null,
        emailError = false,
        otpError = false,
        isBusy = true,
        isVerificationChallengeActive = false,
        filledFieldsSummary = emptyList(),
        statusMessage = "Loading official Facebook signup form…",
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
    if (XAccountAutomationBridge.isActiveSignupSessionUrl(currentUrl)) {
      if (forceResend) {
        // If already on the OTP step, try Facebook's resend control first before falling back to full form flow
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
                otpStatusMessage = "OTP resend requested for $trimmedEmail. Check your SMS messages.",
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
      scope.launch {
        val proxyConfig = com.fbflow.app.data.ClientProxyStore(context).loadConfig()
        if (proxyConfig.isUsable) {
          com.fbflow.app.webview.XWebViewProxyController.applyProxyForClient(
            config = proxyConfig,
            clientKey = "single_${trimmedEmail.filter { it.isDigit() }.takeLast(8).ifBlank { "default" }}",
            phoneNumber = trimmedEmail,
          )
        }
        webViewController.loadUrl(
          XAccountAutomationBridge.X_SIGNUP_URL,
          force = true,
          twoFactorContext = false,
        )
      }
    }
  }

  fun onWebViewPageStarted(url: String) {
    if (!_state.value.isLiveWebViewSheetOpen && !awaitingSignupPageLoad && !isPollingActive && !awaitingLiveViewInspect) {
      return
    }
    _state.update {
      it.copy(
        currentWebViewUrl = url,
        isWebViewPageLoading = true,
        detectedPageState = XSignupPageState.LOADING,
        isSignupPageReady = false,
        singleOtpStatus =
          if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.SIGNUP_PAGE_LOADING,
      )
    }
  }

  fun onWebViewPageFinished(url: String) {
    if (_state.value.isLiveWebViewSheetOpen || awaitingLiveViewInspect) {
      _state.update {
        it.copy(
          currentWebViewUrl = url,
          isWebViewPageLoading = false,
        )
      }
      if (!XAccountAutomationBridge.isTrustedAccountHost(url)) {
        awaitingLiveViewInspect = false
        _state.update {
          it.copy(
            detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
            isSignupPageReady = false,
            hasLoginRedirectError = false,
            singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
            navigationErrorMessage = "Unexpected page outside official Facebook domain. Tap Open Signup Page.",
            error = AccountCreationError.SignupPageUnavailable,
          )
        }
        return
      }
      if (!isPollingActive && !awaitingSignupPageLoad) {
        awaitingLiveViewInspect = false
        scope.launch {
          delay(450L)
          inspectLiveWebViewPage(prepareForm = true)
        }
      }
    }

    if (!awaitingSignupPageLoad && !isPollingActive) return
    if (!XAccountAutomationBridge.isTrustedAccountHost(url)) {
      cancelPolling()
      awaitingSignupPageLoad = false
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          otpStatus = BulkOtpStatus.REQUEST_FAILED,
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
          detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
          isSignupPageReady = false,
          otpStatusMessage = "Unexpected destination outside official Facebook domain.",
          navigationErrorMessage = "Unexpected destination outside official Facebook domain.",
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
      pollAttemptCount = 0
      pollJob =
        scope.launch {
          delay(500L)
          if (isPollingActive) runAutofillPollStep()
        }
    }
  }

  fun onWebViewUrlVisited(url: String) {
    if (_state.value.isLiveWebViewSheetOpen || awaitingLiveViewInspect || isPollingActive) {
      _state.update { it.copy(currentWebViewUrl = url) }
    }
    if (isPollingActive) {
      if (url.contains("/home", ignoreCase = true) &&
        _state.value.hasVerifiedOtpInFlow &&
        webViewController.isXSessionConnected()
      ) {
        cancelPolling()
        completeAndSaveClient()
        return
      }
      if (XAccountAutomationBridge.isOfficialSignupUrl(url) && awaitingSignupPageLoad) {
        awaitingSignupPageLoad = false
        pollJob?.cancel()
        pollAttemptCount = 0
        pollJob =
          scope.launch {
            delay(500L)
            if (isPollingActive) runAutofillPollStep()
          }
      }
    } else if (_state.value.isLiveWebViewSheetOpen && XAccountAutomationBridge.isTrustedAccountHost(url)) {
      scope.launch {
        delay(500L)
        inspectLiveWebViewPage(prepareForm = false)
      }
    }
  }

  fun onWebViewLoadError(description: String) {
    if (!awaitingSignupPageLoad && !isPollingActive && !_state.value.isLiveWebViewSheetOpen && !awaitingLiveViewInspect) {
      return
    }
    awaitingSignupPageLoad = false
    awaitingLiveViewInspect = false
    cancelPolling()
    val detail = description.ifBlank { "network error" }
    _state.update {
      it.copy(
        stage = AccountCreationStage.ERROR,
        otpStatus = BulkOtpStatus.REQUEST_FAILED,
        singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
        detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
        isSignupPageReady = false,
        isWebViewPageLoading = false,
        navigationErrorMessage = "Could not load Facebook signup page ($detail). Tap Retry Navigation.",
        otpStatusMessage = "Could not load Facebook signup page ($detail). Tap Retry Navigation.",
        error = AccountCreationError.NetworkError,
        isBusy = false,
        otpSending = false,
      )
    }
  }

  fun inspectLiveWebViewPage(prepareForm: Boolean = false) {
    val webView = webViewController.webView ?: return
    val currentUrl = webView.url.orEmpty()
    if (!XAccountAutomationBridge.isTrustedAccountHost(currentUrl)) {
      _state.update {
        it.copy(
          currentWebViewUrl = currentUrl,
          detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
          isSignupPageReady = false,
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
          navigationErrorMessage = "Current page is outside official Facebook. Tap Open Signup Page.",
        )
      }
      return
    }
    val snapshot = _state.value
    if (prepareForm && snapshot.email.isNotBlank() && AutomationInputValidator.isValidPhoneNumber(snapshot.email)) {
      XAccountAutomationBridge.runPrepareSignupForm(
        webView = webView,
        profile = snapshot.profileDraft,
        email = AutomationInputValidator.normalizePhoneNumber(snapshot.email),
      ) { result ->
        applyInspectionResult(result)
      }
    } else {
      XAccountAutomationBridge.inspectCurrentPage(webView) { result ->
        applyInspectionResult(result)
      }
    }
  }

  internal fun applyInspectionResult(result: AutomationInspectionResult) {
    if (!result.isAllowedHost) {
      _state.update {
        it.copy(
          currentWebViewUrl = result.url,
          detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
          isSignupPageReady = false,
          hasLoginRedirectError = false,
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
          navigationErrorMessage = "Page is not on official Facebook. Tap Open Signup Page.",
          error = AccountCreationError.SignupPageUnavailable,
        )
      }
      return
    }

    val filled = buildList {
      if (result.filledName) add("Name")
      if (result.filledPhone || result.filledEmail) add("Phone Number")
      if (result.filledUsername) add("Username")
      if (result.filledBirthDate) add("Birth Date")
      if (result.filledGender) add("Gender")
    }

    when (result.detectedPageState) {
      XSignupPageState.LOADING -> {
        _state.update {
          it.copy(
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.LOADING,
            isSignupPageReady = false,
            isWebViewPageLoading = true,
            singleOtpStatus =
              if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.SIGNUP_PAGE_LOADING,
            statusMessage = "Loading official Facebook signup page…",
          )
        }
      }
      XSignupPageState.LOGIN_PAGE -> {
        _state.update {
          it.copy(
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.LOGIN_PAGE,
            isSignupPageReady = false,
            hasLoginRedirectError = true,
            isWebViewPageLoading = false,
            isCaptchaChallengeDetected = false,
            singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
            otpStatus = if (it.hasVerifiedOtpInFlow) it.otpStatus else BulkOtpStatus.REQUEST_FAILED,
            navigationErrorMessage =
              "Facebook opened the Login Page instead of the Signup Page. Tap Retry Navigation or Open Signup Page.",
            otpStatusMessage =
              "Login Page detected — not a Signup Form. Navigate to the official Facebook Signup Page first.",
            error = AccountCreationError.LoginPageDetected,
            statusMessage = "Login Page detected instead of Signup Page. Retry Navigation.",
          )
        }
      }
      XSignupPageState.SIGNUP_ENTRY -> {
        _state.update {
          it.copy(
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.SIGNUP_ENTRY,
            isSignupPageReady = true,
            hasLoginRedirectError = false,
            hasProgressedThroughSignup = true,
            isWebViewPageLoading = false,
            navigationErrorMessage = "",
            isCaptchaChallengeDetected = result.hasCaptchaChallenge,
            singleOtpStatus =
              if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.WAITING_FOR_USER_ACTION,
            error =
              if (it.error == AccountCreationError.LoginPageDetected ||
                it.error == AccountCreationError.SignupPageUnavailable
              ) null else it.error,
            statusMessage = "Official Facebook Signup Entry Page ready. Tap 'Create new account' on Facebook to continue.",
          )
        }
      }
      XSignupPageState.CREATE_ACCOUNT_FORM -> {
        _state.update {
          it.copy(
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.CREATE_ACCOUNT_FORM,
            isSignupPageReady = true,
            hasLoginRedirectError = false,
            hasProgressedThroughSignup = true,
            isWebViewPageLoading = false,
            navigationErrorMessage = "",
            isCaptchaChallengeDetected = result.hasCaptchaChallenge,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            singleOtpStatus =
              if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.WAITING_FOR_USER_ACTION,
            error =
              if (it.error == AccountCreationError.LoginPageDetected ||
                it.error == AccountCreationError.SignupPageUnavailable
              ) null else it.error,
            statusMessage =
              if (filled.isNotEmpty()) {
                "Prepared ${filled.joinToString(", ")} on Facebook's official signup form. Review & continue on Facebook."
              } else {
                "Create Account Form detected. Review your details and continue on Facebook."
              },
          )
        }
      }
      XSignupPageState.EMAIL_VERIFICATION_PAGE -> {
        _state.update {
          it.copy(
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.EMAIL_VERIFICATION_PAGE,
            isSignupPageReady = true,
            hasLoginRedirectError = false,
            hasProgressedThroughSignup = true,
            isWebViewPageLoading = false,
            navigationErrorMessage = "",
            isCaptchaChallengeDetected = result.hasCaptchaChallenge,
            singleOtpStatus =
              if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.WAITING_FOR_USER_ACTION,
            statusMessage = "Phone Verification Page detected. Complete Facebook's SMS verification action to receive the code.",
            otpStatusMessage =
              "Confirm mobile verification on Facebook first. Do not enter OTP until Facebook requests the code.",
          )
        }
      }
      XSignupPageState.OTP_VERIFICATION_PAGE -> {
        val targetPhone = AutomationInputValidator.normalizePhoneNumber(_state.value.email)
        _state.update {
          it.copy(
            stage =
              if (it.stage == AccountCreationStage.COMPLETED) it.stage
              else AccountCreationStage.AWAITING_EMAIL_OTP,
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.OTP_VERIFICATION_PAGE,
            isSignupPageReady = true,
            hasLoginRedirectError = false,
            hasProgressedThroughSignup = true,
            isWebViewPageLoading = false,
            navigationErrorMessage = "",
            isCaptchaChallengeDetected = result.hasCaptchaChallenge,
            otpSentForEmail = if (result.otpConfirmationDetected) targetPhone else it.otpSentForEmail,
            otpStatus =
              when {
                it.hasVerifiedOtpInFlow -> BulkOtpStatus.VERIFIED
                result.otpConfirmationDetected -> BulkOtpStatus.OTP_SENT
                else -> BulkOtpStatus.PENDING
              },
            singleOtpStatus =
              if (it.hasVerifiedOtpInFlow) SingleOtpUiStatus.OTP_VERIFIED else SingleOtpUiStatus.WAITING_FOR_OTP,
            otpStatusMessage =
              if (result.otpConfirmationDetected) {
                "Facebook confirmed SMS verification sent to $targetPhone. Enter the OTP below."
              } else {
                "OTP input detected on Facebook. Enter the code from your SMS and tap Verify & Continue."
              },
            error =
              if (it.error == AccountCreationError.LoginPageDetected ||
                it.error == AccountCreationError.SignupPageUnavailable
              ) null else it.error,
          )
        }
      }
      XSignupPageState.SIGNUP_COMPLETED -> {
        if (_state.value.hasVerifiedOtpInFlow) {
          completeAndSaveClient()
        } else {
          _state.update {
            it.copy(
              currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
              detectedPageState = XSignupPageState.SIGNUP_COMPLETED,
              isWebViewPageLoading = false,
              isSignupPageReady = false,
              statusMessage =
                "Existing Facebook session detected — account was NOT saved because new signup & OTP verification were not completed in this flow.",
              navigationErrorMessage =
                "Sign out of the existing Facebook session in Live View first, then tap Open Signup Page to create a new account.",
            )
          }
        }
      }
      XSignupPageState.UNSUPPORTED_PAGE -> {
        _state.update {
          it.copy(
            currentWebViewUrl = result.url.ifBlank { it.currentWebViewUrl },
            detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
            isSignupPageReady = false,
            hasLoginRedirectError = false,
            isWebViewPageLoading = false,
            singleOtpStatus =
              if (it.hasVerifiedOtpInFlow) it.singleOtpStatus else SingleOtpUiStatus.VERIFICATION_FAILED,
            navigationErrorMessage =
              "Current page is not recognized as the official Facebook signup flow. Tap Open Signup Page or Retry Navigation.",
            error = AccountCreationError.SignupPageUnavailable,
          )
        }
      }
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
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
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
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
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
          singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
          error = AccountCreationError.FormElementNotFound,
          otpStatusMessage = "Open Live View on Facebook first so OTP can be submitted safely.",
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
        singleOtpStatus = SingleOtpUiStatus.VERIFYING_OTP,
        otpStatusMessage = "Verifying OTP with Facebook…",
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
    if (_state.value.hasVerifiedOtpInFlow && webViewController.isXSessionConnected()) {
      completeAndSaveClient()
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(
          detectedPageState = XSignupPageState.UNSUPPORTED_PAGE,
          isSignupPageReady = false,
          error = AccountCreationError.FormElementNotFound,
          isBusy = false,
        )
      }
      return
    }

    _state.update { it.copy(isBusy = true, error = null) }
    XAccountAutomationBridge.inspectCurrentPage(webView) { result ->
      applyInspectionResult(result)
      _state.update { it.copy(isBusy = false) }
      when {
        result.hasCaptchaChallenge -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.VERIFICATION_REQUIRED,
              isVerificationChallengeActive = true,
              isCaptchaChallengeDetected = true,
              error = AccountCreationError.VerificationPending,
            )
          }
        }
        result.detectedPageState == XSignupPageState.LOGIN_PAGE -> {
          // Do not auto-proceed while on Facebook Login Page
        }
        result.hasOtpField || result.otpConfirmationDetected -> {
          // State already updated by applyInspectionResult
        }
        result.hasPasswordField -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.COMPLETING_ACCOUNT,
              isVerificationChallengeActive = false,
              error = null,
            )
          }
        }
        result.pageErrorText.isNotBlank() -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
              otpStatusMessage = result.pageErrorText,
              error = AccountCreationError.CreationFailed(result.pageErrorText),
            )
          }
        }
        result.detectedPageState == XSignupPageState.SIGNUP_COMPLETED && _state.value.hasVerifiedOtpInFlow -> {
          completeAndSaveClient()
        }
        else -> {
          inspectLiveWebViewPage(prepareForm = true)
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
              otpStatusMessage = "Facebook signup page timed out while loading. Check connection and tap Retry OTP.",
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
          otpStatusMessage = "Facebook signup page is unavailable. Open Live View and tap Retry OTP.",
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
        statusMessage = "Detecting Facebook signup form & preparing OTP request…",
      )
    }

    scope.launch {
      val snapshot = _state.value
      val passwordToFill =
        snapshot.generatedPassword.ifBlank { passwordStore?.loadPassword().orEmpty() }
      XAccountAutomationBridge.runOtpSendRequest(
        webView = webView,
        profile = snapshot.profileDraft,
        email = AutomationInputValidator.normalizePhoneNumber(snapshot.email),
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
          error = AccountCreationError.CreationFailed("Blocked automation outside official Facebook domain."),
          isBusy = false,
          otpSending = false,
        )
      }
      return
    }

    val filled = buildList {
      if (result.filledName) add("Name")
      if (result.filledPhone || result.filledEmail) add("Phone Number")
      if (result.filledUsername) add("Username")
      if (result.filledBirthDate) add("Birth Date")
      if (result.filledGender) add("Gender")
      if (result.filledPassword) add("Generated Password")
    }

    when {
      result.detectedPageState == XSignupPageState.LOGIN_PAGE -> {
        cancelPolling()
        applyInspectionResult(result)
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            isBusy = false,
            otpSending = false,
          )
        }
      }
      _state.value.hasVerifiedOtpInFlow && (result.looksCompleted || webViewController.isXSessionConnected()) -> {
        cancelPolling()
        completeAndSaveClient()
      }
      result.hasCaptchaChallenge -> {
        cancelPolling()
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            otpStatus = BulkOtpStatus.REQUEST_FAILED,
            singleOtpStatus = SingleOtpUiStatus.WAITING_FOR_USER_ACTION,
            otpStatusMessage = "Facebook requires human verification (CAPTCHA) before sending OTP. Complete it in Live View, then retry.",
            isVerificationChallengeActive = true,
            isCaptchaChallengeDetected = true,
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
            singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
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
            detectedPageState = XSignupPageState.OTP_VERIFICATION_PAGE,
            isSignupPageReady = true,
            hasLoginRedirectError = false,
            hasProgressedThroughSignup = true,
            otpStatus = if (result.otpConfirmationDetected) BulkOtpStatus.OTP_SENT else BulkOtpStatus.PENDING,
            singleOtpStatus = SingleOtpUiStatus.WAITING_FOR_OTP,
            otpSentForEmail = if (result.otpConfirmationDetected) targetEmail else it.otpSentForEmail,
            otpStatusMessage =
              if (result.otpConfirmationDetected) {
                "OTP Sent to $targetEmail. Enter the 6-digit code below and tap Verify & Continue."
              } else {
                "OTP field detected on Facebook. Enter the 6-digit code and tap Verify & Continue."
              },
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = null,
            isBusy = false,
            otpSending = false,
          )
        }
      }
      result.hasPasswordField && _state.value.hasVerifiedOtpInFlow -> {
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
      result.clickedCreateAccount || result.clickedUseEmail || result.clickedUsePhone || result.clickedPrimaryAction -> {
        val stageKey = "${result.pageStage}:${result.url.substringBefore('?')}"
        if (stageKey == lastPolledStage) {
          sameStageCount += 1
        } else {
          lastPolledStage = stageKey
          sameStageCount = 1
        }
        val stepHint =
          when {
            result.clickedCreateAccount || result.pageStage == "LANDING" -> "Tapping Get started…"
            result.clickedUsePhone || result.pageStage == "SWITCH_TO_PHONE" -> "Switching to mobile number…"
            result.pageStage == "NAME_STEP" -> "Submitting full name…"
            result.pageStage == "BIRTHDAY_STEP" -> "Submitting birth date…"
            result.pageStage == "GENDER_STEP" -> if (result.tapLabel == "next" || result.tapLabel == "পরবর্তী") "Continuing after gender…" else "Selecting gender…"
            result.pageStage == "PHONE_STEP" -> "Submitting phone number…"
            result.pageStage == "PASSWORD_STEP" -> "Submitting password…"
            result.pageStage == "SAVE_INFO_STEP" -> "Skipping Save Login Info…"
            result.pageStage == "SMS_CHANNEL_STEP" -> if (result.tapLabel == "sms") "Selecting SMS verification…" else "Requesting SMS code…"
            result.pageStage == "REVIEW_STEP" -> "Confirming terms & continuing…"
            result.filledPhone -> "Submitting phone number…"
            result.filledPassword -> "Submitting password…"
            result.filledGender -> "Selecting gender…"
            result.filledBirthDate -> "Submitting birth date…"
            result.filledName -> "Submitting full name…"
            else -> "Submitting signup step to Facebook to request OTP…"
          }
        if (sameStageCount >= MAX_SAME_STAGE_STUCK) {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Stuck on Facebook's '${result.pageStage}' screen. Open Live View, tap the button once to continue, then tap Retry OTP.",
              error = AccountCreationError.OtpSendFailed,
              isBusy = false,
              otpSending = false,
            )
          }
        } else if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          _state.update {
            it.copy(
              filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
              otpStatusMessage = stepHint,
            )
          }
          val nextDelay = if (result.clickedCreateAccount) LANDING_TRANSITION_DELAY_MS else STEP_TRANSITION_DELAY_MS
          scheduleNextPoll(delayMs = nextDelay)
        } else {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Facebook did not confirm the OTP screen yet. Open Live View to finish or tap Retry OTP.",
              error = AccountCreationError.OtpSendFailed,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
      result.pageStage == "BIRTHDAY_STEP" && !result.filledBirthDate -> {
        val stageKey = "${result.pageStage}:NO_FILL:${result.url.substringBefore('?')}"
        if (stageKey == lastPolledStage) {
          sameStageCount += 1
        } else {
          lastPolledStage = stageKey
          sameStageCount = 1
        }
        if (sameStageCount >= MAX_MANUAL_STEP_POLLS) {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Birthday picker could not be filled automatically. Open Live View, select your birthday and tap Next, then tap Retry OTP.",
              error = AccountCreationError.OtpSendFailed,
              isBusy = false,
              otpSending = false,
            )
          }
        } else if (pollAttemptCount < MAX_POLL_ATTEMPTS) {
          _state.update { it.copy(otpStatusMessage = "Filling birthday field…") }
          scheduleNextPoll(delayMs = STEP_TRANSITION_DELAY_MS)
        } else {
          cancelPolling()
          _state.update {
            it.copy(
              stage = AccountCreationStage.ERROR,
              otpStatus = BulkOtpStatus.REQUEST_FAILED,
              otpStatusMessage = "Could not complete birthday step automatically. Open Live View and tap Retry OTP.",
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
              otpStatusMessage = "Signup form did not finish loading in time. Check Facebook in Live View or tap Retry OTP.",
              error = AccountCreationError.FormElementNotFound,
              isBusy = false,
              otpSending = false,
            )
          }
        }
      }
      result.filledEmail && !result.hasContinueButton -> {
        // Form fields filled, waiting for Facebook to enable Next/Continue button (e.g. validation or DOB)
        _state.update {
          it.copy(
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            otpStatusMessage = "Waiting for Facebook to enable the Continue/Next button…",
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
              otpStatusMessage = "Phone number was filled, but Facebook kept Continue disabled. Review fields in Live View and tap Retry OTP.",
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
              otpStatusMessage = "Could not complete OTP request automatically. Open Live View on Facebook or tap Retry OTP.",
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

  internal fun handleOtpSubmissionResult(result: AutomationInspectionResult) {
    when {
      !result.isAllowedHost -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            otpStatus = BulkOtpStatus.FAILED,
            singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
            error = AccountCreationError.CreationFailed("Blocked OTP submission outside official Facebook domain."),
            isBusy = false,
          )
        }
      }
      result.hasCaptchaChallenge -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            otpStatus = BulkOtpStatus.PENDING,
            singleOtpStatus = SingleOtpUiStatus.WAITING_FOR_USER_ACTION,
            isVerificationChallengeActive = true,
            isCaptchaChallengeDetected = true,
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
            singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
            error = AccountCreationError.FormElementNotFound,
            otpStatusMessage = "OTP input field not visible on Facebook yet. Open Live View on the OTP Verification Page and retry.",
            isBusy = false,
          )
        }
      }
      result.pageErrorText.isNotBlank() -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            otpStatus = BulkOtpStatus.FAILED,
            singleOtpStatus = SingleOtpUiStatus.VERIFICATION_FAILED,
            otpError = true,
            otpStatusMessage = "Verification failed: ${result.pageErrorText}",
            error = AccountCreationError.OtpInvalid,
            isBusy = false,
          )
        }
      }
      result.looksCompleted && _state.value.hasVerifiedOtpInFlow -> completeAndSaveClient()
      else -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.COMPLETING_ACCOUNT,
            otpStatus = BulkOtpStatus.VERIFIED,
            singleOtpStatus = SingleOtpUiStatus.OTP_VERIFIED,
            hasVerifiedOtpInFlow = true,
            hasProgressedThroughSignup = true,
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
    if (!_state.value.hasVerifiedOtpInFlow) {
      // Never save an account to Client Account Manager without confirmed signup + OTP verification!
      _state.update {
        it.copy(
          isBusy = false,
          otpSending = false,
          navigationErrorMessage =
            "Account was not saved because signup completion and OTP verification were not confirmed on Facebook.",
        )
      }
      return
    }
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
        detectedUsername =
          kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
              XAccountAutomationBridge.extractActiveUsername(webView) { handle ->
                if (cont.isActive) cont.resume(handle) {}
              }
            }
          }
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
              notes = "Created via FBFlow Single Auto Create (Day $daySuffix)",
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
        val liveCookies = webViewController.readSessionCookies()
        val liveUid = webViewController.extractFacebookUid(liveCookies)
        if (liveUid.isNotBlank() || liveCookies.isNotBlank()) {
          bulkClientRepository?.saveClientSessionCredentials(
            clientId = savedClient.id,
            uid = liveUid,
            fullCookie = liveCookies,
          )
        }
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
    private const val MAX_POLL_ATTEMPTS = 75
    private const val MAX_SAME_STAGE_STUCK = 8
    private const val MAX_MANUAL_STEP_POLLS = 5
    private const val POLL_INTERVAL_MS = 850L
    private const val STEP_TRANSITION_DELAY_MS = 1_150L
    private const val LANDING_TRANSITION_DELAY_MS = 1_650L
    private const val LOAD_TIMEOUT_MS = 20_000L
    private const val RESEND_COOLDOWN_SECONDS = 30
  }
}
