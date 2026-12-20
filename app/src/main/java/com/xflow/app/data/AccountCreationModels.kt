package com.xflow.app.data

import java.util.Locale
import kotlin.random.Random

enum class AccountCreationStage(val stepIndex: Int, val progress: Float) {
  IDLE(0, 0f),
  CHECKING_PREREQUISITES(1, 0.14f),
  OPENING_SIGNUP(2, 0.28f),
  AUTOFILLING_DETAILS(3, 0.46f),
  AWAITING_EMAIL_OTP(4, 0.62f),
  VERIFYING_OTP(5, 0.74f),
  VERIFICATION_REQUIRED(5, 0.74f),
  COMPLETING_ACCOUNT(6, 0.88f),
  COMPLETED(7, 1f),
  ERROR(0, 0f),
}

sealed interface AccountCreationError {
  data object DefaultPasswordMissing : AccountCreationError

  data object PasswordGenerationFailed : AccountCreationError

  data object EmailEmpty : AccountCreationError

  data object EmailInvalid : AccountCreationError

  data object DuplicateEmail : AccountCreationError

  data object OtpSendFailed : AccountCreationError

  data object OtpEmpty : AccountCreationError

  data object OtpInvalid : AccountCreationError

  data object NetworkError : AccountCreationError

  data object FormElementNotFound : AccountCreationError

  data object VerificationPending : AccountCreationError

  data object LoginPageDetected : AccountCreationError

  data object SignupPageUnavailable : AccountCreationError

  data class CreationFailed(val detail: String = "") : AccountCreationError
}

data class AutomationProfileDraft(
  val displayName: String = "",
  val username: String = "",
  val birthYear: Int = 1996,
  val birthMonth: Int = 5,
  val birthDay: Int = 14,
) {
  val formattedBirthDate: String
    get() = String.format(Locale.US, "%04d-%02d-%02d", birthYear, birthMonth, birthDay)

  val normalizedUsername: String
    get() = UsernameNormalizer.normalize(username)

  companion object {
    private val firstNames =
      listOf("Alex", "Jordan", "Taylor", "Morgan", "Casey", "Riley", "Avery", "Quinn", "Sam", "Drew")
    private val lastNames =
      listOf("Carter", "Parker", "Brooks", "Reed", "Hayes", "Ellis", "Foster", "Bennett", "Ward", "Cole")

    fun generateDefault(random: Random = Random.Default): AutomationProfileDraft {
      val first = firstNames[random.nextInt(firstNames.size)]
      val last = lastNames[random.nextInt(lastNames.size)]
      val suffix = random.nextInt(100, 9999)
      val handle = "${first.lowercase(Locale.US)}${last.lowercase(Locale.US).take(4)}$suffix".take(15)
      val year = random.nextInt(1990, 2003)
      val month = random.nextInt(1, 13)
      val day = random.nextInt(1, 28)
      return AutomationProfileDraft(
        displayName = "$first $last",
        username = handle,
        birthYear = year,
        birthMonth = month,
        birthDay = day,
      )
    }
  }
}

enum class XSignupPageState(val label: String) {
  LOADING("Loading"),
  LOGIN_PAGE("Login Page"),
  SIGNUP_ENTRY("Signup Entry Page"),
  CREATE_ACCOUNT_FORM("Create Account Form"),
  EMAIL_VERIFICATION_PAGE("Email Verification Page"),
  OTP_VERIFICATION_PAGE("OTP Verification Page"),
  SIGNUP_COMPLETED("Signup Completed"),
  UNSUPPORTED_PAGE("Unsupported Page"),
}

enum class SingleOtpUiStatus(val label: String) {
  NOT_STARTED("Not Started"),
  SIGNUP_PAGE_LOADING("Signup Page Loading"),
  WAITING_FOR_USER_ACTION("Waiting for User Action"),
  WAITING_FOR_OTP("Waiting for OTP"),
  VERIFYING_OTP("Verifying OTP"),
  OTP_VERIFIED("OTP Verified"),
  VERIFICATION_FAILED("Verification Failed"),
}

data class AccountCreationUiState(
  val stage: AccountCreationStage = AccountCreationStage.IDLE,
  val email: String = "",
  val otpCode: String = "",
  val generatedPassword: String = "",
  val passwordDaySuffix: String = RandomPasswordGenerator.currentLocalDaySuffix(),
  val otpStatus: BulkOtpStatus = BulkOtpStatus.NOT_STARTED,
  val singleOtpStatus: SingleOtpUiStatus = SingleOtpUiStatus.NOT_STARTED,
  val otpStatusMessage: String = "",
  val otpSending: Boolean = false,
  val otpSentForEmail: String = "",
  val otpResendCooldownSeconds: Int = 0,
  val detectedPageState: XSignupPageState = XSignupPageState.LOADING,
  val currentWebViewUrl: String = "",
  val isSignupPageReady: Boolean = false,
  val hasLoginRedirectError: Boolean = false,
  val navigationErrorMessage: String = "",
  val isWebViewPageLoading: Boolean = false,
  val hasVerifiedOtpInFlow: Boolean = false,
  val hasProgressedThroughSignup: Boolean = false,
  val isCaptchaChallengeDetected: Boolean = false,
  val createdClientId: String? = null,
  val createdClientName: String? = null,
  val profileDraft: AutomationProfileDraft = AutomationProfileDraft.generateDefault(),
  val statusMessage: String = "",
  val error: AccountCreationError? = null,
  val filledFieldsSummary: List<String> = emptyList(),
  val isBusy: Boolean = false,
  val isVerificationChallengeActive: Boolean = false,
  val hasCompletedOnce: Boolean = false,
  val isLiveWebViewSheetOpen: Boolean = false,
  val emailError: Boolean = false,
  val otpError: Boolean = false,
) {
  val isOtpInputActive: Boolean
    get() =
      detectedPageState == XSignupPageState.OTP_VERIFICATION_PAGE ||
        otpStatus == BulkOtpStatus.OTP_SENT ||
        otpStatus == BulkOtpStatus.PENDING ||
        otpStatus == BulkOtpStatus.VERIFYING ||
        otpStatus == BulkOtpStatus.VERIFIED ||
        otpStatus == BulkOtpStatus.FAILED
}

object AutomationInputValidator {
  private val strictEmailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
  private val phoneRegex = Regex("^\\+?[0-9]{7,15}$")
  private val otpRegex = Regex("^[A-Za-z0-9]{4,10}$")

  fun isValidEmail(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.isNotEmpty() && strictEmailRegex.matches(trimmed)
  }

  fun parsePhoneNumber(
    raw: String,
    defaultRegionIso: String = InternationalPhoneNormalizer.defaultLocaleRegion(),
  ): ParsedPhoneNumber = InternationalPhoneNormalizer.parse(raw, defaultRegionIso)

  fun normalizePhoneNumber(
    raw: String,
    defaultRegionIso: String = InternationalPhoneNormalizer.defaultLocaleRegion(),
  ): String = InternationalPhoneNormalizer.toE164(raw, defaultRegionIso)

  fun isValidPhoneNumber(
    raw: String,
    defaultRegionIso: String = InternationalPhoneNormalizer.defaultLocaleRegion(),
  ): Boolean = InternationalPhoneNormalizer.isValid(raw, defaultRegionIso)

  fun isValidOtp(raw: String): Boolean {
    val cleaned = raw.trim()
    return otpRegex.matches(cleaned)
  }
}
