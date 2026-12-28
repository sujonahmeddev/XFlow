package com.fbflow.app.webview

import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import com.fbflow.app.data.AutomationProfileDraft
import com.fbflow.app.data.XSignupPageState
import org.json.JSONObject

data class AutomationInspectionResult(
  val isAllowedHost: Boolean = false,
  val url: String = "",
  val documentReadyState: String = "",
  val pageStage: String = "UNKNOWN",
  val detectedPageState: XSignupPageState = XSignupPageState.LOADING,
  val isLoginPage: Boolean = false,
  val hasCreateAccountButton: Boolean = false,
  val hasNameField: Boolean = false,
  val hasUsernameField: Boolean = false,
  val hasBirthDateSelects: Boolean = false,
  val hasGenderField: Boolean = false,
  val hasEmailVerificationPrompt: Boolean = false,
  val hasAuthenticatedHomeIndicators: Boolean = false,
  val foundAnyField: Boolean = false,
  val filledName: Boolean = false,
  val filledEmail: Boolean = false,
  val filledPhone: Boolean = false,
  val filledUsername: Boolean = false,
  val filledBirthDate: Boolean = false,
  val filledGender: Boolean = false,
  val filledPassword: Boolean = false,
  val filledOtp: Boolean = false,
  val clickedCreateAccount: Boolean = false,
  val clickedUseEmail: Boolean = false,
  val clickedUsePhone: Boolean = false,
  val clickedPrimaryAction: Boolean = false,
  val hasEmailField: Boolean = false,
  val hasPhoneField: Boolean = false,
  val hasContinueButton: Boolean = false,
  val hasOtpField: Boolean = false,
  val hasPasswordField: Boolean = false,
  val hasResendButton: Boolean = false,
  val hasCaptchaChallenge: Boolean = false,
  val otpConfirmationDetected: Boolean = false,
  val pageErrorText: String = "",
  val pageHeading: String = "",
  val tapLabel: String = "",
  val tapX: Float = -1f,
  val tapY: Float = -1f,
  val viewportW: Float = 0f,
  val viewportH: Float = 0f,
  val looksCompleted: Boolean = false,
)

/**
 * Strictly domain-scoped DOM automation helper for official Facebook account creation forms.
 * - Verifies HTTPS + facebook.com/fb.com host before inspecting or filling ANY form field.
 * - Uses JSONObject.quote() for every dynamic parameter to eliminate JS string breakout/injection.
 * - Uses native input value setters + synthetic input/change/blur events for React/mobile web compatibility.
 * - Never reports OTP sent unless Facebook actually reveals the OTP verification field or confirmation text.
 * - Never logs passwords or OTP values, and never attempts to bypass CAPTCHA/verification challenges.
 */
object XAccountAutomationBridge {

  const val X_SIGNUP_URL = "https://m.facebook.com/reg/"

  fun isTrustedAccountHost(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = Uri.parse(url)
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return host == "facebook.com" ||
      host.endsWith(".facebook.com") ||
      host == "fb.com" ||
      host.endsWith(".fb.com") ||
      host == "meta.com" ||
      host.endsWith(".meta.com")
  }

  fun isOfficialSignupUrl(url: String?): Boolean {
    if (!isTrustedAccountHost(url)) return false
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path?.lowercase().orEmpty().trimEnd('/')
    if (path == "/reg" ||
      path == "/r.php" ||
      path.startsWith("/reg/") ||
      path.startsWith("/signup") ||
      path.startsWith("/caa") ||
      path.startsWith("/onboarding") ||
      path.startsWith("/wbloks") ||
      path.startsWith("/account") ||
      path.startsWith("/create") ||
      path.startsWith("/ig/") ||
      path.startsWith("/confirmemail") ||
      path.startsWith("/confirmphone")
    ) {
      return true
    }
    if (host == "meta.com" || host.endsWith(".meta.com")) {
      return path.startsWith("/auth") ||
        path.startsWith("/signup") ||
        path.startsWith("/register") ||
        path.startsWith("/account") ||
        path.startsWith("/create") ||
        path.startsWith("/onboarding") ||
        path.startsWith("/caa") ||
        path.isEmpty()
    }
    return false
  }

  /**
   * True when the WebView is already on an in-progress Facebook/Meta page (not login/home)
   * so Retry OTP continues from the current step instead of reloading back to "Get started".
   */
  fun isActiveSignupSessionUrl(url: String?): Boolean {
    if (!isTrustedAccountHost(url)) return false
    if (isOfficialSignupUrl(url)) return true
    if (isKnownLoginUrl(url)) return false
    val path = Uri.parse(url).path?.lowercase().orEmpty().trimEnd('/')
    return path != "/home" && path != "/home.php" && path.isNotEmpty()
  }

  fun isKnownLoginUrl(url: String?): Boolean {
    if (!isTrustedAccountHost(url)) return false
    val path = Uri.parse(url).path?.lowercase().orEmpty().trimEnd('/')
    return path == "/login" ||
      path == "/login.php" ||
      path.startsWith("/login/") ||
      path == "/checkpoint" ||
      path.startsWith("/checkpoint/")
  }

  /**
   * Classifies page state strictly from visible content & form elements first, using URL only
   * as a supporting signal (never assuming a page is Signup from URL alone).
   */
  fun classifyPageState(
    url: String,
    documentReadyState: String,
    isLoginPage: Boolean,
    hasCreateAccountButton: Boolean,
    hasNameField: Boolean,
    hasUsernameField: Boolean,
    hasEmailField: Boolean,
    hasBirthDateSelects: Boolean,
    hasEmailVerificationPrompt: Boolean,
    hasOtpField: Boolean,
    otpConfirmationDetected: Boolean,
    hasPasswordField: Boolean,
    hasAuthenticatedHomeIndicators: Boolean,
    looksCompleted: Boolean,
    bodyTextLength: Int = 100,
    rawPageStage: String = "",
  ): XSignupPageState {
    val hasRecognizedRawStage =
      rawPageStage == "LANDING" ||
        rawPageStage == "SIGNUP_ENTRY" ||
        rawPageStage == "DETAILS_FORM" ||
        rawPageStage == "NAME_STEP" ||
        rawPageStage == "PHONE_STEP" ||
        rawPageStage == "BIRTHDAY_STEP" ||
        rawPageStage == "GENDER_STEP" ||
        rawPageStage == "SMS_CHANNEL_STEP" ||
        rawPageStage == "PASSWORD_STEP" ||
        rawPageStage == "SAVE_INFO_STEP" ||
        rawPageStage == "REVIEW_STEP" ||
        rawPageStage == "OTP_STEP" ||
        rawPageStage == "EMAIL_VERIFY"
    if (documentReadyState.isNotBlank() && documentReadyState != "complete" &&
      !hasOtpField && !hasNameField && !hasBirthDateSelects && !isLoginPage &&
      !hasCreateAccountButton && !hasRecognizedRawStage
    ) {
      return XSignupPageState.LOADING
    }
    if (looksCompleted || hasAuthenticatedHomeIndicators) {
      return XSignupPageState.SIGNUP_COMPLETED
    }
    // Check explicit OTP / Email verification states first when not on Login Page
    if (!isLoginPage && (hasOtpField || otpConfirmationDetected)) {
      return XSignupPageState.OTP_VERIFICATION_PAGE
    }
    if (!isLoginPage && hasEmailVerificationPrompt) {
      return XSignupPageState.EMAIL_VERIFICATION_PAGE
    }
    // Strict Login Page check: never treat Facebook's Login screen (even with "Create new account") as Signup!
    val hasStrongSignupForm = hasNameField || hasBirthDateSelects
    if (isLoginPage && !hasStrongSignupForm) {
      return XSignupPageState.LOGIN_PAGE
    }
    if (hasStrongSignupForm || (hasEmailField && hasUsernameField && !isLoginPage) ||
      (!isLoginPage && isOfficialSignupUrl(url) && (hasEmailField || hasPasswordField))
    ) {
      return XSignupPageState.CREATE_ACCOUNT_FORM
    }
    if (hasCreateAccountButton && !isLoginPage) {
      return XSignupPageState.SIGNUP_ENTRY
    }
    if (rawPageStage == "LOADING" || (documentReadyState != "complete" && bodyTextLength < 40)) {
      return XSignupPageState.LOADING
    }
    if (rawPageStage == "OTP_STEP") return XSignupPageState.OTP_VERIFICATION_PAGE
    if (rawPageStage == "EMAIL_VERIFY") return XSignupPageState.EMAIL_VERIFICATION_PAGE
    if (rawPageStage == "LOGIN_PAGE") return XSignupPageState.LOGIN_PAGE
    if (rawPageStage == "SIGNUP_ENTRY" || rawPageStage == "LANDING") return XSignupPageState.SIGNUP_ENTRY
    if (rawPageStage == "DETAILS_FORM" || rawPageStage == "NAME_STEP" || rawPageStage == "PHONE_STEP" ||
      rawPageStage == "BIRTHDAY_STEP" || rawPageStage == "GENDER_STEP" ||
      rawPageStage == "SMS_CHANNEL_STEP" || rawPageStage == "PASSWORD_STEP" ||
      rawPageStage == "SAVE_INFO_STEP" || rawPageStage == "REVIEW_STEP"
    ) {
      return XSignupPageState.CREATE_ACCOUNT_FORM
    }
    if (rawPageStage == "COMPLETED") return XSignupPageState.SIGNUP_COMPLETED
    if (isKnownLoginUrl(url)) return XSignupPageState.LOGIN_PAGE
    return XSignupPageState.UNSUPPORTED_PAGE
  }

  /**
   * Executes one step of the official Facebook mobile signup flow using Phone Number:
   * (Create new account -> Name -> Birthday -> Gender -> Mobile Number -> Password -> Terms/Sign up -> SMS OTP).
   * Callers should poll across transitions until SMS OTP confirmation, CAPTCHA, error, or timeout.
   */
  fun runOtpSendRequest(
    webView: WebView,
    profile: AutomationProfileDraft,
    email: String,
    defaultPassword: String?,
    clickPrimaryWhenReady: Boolean = true,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    if (!isTrustedAccountHost(webView.url)) {
      onResult(AutomationInspectionResult(isAllowedHost = false, url = webView.url.orEmpty()))
      return
    }
    val script =
      buildAutofillDetailsScript(
        displayName = profile.displayName.trim(),
        email = email.trim(),
        username = profile.normalizedUsername,
        birthYear = profile.birthYear,
        birthMonth = profile.birthMonth,
        birthDay = profile.birthDay,
        defaultPassword = defaultPassword.orEmpty(),
        clickPrimaryWhenReady = clickPrimaryWhenReady,
      )
    evaluateInspectionScript(webView, script, onResult)
  }

  fun runDetailsAutofill(
    webView: WebView,
    profile: AutomationProfileDraft,
    email: String,
    defaultPassword: String?,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    runOtpSendRequest(
      webView = webView,
      profile = profile,
      email = email,
      defaultPassword = defaultPassword,
      clickPrimaryWhenReady = true,
      onResult = onResult,
    )
  }

  /**
   * Prepares Full Name, Preferred Username, Birth Date, and Email on the official Facebook signup form
   * without auto-clicking submit/verify so the user can review and trigger Facebook's own verification action.
   */
  fun runPrepareSignupForm(
    webView: WebView,
    profile: AutomationProfileDraft,
    email: String,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    runOtpSendRequest(
      webView = webView,
      profile = profile,
      email = email,
      defaultPassword = null,
      clickPrimaryWhenReady = false,
      onResult = onResult,
    )
  }

  fun runOtpSubmission(
    webView: WebView,
    otpCode: String,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    if (!isTrustedAccountHost(webView.url)) {
      onResult(AutomationInspectionResult(isAllowedHost = false, url = webView.url.orEmpty()))
      return
    }
    val script = buildOtpSubmitScript(otpCode.trim())
    evaluateInspectionScript(webView, script, onResult)
  }

  fun runPasswordAndContinueStep(
    webView: WebView,
    defaultPassword: String,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    if (!isTrustedAccountHost(webView.url)) {
      onResult(AutomationInspectionResult(isAllowedHost = false, url = webView.url.orEmpty()))
      return
    }
    val script = buildPasswordStepScript(defaultPassword)
    evaluateInspectionScript(webView, script, onResult)
  }

  fun inspectCurrentPage(
    webView: WebView,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    if (!isTrustedAccountHost(webView.url)) {
      onResult(AutomationInspectionResult(isAllowedHost = false, url = webView.url.orEmpty()))
      return
    }
    evaluateInspectionScript(webView, buildPageInspectScript(), onResult)
  }

  fun runResendOtpClick(
    webView: WebView,
    onResult: (clicked: Boolean) -> Unit,
  ) {
    if (!isTrustedAccountHost(webView.url)) {
      onResult(false)
      return
    }
    val script =
      """
      (function() {
        ${commonHelpersJs()}
        var clicked = clickPrimaryButton([
          "i didn't get the code", "didn't get the code", "didnt get the code",
          "send sms again", "resend sms", "send code again", "resend code",
          "text me again", "send a new code", "resend otp", "resend",
          "কোড পাইনি", "আবার কোড পাঠান", "পুনরায় পাঠান"
        ]);
        if (clicked) {
          res.clickedPrimaryAction = true;
        } else {
          var links = Array.prototype.slice.call(document.querySelectorAll('a, span, div[role="button"], button'));
          for (var i = 0; i < links.length; i++) {
            var el = links[i];
            if (!isVisible(el)) continue;
            var t = normalizeLabel(el);
            if (t.indexOf("didn't get") !== -1 || t.indexOf("didnt get") !== -1 ||
                t.indexOf("send sms again") !== -1 || t.indexOf("text me again") !== -1 ||
                t.indexOf("resend") !== -1 || t.indexOf("send code again") !== -1 ||
                t.indexOf("কোড পাইনি") !== -1 || t.indexOf("আবার কোড পাঠান") !== -1) {
              res.clickedPrimaryAction = scheduleNativeTap(el, t);
              break;
            }
          }
        }
        return JSON.stringify(res);
      })();
      """.trimIndent()
    try {
      webView.evaluateJavascript(script) { raw ->
        val parsed = parseInspectionResult(raw)
        if (parsed.clickedPrimaryAction) {
          if (parsed.tapX >= 0f && parsed.tapY >= 0f && parsed.viewportW > 0f && parsed.viewportH > 0f) {
            if (!performNativeTap(webView, parsed)) {
              runFallbackPendingTap(webView)
            }
          }
          onResult(true)
        } else {
          onResult(raw?.contains("true") == true)
        }
      }
    } catch (_: Exception) {
      onResult(false)
    }
  }

  fun extractActiveUsername(
    webView: WebView,
    onResult: (String?) -> Unit,
  ) {
    if (!isTrustedAccountHost(webView.url)) {
      onResult(null)
      return
    }
    val script =
      """
      (function() {
        ${commonHelpersJs()}
        var reserved = {
          'home.php': 1, 'reg': 1, 'r.php': 1, 'login': 1, 'login.php': 1,
          'watch': 1, 'marketplace': 1, 'groups': 1, 'notifications': 1,
          'messages': 1, 'menu': 1, 'bookmarks': 1, 'settings': 1,
          'checkpoint': 1, 'help': 1, 'recover': 1, 'pages': 1
        };
        var selectors = [
          'a[aria-label="Your profile"]',
          'a[aria-label="Profile"]',
          'a[aria-label="আপনার প্রোফাইল"]',
          'a[aria-label="প্রোফাইল"]',
          'a[data-sigil*="profile"]'
        ];
        for (var s = 0; s < selectors.length; s++) {
          var link = document.querySelector(selectors[s]);
          if (link && link.getAttribute('href')) {
            var href = String(link.getAttribute('href'));
            var idMatch = href.match(/id=(\d+)/);
            if (idMatch && idMatch[1]) return idMatch[1];
            var path = href.replace(/^https?:\/\/[^\/]+/, '').split('?')[0].replace(/^\//, '').split('/')[0];
            if (path && !reserved[path.toLowerCase()] && /^[A-Za-z0-9_.]{1,50}$/.test(path)) {
              return path;
            }
          }
        }
        return '';
      })();
      """.trimIndent()
    try {
      webView.evaluateJavascript(script) { raw ->
        val cleaned = raw?.trim()?.removeSurrounding("\"")?.trim().orEmpty()
        onResult(cleaned.takeIf { it.isNotBlank() && it != "null" })
      }
    } catch (_: Exception) {
      onResult(null)
    }
  }

  private fun evaluateInspectionScript(
    webView: WebView,
    script: String,
    onResult: (AutomationInspectionResult) -> Unit,
  ) {
    try {
      webView.evaluateJavascript(script) { rawResult ->
        val parsed = parseInspectionResult(rawResult)
        if (parsed.tapX >= 0f && parsed.tapY >= 0f && parsed.viewportW > 0f && parsed.viewportH > 0f) {
          val tapped = performNativeTap(webView, parsed)
          if (!tapped) {
            runFallbackPendingTap(webView)
          }
        }
        onResult(parsed)
      }
    } catch (_: Exception) {
      onResult(
        AutomationInspectionResult(
          isAllowedHost = isTrustedAccountHost(webView.url),
          url = webView.url.orEmpty(),
        ),
      )
    }
  }

  /**
   * Dispatches a trusted Android MotionEvent (ACTION_DOWN -> ACTION_UP) directly onto the WebView
   * at the normalized CSS viewport center returned by JS. Meta Bloks / React Native Web buttons
   * frequently ignore synthetic JS click() events where event.isTrusted === false.
   */
  internal fun performNativeTap(webView: WebView, result: AutomationInspectionResult): Boolean {
    val w = webView.width
    val h = webView.height
    if (w <= 0 || h <= 0 || result.viewportW <= 0f || result.viewportH <= 0f) return false
    val vx = (result.tapX / result.viewportW) * w.toFloat()
    val vy = (result.tapY / result.viewportH) * h.toFloat()
    if (vx !in 1f..(w - 1f) || vy !in 1f..(h - 1f)) return false
    return try {
      webView.post {
        try {
          val downTime = SystemClock.uptimeMillis()
          val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, vx, vy, 0)
          webView.dispatchTouchEvent(downEvent)
          downEvent.recycle()
          webView.postDelayed(
            {
              try {
                val upTime = SystemClock.uptimeMillis()
                val upEvent = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, vx, vy, 0)
                webView.dispatchTouchEvent(upEvent)
                upEvent.recycle()
              } catch (_: Exception) {
                // Safe no-op if WebView detached mid-tap
              }
            },
            65L,
          )
        } catch (_: Exception) {
          // Safe no-op if WebView detached
        }
      }
      true
    } catch (_: Exception) {
      false
    }
  }

  private fun runFallbackPendingTap(webView: WebView) {
    try {
      webView.evaluateJavascript(
        "(function(){var el=window.__fbflowPendingTapEl;window.__fbflowPendingTapEl=null;if(el){try{el.click();}catch(e){}}})();",
        null,
      )
    } catch (_: Exception) {
      // Safe no-op
    }
  }

  internal fun parseInspectionResult(rawResult: String?): AutomationInspectionResult {
    if (rawResult.isNullOrBlank() || rawResult == "null") {
      return AutomationInspectionResult()
    }
    return try {
      val decoded =
        if (rawResult.startsWith("\"") && rawResult.endsWith("\"")) {
          JSONObject("{\"v\":$rawResult}").getString("v")
        } else {
          rawResult
        }
      val json = JSONObject(decoded)
      val url = json.optString("url")
      val readyState = json.optString("documentReadyState")
      val pageStage = json.optString("pageStage", "UNKNOWN")
      val isLoginPage = json.optBoolean("isLoginPage", false)
      val hasCreateAccountBtn = json.optBoolean("hasCreateAccountButton", false)
      val hasName = json.optBoolean("hasNameField", false)
      val hasUsername = json.optBoolean("hasUsernameField", false)
      val hasEmail = json.optBoolean("hasEmailField", false)
      val hasPhone = json.optBoolean("hasPhoneField", false)
      val hasBirthSelects = json.optBoolean("hasBirthDateSelects", false)
      val hasGenderField = json.optBoolean("hasGenderField", false)
      val hasEmailVerifyPrompt = json.optBoolean("hasEmailVerificationPrompt", false)
      val hasOtp = json.optBoolean("hasOtpField", false)
      val otpConfirm = json.optBoolean("otpConfirmationDetected", false)
      val hasPassword = json.optBoolean("hasPasswordField", false)
      val hasAuthHome = json.optBoolean("hasAuthenticatedHomeIndicators", false)
      val looksCompleted = json.optBoolean("looksCompleted", false)
      val resolvedState =
        classifyPageState(
          url = url,
          documentReadyState = readyState,
          isLoginPage = isLoginPage,
          hasCreateAccountButton = hasCreateAccountBtn,
          hasNameField = hasName,
          hasUsernameField = hasUsername,
          hasEmailField = hasEmail || hasPhone,
          hasBirthDateSelects = hasBirthSelects || hasGenderField,
          hasEmailVerificationPrompt = hasEmailVerifyPrompt,
          hasOtpField = hasOtp,
          otpConfirmationDetected = otpConfirm,
          hasPasswordField = hasPassword,
          hasAuthenticatedHomeIndicators = hasAuthHome,
          looksCompleted = looksCompleted,
          rawPageStage = pageStage,
        )
      AutomationInspectionResult(
        isAllowedHost = json.optBoolean("isAllowedHost", false),
        url = url,
        documentReadyState = readyState,
        pageStage = pageStage,
        detectedPageState = resolvedState,
        isLoginPage = isLoginPage,
        hasCreateAccountButton = hasCreateAccountBtn,
        hasNameField = hasName,
        hasUsernameField = hasUsername,
        hasBirthDateSelects = hasBirthSelects,
        hasGenderField = hasGenderField,
        hasEmailVerificationPrompt = hasEmailVerifyPrompt,
        hasAuthenticatedHomeIndicators = hasAuthHome,
        foundAnyField = json.optBoolean("foundAnyField", false),
        filledName = json.optBoolean("filledName", false),
        filledEmail = json.optBoolean("filledEmail", false) || json.optBoolean("filledPhone", false),
        filledPhone = json.optBoolean("filledPhone", false),
        filledUsername = json.optBoolean("filledUsername", false),
        filledBirthDate = json.optBoolean("filledBirthDate", false),
        filledGender = json.optBoolean("filledGender", false),
        filledPassword = json.optBoolean("filledPassword", false),
        filledOtp = json.optBoolean("filledOtp", false),
        clickedCreateAccount = json.optBoolean("clickedCreateAccount", false),
        clickedUseEmail = json.optBoolean("clickedUseEmail", false),
        clickedUsePhone = json.optBoolean("clickedUsePhone", false),
        clickedPrimaryAction = json.optBoolean("clickedPrimaryAction", false),
        hasEmailField = hasEmail || hasPhone,
        hasPhoneField = hasPhone,
        hasContinueButton = json.optBoolean("hasContinueButton", false),
        hasOtpField = hasOtp,
        hasPasswordField = hasPassword,
        hasResendButton = json.optBoolean("hasResendButton", false),
        hasCaptchaChallenge = json.optBoolean("hasCaptchaChallenge", false),
        otpConfirmationDetected = otpConfirm,
        pageErrorText = json.optString("pageErrorText"),
        pageHeading = json.optString("pageHeading"),
        tapLabel = json.optString("tapLabel"),
        tapX = json.optDouble("tapX", -1.0).toFloat(),
        tapY = json.optDouble("tapY", -1.0).toFloat(),
        viewportW = json.optDouble("viewportW", 0.0).toFloat(),
        viewportH = json.optDouble("viewportH", 0.0).toFloat(),
        looksCompleted = looksCompleted,
      )
    } catch (_: Exception) {
      AutomationInspectionResult()
    }
  }

  private fun commonHelpersJs(): String =
    """
    var host = (window.location.hostname || '').toLowerCase();
    var isTrusted = window.location.protocol === 'https:' && (
      host === 'facebook.com' || host.endsWith('.facebook.com') ||
      host === 'fb.com' || host.endsWith('.fb.com') ||
      host === 'meta.com' || host.endsWith('.meta.com')
    );
    var res = {
      isAllowedHost: isTrusted,
      url: String(window.location.href || ''),
      documentReadyState: String(document.readyState || ''),
      pageStage: 'UNKNOWN',
      isLoginPage: false,
      hasCreateAccountButton: false,
      hasNameField: false,
      hasUsernameField: false,
      hasBirthDateSelects: false,
      hasGenderField: false,
      hasEmailVerificationPrompt: false,
      hasAuthenticatedHomeIndicators: false,
      foundAnyField: false,
      filledName: false,
      filledEmail: false,
      filledPhone: false,
      filledUsername: false,
      filledBirthDate: false,
      filledGender: false,
      filledPassword: false,
      filledOtp: false,
      clickedCreateAccount: false,
      clickedUseEmail: false,
      clickedUsePhone: false,
      clickedPrimaryAction: false,
      hasEmailField: false,
      hasPhoneField: false,
      hasContinueButton: false,
      hasOtpField: false,
      hasPasswordField: false,
      hasResendButton: false,
      hasCaptchaChallenge: false,
      otpConfirmationDetected: false,
      pageErrorText: '',
      pageHeading: '',
      tapLabel: '',
      tapX: -1,
      tapY: -1,
      viewportW: 0,
      viewportH: 0,
      looksCompleted: false
    };
    if (!isTrusted) { return JSON.stringify(res); }

    function isVisible(el) {
      if (!el) return false;
      var cur = el;
      for (var d = 0; d < 8 && cur && cur !== document.body; d++) {
        if (cur.getAttribute && String(cur.getAttribute('aria-hidden') || '').toLowerCase() === 'true') {
          return false;
        }
        cur = cur.parentElement;
      }
      var style = window.getComputedStyle(el);
      if (!style || style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') return false;
      var r = el.getBoundingClientRect();
      if (!(r.width > 0 && r.height > 0)) return false;
      var vw = window.innerWidth || (document.documentElement && document.documentElement.clientWidth) || 0;
      if (vw > 0 && (r.right <= 0 || r.left >= vw)) return false;
      return true;
    }

    function isLayoutPresent(el) {
      if (!el) return false;
      var style = window.getComputedStyle(el);
      if (!style || style.display === 'none' || style.visibility === 'hidden') return false;
      var r = el.getBoundingClientRect();
      return r.width > 0 && r.height > 0;
    }

    function isButtonEnabled(btn) {
      if (!btn || !isVisible(btn)) return false;
      if (btn.disabled) return false;
      if (String(btn.getAttribute('aria-disabled') || '').toLowerCase() === 'true') return false;
      return true;
    }

    function setNativeValue(el, value) {
      if (!el || value === undefined || value === null) return false;
      var nextVal = String(value);
      try { el.focus(); } catch (e) {}
      var prevVal = String(el.value || '');
      var proto = el.tagName === 'SELECT' ? window.HTMLSelectElement.prototype : window.HTMLInputElement.prototype;
      var desc = Object.getOwnPropertyDescriptor(proto, 'value');
      if (desc && desc.set) {
        desc.set.call(el, nextVal);
      } else {
        el.value = nextVal;
      }
      if (el._valueTracker && typeof el._valueTracker.setValue === 'function') {
        try { el._valueTracker.setValue(prevVal); } catch (e) {}
      }
      try {
        if (typeof InputEvent !== 'undefined') {
          el.dispatchEvent(new InputEvent('input', { bubbles: true, data: nextVal, inputType: 'insertText' }));
        } else {
          el.dispatchEvent(new Event('input', { bubbles: true }));
        }
      } catch (e) {
        el.dispatchEvent(new Event('input', { bubbles: true }));
      }
      el.dispatchEvent(new Event('change', { bubbles: true }));
      try { el.blur(); } catch (e) {}
      return true;
    }

    function setMaskedDateInputValue(el, formattedDate, digitsOnlyDate) {
      if (!el) return false;
      if (el.readOnly) return false;
      var expectedYear = String(digitsOnlyDate || '').slice(-4);
      function hasExpectedDigits(val) {
        var digits = String(val || '').replace(/\D/g, '');
        if (digits.length < 6) return false;
        return !expectedYear || digits.indexOf(expectedYear) !== -1;
      }
      if (hasExpectedDigits(el.value)) return true;

      setNativeValue(el, formattedDate);
      if (hasExpectedDigits(el.value)) return true;

      // Fallback for React/Bloks masked date inputs that reject prototype setter
      try {
        el.focus();
        if (typeof el.select === 'function') el.select();
        if (document.execCommand) {
          document.execCommand('selectAll', false, null);
          document.execCommand('insertText', false, formattedDate);
        }
      } catch (e) {}
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
      try { el.blur(); } catch (e) {}
      if (hasExpectedDigits(el.value)) return true;

      // Last attempt: insert raw digits (for auto-slash masks like MM/DD/YYYY)
      if (digitsOnlyDate) {
        setNativeValue(el, digitsOnlyDate);
        if (hasExpectedDigits(el.value)) return true;
        try {
          el.focus();
          if (document.execCommand) {
            document.execCommand('selectAll', false, null);
            document.execCommand('insertText', false, digitsOnlyDate);
          }
        } catch (e) {}
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        try { el.blur(); } catch (e) {}
        if (hasExpectedDigits(el.value)) return true;
      }
      return false;
    }

    function detectCaptcha() {
      var frames = Array.prototype.slice.call(document.querySelectorAll('iframe'));
      for (var i = 0; i < frames.length; i++) {
        if (!isVisible(frames[i])) continue;
        var src = String(frames[i].src || '').toLowerCase();
        if (src.indexOf('arkoselabs') !== -1 || src.indexOf('funcaptcha') !== -1 ||
            src.indexOf('recaptcha') !== -1 || src.indexOf('hcaptcha') !== -1 ||
            src.indexOf('challenges.cloudflare') !== -1) {
          return true;
        }
      }
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      if (bodyText.indexOf('security check') !== -1 && bodyText.indexOf('captcha') !== -1) {
        return true;
      }
      if (bodyText.indexOf('confirm you are human') !== -1 ||
          bodyText.indexOf("confirm you're human") !== -1 ||
          bodyText.indexOf('i am not a robot') !== -1) {
        return true;
      }
      return false;
    }

    function detectOtpConfirmation() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf('enter the code from your sms') !== -1 ||
        bodyText.indexOf('enter the code from your phone') !== -1 ||
        bodyText.indexOf('we sent an sms') !== -1 ||
        bodyText.indexOf('check your text messages') !== -1 ||
        bodyText.indexOf('sent to your mobile') !== -1 ||
        bodyText.indexOf('enter the confirmation code') !== -1 ||
        bodyText.indexOf('we sent a code') !== -1 ||
        bodyText.indexOf('we sent you a code') !== -1 ||
        bodyText.indexOf('sent a confirmation code') !== -1 ||
        bodyText.indexOf('confirmation code sent') !== -1 ||
        bodyText.indexOf('enter the 5-digit code') !== -1 ||
        bodyText.indexOf('enter the 6-digit code') !== -1 ||
        bodyText.indexOf('enter the code from your email') !== -1 ||
        bodyText.indexOf('নিশ্চিতকরণ কোড') !== -1 ||
        bodyText.indexOf('এসএমএস') !== -1 && bodyText.indexOf('কোড') !== -1;
    }

    function detectResendButton() {
      var nodes = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], a, span'));
      for (var i = 0; i < nodes.length; i++) {
        if (!isVisible(nodes[i])) continue;
        var t = String(nodes[i].innerText || nodes[i].getAttribute('aria-label') || '').trim().toLowerCase();
        if (t.indexOf("didn't get") !== -1 || t.indexOf("didnt get") !== -1 ||
            t.indexOf('send sms again') !== -1 || t.indexOf('text me again') !== -1 ||
            t.indexOf('send code again') !== -1 || t.indexOf('resend') !== -1 ||
            t.indexOf('কোড পাইনি') !== -1 || t.indexOf('আবার কোড পাঠান') !== -1) {
          return true;
        }
      }
      return false;
    }

    function detectPageHeading() {
      var headings = Array.prototype.slice.call(document.querySelectorAll('h1, h2, [role="heading"]'));
      for (var i = 0; i < headings.length; i++) {
        var h = headings[i];
        if (!isVisible(h)) continue;
        var txt = String(h.innerText || h.textContent || '').replace(/\s+/g, ' ').trim();
        if (txt.length >= 4 && txt.length <= 90) return txt;
      }
      var bodyLines = String((document.body && document.body.innerText) || '').split(/\n+/);
      for (var j = 0; j < Math.min(bodyLines.length, 6); j++) {
        var line = String(bodyLines[j] || '').replace(/\s+/g, ' ').trim();
        if (line.length >= 4 && line.length <= 80 && line.toLowerCase() !== 'x' && line !== '×') {
          return line;
        }
      }
      return '';
    }

    function detectErrorText() {
      var alerts = Array.prototype.slice.call(
        document.querySelectorAll('[role="alert"], [aria-live="assertive"], #reg_error_inner, #globalContainer [data-testid="error"], ._585n')
      );
      for (var i = 0; i < alerts.length; i++) {
        if (isVisible(alerts[i])) {
          var t = String(alerts[i].innerText || '').replace(/\s+/g, ' ').trim();
          if (t.length > 0 && t.length < 240) return t;
        }
      }
      var polite = Array.prototype.slice.call(document.querySelectorAll('[aria-live="polite"]'));
      var errRe = /(invalid|incorrect|try again|too many|error|couldn't|unable|already in use|not valid|please enter a valid|wrong|required|ভুল|অবৈধ|সমস্যা|চেষ্টা করুন)/i;
      for (var j = 0; j < polite.length; j++) {
        if (!isVisible(polite[j])) continue;
        var pt = String(polite[j].innerText || '').replace(/\s+/g, ' ').trim();
        if (pt.length > 3 && pt.length < 200 && errRe.test(pt)) return pt;
      }
      // Meta Bloks sometimes renders inline phone/form errors in plain visible text nodes without role="alert"
      var bodyLines = String((document.body && document.body.innerText) || '').split(/\n+/);
      var inlineErrRe = /(enter a valid mobile number|enter a valid phone number|please enter a valid mobile|please enter a valid phone|invalid mobile number|invalid phone number|this number isn't valid|isn't a valid mobile|already associated with an account|can't use this mobile number|try entering another number|you tried too many times|something went wrong|বৈধ মোবাইল নম্বর|সঠিক মোবাইল নম্বর|অবৈধ নম্বর)/i;
      for (var k = 0; k < bodyLines.length; k++) {
        var line = String(bodyLines[k] || '').replace(/\s+/g, ' ').trim();
        if (line.length > 5 && line.length < 180 && inlineErrRe.test(line)) {
          return line;
        }
      }
      return '';
    }

    function normalizeLabel(el) {
      if (!el) return '';
      var raw = String(el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '');
      return raw.replace(/\s+/g, ' ').trim().toLowerCase();
    }

    function isExcludedActionLabel(label) {
      if (!label) return true;
      return label === 'log in' || label === 'login' || label === 'লগ ইন' ||
        label === 'find my account' || label === 'find your account' || label === 'অ্যাকাউন্ট খুঁজুন' ||
        label === 'i already have an account' || label === 'already have an account' ||
        label === 'forgot password' || label === 'forgotten password' || label === 'পাসওয়ার্ড ভুলে গেছেন' ||
        label === 'close' || label === 'dismiss' || label === 'back' || label === 'cancel' ||
        label === '×' || label === 'x' || label === 'বন্ধ করুন' || label === 'বাতিল' ||
        label === 'learn more' || label === 'privacy policy' || label === 'terms' || label === 'cookies policy' ||
        label === 'sign up with email' || label === 'use email instead' || label === 'ইমেইল দিয়ে সাইন আপ করুন';
    }

    function findClickableAncestor(el) {
      var cur = el;
      for (var depth = 0; depth < 6 && cur && cur !== document.body; depth++) {
        var tag = String(cur.tagName || '').toLowerCase();
        var role = String(cur.getAttribute && cur.getAttribute('role') || '').toLowerCase();
        if (tag === 'button' || tag === 'a' || tag === 'input' || role === 'button' || role === 'link' ||
            (cur.getAttribute && cur.getAttribute('tabindex') === '0')) {
          return cur;
        }
        cur = cur.parentElement;
      }
      return el;
    }

    function triggerTap(el) {
      if (!el) return false;
      var target = findClickableAncestor(el);
      try { target.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
      try { if (target.focus) target.focus(); } catch (e) {}
      var r = target.getBoundingClientRect ? target.getBoundingClientRect() : { left: 0, top: 0, width: 0, height: 0 };
      var cx = Math.round(r.left + r.width / 2);
      var cy = Math.round(r.top + r.height / 2);
      var mouseOpts = { bubbles: true, cancelable: true, view: window, clientX: cx, clientY: cy };
      try {
        if (typeof PointerEvent !== 'undefined') {
          target.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerType: 'touch', isPrimary: true }, mouseOpts)));
        }
      } catch (e) {}
      try { target.dispatchEvent(new MouseEvent('mousedown', mouseOpts)); } catch (e) {}
      try {
        if (typeof PointerEvent !== 'undefined') {
          target.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerType: 'touch', isPrimary: true }, mouseOpts)));
        }
      } catch (e) {}
      try { target.dispatchEvent(new MouseEvent('mouseup', mouseOpts)); } catch (e) {}
      try { target.click(); } catch (e) {
        try { target.dispatchEvent(new MouseEvent('click', mouseOpts)); } catch (e2) {}
      }
      return true;
    }

    function scheduleNativeTap(el, labelHint) {
      if (!el) return false;
      var target = findClickableAncestor(el);
      try { target.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
      var r = target.getBoundingClientRect ? target.getBoundingClientRect() : null;
      var vw = window.innerWidth || (document.documentElement && document.documentElement.clientWidth) || 0;
      var vh = window.innerHeight || (document.documentElement && document.documentElement.clientHeight) || 0;
      window.__fbflowPendingTapEl = target;
      res.tapLabel = String(labelHint || normalizeLabel(target) || '').slice(0, 60);
      if (r && r.width > 0 && r.height > 0 && vw > 0 && vh > 0) {
        var cx = r.left + r.width / 2;
        var cy = r.top + r.height / 2;
        if (cx >= 1 && cx <= vw - 1 && cy >= 1 && cy <= vh - 1) {
          res.tapX = cx;
          res.tapY = cy;
          res.viewportW = vw;
          res.viewportH = vh;
          return true;
        }
      }
      return triggerTap(target);
    }

    function findPrimaryButton(keywords, allowSubmitFallback) {
      var useSubmitFallback = allowSubmitFallback !== false;
      var buttons = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], input[type="submit"], a[role="button"], [tabindex="0"]'));
      // 1. Exact keyword match first (prevents accidental clicks on close/submit/find-my-account)
      for (var k = 0; k < keywords.length; k++) {
        for (var i = 0; i < buttons.length; i++) {
          var btn = buttons[i];
          if (!isButtonEnabled(btn)) continue;
          var label = normalizeLabel(btn);
          if (isExcludedActionLabel(label)) continue;
          if (label === keywords[k]) {
            return btn;
          }
        }
      }
      // 2. Prefix match on standard buttons
      for (var k2 = 0; k2 < keywords.length; k2++) {
        for (var i2 = 0; i2 < buttons.length; i2++) {
          var btn2 = buttons[i2];
          if (!isButtonEnabled(btn2)) continue;
          var label2 = normalizeLabel(btn2);
          if (isExcludedActionLabel(label2)) continue;
          if (label2.indexOf(keywords[k2]) === 0 && label2.length < 40) {
            return btn2;
          }
        }
      }
      // 3. Direct form submit fallback (excluding login/find-account/close)
      if (useSubmitFallback) {
        var directSelectors = [
          'button[name="websubmit"]',
          'button[name="submit"]',
          'button[type="submit"]',
          'input[type="submit"]'
        ];
        for (var d = 0; d < directSelectors.length; d++) {
          var el = document.querySelector(directSelectors[d]);
          if (isButtonEnabled(el)) {
            var elLabel = normalizeLabel(el);
            if (!isExcludedActionLabel(elLabel)) {
              return el;
            }
          }
        }
      }
      // 4. Meta Bloks div/span exact text button fallback
      var fallbackNodes = Array.prototype.slice.call(document.querySelectorAll('span, div, a'));
      for (var fk = 0; fk < keywords.length; fk++) {
        for (var fi = 0; fi < fallbackNodes.length; fi++) {
          var fn = fallbackNodes[fi];
          if (!isVisible(fn) || fn.children.length > 2) continue;
          var fLabel = normalizeLabel(fn);
          if (fLabel === keywords[fk] && !isExcludedActionLabel(fLabel)) {
            return findClickableAncestor(fn);
          }
        }
      }
      return null;
    }

    function clickPrimaryButton(keywords) {
      var btn = findPrimaryButton(keywords);
      if (btn) {
        return scheduleNativeTap(btn, normalizeLabel(btn));
      }
      return false;
    }

    function clickCreateIfNeeded() {
      var entryKeywords = [
        'get started',
        'create new account',
        'create account',
        'শুরু করুন',
        'নতুন অ্যাকাউন্ট তৈরি করুন',
        'নতুন অ্যাকাউন্ট',
        'অ্যাকাউন্ট তৈরি করুন'
      ];
      // 1. Prioritize exact visible CTA text (handles Meta Account "Get started" button safely)
      var candidates = Array.prototype.slice.call(
        document.querySelectorAll('button, [role="button"], a, [tabindex="0"], input[type="button"], input[type="submit"]')
      );
      for (var k = 0; k < entryKeywords.length; k++) {
        for (var i = 0; i < candidates.length; i++) {
          var btn = candidates[i];
          if (!isButtonEnabled(btn)) continue;
          var label = normalizeLabel(btn);
          if (isExcludedActionLabel(label)) continue;
          if (label === entryKeywords[k]) {
            return scheduleNativeTap(btn, label);
          }
        }
      }
      // 2. Fallback for Bloks <span>/<div> rendered without role="button"
      var leafNodes = Array.prototype.slice.call(document.querySelectorAll('span, div'));
      for (var lk = 0; lk < entryKeywords.length; lk++) {
        for (var li = 0; li < leafNodes.length; li++) {
          var node = leafNodes[li];
          if (!isVisible(node) || node.children.length > 1) continue;
          var nLabel = normalizeLabel(node);
          if (nLabel === entryKeywords[lk]) {
            return scheduleNativeTap(node, nLabel);
          }
        }
      }
      // 3. Explicit data-testid / registration link fallback (never clicking self-URL or close icons)
      var byTestId = document.querySelector('[data-testid="open-registration-form-button"]');
      if (isButtonEnabled(byTestId)) {
        return scheduleNativeTap(byTestId, normalizeLabel(byTestId));
      }
      var curPath = String(window.location.pathname || '').replace(/\/+$/, '').toLowerCase();
      var links = Array.prototype.slice.call(document.querySelectorAll('a[href*="/reg/"], a[href*="/r.php"]'));
      for (var ai = 0; ai < links.length; ai++) {
        var lnk = links[ai];
        if (!isButtonEnabled(lnk)) continue;
        var lnkLabel = normalizeLabel(lnk);
        if (isExcludedActionLabel(lnkLabel)) continue;
        var href = String(lnk.getAttribute('href') || '').toLowerCase();
        var cleanHrefPath = href.replace(/^https?:\/\/[^\/]+/, '').split('?')[0].replace(/\/+$/, '');
        if (cleanHrefPath && cleanHrefPath !== curPath) {
          return scheduleNativeTap(lnk, lnkLabel);
        }
      }
      return false;
    }

    function clickUsePhoneToggle() {
      var nodes = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], a, span, div[role="button"]'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el)) continue;
        var txt = normalizeLabel(el);
        if (txt === 'sign up with mobile number' || txt === 'sign up with phone number' ||
            txt.indexOf('sign up with mobile') !== -1 || txt.indexOf('sign up with phone') !== -1 ||
            txt === 'use mobile number' || txt === 'use mobile number instead' ||
            txt === 'use phone number instead' || txt.indexOf('মোবাইল নম্বর দিয়ে') !== -1) {
          return scheduleNativeTap(el, txt);
        }
      }
      return false;
    }

    function isSmsChannelPageContext() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf('how do you want to receive') !== -1 ||
        bodyText.indexOf('choose how to get') !== -1 ||
        bodyText.indexOf('choose a way to confirm') !== -1 ||
        bodyText.indexOf('send code via sms') !== -1 ||
        bodyText.indexOf('get code via sms') !== -1 ||
        (bodyText.indexOf('via sms') !== -1 && bodyText.indexOf('whatsapp') !== -1);
    }

    function selectSmsChannelIfPrompted() {
      if (!isSmsChannelPageContext()) {
        window.__fbflowSmsPickedKey = '';
        return { prompted: false, tapped: false };
      }
      var smsKey = String(window.location.href || '') + ':' + detectPageHeading();
      var radios = Array.prototype.slice.call(document.querySelectorAll('input[type="radio"], [role="radio"]'));
      for (var ri = 0; ri < radios.length; ri++) {
        var r = radios[ri];
        var rt = getInputHintText(r) + ' ' + normalizeLabel(r);
        if (rt.indexOf('sms') !== -1 || rt.indexOf('text message') !== -1) {
          if (r.checked || String(r.getAttribute('aria-checked') || '').toLowerCase() === 'true') {
            return { prompted: true, tapped: false, alreadySelected: true };
          }
        }
      }
      if (window.__fbflowSmsPickedKey === smsKey) {
        return { prompted: true, tapped: false, alreadySelected: true };
      }
      var nodes = Array.prototype.slice.call(document.querySelectorAll('label, [role="radio"], [role="button"], button, span, div'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el) || (el.children && el.children.length > 3)) continue;
        var txt = normalizeLabel(el);
        if (
          txt === 'sms' ||
          txt.indexOf('send code via sms') !== -1 ||
          txt.indexOf('get code via sms') !== -1 ||
          txt.indexOf('via sms') !== -1 ||
          txt.indexOf('text message') !== -1
        ) {
          window.__fbflowSmsPickedKey = smsKey;
          return { prompted: true, tapped: scheduleNativeTap(el, 'sms'), alreadySelected: false };
        }
      }
      return { prompted: true, tapped: false, alreadySelected: false };
    }

    function getInputHintText(inp) {
      if (!inp) return '';
      var parts = [
        inp.name || '',
        inp.id || '',
        inp.autocomplete || '',
        inp.getAttribute('aria-label') || '',
        inp.placeholder || '',
        inp.getAttribute('data-testid') || ''
      ];
      if (inp.id) {
        try {
          var lbl = document.querySelector('label[for="' + inp.id.replace(/"/g, '\\"') + '"]');
          if (lbl) parts.push(lbl.innerText || lbl.textContent || '');
        } catch (e) {}
      }
      var ariaBy = inp.getAttribute('aria-labelledby');
      if (ariaBy) {
        var refIds = ariaBy.split(/\s+/);
        for (var ri = 0; ri < refIds.length; ri++) {
          var ref = refIds[ri] ? document.getElementById(refIds[ri]) : null;
          if (ref) parts.push(ref.innerText || ref.textContent || '');
        }
      }
      var wrappingLabel = inp.closest ? inp.closest('label') : null;
      if (wrappingLabel) {
        parts.push(wrappingLabel.innerText || wrappingLabel.textContent || '');
      }
      var parent = inp.parentElement;
      for (var d = 0; d < 2 && parent; d++) {
        var childInputs = parent.querySelectorAll ? parent.querySelectorAll('input').length : 0;
        if (childInputs > 1) break;
        var pText = String(parent.innerText || '').replace(/\s+/g, ' ').trim();
        if (pText.length > 0 && pText.length <= 90) {
          parts.push(pText);
        }
        parent = parent.parentElement;
      }
      return parts.join(' ').toLowerCase();
    }

    function isEditableInputType(inp) {
      if (!inp || inp.tagName !== 'INPUT') return false;
      var tp = String(inp.type || 'text').toLowerCase();
      return tp !== 'hidden' && tp !== 'password' && tp !== 'radio' &&
        tp !== 'checkbox' && tp !== 'submit' && tp !== 'button' && tp !== 'image' && tp !== 'file';
    }

    function isBirthdayPageContext() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf("what's your birthday") !== -1 ||
        bodyText.indexOf('whats your birthday') !== -1 ||
        bodyText.indexOf('choose your date of birth') !== -1 ||
        bodyText.indexOf('why do i need to provide my birthday') !== -1 ||
        bodyText.indexOf('birthday (mm/dd/yyyy)') !== -1 ||
        bodyText.indexOf('birthday (dd/mm/yyyy)') !== -1 ||
        bodyText.indexOf('birthday (yyyy-mm-dd)') !== -1 ||
        bodyText.indexOf('আপনার জন্মতারিখ') !== -1 ||
        bodyText.indexOf('জন্মতারিখ লিখুন') !== -1;
    }

    function isMobileNumberPageContext() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf("what's your mobile number") !== -1 ||
        bodyText.indexOf('enter your mobile number') !== -1 ||
        bodyText.indexOf("what's your phone number") !== -1 ||
        bodyText.indexOf('আপনার মোবাইল নম্বর') !== -1;
    }

    function isBirthdayHintText(hint) {
      return hint.indexOf('birthday') !== -1 ||
        hint.indexOf('date of birth') !== -1 ||
        hint.indexOf('mm/dd/yyyy') !== -1 ||
        hint.indexOf('dd/mm/yyyy') !== -1 ||
        hint.indexOf('yyyy-mm-dd') !== -1 ||
        hint.indexOf('bday') !== -1 ||
        hint.indexOf('জন্মতারিখ') !== -1;
    }

    function findBirthdayInput() {
      // 1. Native <input type="date"> (including opacity:0 overlay pickers used by Meta Bloks!)
      var dateInputs = Array.prototype.slice.call(document.querySelectorAll('input[type="date"]'));
      for (var di = 0; di < dateInputs.length; di++) {
        if (isLayoutPresent(dateInputs[di])) return dateInputs[di];
      }
      // 2. Explicit birthday / date-of-birth / age input (handles floating labels & masked inputs)
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isEditableInputType(inp) || !isLayoutPresent(inp)) continue;
        var hint = getInputHintText(inp);
        if (isBirthdayHintText(hint) || hint === 'age' || hint.indexOf(' বয়স') !== -1 || hint.indexOf('বয়স') !== -1) {
          return inp;
        }
      }
      // 3. Strictly on a birthday step screen, match the single editable text/tel/number input
      if (isBirthdayPageContext()) {
        var candidates = [];
        for (var j = 0; j < inputs.length; j++) {
          var cand = inputs[j];
          if (isEditableInputType(cand) && isLayoutPresent(cand)) {
            candidates.push(cand);
          }
        }
        if (candidates.length === 1) return candidates[0];
      }
      return null;
    }

    function isNamePageContext() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf("what's your name") !== -1 ||
        bodyText.indexOf('whats your name') !== -1 ||
        bodyText.indexOf('enter the name you use in real life') !== -1 ||
        bodyText.indexOf('আপনার নাম কী') !== -1 ||
        bodyText.indexOf('আপনার নাম লিখুন') !== -1;
    }

    function isPasswordPageContext() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf('create a password') !== -1 ||
        bodyText.indexOf('choose a password') !== -1 ||
        bodyText.indexOf('পাসওয়ার্ড তৈরি করুন') !== -1;
    }

    function getVisibleEditableInputs() {
      var out = [];
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        if (isVisible(inputs[i]) && isEditableInputType(inputs[i])) {
          out.push(inputs[i]);
        }
      }
      return out;
    }

    function findFirstNameInput() {
      var direct = document.querySelector('input[name="firstname"], input[autocomplete="given-name"]');
      if (direct && isVisible(direct)) return direct;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var hint = getInputHintText(inp);
        if (hint.indexOf('first name') !== -1 || hint.indexOf('given name') !== -1 || hint.indexOf('প্রথম নাম') !== -1 || hint.indexOf('নামের প্রথম অংশ') !== -1) return inp;
      }
      if (isNamePageContext()) {
        var vis = getVisibleEditableInputs();
        if (vis.length === 2) return vis[0];
      }
      return null;
    }

    function findLastNameInput() {
      var direct = document.querySelector('input[name="lastname"], input[autocomplete="family-name"]');
      if (direct && isVisible(direct)) return direct;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var hint = getInputHintText(inp);
        if (hint.indexOf('last name') !== -1 || hint.indexOf('surname') !== -1 || hint.indexOf('family name') !== -1 || hint.indexOf('পদবি') !== -1 || hint.indexOf('শেষ নাম') !== -1) return inp;
      }
      if (isNamePageContext()) {
        var vis = getVisibleEditableInputs();
        if (vis.length === 2) return vis[1];
      }
      return null;
    }

    function findNameInput() {
      var fn = findFirstNameInput();
      if (fn) return fn;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var hint = getInputHintText(inp);
        if (hint.indexOf('full name') !== -1 || hint.indexOf('পুরো নাম') !== -1 ||
            String(inp.name || '').toLowerCase() === 'name' || String(inp.autocomplete || '').toLowerCase() === 'name') {
          return inp;
        }
      }
      if (isNamePageContext()) {
        var vis = getVisibleEditableInputs();
        if (vis.length === 1) return vis[0];
      }
      return null;
    }

    function findUsernameInput() {
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var nm = String(inp.name || '').toLowerCase();
        var ac = String(inp.autocomplete || '').toLowerCase();
        var hint = getInputHintText(inp);
        if ((nm === 'username' || ac === 'username') &&
            hint.indexOf('email or phone') === -1 &&
            hint.indexOf('mobile number or email') === -1) {
          return inp;
        }
      }
      return null;
    }

    function findPhoneInput() {
      if (isBirthdayPageContext()) return null;
      var telDirect = Array.prototype.slice.call(
        document.querySelectorAll('input[type="tel"], input[autocomplete="tel"], input[inputmode="tel"], input[name="phone"], input[name="mobile"], input[name="contactpoint"], input[name="contact_point"]')
      );
      for (var ti = 0; ti < telDirect.length; ti++) {
        var tEl = telDirect[ti];
        if (!isVisible(tEl)) continue;
        if (isBirthdayHintText(getInputHintText(tEl))) continue;
        return tEl;
      }
      var regEmail = document.querySelector('input[name="reg_email__"]');
      if (regEmail && isVisible(regEmail)) {
        var rType = String(regEmail.type || '').toLowerCase();
        var rHint = getInputHintText(regEmail);
        var isEmailOnly = rType === 'email' || (rHint.indexOf('email') !== -1 && rHint.indexOf('mobile') === -1 && rHint.indexOf('phone') === -1 && rHint.indexOf('number') === -1);
        if (!isEmailOnly && !isBirthdayHintText(rHint)) return regEmail;
      }
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (!isVisible(el) || !isEditableInputType(el)) continue;
        var tp = String(el.type || '').toLowerCase();
        var hint = getInputHintText(el);
        var im = String(el.getAttribute('inputmode') || '').toLowerCase();
        if (isBirthdayHintText(hint) ||
            hint.indexOf('mobile number or email') !== -1 || hint.indexOf('email or phone') !== -1) {
          continue;
        }
        if (tp === 'tel' || im === 'tel' ||
            hint.indexOf('mobile number') !== -1 || hint.indexOf('phone number') !== -1 ||
            hint.indexOf('mobile') !== -1 || hint.indexOf('phone') !== -1 || hint.indexOf('মোবাইল') !== -1 || hint.indexOf('নম্বর') !== -1) {
          return el;
        }
      }
      if (isMobileNumberPageContext()) {
        var cands = [];
        for (var ci = 0; ci < inputs.length; ci++) {
          if (isVisible(inputs[ci]) && isEditableInputType(inputs[ci])) {
            cands.push(inputs[ci]);
          }
        }
        if (cands.length === 1) return cands[0];
      }
      return null;
    }

    function findEmailInput() {
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (!isVisible(el)) continue;
        var tp = String(el.type || '').toLowerCase();
        var ac = String(el.autocomplete || '').toLowerCase();
        var al = String(el.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(el.placeholder || '').toLowerCase();
        if (al.indexOf('mobile') !== -1 || al.indexOf('phone') !== -1 ||
            ph.indexOf('mobile') !== -1 || ph.indexOf('phone') !== -1) {
          continue;
        }
        if (tp === 'email' || ac === 'email' ||
            (al.indexOf('email') !== -1 && al.indexOf('re-enter') === -1) ||
            (ph.indexOf('email') !== -1 && ph.indexOf('re-enter') === -1)) {
          return el;
        }
      }
      return null;
    }

    function hasOtpInput() {
      var direct = document.querySelector('input[name="n"], input[name="code"], input[name="c"], input#recovery_code_entry, input[autocomplete="one-time-code"]');
      if (direct && isVisible(direct)) return direct;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (!isVisible(el)) continue;
        var name = String(el.name || '').toLowerCase();
        var ac = String(el.autocomplete || '').toLowerCase();
        var label = String(el.getAttribute('aria-label') || '').toLowerCase();
        var placeholder = String(el.placeholder || '').toLowerCase();
        if (ac === 'one-time-code' || name.indexOf('verif') !== -1 || name.indexOf('otp') !== -1 ||
            name.indexOf('code') !== -1 || label.indexOf('confirmation code') !== -1 ||
            label.indexOf('verification code') !== -1 || label.indexOf('enter code') !== -1 ||
            placeholder.indexOf('confirmation code') !== -1 || placeholder.indexOf('enter code') !== -1 ||
            placeholder.indexOf('fb-') !== -1 || label.indexOf('কোড') !== -1 || placeholder.indexOf('কোড') !== -1) {
          return el;
        }
      }
      return null;
    }

    function hasPasswordInput() {
      var regPw = document.querySelector('input[name="reg_passwd__"], input[autocomplete="new-password"]');
      if (regPw && isVisible(regPw)) return regPw;
      var el = document.querySelector('input[type="password"]');
      if (el && isVisible(el)) return el;
      if (isPasswordPageContext()) {
        var vis = getVisibleEditableInputs();
        if (vis.length === 1) return vis[0];
      }
      return null;
    }

    function hasDateOrAgeInput() {
      if (findBirthdayInput() !== null) return true;
      return isBirthdayPageContext();
    }

    function hasBirthSelects() {
      if (hasDateOrAgeInput()) return true;
      if (document.querySelector('select[name="birthday_month"], select[name="birthday_day"], select[name="birthday_year"]')) {
        return true;
      }
      var selects = Array.prototype.slice.call(document.querySelectorAll('select'));
      var hits = 0;
      for (var i = 0; i < selects.length; i++) {
        if (!isVisible(selects[i])) continue;
        var lbl = String(selects[i].getAttribute('aria-label') || selects[i].id || selects[i].name || '').toLowerCase();
        if (lbl.indexOf('month') !== -1 || lbl.indexOf('day') !== -1 || lbl.indexOf('year') !== -1) {
          hits++;
        }
      }
      return hits >= 2;
    }

    function hasGenderField() {
      var radios = Array.prototype.slice.call(document.querySelectorAll('input[name="sex"]'));
      for (var i = 0; i < radios.length; i++) {
        if (isVisible(radios[i]) || (radios[i].parentElement && isVisible(radios[i].parentElement))) return true;
      }
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      if (bodyText.indexOf("what's your gender") !== -1 || bodyText.indexOf('select your gender') !== -1 ||
          bodyText.indexOf('আপনার লিঙ্গ কী') !== -1) {
        return true;
      }
      return false;
    }

    function selectGenderIfPresent() {
      var key = String(window.location.href || '') + ':' + detectPageHeading();
      var radios = Array.prototype.slice.call(document.querySelectorAll('input[name="sex"]'));
      for (var i = 0; i < radios.length; i++) {
        var r = radios[i];
        if (r.checked) return { selected: true, tappedOption: false };
      }
      if (window.__fbflowGenderPickedKey === key) {
        return { selected: true, tappedOption: false };
      }
      for (var k = 0; k < radios.length; k++) {
        var rk = radios[k];
        if (String(rk.value) === '2' || String(rk.value).toLowerCase() === 'male') {
          window.__fbflowGenderPickedKey = key;
          var targetEl = isVisible(rk) ? rk : (rk.parentElement || rk);
          return { selected: true, tappedOption: scheduleNativeTap(targetEl, 'male') };
        }
      }
      if (radios.length > 0) {
        window.__fbflowGenderPickedKey = key;
        var firstTarget = isVisible(radios[0]) ? radios[0] : (radios[0].parentElement || radios[0]);
        return { selected: true, tappedOption: scheduleNativeTap(firstTarget, 'gender') };
      }
      if (!hasGenderField()) return { selected: false, tappedOption: false };
      var labels = Array.prototype.slice.call(document.querySelectorAll('label, [role="radio"], [role="button"], button, span, div'));
      for (var j = 0; j < labels.length; j++) {
        var el = labels[j];
        if (!isVisible(el) || (el.children && el.children.length > 2)) continue;
        var t = normalizeLabel(el);
        if (t === 'male' || t === 'পুরুষ' || t === 'female' || t === 'মহিলা') {
          window.__fbflowGenderPickedKey = key;
          return { selected: true, tappedOption: scheduleNativeTap(el, t) };
        }
      }
      return { selected: false, tappedOption: false };
    }

    function detectCreateAccountButton() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      if (bodyText.indexOf('get started on facebook with a meta account') !== -1 ||
          bodyText.indexOf('create a meta account') !== -1) {
        return true;
      }
      var byTestId = document.querySelector('[data-testid="open-registration-form-button"]');
      if (isVisible(byTestId)) return true;
      var nodes = Array.prototype.slice.call(document.querySelectorAll('a, button, [role="button"], [tabindex="0"], span, div'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el) || (el.children && el.children.length > 2)) continue;
        var label = normalizeLabel(el);
        if (label === 'create new account' || label === 'create account' ||
            label === 'get started' || label === 'শুরু করুন' ||
            label === 'নতুন অ্যাকাউন্ট তৈরি করুন') {
          return true;
        }
      }
      return false;
    }

    function detectEmailVerificationPrompt() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf('confirm your mobile number') !== -1 ||
        bodyText.indexOf('verify your phone number') !== -1 ||
        bodyText.indexOf('confirm your email') !== -1 ||
        bodyText.indexOf('verify your email') !== -1 ||
        bodyText.indexOf('enter the code from your sms') !== -1 ||
        bodyText.indexOf('enter the confirmation code') !== -1 ||
        bodyText.indexOf('we sent a code') !== -1 ||
        bodyText.indexOf('মোবাইল নম্বর নিশ্চিত করুন') !== -1;
    }

    function detectAuthenticatedHome() {
      var path = String(window.location.pathname || '').toLowerCase();
      var hasFeed = document.querySelector('[data-sigil="feed"], [role="feed"]') !== null;
      var hasProfileNav = document.querySelector('a[aria-label="Your profile"], a[aria-label="Profile"], a[href*="/profile.php"]') !== null;
      return path === '/home.php' || path === '/home' || (hasFeed && hasProfileNav);
    }

    function detectLoginPage() {
      var path = String(window.location.pathname || '').toLowerCase();
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      var hasSignupInputs = findFirstNameInput() !== null || hasBirthSelects() || hasGenderField() ||
        isBirthdayPageContext() ||
        document.querySelector('input[name="reg_email__"]') !== null ||
        document.querySelector('input[name="reg_passwd__"]') !== null ||
        document.querySelector('input[type="tel"]') !== null;
      if (hasSignupInputs || hasOtpInput() !== null || detectOtpConfirmation()) {
        return false;
      }
      if (path === '/login' || path === '/login.php' || path.indexOf('/login/') === 0) {
        return true;
      }
      var loginEmailEl = document.querySelector('input[name="email"]');
      var loginPassEl = document.querySelector('input[name="pass"]');
      if (loginEmailEl && loginPassEl && isVisible(loginEmailEl) && isVisible(loginPassEl)) {
        return true;
      }
      var hasFbLoginText =
        bodyText.indexOf('log in to facebook') !== -1 ||
        bodyText.indexOf('forgotten password') !== -1 ||
        bodyText.indexOf('forgot password') !== -1 ||
        bodyText.indexOf('mobile number or email') !== -1 ||
        bodyText.indexOf('email or phone number') !== -1 ||
        bodyText.indexOf('ফেসবুকে লগ ইন') !== -1 ||
        bodyText.indexOf('পাসওয়ার্ড ভুলে গেছেন') !== -1;
      if (hasFbLoginText && loginPassEl && isVisible(loginPassEl)) {
        return true;
      }
      return false;
    }
    """.trimIndent()

  private fun buildAutofillDetailsScript(
    displayName: String,
    email: String,
    username: String,
    birthYear: Int,
    birthMonth: Int,
    birthDay: Int,
    defaultPassword: String,
    clickPrimaryWhenReady: Boolean,
  ): String {
    val nameParts = displayName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val firstName = nameParts.firstOrNull().orEmpty()
    val lastName = nameParts.drop(1).joinToString(" ").ifBlank { firstName }
    val qName = JSONObject.quote(displayName)
    val qFirst = JSONObject.quote(firstName)
    val qLast = JSONObject.quote(lastName)
    val qEmail = JSONObject.quote(email)
    val qUser = JSONObject.quote(username)
    val qPass = JSONObject.quote(defaultPassword)
    val monthNames =
      listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
      )
    val qMonthName = JSONObject.quote(monthNames.getOrElse(birthMonth - 1) { "May" })

    return """
      (function() {
        ${commonHelpersJs()}

        res.hasAuthenticatedHomeIndicators = detectAuthenticatedHome();
        if (res.hasAuthenticatedHomeIndicators) {
          res.looksCompleted = true;
          res.pageStage = 'COMPLETED';
          return JSON.stringify(res);
        }

        res.hasCaptchaChallenge = detectCaptcha();
        res.otpConfirmationDetected = detectOtpConfirmation();
        res.hasResendButton = detectResendButton();
        res.hasEmailVerificationPrompt = detectEmailVerificationPrompt();
        res.hasNameField = findNameInput() !== null;
        res.hasUsernameField = findUsernameInput() !== null;
        res.hasBirthDateSelects = hasBirthSelects();
        res.hasGenderField = hasGenderField();
        res.hasCreateAccountButton = detectCreateAccountButton();
        res.isLoginPage = detectLoginPage();

        if (res.hasCaptchaChallenge) {
          res.pageStage = 'CAPTCHA';
          return JSON.stringify(res);
        }

        // NEVER fill or treat Facebook Login Page as a Signup Form!
        if (res.isLoginPage && !res.hasNameField && !res.hasBirthDateSelects && !res.hasGenderField) {
          res.pageStage = 'LOGIN_PAGE';
          res.hasEmailField = false;
          res.hasPhoneField = false;
          res.foundAnyField = false;
          return JSON.stringify(res);
        }

        var otpEl = hasOtpInput();
        if (otpEl || res.otpConfirmationDetected) {
          res.hasOtpField = otpEl !== null;
          res.foundAnyField = otpEl !== null || res.otpConfirmationDetected;
          res.pageStage = 'OTP_STEP';
          res.pageErrorText = detectErrorText();
          return JSON.stringify(res);
        }

        var firstInput = findFirstNameInput();
        var lastInput = findLastNameInput();
        var genericName = firstInput ? null : findNameInput();
        var visibleUsername = findUsernameInput();
        var visiblePhone = findPhoneInput();
        var visibleEmailOnly = visiblePhone ? null : findEmailInput();
        var pwInput = hasPasswordInput();
        res.hasPhoneField = visiblePhone !== null;
        res.hasEmailField = visiblePhone !== null;
        res.hasPasswordField = pwInput !== null;

        // If Facebook landed on Email-only contact step, switch BACK to Mobile Number (never switch to email!)
        if (!visiblePhone && visibleEmailOnly && !firstInput && !res.hasBirthDateSelects && !res.hasGenderField && !pwInput) {
          if (clickUsePhoneToggle()) {
            res.clickedUsePhone = true;
            res.foundAnyField = true;
            res.pageStage = 'SWITCH_TO_PHONE';
            return JSON.stringify(res);
          }
        }

        if (firstInput && $qFirst.length > 0) {
          var curFirst = String(firstInput.value || '').trim();
          res.filledName = curFirst === $qFirst ? true : setNativeValue(firstInput, $qFirst);
          res.foundAnyField = true;
        }
        if (lastInput && $qLast.length > 0) {
          var curLast = String(lastInput.value || '').trim();
          var lastOk = curLast === $qLast ? true : setNativeValue(lastInput, $qLast);
          res.filledName = res.filledName || lastOk;
          res.foundAnyField = true;
        }
        if (genericName && $qName.length > 0) {
          var curName = String(genericName.value || '').trim();
          res.filledName = curName === $qName ? true : setNativeValue(genericName, $qName);
          res.foundAnyField = true;
        }
        if (visiblePhone && $qEmail.length > 0) {
          var curPhone = String(visiblePhone.value || '').trim();
          var curPhoneCompact = curPhone.replace(/[\s\-()]/g, '');
          var targetCompact = $qEmail.replace(/[\s\-()]/g, '');
          var targetDigits = targetCompact.replace(/\D/g, '');
          if (curPhoneCompact === targetCompact) {
            res.filledPhone = true;
          } else {
            setNativeValue(visiblePhone, $qEmail);
            var afterPhoneDigits = String(visiblePhone.value || '').replace(/\D/g, '');
            if (afterPhoneDigits !== targetDigits) {
              try {
                visiblePhone.focus();
                if (typeof visiblePhone.select === 'function') visiblePhone.select();
                if (document.execCommand) {
                  document.execCommand('selectAll', false, null);
                  document.execCommand('insertText', false, $qEmail);
                }
              } catch (e) {}
              visiblePhone.dispatchEvent(new Event('input', { bubbles: true }));
              visiblePhone.dispatchEvent(new Event('change', { bubbles: true }));
              try { visiblePhone.blur(); } catch (e) {}
              afterPhoneDigits = String(visiblePhone.value || '').replace(/\D/g, '');
            }
            res.filledPhone = afterPhoneDigits.length >= 7 && (afterPhoneDigits === targetDigits || afterPhoneDigits.slice(-8) === targetDigits.slice(-8));
          }
          res.filledEmail = res.filledPhone;
          res.foundAnyField = true;
        }
        if (visibleUsername && $qUser.length > 0) {
          var curUser = String(visibleUsername.value || '').trim();
          res.filledUsername = curUser === $qUser ? true : setNativeValue(visibleUsername, $qUser);
          res.foundAnyField = true;
        }
        if (pwInput && $qPass.length > 0) {
          var curPass = String(pwInput.value || '');
          res.filledPassword = curPass === $qPass ? true : setNativeValue(pwInput, $qPass);
          res.foundAnyField = true;
        }

        // Fill Meta/Facebook birthday field: native date (incl. opacity:0 overlay), MM/DD/YYYY or DD/MM/YYYY masked text, age, or dropdowns
        var padM = String($birthMonth).padStart(2, '0');
        var padD = String($birthDay).padStart(2, '0');
        var isoDate = String($birthYear) + '-' + padM + '-' + padD;
        var usDate = padM + '/' + padD + '/' + String($birthYear);
        var intlDate = padD + '/' + padM + '/' + String($birthYear);
        var usDigits = padM + padD + String($birthYear);
        var intlDigits = padD + padM + String($birthYear);
        var isoDigits = String($birthYear) + padM + padD;
        var bodyTextForBirth = String((document.body && document.body.innerText) || '').toLowerCase();

        var bdayEl = findBirthdayInput();
        if (bdayEl) {
          res.foundAnyField = true;
          var bType = String(bdayEl.type || '').toLowerCase();
          var bHint = getInputHintText(bdayEl);
          if (bType === 'date') {
            if (setNativeValue(bdayEl, isoDate)) {
              var afterIso = String(bdayEl.value || '').trim();
              res.filledBirthDate = afterIso.indexOf(String($birthYear)) !== -1 || afterIso.length >= 8;
            }
          } else if (bHint === 'age' || bHint.indexOf('বয়স') !== -1) {
            var approxAge = Math.max(18, new Date().getFullYear() - $birthYear);
            if (setNativeValue(bdayEl, String(approxAge))) {
              res.filledBirthDate = String(bdayEl.value || '').trim().length > 0;
            }
          } else {
            var formatHint = bHint + ' ' + bodyTextForBirth;
            var formattedTarget = usDate;
            var digitsTarget = usDigits;
            if (formatHint.indexOf('dd/mm/yyyy') !== -1) {
              formattedTarget = intlDate;
              digitsTarget = intlDigits;
            } else if (formatHint.indexOf('yyyy-mm-dd') !== -1) {
              formattedTarget = isoDate;
              digitsTarget = isoDigits;
            }
            res.filledBirthDate = setMaskedDateInputValue(bdayEl, formattedTarget, digitsTarget);
          }
        }

        // Fill classic Facebook birthday dropdowns
        var selects = Array.prototype.slice.call(document.querySelectorAll('select'));
        var filledSelects = 0;
        for (var s = 0; s < selects.length; s++) {
          var sel = selects[s];
          if (!isVisible(sel)) continue;
          var label = String(sel.getAttribute('aria-label') || sel.id || sel.name || '').toLowerCase();
          var opts = Array.prototype.slice.call(sel.options || []);
          var targetVal = null;
          if (label.indexOf('month') !== -1) {
            for (var m = 0; m < opts.length; m++) {
              if (opts[m].value === String($birthMonth) ||
                  String(opts[m].text).toLowerCase() === $qMonthName.toLowerCase() ||
                  String(opts[m].text).toLowerCase() === $qMonthName.toLowerCase().slice(0, 3)) {
                targetVal = opts[m].value;
                break;
              }
            }
          } else if (label.indexOf('day') !== -1) {
            for (var d = 0; d < opts.length; d++) {
              if (opts[d].value === String($birthDay) || String(opts[d].text).trim() === String($birthDay)) {
                targetVal = opts[d].value;
                break;
              }
            }
          } else if (label.indexOf('year') !== -1) {
            for (var y = 0; y < opts.length; y++) {
              if (opts[y].value === String($birthYear) || String(opts[y].text).trim() === String($birthYear)) {
                targetVal = opts[y].value;
                break;
              }
            }
          }
          if (targetVal !== null && setNativeValue(sel, targetVal)) {
            filledSelects++;
          }
        }
        if (filledSelects > 0) {
          res.filledBirthDate = true;
          res.foundAnyField = true;
        }

        // Handle Facebook Gender step (2-step: pick option first via native tap, then tap Next on next poll)
        var genderResult = { selected: false, tappedOption: false };
        if (res.hasGenderField) {
          genderResult = selectGenderIfPresent();
          if (genderResult.selected) {
            res.filledGender = true;
            res.foundAnyField = true;
          }
        }

        res.pageHeading = detectPageHeading();
        res.pageErrorText = detectErrorText();
        var primaryKeywords = [
          'i agree', 'agree', 'sign up', 'send code', 'continue', 'next', 'confirm', 'submit',
          'not now', 'save', 'আমি সম্মত', 'সম্মত', 'সাইন আপ করুন', 'সাইন আপ', 'পরবর্তী', 'চালিয়ে যান', 'নিশ্চিত করুন'
        ];
        var nextBtn = findPrimaryButton(primaryKeywords);
        res.hasContinueButton = nextBtn !== null;

        if (res.foundAnyField || res.hasBirthDateSelects || res.hasGenderField) {
          if (pwInput && !firstInput && !visiblePhone) {
            res.pageStage = 'PASSWORD_STEP';
          } else if (res.hasBirthDateSelects && !firstInput && !visiblePhone && !pwInput) {
            res.pageStage = 'BIRTHDAY_STEP';
          } else if (res.hasGenderField && !firstInput && !visiblePhone && !pwInput) {
            res.pageStage = 'GENDER_STEP';
          } else if ((firstInput || lastInput || genericName) && !visiblePhone && !pwInput) {
            res.pageStage = 'NAME_STEP';
          } else if (visiblePhone && !firstInput && !pwInput) {
            res.pageStage = 'PHONE_STEP';
          } else {
            res.pageStage = 'DETAILS_FORM';
          }
          if ($clickPrimaryWhenReady && !res.pageErrorText) {
            if (genderResult.tappedOption) {
              res.clickedPrimaryAction = true;
            } else if (visiblePhone !== null && res.filledPhone && nextBtn) {
              res.clickedPrimaryAction = scheduleNativeTap(nextBtn, normalizeLabel(nextBtn));
            } else if ((res.filledName || res.filledBirthDate || res.filledGender || res.filledPassword) && nextBtn) {
              res.clickedPrimaryAction = scheduleNativeTap(nextBtn, normalizeLabel(nextBtn));
            }
          }
          return JSON.stringify(res);
        }

        // Handle "Choose how to receive code" (SMS vs WhatsApp) in 2 steps via trusted native tap
        if ($clickPrimaryWhenReady) {
          var smsResult = selectSmsChannelIfPrompted();
          if (smsResult.prompted) {
            res.foundAnyField = true;
            res.pageStage = 'SMS_CHANNEL_STEP';
            if (smsResult.tapped) {
              res.clickedPrimaryAction = true;
              return JSON.stringify(res);
            } else if (smsResult.alreadySelected && nextBtn) {
              res.clickedPrimaryAction = scheduleNativeTap(nextBtn, normalizeLabel(nextBtn));
              return JSON.stringify(res);
            }
          }
        }

        // Handle Meta/Facebook "Save your login info?" screen (Save + Not now) cleanly before Terms/Landing
        var bodyTextLower = String((document.body && document.body.innerText) || '').toLowerCase();
        var notNowBtn = findPrimaryButton(['not now', 'এখন নয়', 'এখন না'], false);
        var saveBtn = findPrimaryButton(['save', 'সংরক্ষণ করুন'], false);
        var isSaveInfoStep =
          bodyTextLower.indexOf('save your login info') !== -1 ||
          bodyTextLower.indexOf('save login info') !== -1 ||
          bodyTextLower.indexOf('remember password') !== -1 ||
          bodyTextLower.indexOf('remember login') !== -1 ||
          bodyTextLower.indexOf("we'll save") !== -1 ||
          bodyTextLower.indexOf('লগইন তথ্য') !== -1 ||
          bodyTextLower.indexOf('লগ ইন তথ্য') !== -1 ||
          (notNowBtn !== null && saveBtn !== null);
        if ($clickPrimaryWhenReady && isSaveInfoStep && !res.pageErrorText && (notNowBtn || saveBtn)) {
          var saveChoiceBtn = notNowBtn || saveBtn;
          res.clickedPrimaryAction = scheduleNativeTap(saveChoiceBtn, normalizeLabel(saveChoiceBtn));
          res.foundAnyField = true;
          res.pageStage = 'SAVE_INFO_STEP';
          return JSON.stringify(res);
        }

        // Handle intermediate Terms / Agreement / Confirm Info steps without text inputs
        var isTermsOrSaveStep =
          !isSmsChannelPageContext() && (
            bodyTextLower.indexOf('agree to facebook') !== -1 ||
            bodyTextLower.indexOf("agree to meta") !== -1 ||
            bodyTextLower.indexOf('terms and policies') !== -1 ||
            bodyTextLower.indexOf('privacy policy') !== -1 ||
            bodyTextLower.indexOf('finish signing up') !== -1 ||
            bodyTextLower.indexOf('confirm your mobile') !== -1 ||
            bodyTextLower.indexOf('confirm your account') !== -1 ||
            bodyTextLower.indexOf('শর্তাবলী') !== -1 ||
            bodyTextLower.indexOf('সম্মত হন') !== -1
          );
        if ($clickPrimaryWhenReady && isTermsOrSaveStep && !res.pageErrorText && nextBtn) {
          res.clickedPrimaryAction = scheduleNativeTap(nextBtn, normalizeLabel(nextBtn));
          res.foundAnyField = true;
          res.pageStage = 'REVIEW_STEP';
          return JSON.stringify(res);
        }

        // Tap "Get started" / "Create new account" as soon as visible — don't stall waiting for readyState === 'complete'
        if ($clickPrimaryWhenReady && clickCreateIfNeeded()) {
          res.clickedCreateAccount = true;
          res.clickedPrimaryAction = true;
          res.pageStage = 'LANDING';
          return JSON.stringify(res);
        }

        if (document.readyState !== 'complete') {
          res.pageStage = 'LOADING';
          return JSON.stringify(res);
        }

        var bodyLen = String((document.body && document.body.innerText) || '').trim().length;
        res.pageStage = bodyLen < 40 ? 'LOADING' : 'UNSUPPORTED';
        return JSON.stringify(res);
      })();
    """.trimIndent()
  }

  private fun buildOtpSubmitScript(otpCode: String): String {
    val qOtp = JSONObject.quote(otpCode)
    return """
      (function() {
        ${commonHelpersJs()}
        res.hasCaptchaChallenge = detectCaptcha();
        if (res.hasCaptchaChallenge) {
          res.pageStage = 'CAPTCHA';
          return JSON.stringify(res);
        }

        res.otpConfirmationDetected = detectOtpConfirmation();
        res.hasResendButton = detectResendButton();
        var otpEl = hasOtpInput();
        if (otpEl) {
          res.hasOtpField = true;
          res.foundAnyField = true;
          res.pageStage = 'OTP_STEP';
          res.filledOtp = setNativeValue(otpEl, $qOtp);
        res.clickedPrimaryAction = clickPrimaryButton(['continue', 'confirm', 'verify', 'next', 'submit', 'নিশ্চিত করুন', 'চালিয়ে যান', 'পরবর্তী']);
        }
        res.pageErrorText = detectErrorText();
        return JSON.stringify(res);
      })();
    """.trimIndent()
  }

  private fun buildPasswordStepScript(defaultPassword: String): String {
    val qPass = JSONObject.quote(defaultPassword)
    return """
      (function() {
        ${commonHelpersJs()}
        res.hasCaptchaChallenge = detectCaptcha();
        if (res.hasCaptchaChallenge) {
          res.pageStage = 'CAPTCHA';
          return JSON.stringify(res);
        }

        var pwInput = hasPasswordInput();
        if (pwInput) {
          res.hasPasswordField = true;
          res.foundAnyField = true;
          res.pageStage = 'PASSWORD_STEP';
          if ($qPass.length > 0) {
            res.filledPassword = setNativeValue(pwInput, $qPass);
            res.clickedPrimaryAction = clickPrimaryButton(['sign up', 'i agree', 'agree', 'next', 'continue', 'done', 'সাইন আপ করুন', 'পরবর্তী', 'চালিয়ে যান', 'সম্মত']);
          }
        } else {
          res.clickedPrimaryAction = clickPrimaryButton(['i agree', 'agree', 'sign up', 'next', 'continue', 'not now', 'skip', 'ok', 'সাইন আপ করুন', 'সম্মত', 'পরবর্তী', 'চালিয়ে যান']);
        }
        if (detectAuthenticatedHome()) {
          res.looksCompleted = true;
          res.pageStage = 'COMPLETED';
        }
        res.pageErrorText = detectErrorText();
        return JSON.stringify(res);
      })();
    """.trimIndent()
  }

  private fun buildPageInspectScript(): String =
    """
      (function() {
        ${commonHelpersJs()}
        res.hasAuthenticatedHomeIndicators = detectAuthenticatedHome();
        res.hasCaptchaChallenge = detectCaptcha();
        res.otpConfirmationDetected = detectOtpConfirmation();
        res.hasResendButton = detectResendButton();
        res.hasNameField = findNameInput() !== null;
        res.hasUsernameField = findUsernameInput() !== null;
        res.hasBirthDateSelects = hasBirthSelects();
        res.hasGenderField = hasGenderField();
        res.hasCreateAccountButton = detectCreateAccountButton();
        res.hasEmailVerificationPrompt = detectEmailVerificationPrompt();
        res.isLoginPage = detectLoginPage();
        res.hasPhoneField = !res.isLoginPage && findPhoneInput() !== null;
        res.hasEmailField = res.hasPhoneField;
        res.hasOtpField = !res.isLoginPage && hasOtpInput() !== null;
        res.hasPasswordField = !res.isLoginPage && hasPasswordInput() !== null;
        res.hasContinueButton = findPrimaryButton(['i agree', 'agree', 'next', 'continue', 'sign up', 'confirm', 'submit', 'পরবর্তী', 'চালিয়ে যান', 'সাইন আপ করুন', 'সম্মত']) !== null;
        res.foundAnyField = res.hasOtpField || res.hasPasswordField || res.hasPhoneField || res.hasNameField || res.hasBirthDateSelects || res.hasGenderField;
        var bodyLen = String((document.body && document.body.innerText) || '').trim().length;
        if (res.hasAuthenticatedHomeIndicators) {
          res.looksCompleted = true;
          res.pageStage = 'COMPLETED';
        } else if (res.hasCaptchaChallenge) {
          res.pageStage = 'CAPTCHA';
        } else if (res.hasOtpField || res.otpConfirmationDetected) {
          res.pageStage = 'OTP_STEP';
        } else if (res.hasEmailVerificationPrompt && !res.isLoginPage) {
          res.pageStage = 'EMAIL_VERIFY';
        } else if (res.isLoginPage && !res.hasNameField && !res.hasBirthDateSelects && !res.hasGenderField) {
          res.pageStage = 'LOGIN_PAGE';
        } else if (res.hasPasswordField && !res.isLoginPage && !res.hasNameField && !res.hasPhoneField) {
          res.pageStage = 'PASSWORD_STEP';
        } else if (res.hasBirthDateSelects && !res.isLoginPage && !res.hasNameField && !res.hasPhoneField && !res.hasPasswordField) {
          res.pageStage = 'BIRTHDAY_STEP';
        } else if (res.hasGenderField && !res.isLoginPage && !res.hasNameField && !res.hasPhoneField && !res.hasPasswordField) {
          res.pageStage = 'GENDER_STEP';
        } else if (res.hasNameField || res.hasBirthDateSelects || res.hasGenderField || (res.hasPhoneField && !res.isLoginPage)) {
          res.pageStage = 'DETAILS_FORM';
        } else if (res.hasCreateAccountButton && !res.isLoginPage) {
          res.pageStage = 'SIGNUP_ENTRY';
        } else if (document.readyState !== 'complete' || bodyLen < 40) {
          res.pageStage = 'LOADING';
        } else {
          res.pageStage = 'UNSUPPORTED';
        }
        res.pageHeading = detectPageHeading();
        res.pageErrorText = detectErrorText();
        return JSON.stringify(res);
      })();
    """.trimIndent()
}
