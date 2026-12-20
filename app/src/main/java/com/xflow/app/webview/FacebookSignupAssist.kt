package com.xflow.app.webview

import android.net.Uri
import android.webkit.WebView
import org.json.JSONObject

/**
 * Experimental, explicit-user-action form filling. Never claims an account or OTP is verified.
 * Optional continuation only clicks a recognized action in the filled form after explicit user action.
 * It never bypasses challenges or operates outside Facebook registration pages.
 */
object FacebookSignupAssist {
  fun isRegistrationUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase() ?: return false
    if (host != "facebook.com" && !host.endsWith(".facebook.com")) return false
    val path = uri.path.orEmpty().lowercase().trimEnd('/')
    return path == "/reg" || path.startsWith("/reg/")
  }

  /** The URL is checked again inside JS to guard against navigation between check and execution. */
  internal fun buildFillScript(first: String, last: String, email: String, password: String, otp: String, continueAfterFill: Boolean = false): String {
    val data = JSONObject().put("first", first).put("last", last).put("email", email)
      .put("password", password).put("otp", otp).put("continueAfterFill", continueAfterFill).toString()
    return """
      (function() {
        var h = String(location.hostname || '').toLowerCase();
        var p = String(location.pathname || '').toLowerCase().replace(/\/+$/, '');
        if (location.protocol !== 'https:' || !(h === 'facebook.com' || h.endsWith('.facebook.com')) || !(p === '/reg' || p.indexOf('/reg/') === 0)) return JSON.stringify({status:'blocked'});
        if (document.querySelector('iframe[src*="captcha" i], [id*="captcha" i], [data-testid*="captcha" i]')) return JSON.stringify({status:'challenge'});
        var data = $data;
        var fields = {
          first: ['input[name="firstname"]','input[name="first_name"]'],
          last: ['input[name="lastname"]','input[name="last_name"]'],
          email: ['input[name="reg_email__"]','input[name="reg_email_confirmation__"]','input[name="email"]'],
          password: ['input[name="reg_passwd__"]','input[name="new_password"]'],
          otp: ['input[name="code"]','input[name="confirmation_code"]','input[autocomplete="one-time-code"]']
        };
        var otpInputs = Array.prototype.slice.call(document.querySelectorAll('input[name="code"], input[name="confirmation_code"], input[autocomplete="one-time-code"]'));
        if (!data.otp && otpInputs.some(function(el) { return !el.disabled && el.getClientRects().length; }))
          return JSON.stringify({status:'otp_required'});
        var filled = [];
        var forms = [];
        Object.keys(fields).forEach(function(key) {
          if (!data[key]) return;
          fields[key].forEach(function(selector) {
            document.querySelectorAll(selector).forEach(function(el) {
              if (el.disabled || el.readOnly || el.type === 'hidden' || !el.getClientRects().length) return;
              var desc = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
              if (desc && desc.set) desc.set.call(el, data[key]); else el.value = data[key];
              el.dispatchEvent(new Event('input', {bubbles:true}));
              el.dispatchEvent(new Event('change', {bubbles:true}));
              if (filled.indexOf(key) < 0) filled.push(key);
              if (el.form && forms.indexOf(el.form) < 0) forms.push(el.form);
            });
          });
        });
        if (!filled.length) return JSON.stringify({status:'no_supported_fields', fields:filled});
        if (data.continueAfterFill) {
          if (forms.length !== 1) return JSON.stringify({status:'manual_required', fields:filled});
          var form = forms[0];
          // Native validity handles required radios/checkboxes, input formats and disabled controls.
          if (typeof form.checkValidity !== 'function' || !form.checkValidity())
            return JSON.stringify({status:'manual_required', fields:filled});
          var labels = ['next','continue','sign up','signup','submit','confirm','send code'];
          var candidates = Array.prototype.slice.call(form.querySelectorAll('button, input[type="submit"]'))
            .filter(function(el) {
              if (el.disabled || !el.getClientRects().length) return false;
              var label = String(el.innerText || el.value || el.getAttribute('aria-label') || '').trim().toLowerCase();
              return labels.indexOf(label) !== -1;
            });
          if (candidates.length !== 1) return JSON.stringify({status:'manual_required', fields:filled});
          var btn = candidates[0];
          var signature = String(location.pathname) + ':' + filled.slice().sort().join(',') + ':' + String(btn.innerText || btn.value || '').trim().toLowerCase();
          if (btn.__fbflowSubmittedSignature === signature) return JSON.stringify({status:'already_continued', fields:filled});
          btn.__fbflowSubmittedSignature = signature;
          btn.click();
          return JSON.stringify({status:'continued', fields:filled});
        }
        return JSON.stringify({status:'filled', fields:filled});
      })();
    """.trimIndent()
  }

  enum class StepStatus { FILLED, CONTINUED, WAITING, OTP_REQUIRED, CHALLENGE, BLOCKED, MANUAL_REQUIRED, NO_FIELDS, PAGE_CHANGED, ERROR }

  fun executeStep(webView: WebView?, first: String, last: String, email: String, password: String, otp: String,
    continueAfterFill: Boolean, onResult: (StepStatus) -> Unit) {
    if (webView == null || !isRegistrationUrl(webView.url)) { onResult(StepStatus.BLOCKED); return }
    if (listOf(first, last, email, password, otp).all { it.isEmpty() }) { onResult(StepStatus.NO_FIELDS); return }
    val sourceUrl = webView.url
    try {
      webView.evaluateJavascript(buildFillScript(first, last, email, password, otp, continueAfterFill)) { raw ->
        if (webView.url != sourceUrl) { onResult(StepStatus.PAGE_CHANGED); return@evaluateJavascript }
        val json = runCatching { JSONObject(JSONObject("{\"value\":$raw}").optString("value")) }.getOrNull()
        onResult(when (json?.optString("status")) {
          "filled" -> StepStatus.FILLED
          "continued" -> StepStatus.CONTINUED
          "already_continued" -> StepStatus.WAITING
          "otp_required" -> StepStatus.OTP_REQUIRED
          "challenge" -> StepStatus.CHALLENGE
          "blocked" -> StepStatus.BLOCKED
          "manual_required" -> StepStatus.MANUAL_REQUIRED
          "no_supported_fields" -> StepStatus.NO_FIELDS
          else -> StepStatus.ERROR
        })
      }
    } catch (_: Exception) { onResult(StepStatus.ERROR) }
  }

  fun fill(webView: WebView?, first: String, last: String, email: String, password: String, otp: String,
    continueAfterFill: Boolean = false, onResult: (String) -> Unit) {
    executeStep(webView, first, last, email, password, otp, continueAfterFill) { result ->
      onResult(when (result) {
        StepStatus.FILLED -> "Fields filled. Review on Facebook; verification is not confirmed."
        StepStatus.CONTINUED -> "One step submitted. Wait for Facebook; verification is not confirmed."
        StepStatus.WAITING -> "This step was already submitted; wait for Facebook."
        StepStatus.OTP_REQUIRED -> "Enter the code sent by Facebook; it has not been verified."
        StepStatus.CHALLENGE -> "Complete the verification challenge on Facebook."
        StepStatus.BLOCKED -> "Open the official Facebook registration page first."
        StepStatus.MANUAL_REQUIRED -> "Fields filled; finish required fields or choose the next action manually."
        StepStatus.NO_FIELDS -> "No supported fields found or no details were entered."
        StepStatus.PAGE_CHANGED -> "Page changed; inspect it before continuing."
        StepStatus.ERROR -> "Could not inspect this page. Continue on Facebook manually."
      })
    }
  }
}
