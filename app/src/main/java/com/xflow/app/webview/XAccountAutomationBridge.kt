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
  val hasEmailVerificationPrompt: Boolean = false,
  val hasAuthenticatedHomeIndicators: Boolean = false,
  val foundAnyField: Boolean = false,
  val filledName: Boolean = false,
  val filledEmail: Boolean = false,
  val filledUsername: Boolean = false,
  val filledBirthDate: Boolean = false,
  val filledPassword: Boolean = false,
  val filledOtp: Boolean = false,
  val clickedCreateAccount: Boolean = false,
  val clickedUseEmail: Boolean = false,
  val clickedPrimaryAction: Boolean = false,
  val hasEmailField: Boolean = false,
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
 * Strictly domain-scoped DOM automation helper for official X account creation forms.
 * - Verifies HTTPS + x.com/twitter.com host before inspecting or filling ANY form field.
 * - Uses JSONObject.quote() for every dynamic parameter to eliminate JS string breakout/injection.
 * - Uses native input value setters + synthetic input/change/blur events for React SPA compatibility.
 * - Never reports OTP sent unless X actually reveals the OTP verification field or confirmation text.
 * - Never logs passwords or OTP values, and never attempts to bypass CAPTCHA/verification challenges.
 */
object XAccountAutomationBridge {

  const val X_SIGNUP_URL = "https://x.com/i/flow/signup"

  fun isTrustedAccountHost(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = Uri.parse(url)
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return host == "x.com" ||
      host.endsWith(".x.com") ||
      host == "twitter.com" ||
      host.endsWith(".twitter.com")
  }

  fun isOfficialSignupUrl(url: String?): Boolean {
    if (!isTrustedAccountHost(url)) return false
    val path = Uri.parse(url).path?.lowercase().orEmpty().trimEnd('/')
    return path == "/i/flow/signup" || path == "/signup"
  }

  fun isKnownLoginUrl(url: String?): Boolean {
    if (!isTrustedAccountHost(url)) return false
    val path = Uri.parse(url).path?.lowercase().orEmpty().trimEnd('/')
    return path == "/i/flow/login" || path == "/login" || path == "/account/access"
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
    // Strict Login Page check: never treat X's Login screen (phone/Google/Apple/email-or-username) as Signup!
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
   * Executes one step of the official X signup flow (Create account -> Use email instead ->
   * fill Name/Email/Birth Date -> click Next/Continue/Sign up -> confirm OTP screen).
   * Callers should poll across SPA transitions until OTP confirmation, CAPTCHA, error, or timeout.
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
   * Prepares Full Name, Preferred Username, Birth Date, and Email on the official X signup form
   * without auto-clicking submit/verify so the user can review and trigger X's own verification action.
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
          "didn't receive email", "didnt receive", "didn't receive",
          "resend code", "resend email", "resend otp", "resend",
          "send again", "send a new code", "send another code"
        ]);
        if (!clicked) {
          var links = Array.prototype.slice.call(document.querySelectorAll('a, span, div[role="button"], button'));
          for (var i = 0; i < links.length; i++) {
            var el = links[i];
            if (!isVisible(el)) continue;
            var t = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
            if (t.indexOf("didn't receive") !== -1 || t.indexOf("resend") !== -1 || t.indexOf("send again") !== -1) {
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
        var profileLink = document.querySelector('a[data-testid="AppTabBar_Profile_Link"]');
        if (profileLink && profileLink.getAttribute('href')) {
          var href = String(profileLink.getAttribute('href')).replace(/^\//, '').split('/')[0];
          if (href && /^[A-Za-z0-9_]{1,15}$/.test(href)) return href;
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
      val hasBirthSelects = json.optBoolean("hasBirthDateSelects", false)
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
          hasEmailField = hasEmail,
          hasBirthDateSelects = hasBirthSelects,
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
        hasEmailVerificationPrompt = hasEmailVerifyPrompt,
        hasAuthenticatedHomeIndicators = hasAuthHome,
        foundAnyField = json.optBoolean("foundAnyField", false),
        filledName = json.optBoolean("filledName", false),
        filledEmail = json.optBoolean("filledEmail", false),
        filledUsername = json.optBoolean("filledUsername", false),
        filledBirthDate = json.optBoolean("filledBirthDate", false),
        filledPassword = json.optBoolean("filledPassword", false),
        filledOtp = json.optBoolean("filledOtp", false),
        clickedCreateAccount = json.optBoolean("clickedCreateAccount", false),
        clickedUseEmail = json.optBoolean("clickedUseEmail", false),
        clickedPrimaryAction = json.optBoolean("clickedPrimaryAction", false),
        hasEmailField = hasEmail,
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
      host === 'x.com' || host.endsWith('.x.com') ||
      host === 'twitter.com' || host.endsWith('.twitter.com')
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
      hasEmailVerificationPrompt: false,
      hasAuthenticatedHomeIndicators: false,
      foundAnyField: false,
      filledName: false,
      filledEmail: false,
      filledUsername: false,
      filledBirthDate: false,
      filledPassword: false,
      filledOtp: false,
      clickedCreateAccount: false,
      clickedUseEmail: false,
      clickedPrimaryAction: false,
      hasEmailField: false,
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
      // Framework validation may synchronously reject or rewrite the submitted value.
      return String(el.value) === String(value);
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
      if (bodyText.indexOf('authenticate your account') !== -1 && bodyText.indexOf('puzzle') !== -1) {
        return true;
      }
      if (bodyText.indexOf('confirm you are human') !== -1 || bodyText.indexOf('i am not a robot') !== -1) {
        return true;
      }
      return false;
    }

    function detectOtpConfirmation() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf('we sent you a code') !== -1 ||
        bodyText.indexOf('enter it below to verify') !== -1 ||
        bodyText.indexOf('verification code sent') !== -1 ||
        bodyText.indexOf('sent a verification code') !== -1 ||
        bodyText.indexOf('sent a code to') !== -1 ||
        bodyText.indexOf('check your email for') !== -1 ||
        bodyText.indexOf('enter the verification code') !== -1;
    }

    function detectResendButton() {
      var nodes = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], a, span'));
      for (var i = 0; i < nodes.length; i++) {
        if (!isVisible(nodes[i])) continue;
        var t = String(nodes[i].innerText || nodes[i].getAttribute('aria-label') || '').trim().toLowerCase();
        if (t.indexOf("didn't receive") !== -1 || t.indexOf("didnt receive") !== -1 ||
            t.indexOf('resend') !== -1 || t.indexOf('send again') !== -1) {
          return true;
        }
      }
      return false;
    }

    function detectErrorText() {
      var alerts = Array.prototype.slice.call(document.querySelectorAll('[role="alert"], [data-testid="toast"]'));
      for (var i = 0; i < alerts.length; i++) {
        if (isVisible(alerts[i])) {
          var t = String(alerts[i].innerText || '').trim();
          if (t.length > 0 && t.length < 240) return t;
        }
      }
      return '';
    }

    function findPrimaryButton(keywords) {
      var testIds = ['ocfSignupNextLink', 'ocfSignupReviewNextLink', 'ocfEnterEmailVerifyNextLink'];
      for (var tid = 0; tid < testIds.length; tid++) {
        var el = document.querySelector('[data-testid="' + testIds[tid] + '"]');
        if (isButtonEnabled(el)) return el;
      }
      var buttons = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], input[type="submit"], a[role="button"]'));
      for (var k = 0; k < keywords.length; k++) {
        for (var i = 0; i < buttons.length; i++) {
          var btn = buttons[i];
          if (!isButtonEnabled(btn)) continue;
          var label = String(btn.innerText || btn.value || btn.getAttribute('aria-label') || '').trim().toLowerCase();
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
      var byTestId = document.querySelector('[data-testid="signupButton"]');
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
        if (label === 'create account' || label === 'sign up' || href.indexOf('/i/flow/signup') !== -1) {
          btn.click();
          return true;
        }
      }
      return false;
    }

    function clickUseEmailToggle() {
      var nodes = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"], span, div[role="button"]'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el)) continue;
        var txt = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
        if (txt === 'use email instead' || txt === 'use email' || txt.indexOf('use email instead') !== -1) {
          el.click();
          return true;
        }
      }
      return false;
    }

    function findEmailInput() {
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (!isVisible(el)) continue;
        var nm = String(el.name || '').toLowerCase();
        var tp = String(el.type || '').toLowerCase();
        var ac = String(el.autocomplete || '').toLowerCase();
        var al = String(el.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(el.placeholder || '').toLowerCase();
        if (tp === 'email' || nm === 'email' || ac === 'email' ||
            al.indexOf('email') !== -1 || ph.indexOf('email') !== -1) {
          return el;
        }
      }
      return null;
    }

    function hasOtpInput() {
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var el = inputs[i];
        if (!isVisible(el)) continue;
        var name = String(el.name || '').toLowerCase();
        var ac = String(el.autocomplete || '').toLowerCase();
        var testId = String(el.getAttribute('data-testid') || '').toLowerCase();
        var label = String(el.getAttribute('aria-label') || '').toLowerCase();
        var placeholder = String(el.placeholder || '').toLowerCase();
        if (ac === 'one-time-code' || name.indexOf('verif') !== -1 || name.indexOf('otp') !== -1 ||
            name.indexOf('code') !== -1 || testId.indexOf('ocfentertexttextinput') !== -1 ||
            label.indexOf('verification code') !== -1 || label.indexOf('confirmation code') !== -1 ||
            placeholder.indexOf('verification code') !== -1 || placeholder.indexOf('code') !== -1) {
          return el;
        }
      }
      return null;
    }

    function hasPasswordInput() {
      var el = document.querySelector('input[type="password"]');
      return (el && isVisible(el)) ? el : null;
    }

    function detectReviewScreen() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      if (bodyText.indexOf('create your account') !== -1 &&
          (bodyText.indexOf('by signing up') !== -1 || findPrimaryButton(['sign up']) !== null)) {
        return true;
      }
      return document.querySelector('[data-testid="ocfSignupReviewNextLink"]') !== null;
    }

    function findNameInput() {
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        var inp = inputs[i];
        if (!isVisible(inp)) continue;
        var nm = String(inp.name || '').toLowerCase();
        var ac = String(inp.autocomplete || '').toLowerCase();
        var al = String(inp.getAttribute('aria-label') || '').toLowerCase();
        var ph = String(inp.placeholder || '').toLowerCase();
        if (nm === 'name' || ac === 'name' || al === 'name' || al === 'full name' || ph === 'name') {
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
        if ((nm === 'username' || ac === 'username' || al.indexOf('username') !== -1 || ph.indexOf('username') !== -1) &&
            al.indexOf('email or username') === -1 && ph.indexOf('email or username') === -1 &&
            al.indexOf('phone, email, or username') === -1 && ph.indexOf('phone, email, or username') === -1) {
          return inp;
        }
      }
      return null;
    }

    function hasBirthSelects() {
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

    function detectCreateAccountButton() {
      var byTestId = document.querySelector('[data-testid="signupButton"]');
      if (isVisible(byTestId)) return true;
      var nodes = Array.prototype.slice.call(document.querySelectorAll('a, button, [role="button"]'));
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        if (!isVisible(el)) continue;
        var label = String(el.innerText || el.getAttribute('aria-label') || '').trim().toLowerCase();
        var href = String(el.getAttribute('href') || '').toLowerCase();
        if (label === 'create account' || label === 'create an account' || href.indexOf('/i/flow/signup') !== -1) {
          return true;
        }
      }
      return false;
    }

    function detectEmailVerificationPrompt() {
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      return bodyText.indexOf('verify your email') !== -1 ||
        bodyText.indexOf('confirm your email') !== -1 ||
        bodyText.indexOf('we sent you a code') !== -1 ||
        bodyText.indexOf('verification email') !== -1 ||
        bodyText.indexOf('enter the verification code') !== -1 ||
        bodyText.indexOf('email verification') !== -1;
    }

    function detectAuthenticatedHome() {
      var path = String(window.location.pathname || '').toLowerCase();
      var hasProfileTab = document.querySelector('a[data-testid="AppTabBar_Profile_Link"]') !== null;
      var hasHomeTab = document.querySelector('a[data-testid="AppTabBar_Home_Link"]') !== null;
      return hasProfileTab && hasHomeTab;
    }

    function detectLoginPage() {
      var path = String(window.location.pathname || '').toLowerCase();
      var bodyText = String((document.body && document.body.innerText) || '').toLowerCase();
      var hasSignupInputs = findNameInput() !== null || hasBirthSelects();
      if (hasSignupInputs || hasOtpInput() !== null || detectOtpConfirmation()) {
        return false;
      }
      if (path === '/i/flow/login' || path === '/login' || path === '/account/access') {
        return true;
      }
      var hasGoogleOrAppleOrPhone =
        bodyText.indexOf('continue with google') !== -1 ||
        bodyText.indexOf('sign in with google') !== -1 ||
        bodyText.indexOf('continue with apple') !== -1 ||
        bodyText.indexOf('sign in with apple') !== -1 ||
        bodyText.indexOf('continue with phone') !== -1;
      var hasLoginIdentifierLabel =
        bodyText.indexOf('email or username') !== -1 ||
        bodyText.indexOf('phone, email, or username') !== -1 ||
        bodyText.indexOf('sign in to x') !== -1 ||
        bodyText.indexOf('sign in to twitter') !== -1 ||
        bodyText.indexOf('log in to x') !== -1 ||
        bodyText.indexOf('forgot password') !== -1;
      var loginInputCount = 0;
      var inputs = Array.prototype.slice.call(document.querySelectorAll('input'));
      for (var i = 0; i < inputs.length; i++) {
        if (!isVisible(inputs[i])) continue;
        var al = String(inputs[i].getAttribute('aria-label') || '').toLowerCase();
        var ph = String(inputs[i].placeholder || '').toLowerCase();
        var nm = String(inputs[i].name || '').toLowerCase();
        if (al.indexOf('email or username') !== -1 || ph.indexOf('email or username') !== -1 ||
            al.indexOf('phone, email, or username') !== -1 || ph.indexOf('phone, email, or username') !== -1 ||
            (nm === 'text' && (hasGoogleOrAppleOrPhone || hasLoginIdentifierLabel))) {
          loginInputCount++;
        }
      }
      if (hasLoginIdentifierLabel && (hasGoogleOrAppleOrPhone || loginInputCount > 0)) {
        return true;
      }
      if (hasGoogleOrAppleOrPhone && (loginInputCount > 0 || bodyText.indexOf('continue') !== -1)) {
        // Only mark LOGIN_PAGE if this is clearly the phone/google/apple + continue login gate
        var hasCreateYourAccountHeader = bodyText.indexOf('create your account') !== -1;
        if (!hasCreateYourAccountHeader) {
          return true;
        }
      }
      if (loginInputCount > 0) {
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
    val qName = JSONObject.quote(displayName)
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

        var path = String(window.location.pathname || '').toLowerCase();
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
        res.hasCreateAccountButton = detectCreateAccountButton();
        res.isLoginPage = detectLoginPage();

        if (res.hasCaptchaChallenge) {
          res.pageStage = 'CAPTCHA';
          return JSON.stringify(res);
        }

        // NEVER fill or treat X Login Page as a Signup Form!
        if (res.isLoginPage && !res.hasNameField && !res.hasBirthDateSelects) {
          res.pageStage = 'LOGIN_PAGE';
          res.hasEmailField = false;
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

        var pwInput = hasPasswordInput();
        if (pwInput) {
          res.hasPasswordField = true;
          res.foundAnyField = true;
          res.pageStage = 'PASSWORD_STEP';
          if ($qPass.length > 0) {
            res.filledPassword = setNativeValue(pwInput, $qPass);
          }
          res.pageErrorText = detectErrorText();
          return JSON.stringify(res);
        }

        if (detectReviewScreen()) {
          res.hasContinueButton = true;
          res.pageStage = 'REVIEW_STEP';
          if ($clickPrimaryWhenReady) {
            res.clickedPrimaryAction = clickPrimaryButton(['sign up', 'send code', 'continue', 'next']);
          }
          res.pageErrorText = detectErrorText();
          return JSON.stringify(res);
        }

        var visibleName = findNameInput();
        var visibleUsername = findUsernameInput();
        var visibleEmail = findEmailInput();
        res.hasEmailField = visibleEmail !== null;

        // If Name field is shown without Email field, switch from Phone to Email first
        if (!visibleEmail && visibleName) {
          if (clickUseEmailToggle()) {
            res.clickedUseEmail = true;
            res.foundAnyField = true;
            res.pageStage = 'PHONE_MODE';
            return JSON.stringify(res);
          }
        }

        if (visibleName && $qName.length > 0) {
          var curName = String(visibleName.value || '').trim();
          res.filledName = curName === $qName ? true : setNativeValue(visibleName, $qName);
          res.foundAnyField = true;
        }
        if (visibleEmail && $qEmail.length > 0) {
          var curEmail = String(visibleEmail.value || '').trim().toLowerCase();
          res.filledEmail = curEmail === $qEmail.toLowerCase() ? true : setNativeValue(visibleEmail, $qEmail);
          res.foundAnyField = true;
        }
        if (visibleUsername && $qUser.length > 0) {
          var curUser = String(visibleUsername.value || '').trim();
          res.filledUsername = curUser === $qUser ? true : setNativeValue(visibleUsername, $qUser);
          res.foundAnyField = true;
        }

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
              if (opts[m].value === String($birthMonth) || String(opts[m].text).toLowerCase() === $qMonthName.toLowerCase()) {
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

        res.pageErrorText = detectErrorText();
        var nextBtn = findPrimaryButton(['next', 'continue', 'send code', 'send otp', 'sign up']);
        res.hasContinueButton = nextBtn !== null;

        if (res.foundAnyField) {
          res.pageStage = 'DETAILS_FORM';
          if ($clickPrimaryWhenReady && visibleEmail !== null && res.filledEmail &&
              String(visibleEmail.value || '').trim().toLowerCase() === $qEmail.toLowerCase() &&
              !res.pageErrorText) {
            if (nextBtn) {
              nextBtn.click();
              res.clickedPrimaryAction = true;
            }
          }
          return JSON.stringify(res);
        }

        // No inputs visible yet — check if page is still booting or on X landing gate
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
          res.clickedPrimaryAction = clickPrimaryButton(['next', 'verify', 'continue', 'submit', 'confirm']);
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
            res.clickedPrimaryAction = clickPrimaryButton(['next', 'sign up', 'continue', 'done']);
          }
        } else {
          res.clickedPrimaryAction = clickPrimaryButton(['next', 'continue', 'skip for now', 'sign up']);
        }
        var path = String(window.location.pathname || '').toLowerCase();
        if (path === '/home' || path === '/home/') {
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
        res.hasCreateAccountButton = detectCreateAccountButton();
        res.hasEmailVerificationPrompt = detectEmailVerificationPrompt();
        res.isLoginPage = detectLoginPage();
        res.hasEmailField = !res.isLoginPage && findEmailInput() !== null;
        res.hasOtpField = !res.isLoginPage && hasOtpInput() !== null;
        res.hasPasswordField = !res.isLoginPage && hasPasswordInput() !== null;
        res.hasContinueButton = findPrimaryButton(['next', 'continue', 'sign up', 'send code', 'verify']) !== null;
        res.foundAnyField = res.hasOtpField || res.hasPasswordField || res.hasEmailField || res.hasNameField || res.hasBirthDateSelects;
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
        } else if (res.isLoginPage && !res.hasNameField && !res.hasBirthDateSelects) {
          res.pageStage = 'LOGIN_PAGE';
        } else if (res.hasPasswordField && !res.isLoginPage) {
          res.pageStage = 'PASSWORD_STEP';
        } else if (detectReviewScreen()) {
          res.pageStage = 'REVIEW_STEP';
        } else if (res.hasNameField || res.hasBirthDateSelects || (res.hasEmailField && !res.isLoginPage)) {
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
