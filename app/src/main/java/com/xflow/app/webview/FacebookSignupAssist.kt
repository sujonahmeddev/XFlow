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
          var required = Array.prototype.slice.call(form.querySelectorAll('input[required], select[required]'));
          if (required.some(function(el) { return !el.disabled && el.getClientRects().length && !el.value; }))
            return JSON.stringify({status:'manual_required', fields:filled});
          var labels = ['next','continue','sign up','signup','submit','confirm','send code'];
          var candidates = Array.prototype.slice.call(form.querySelectorAll('button, input[type="submit"]'))
            .filter(function(el) {
              if (el.disabled || !el.getClientRects().length) return false;
              var label = String(el.innerText || el.value || el.getAttribute('aria-label') || '').trim().toLowerCase();
              return labels.indexOf(label) !== -1;
            });
          if (candidates.length !== 1) return JSON.stringify({status:'manual_required', fields:filled});
          candidates[0].click();
          return JSON.stringify({status:'continued', fields:filled});
        }
        return JSON.stringify({status:'filled', fields:filled});
      })();
    """.trimIndent()
  }

  fun fill(webView: WebView?, first: String, last: String, email: String, password: String, otp: String, continueAfterFill: Boolean = false, onResult: (String) -> Unit) {
    if (webView == null || !isRegistrationUrl(webView.url)) {
      onResult("Open Facebook's registration page first.")
      return
    }
    if (listOf(first, last, email, password, otp).all { it.isEmpty() }) {
      onResult("Enter at least one field to fill.")
      return
    }
    val sourceUrl = webView.url
    try {
      webView.evaluateJavascript(buildFillScript(first, last, email, password, otp, continueAfterFill)) { raw ->
        if (webView.url != sourceUrl) {
          onResult("Page changed; inspect it before trying again.")
          return@evaluateJavascript
        }
        val result = runCatching {
          val decoded = JSONObject("{\"value\":$raw}").optString("value")
          JSONObject(decoded)
        }.getOrNull()
        onResult(when (result?.optString("status")) {
          "filled" -> "Supported fields filled. Review and submit on Facebook; verification is not confirmed."
          "continued" -> "Fields filled and one step submitted. Wait for Facebook; verification is not confirmed."
          "manual_required" -> "Fields filled, but the next action or required fields are ambiguous. Continue manually."
          "challenge" -> "Verification challenge detected. Complete it on Facebook."
          "blocked" -> "Blocked outside the official Facebook registration page."
          else -> "No supported registration fields found on this page."
        })
      }
    } catch (_: Exception) {
      onResult("Could not fill this page. Continue on Facebook manually.")
    }
  }
}
