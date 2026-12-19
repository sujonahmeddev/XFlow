package com.xflow.app

import com.xflow.app.automation.OtpVerificationObserver
import com.xflow.app.automation.OtpVerificationObserver.Outcome
import com.xflow.app.webview.AutomationInspectionResult
import org.junit.Assert.assertEquals
import org.junit.Test

class OtpVerificationObserverTest {
  @Test fun submissionOrOtpPageAloneDoesNotProveVerification() {
    assertEquals(Outcome.PENDING, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = true, filledOtp = true, clickedPrimaryAction = true)))
    assertEquals(Outcome.PENDING, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = true, hasOtpField = true, hasPasswordField = true)))
  }

  @Test fun onlyAnObservedNextStepConfirmsVerification() {
    assertEquals(Outcome.VERIFIED, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = true, hasPasswordField = true)))
    assertEquals(Outcome.PENDING, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = true, looksCompleted = true)))
  }

  @Test fun errorsAndChallengesTakePrecedenceOverProgress() {
    assertEquals(Outcome.ERROR, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = true, hasPasswordField = true, pageErrorText = "Invalid code")))
    assertEquals(Outcome.CHALLENGE, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = true, hasPasswordField = true, hasCaptchaChallenge = true)))
    assertEquals(Outcome.UNTRUSTED, OtpVerificationObserver.classify(
      AutomationInspectionResult(isAllowedHost = false, hasPasswordField = true)))
  }
}
