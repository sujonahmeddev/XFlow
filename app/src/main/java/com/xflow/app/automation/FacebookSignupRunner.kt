package com.xflow.app.automation

import com.xflow.app.webview.FacebookSignupAssist.StepStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Bounded foreground-only signup attempts. It never infers OTP/account success from a cookie.
 * Details stay in the running coroutine and are dropped on stop, timeout or challenge.
 */
class FacebookSignupRunner(
  private val scope: CoroutineScope,
  private val activeClientId: () -> String?,
  private val sessionConnected: () -> Boolean,
  private val step: suspend (String, String, String, String, String) -> StepStatus,
  private val wait: suspend () -> Unit = { delay(1500) },
) {
  data class State(val running: Boolean = false, val message: String = "")
  private val mutableState = MutableStateFlow(State())
  val state: StateFlow<State> = mutableState.asStateFlow()
  private var job: Job? = null
  private var generation = 0

  fun start(first: String, last: String, email: String, password: String, otp: String) {
    stop()
    if (sessionConnected()) {
      mutableState.value = State(message = "This session is already signed in. Use an empty client session first.")
      return
    }
    if (listOf(first, last, email, password, otp).all { it.isBlank() }) {
      mutableState.value = State(message = "Enter registration details first.")
      return
    }
    val client = activeClientId()
    val runGeneration = generation
    mutableState.value = State(running = true, message = "Attempting supported signup steps…")
    job = scope.launch {
      try {
        repeat(MAX_ATTEMPTS) {
          if (activeClientId() != client) {
            mutableState.value = State(message = "Client changed; automation stopped.")
            return@launch
          }
          when (step(first, last, email, password, otp)) {
            StepStatus.CONTINUED, StepStatus.WAITING, StepStatus.PAGE_CHANGED -> wait()
            StepStatus.OTP_REQUIRED -> { mutableState.value = State(message = "OTP required. Enter the code received from Facebook; it is not verified yet."); return@launch }
            StepStatus.CHALLENGE -> { mutableState.value = State(message = "Facebook requires a challenge. Complete it manually."); return@launch }
            StepStatus.BLOCKED -> { mutableState.value = State(message = "Open the official registration page. No step was verified."); return@launch }
            else -> { mutableState.value = State(message = "Unsupported or incomplete form. Continue manually; account is not verified."); return@launch }
          }
        }
        mutableState.value = State(message = "Timed out waiting for the next step. No account was marked verified.")
      } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
      } catch (_: Exception) {
        if (generation == runGeneration) mutableState.value = State(message = "Automation failed. Continue manually; no account was marked verified.")
      } finally {
        if (generation == runGeneration && mutableState.value.running) mutableState.value = State(message = "Automation stopped. No account was marked verified.")
      }
    }
  }

  fun stop() {
    generation += 1
    job?.cancel()
    job = null
    if (mutableState.value.running) mutableState.value = State(message = "Automation stopped. No account was marked verified.")
  }

  companion object { private const val MAX_ATTEMPTS = 24 }
}
