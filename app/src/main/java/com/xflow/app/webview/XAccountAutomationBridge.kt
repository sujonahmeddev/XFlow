package com.xflow.app.webview

import android.net.Uri
import android.webkit.WebView
import com.xflow.app.data.AutomationProfileDraft
import com.xflow.app.data.XSignupPageState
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
      host.endsWith(".fb.com")
  }

  fun isOfficialSignupUrl(url: String?): Boolean {
    if (!isTrustedAccountHost(url)) return false
    val path = Uri.parse(url).path?.lowercase().orEmpty().trimEnd('/')
    return path == "/reg" || path == "/r.php" || path.startsWith("/reg/")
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
    if (documentReadyState.isNotBlank() && documentReadyState != "complete" &&
      !hasOtpField && !hasNameField && !hasBirthDateSelects && !isLoginPage && !hasCreateAccountButton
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
    if (rawPageStage == "DETAILS_FORM" || rawPageStage == "PASSWORD_STEP" || rawPageStage == "REVIEW_STEP") {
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
        if (!clicked) {
          var links = Array.prototype.slice.call(document.querySelectorAll('a, span, div[role="button"], button'));
          for (var i = 0; i < links.length; i++) {
            var el = links[i];
            if (!isVisible(el)) continue;
            var t = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
            if (t.indexOf("didn't get") !== -1 || t.indexOf("didnt get") !== -1 ||
                t.indexOf("send sms again") !== -1 || t.indexOf("text me again") !== -1 ||
                t.indexOf("resend") !== -1 || t.indexOf("send code again") !== -1 ||
                t.indexOf("কোড পাইনি") !== -1 || t.indexOf("আবার কোড পাঠান") !== -1) {
              el.click();
              return "true";
            }
          }
        }
        return clicked ? "true" : "false";
      })();
      """.trimIndent()
    try {
      webView.evaluateJavascript(script) { raw ->
        onResult(raw?.contains("true") == true)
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
        onResult(parseInspectionResult(rawResult))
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
      host === 'fb.com' || host.endsWith('.fb.com')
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
      looksCompleted: false
    };
    if (!isTrusted) { return JSON.stringify(res); }

    function isVisible(el) {
      if (!el) return false;
      var style = window.getComputedStyle(el);
      if (!style || style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') return false;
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
      try { el.focus(); } catch (e) {}
      var proto = el.tagName === 'SELECT' ? window.HTMLSelectElement.prototype : window.HTMLInputElement.prototype;
      var desc = Object.getOwnPropertyDescriptor(proto, 'value');
      if (desc && desc.set) {
        desc.set.call(el, String(value));
      } else {
        el.value = String(value);
      }
      el.dispatchEvent(new Event('input', { bubbles: true }));
      el.dispatchEvent(new Event('change', { bubbles: true }));
      try { el.blur(); } catch (e) {}
      return true;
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

    function detectErrorText() {
      var alerts = Array.prototype.slice.call(
        document.querySelectorAll('[role="alert"], #reg_error_inner, #globalContainer [data-testid="error"], ._585n')
      );
      for (var i = 0; i < alerts.length; i++) {
        if (isVisible(alerts[i])) {
          var t = String(alerts[i].innerText || '').trim();
          if (t.length > 0 && t.length < 240) return t;
        }
      }
      return '';
    }

    function findPrimaryButton(keywords) {
      var directSelectors = [
        'button[name="websubmit"]',
        'button[name="submit"]',
        'button[type="submit"]',
        'input[type="submit"]'
      ];
      for (var d = 0; d < directSelectors.length; d++) {
        var el = document.querySelector(directSelectors[d]);
        if (isButtonEnabled(el)) {
          var elLabel = String(el.innerText || el.value || el.getAttribute('aria-label') || '').trim().toLowerCase();
          if (elLabel !== 'log in' && elLabel !== 'login' && elLabel !== 'লগ ইন') {
            return el;
          }
        }
      }
      var buttons = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], input[type="submit"], a[role="button"]'));
      for (var k = 0; k < keywords.length; k++) {
        for (var i = 0; i < buttons.length; i++) {
          var btn = buttons[i];
          if (!isButtonEnabled(btn)) continue;
          var label = String(btn.innerText || btn.value || btn.getAttribute('aria-label') || '').trim().toLowerCase();
          if (label === 'log in' || label === 'login' || label === 'লগ ইন') continue;
          if (label === keywords[k] || label.indexOf(keywords[k]) === 0) {
            return btn;
          }
        }
      }
      return null;
    }

    function clickPrimaryButton(keywords) {
      var btn = findPrimaryButton(keywords);
      if (btn) {
        btn.click();
        return true;
      }
      return false;
    }

    function clickCreateIfNeeded() {
      var byTestId = document.querySelector('[data-testid="open-registration-form-button"], a[href*="/reg/"], a[href*="/r.php"]');
      if (isButtonEnabled(byTestId)) {
        byTestId.click();
        return true;
      }
      var candidates = Array.prototype.slice.call(document.querySelectorAll('a, button, [role="button"]'));
      for (var i = 0; i < candidates.length; i++) {
        var btn = candidates[i];
        if (!isButtonEnabled(btn)) continue;
        var label = String(btn.innerText || btn.getAttribute('aria-label') || '').trim().toLowerCase();
        var href = String(btn.getAttribute('href') || '').toLowerCase();
        if (label === 'create new account' || label === 'create account' ||
            label === 'get started' || label === 'নতুন অ্যাকাউন্ট তৈরি করুন' ||
            label === 'শুরু করুন' || href.indexOf('/reg') !== -1 || href.indexOf('/r.php') !== -1) {
          btn.click();
          return true;
        }
      }
      return false;
    }

    function clickUsePhoneToggle() {
      var nodes = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], a, span, div[role="button"]'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el)) continue;
        var txt = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
        if (txt === 'sign up with mobile number' || txt === 'sign up with phone number' ||
            txt.indexOf('sign up with mobile') !== -1 || txt.indexOf('sign up with phone') !== -1 ||
            txt === 'use mobile number' || txt === 'use mobile number instead' ||
            txt === 'use phone number instead' || txt.indexOf('মোবাইল নম্বর দিয়ে') !== -1) {
          el.click();
          return true;
        }
      }
      return false;
    }

    function findFirstNameInput() {
      var direct = document.querySelector('input[name="firstname"], input[autocomplete="given-name"]');
      if (direct && isVisible(direct)) return direct;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var al = String(inp.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(inp.placeholder || '').toLowerCase();
        if (al.indexOf('first name') !== -1 || ph.indexOf('first name') !== -1) return inp;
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
        var al = String(inp.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(inp.placeholder || '').toLowerCase();
        if (al.indexOf('last name') !== -1 || al.indexOf('surname') !== -1 ||
            ph.indexOf('last name') !== -1 || ph.indexOf('surname') !== -1) return inp;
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
        var nm = String(inp.name || '').toLowerCase();
        var ac = String(inp.autocomplete || '').toLowerCase();
        var al = String(inp.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(inp.placeholder || '').toLowerCase();
        if (nm === 'name' || ac === 'name' || al === 'name' || al === 'full name' || ph === 'full name') {
          return inp;
        }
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
        var al = String(inp.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(inp.placeholder || '').toLowerCase();
        if ((nm === 'username' || ac === 'username') &&
            al.indexOf('email or phone') === -1 && ph.indexOf('email or phone') === -1 &&
            al.indexOf('mobile number or email') === -1 && ph.indexOf('mobile number or email') === -1) {
          return inp;
        }
      }
      return null;
    }

    function findPhoneInput() {
      var telDirect = document.querySelector('input[type="tel"], input[autocomplete="tel"], input[name="phone"], input[name="contactpoint"]');
      if (telDirect && isVisible(telDirect)) return telDirect;
      var regEmail = document.querySelector('input[name="reg_email__"]');
      if (regEmail && isVisible(regEmail)) {
        var rType = String(regEmail.type || '').toLowerCase();
        var rLabel = String(regEmail.getAttribute('aria-label') || regEmail.placeholder || '').toLowerCase();
        var isEmailOnly = rType === 'email' || (rLabel.indexOf('email') !== -1 && rLabel.indexOf('mobile') === -1 && rLabel.indexOf('phone') === -1 && rLabel.indexOf('number') === -1);
        if (!isEmailOnly) return regEmail;
      }
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (!isVisible(el)) continue;
        var tp = String(el.type || '').toLowerCase();
        if (tp === 'password' || tp === 'hidden' || tp === 'checkbox' || tp === 'radio' || tp === 'submit') continue;
        var ac = String(el.autocomplete || '').toLowerCase();
        var al = String(el.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(el.placeholder || '').toLowerCase();
        if (al.indexOf('mobile number or email') !== -1 || ph.indexOf('mobile number or email') !== -1 ||
            al.indexOf('email or phone') !== -1 || ph.indexOf('email or phone') !== -1) {
          continue;
        }
        if (tp === 'tel' || ac === 'tel' ||
            al.indexOf('mobile number') !== -1 || al.indexOf('phone number') !== -1 || al.indexOf('মোবাইল') !== -1 ||
            ph.indexOf('mobile number') !== -1 || ph.indexOf('phone number') !== -1 || ph.indexOf('মোবাইল') !== -1) {
          return el;
        }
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
      var regPw = document.querySelector('input[name="reg_passwd__"]');
      if (regPw && isVisible(regPw)) return regPw;
      var el = document.querySelector('input[type="password"]');
      return (el && isVisible(el)) ? el : null;
    }

    function hasDateOrAgeInput() {
      var dateEl = document.querySelector('input[type="date"]');
      if (dateEl && isVisible(dateEl)) return true;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var al = String(inp.getAttribute('aria-label') || inp.placeholder || inp.name || '').toLowerCase();
        if (al === 'age' || al.indexOf('birthday') !== -1 || al.indexOf('date of birth') !== -1 || al.indexOf('জন্মতারিখ') !== -1 || al.indexOf('বয়স') !== -1) {
          return true;
        }
      }
      return false;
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
      var radios = Array.prototype.slice.call(document.querySelectorAll('input[name="sex"]'));
      for (var i = 0; i < radios.length; i++) {
        var r = radios[i];
        if (String(r.value) === '2' || String(r.value).toLowerCase() === 'male') {
          if (r.checked) return true;
          try { r.click(); } catch (e) {}
          r.checked = true;
          r.dispatchEvent(new Event('change', { bubbles: true }));
          return true;
        }
      }
      if (radios.length > 0) {
        if (!radios[0].checked) {
          try { radios[0].click(); } catch (e) {}
          radios[0].checked = true;
          radios[0].dispatchEvent(new Event('change', { bubbles: true }));
        }
        return true;
      }
      if (!hasGenderField()) return false;
      var labels = Array.prototype.slice.call(document.querySelectorAll('label, [role="radio"], [role="button"], button, span'));
      for (var j = 0; j < labels.length; j++) {
        var el = labels[j];
        if (!isVisible(el)) continue;
        var t = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
        if (t === 'male' || t === 'পুরুষ' || t === 'female' || t === 'মহিলা') {
          el.click();
          return true;
        }
      }
      return false;
    }

    function detectCreateAccountButton() {
      var byTestId = document.querySelector('[data-testid="open-registration-form-button"], a[href*="/reg/"], a[href*="/r.php"]');
      if (isVisible(byTestId)) return true;
      var nodes = Array.prototype.slice.call(document.querySelectorAll('a, button, [role="button"]'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el)) continue;
        var label = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
        var href = String(el.getAttribute('href') || '').toLowerCase();
        if (label === 'create new account' || label === 'create account' ||
            label === 'নতুন অ্যাকাউন্ট তৈরি করুন' ||
            href.indexOf('/reg/') !== -1 || href.indexOf('/r.php') !== -1) {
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
          res.filledPhone = curPhone === $qEmail ? true : setNativeValue(visiblePhone, $qEmail);
          res.filledEmail = res.filledPhone;
          res.foundAnyField = true;
        }
        if (visibleUsername && $qUser.length > 0) {
          var curUser = String(visibleUsername.value || '').trim();
          res.filledUsername = curUser === $qUser ? true : setNativeValue(visibleUsername, $qUser);
          res.foundAnyField = true;
        }
        if (pwInput && $qPass.length > 0) {
          res.filledPassword = setNativeValue(pwInput, $qPass);
          res.foundAnyField = true;
        }

        // Fill <input type="date"> or age input if present
        var dateInput = document.querySelector('input[type="date"]');
        if (dateInput && isVisible(dateInput)) {
          var padM = String($birthMonth).padStart(2, '0');
          var padD = String($birthDay).padStart(2, '0');
          if (setNativeValue(dateInput, String($birthYear) + '-' + padM + '-' + padD)) {
            res.filledBirthDate = true;
            res.foundAnyField = true;
          }
        } else {
          var allInputs = Array.prototype.slice.call(document.querySelectorAll('input'));
          for (var ai = 0; ai < allInputs.length; ai++) {
            var aInp = allInputs[ai];
            if (!isVisible(aInp)) continue;
            var aLbl = String(aInp.getAttribute('aria-label') || aInp.placeholder || aInp.name || '').toLowerCase();
            if (aLbl === 'age' || aLbl.indexOf('বয়স') !== -1) {
              var approxAge = Math.max(18, new Date().getFullYear() - $birthYear);
              if (setNativeValue(aInp, String(approxAge))) {
                res.filledBirthDate = true;
                res.foundAnyField = true;
              }
            }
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

        // Handle Facebook Gender step
        if (res.hasGenderField && selectGenderIfPresent()) {
          res.filledGender = true;
          res.foundAnyField = true;
        }

        res.pageErrorText = detectErrorText();
        var primaryKeywords = [
          'i agree', 'agree', 'sign up', 'next', 'continue', 'send code', 'confirm', 'submit',
          'আমি সম্মত', 'সম্মত', 'সাইন আপ করুন', 'সাইন আপ', 'পরবর্তী', 'চালিয়ে যান', 'নিশ্চিত করুন'
        ];
        var nextBtn = findPrimaryButton(primaryKeywords);
        res.hasContinueButton = nextBtn !== null;

        if (res.foundAnyField) {
          res.pageStage = (pwInput && !firstInput && !visiblePhone) ? 'PASSWORD_STEP' : 'DETAILS_FORM';
          if ($clickPrimaryWhenReady && !res.pageErrorText) {
            if (visiblePhone !== null && res.filledPhone && nextBtn) {
              nextBtn.click();
              res.clickedPrimaryAction = true;
            } else if ((res.filledName || res.filledBirthDate || res.filledGender || res.filledPassword) && nextBtn) {
              nextBtn.click();
              res.clickedPrimaryAction = true;
            }
          }
          return JSON.stringify(res);
        }

        // Handle intermediate Terms / Agreement / Save Info / Get Started steps without text inputs
        var bodyTextLower = String((document.body && document.body.innerText) || '').toLowerCase();
        var isTermsOrSaveStep =
          bodyTextLower.indexOf('agree to facebook') !== -1 ||
          bodyTextLower.indexOf('terms and policies') !== -1 ||
          bodyTextLower.indexOf('privacy policy') !== -1 ||
          bodyTextLower.indexOf('finish signing up') !== -1 ||
          bodyTextLower.indexOf('শর্তাবলী') !== -1 ||
          bodyTextLower.indexOf('সম্মত হন') !== -1;
        if ($clickPrimaryWhenReady && isTermsOrSaveStep && !res.pageErrorText && nextBtn) {
          nextBtn.click();
          res.clickedPrimaryAction = true;
          res.foundAnyField = true;
          res.pageStage = 'REVIEW_STEP';
          return JSON.stringify(res);
        }

        if (document.readyState !== 'complete') {
          res.pageStage = 'LOADING';
          return JSON.stringify(res);
        }

        if (clickCreateIfNeeded()) {
          res.clickedCreateAccount = true;
          res.clickedPrimaryAction = true;
          res.pageStage = 'LANDING';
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
        } else if (res.hasNameField || res.hasBirthDateSelects || res.hasGenderField || (res.hasPhoneField && !res.isLoginPage)) {
          res.pageStage = 'DETAILS_FORM';
        } else if (res.hasCreateAccountButton && !res.isLoginPage) {
          res.pageStage = 'SIGNUP_ENTRY';
        } else if (document.readyState !== 'complete' || bodyLen < 40) {
          res.pageStage = 'LOADING';
        } else {
          res.pageStage = 'UNSUPPORTED';
        }
        res.pageErrorText = detectErrorText();
        return JSON.stringify(res);
      })();
    """.trimIndent()
}
