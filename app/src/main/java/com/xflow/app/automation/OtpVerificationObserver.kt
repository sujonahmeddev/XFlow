package com.xflow.app.automation

import android.webkit.WebView
import com.xflow.app.webview.AutomationInspectionResult
import com.xflow.app.webview.XAccountAutomationBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Shared, conservative interpretation of the page after submitting an OTP. */
internal object OtpVerificationObserver {
  enum class Outcome { PENDING, VERIFIED, ERROR, CHALLENGE, UNTRUSTED }

  fun classify(result: AutomationInspectionResult): Outcome = when {
    !result.isAllowedHost || result.isLoginPage -> Outcome.UNTRUSTED
    result.hasCaptchaChallenge -> Outcome.CHALLENGE
    result.pageErrorText.isNotBlank() -> Outcome.ERROR
    result.hasOtpField || result.otpConfirmationDetected -> Outcome.PENDING
    // A subsequent password step is evidence of progression; a click alone is not.
    result.hasPasswordField -> Outcome.VERIFIED
    else -> Outcome.PENDING
  }

  suspend fun observe(webView: WebView): AutomationInspectionResult? {
    repeat(12) {
      delay(1000)
      val result = withTimeoutOrNull(3000) {
        suspendCancellableCoroutine<AutomationInspectionResult> { continuation ->
          XAccountAutomationBridge.inspectCurrentPage(webView) { value ->
            if (continuation.isActive) continuation.resume(value)
          }
        }
      } ?: return null
      if (classify(result) != Outcome.PENDING) return result
    }
    return null
  }
}
