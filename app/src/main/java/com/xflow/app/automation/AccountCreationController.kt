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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates the Single Account Creation workflow:
 * - Generates a unique per-account Random Password ending with today's local day (-DD)
 * - Checks for duplicate emails before starting
 * - Uses XWebViewController + XAccountAutomationBridge strictly on HTTPS x.com/twitter.com
 * - Tracks OTP send/wait/verify states clearly for the Central OTP Input Card
 * - Never bypasses verification/CAPTCHA and only marks COMPLETED after verified session state
 * - Automatically saves verified accounts into Client Account Manager with encrypted password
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
    _state.update {
      it.copy(
        email = value,
        emailError = false,
        error =
          if (
            it.error == AccountCreationError.EmailEmpty ||
              it.error == AccountCreationError.EmailInvalid ||
              it.error == AccountCreationError.DuplicateEmail
          ) null else it.error,
      )
    }
  }

  fun onOtpChanged(value: String) {
    _state.update {
      it.copy(
        otpCode = value,
        otpError = false,
        otpStatusMessage = "",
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
    _state.value = createInitialState()
  }

  fun startAccountCreation(context: Context) {
    val current = _state.value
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
          error = AccountCreationError.PasswordGenerationFailed,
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
        generatedPassword = passwordToUse,
        otpStatus = BulkOtpStatus.NOT_STARTED,
        otpStatusMessage = "",
        createdClientId = null,
        createdClientName = null,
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
      completeAndSaveClient()
      return
    }
    scope.launch {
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
          otpStatusMessage = "Open Live Verification on X first so OTP can be submitted safely.",
          isBusy = false,
        )
      }
      return
    }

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
    if (!networkChecker(context)) {
      _state.update {
        it.copy(
          error = AccountCreationError.OtpSendFailed,
          otpStatusMessage = "No internet connection. Unable to resend OTP.",
        )
      }
      return
    }
    val webView = webViewController.webView
    if (webView == null || !XAccountAutomationBridge.isTrustedAccountHost(webView.url)) {
      _state.update {
        it.copy(
          otpStatusMessage = "Open Live Verification on X to resend the verification code.",
        )
      }
      return
    }
    XAccountAutomationBridge.runResendOtpClick(webView) { clicked ->
      _state.update {
        it.copy(
          otpStatus = if (clicked) BulkOtpStatus.OTP_SENT else it.otpStatus,
          otpStatusMessage =
            if (clicked) "OTP resend requested. Check the client email inbox."
            else "Resend button not visible right now. Open Live Verification on X.",
          error = if (clicked) null else AccountCreationError.OtpSendFailed,
        )
      }
    }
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
        result.hasOtpField -> {
          _state.update {
            it.copy(
              stage = AccountCreationStage.AWAITING_EMAIL_OTP,
              otpStatus = BulkOtpStatus.PENDING,
              otpStatusMessage = "Waiting for OTP input for ${it.email.trim()}.",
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
      val snapshot = _state.value
      val passwordToFill =
        snapshot.generatedPassword.ifBlank { passwordStore?.loadPassword().orEmpty() }
      XAccountAutomationBridge.runDetailsAutofill(
        webView = webView,
        profile = snapshot.profileDraft,
        email = snapshot.email,
        defaultPassword = passwordToFill.ifBlank { null },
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
      if (result.filledPassword) add("Generated Password")
    }

    when {
      result.looksCompleted || webViewController.isXSessionConnected() -> completeAndSaveClient()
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
            otpStatus = BulkOtpStatus.FAILED,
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
            otpStatus = BulkOtpStatus.PENDING,
            otpStatusMessage = "OTP sent! Check ${it.email.trim()} and enter the code below.",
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
            otpStatus = if (result.clickedPrimaryAction) BulkOtpStatus.OTP_SENT else BulkOtpStatus.PENDING,
            otpStatusMessage =
              if (result.clickedPrimaryAction) {
                "OTP send requested. Enter the verification code sent to ${it.email.trim()}."
              } else {
                "Form details filled. Complete any prompt on X or enter the OTP when received."
              },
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
            isBusy = false,
          )
        }
      }
      !result.filledOtp -> {
        _state.update {
          it.copy(
            stage = AccountCreationStage.AWAITING_EMAIL_OTP,
            otpStatus = BulkOtpStatus.PENDING,
            error = AccountCreationError.FormElementNotFound,
            otpStatusMessage = "OTP field not visible yet. Check Live Verification.",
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
            otpStatusMessage = "OTP rejected or expired. Re-enter the latest code.",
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
            otpStatusMessage = "OTP verified! Finishing remaining signup steps…",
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
          otpStatusMessage = "Verification complete!",
          createdClientId = savedClient?.id,
          createdClientName = savedClient?.clientName ?: finalName,
          isBusy = false,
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
}
