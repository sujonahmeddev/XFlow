package com.xflow.app.automation

import android.content.Context
import com.xflow.app.data.AccountCreationError
import com.xflow.app.data.AccountCreationStage
import com.xflow.app.data.AccountCreationUiState
import com.xflow.app.data.AutomationInputValidator
import com.xflow.app.data.AutomationProfileDraft
import com.xflow.app.data.DefaultPasswordStore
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

/**
 * Coordinates the multi-step Auto Account Create workflow using:
 * - DefaultPasswordStore (Android Keystore encrypted, completely independent of client sessions)
 * - XWebViewController (existing shared WebView instance)
 * - XAccountAutomationBridge (strictly HTTPS x.com/twitter.com scoped safe DOM automation)
 *
 * Never bypasses verification/CAPTCHA, never logs passwords or OTP values, and only reports
 * AccountCreationStage.COMPLETED when the post-signup session state is genuinely verified.
 */
class AccountCreationController(
  private val scope: CoroutineScope,
  private val passwordStore: DefaultPasswordStore?,
  private val webViewController: XWebViewController,
  private val networkChecker: (Context) -> Boolean = { isNetworkAvailable(it) },
) {
  private val _state = MutableStateFlow(AccountCreationUiState())
  val state: StateFlow<AccountCreationUiState> = _state.asStateFlow()

  private var awaitingSignupPageLoad = false

  fun onEmailChanged(value: String) {
    _state.update {
      it.copy(
        email = value,
        emailError = false,
        error = if (it.error == AccountCreationError.EmailEmpty || it.error == AccountCreationError.EmailInvalid) null else it.error,
      )
    }
  }

  fun onOtpChanged(value: String) {
    _state.update {
      it.copy(
        otpCode = value,
        otpError = false,
        error = if (it.error == AccountCreationError.OtpEmpty || it.error == AccountCreationError.OtpInvalid) null else it.error,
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
    _state.update {
      AccountCreationUiState(profileDraft = AutomationProfileDraft.generateDefault())
    }
  }

  fun startAccountCreation(context: Context) {
    val current = _state.value
    val isPasswordConfigured = passwordStore?.refreshStatus()?.isConfigured == true
    if (!isPasswordConfigured) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          error = AccountCreationError.DefaultPasswordMissing,
          isBusy = false,
        )
      }
      return
    }

    val trimmedEmail = current.email.trim()
    if (trimmedEmail.isEmpty()) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          emailError = true,
          error = AccountCreationError.EmailEmpty,
          isBusy = false,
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
        )
      }
      return
    }

    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          error = AccountCreationError.NetworkError,
          isBusy = false,
        )
      }
      return
    }

    _state.update {
      it.copy(
        stage = AccountCreationStage.OPENING_SIGNUP,
        error = null,
        emailError = false,
        otpError = false,
        isBusy = true,
        isVerificationChallengeActive = false,
        filledFieldsSummary = emptyList(),
        statusMessage = "",
      )
    }

    val webView = webViewController.webView
    if (webView == null) {
      awaitingSignupPageLoad = true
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
      runAutofillOnCurrentPage()
    } else {
      awaitingSignupPageLoad = true
      webViewController.loadUrl(
        XAccountAutomationBridge.X_SIGNUP_URL,
        force = true,
        twoFactorContext = false,
      )
    }
  }

  fun onWebViewPageFinished(url: String) {
    if (!awaitingSignupPageLoad) return
    if (!XAccountAutomationBridge.isTrustedAccountHost(url)) {
      awaitingSignupPageLoad = false
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          error = AccountCreationError.CreationFailed("Unexpected destination host."),
          isBusy = false,
        )
      }
      return
    }
    awaitingSignupPageLoad = false
    if (webViewController.isXSessionConnected()) {
      markCompleted()
      return
    }
    scope.launch {
      // Allow SPA hydration briefly before inspecting signup form fields
      delay(450L)
      runAutofillOnCurrentPage()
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
          error = AccountCreationError.OtpInvalid,
          isBusy = false,
        )
      }
      return
    }
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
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
          error = AccountCreationError.FormElementNotFound,
          isBusy = false,
        )
      }
      return
    }

    _state.update {
      it.copy(
        stage = AccountCreationStage.VERIFYING_OTP,
        error = null,
        otpError = false,
        isBusy = true,
      )
    }

    XAccountAutomationBridge.runOtpSubmission(webView, cleanedOtp) { result ->
      handleOtpSubmissionResult(result)
    }
  }

  fun applyDefaultPasswordAndContinue(context: Context) {
    if (!networkChecker(context)) {
      _state.update {
        it.copy(stage = AccountCreationStage.ERROR, error = AccountCreationError.NetworkError, isBusy = false)
      }
      return
    }
    val store = passwordStore
    if (store == null || !store.refreshStatus().isConfigured) {
      _state.update {
        it.copy(stage = AccountCreationStage.ERROR, error = AccountCreationError.DefaultPasswordMissing, isBusy = false)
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
      val defaultPassword = store.loadPassword()
      if (defaultPassword.isNullOrEmpty()) {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            error = AccountCreationError.DefaultPasswordMissing,
            isBusy = false,
          )
        }
        return@launch
      }
      XAccountAutomationBridge.runPasswordAndContinueStep(webView, defaultPassword) { result ->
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
      markCompleted()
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
        result.looksCompleted || webViewController.isXSessionConnected() -> markCompleted()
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
        result.hasOtpField -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.AWAITING_EMAIL_OTP,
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
              error = AccountCreationError.CreationFailed(result.pageErrorText),
              isBusy = false,
            )
          }
        }
        else -> {
          runAutofillOnCurrentPage()
        }
      }
    }
  }

  private fun runAutofillOnCurrentPage() {
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          error = AccountCreationError.FormElementNotFound,
          isBusy = false,
        )
      }
      return
    }

    _state.update {
      it.copy(stage = AccountCreationStage.AUTOFILLING_DETAILS, isBusy = true, error = null)
    }

    scope.launch {
      val savedPassword = passwordStore?.loadPassword()
      val snapshot = _state.value
      XAccountAutomationBridge.runDetailsAutofill(
        webView = webView,
        profile = snapshot.profileDraft,
        email = snapshot.email,
        defaultPassword = savedPassword,
      ) { result ->
        handleAutofillResult(result)
      }
    }
  }

  private fun handleAutofillResult(result: AutomationInspectionResult) {
    if (!result.isAllowedHost) {
      _state.update {
        it.copy(
          stage = AccountCreationStage.ERROR,
          error = AccountCreationError.CreationFailed("Blocked automation outside official X domain."),
          isBusy = false,
        )
      }
      return
    }

    val filled = buildList {
      if (result.filledName) add("Name")
      if (result.filledEmail) add("Email")
      if (result.filledUsername) add("Username")
      if (result.filledBirthDate) add("Birth Date")
      if (result.filledPassword) add("Default Password")
    }

    when {
      result.looksCompleted || webViewController.isXSessionConnected() -> markCompleted()
      result.hasCaptchaChallenge -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.VERIFICATION_REQUIRED,
            isVerificationChallengeActive = true,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = AccountCreationError.VerificationPending,
            isBusy = false,
          )
        }
      }
      result.pageErrorText.isNotBlank() -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = AccountCreationError.CreationFailed(result.pageErrorText),
            isBusy = false,
          )
        }
      }
      result.hasOtpField -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = null,
            isBusy = false,
          )
        }
      }
      result.hasPasswordField -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.COMPLETING_ACCOUNT,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = null,
            isBusy = false,
          )
        }
      }
      result.foundAnyField -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            filledFieldsSummary = (it.filledFieldsSummary + filled).distinct(),
            error = null,
            isBusy = false,
          )
        }
      }
      result.clickedPrimaryAction -> {
        scope.launch {
          delay(550L)
          runAutofillOnCurrentPage()
        }
      }
      else -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.ERROR,
            error = AccountCreationError.FormElementNotFound,
            isBusy = false,
          )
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
            error = AccountCreationError.CreationFailed("Blocked OTP submission outside official X domain."),
            isBusy = false,
          )
        }
      }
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
      !result.filledOtp -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            error = AccountCreationError.FormElementNotFound,
            isBusy = false,
          )
        }
      }
      result.pageErrorText.isNotBlank() -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            otpError = true,
            error = AccountCreationError.OtpInvalid,
            isBusy = false,
          )
        }
      }
      result.looksCompleted || webViewController.isXSessionConnected() -> markCompleted()
      else -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.COMPLETING_ACCOUNT,
            error = null,
            otpError = false,
            isBusy = false,
          )
        }
      }
    }
  }

  private fun handlePasswordStepResult(result: AutomationInspectionResult) {
    when {
      result.looksCompleted || webViewController.isXSessionConnected() -> markCompleted()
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
            filledFieldsSummary = (it.filledFieldsSummary + "Default Password").distinct(),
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

  private fun markCompleted() {
    awaitingSignupPageLoad = false
    _state.update {
      it.copy(
        stage = AccountCreationStage.COMPLETED,
        isBusy = false,
        isVerificationChallengeActive = false,
        hasCompletedOnce = true,
        error = null,
        emailError = false,
        otpError = false,
      )
    }
  }
}
