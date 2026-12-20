package com.xflow.app

import com.xflow.app.automation.FacebookSignupRunner
import com.xflow.app.webview.FacebookSignupAssist.StepStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FacebookSignupRunnerTest {
  @Test fun waitsForOtpWithoutClaimingVerification() = runTest {
    var attempts = 0
    val runner = FacebookSignupRunner(this, { "client-a" }, { false },
      { _, _, _, _, _ -> if (++attempts == 1) StepStatus.CONTINUED else StepStatus.OTP_REQUIRED }, {})
    runner.start("Jane", "Doe", "a@example.invalid", "password", "")
    advanceUntilIdle()
    assertEquals(2, attempts)
    assertFalse(runner.state.value.running)
    assertTrue(runner.state.value.message.contains("not verified"))
  }

  @Test fun refusesExistingSessionAndStopsAfterClientChange() = runTest {
    var client = "client-a"
    var calls = 0
    val connected = FacebookSignupRunner(this, { client }, { true },
      { _, _, _, _, _ -> calls++; StepStatus.CONTINUED }, {})
    connected.start("Jane", "Doe", "a@example.invalid", "password", "")
    advanceUntilIdle()
    assertEquals(0, calls)
    assertTrue(connected.state.value.message.contains("already signed in"))

    val runner = FacebookSignupRunner(this, { client }, { false },
      { _, _, _, _, _ -> calls++; client = "client-b"; StepStatus.CONTINUED }, {})
    runner.start("Jane", "Doe", "a@example.invalid", "password", "")
    advanceUntilIdle()
    assertEquals(1, calls)
    assertTrue(runner.state.value.message.contains("Client changed"))
  }

  @Test fun stopsAtChallengeOrUnrecognizedForm() = runTest {
    for (result in listOf(StepStatus.CHALLENGE, StepStatus.MANUAL_REQUIRED, StepStatus.NO_FIELDS)) {
      var calls = 0
      val runner = FacebookSignupRunner(this, { null }, { false },
        { _, _, _, _, _ -> calls++; result }, {})
      runner.start("Jane", "Doe", "a@example.invalid", "password", "")
      advanceUntilIdle()
      assertEquals(1, calls)
      assertFalse(runner.state.value.running)
    }
  }
}
