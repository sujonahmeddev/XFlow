package com.fbflow.app

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.fbflow.app.data.AccountCreationError
import com.fbflow.app.data.AccountCreationStage
import com.fbflow.app.data.AutomationInputValidator
import com.fbflow.app.data.BulkOtpStatus
import com.fbflow.app.data.ClientAccountRepository
import com.fbflow.app.data.DefaultPasswordStore
import com.fbflow.app.data.EncryptedPayload
import com.fbflow.app.data.PasswordSaveResult
import com.fbflow.app.data.SecretCipherProvider
import com.fbflow.app.data.UserPreferences
import com.fbflow.app.ui.theme.XFlowTheme
import com.fbflow.app.webview.XAccountAutomationBridge
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoAccountCreateRobolectricTest {

  @get:Rule val composeTestRule = createComposeRule()

  /** JVM AES-256-GCM cipher provider for Robolectric tests (production uses AndroidKeyStore). */
  private class TestAesGcmCipherProvider : SecretCipherProvider {
    private val key =
      KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()

    override fun encrypt(plaintext: ByteArray): EncryptedPayload {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, key)
      return EncryptedPayload(iv = cipher.iv, ciphertext = cipher.doFinal(plaintext))
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload.iv))
      return cipher.doFinal(payload.ciphertext)
    }
  }

  private fun createTempUserPreferences(name: String): Pair<UserPreferences, File> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "auto_${name}_${System.nanoTime()}.preferences_pb")
    val dataStore =
      PreferenceDataStoreFactory.create(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        produceFile = { file },
      )
    return UserPreferences(dataStore) to file
  }

  private fun createTempClientRepository(name: String): Pair<ClientAccountRepository, File> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "auto_clients_${name}_${System.nanoTime()}.json")
    return ClientAccountRepository(storeFile = file) to file
  }

  private fun createTempPasswordStore(name: String): Triple<DefaultPasswordStore, File, SecretCipherProvider> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "auto_pw_${name}_${System.nanoTime()}.enc")
    val provider = TestAesGcmCipherProvider()
    return Triple(DefaultPasswordStore(file, provider), file, provider)
  }

  private fun waitForCondition(timeoutMillis: Long = 3_000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (!condition() && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      composeTestRule.waitForIdle()
      if (!condition()) Thread.sleep(10L)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    composeTestRule.waitForIdle()
    assertTrue("Condition not met within ${timeoutMillis}ms", condition())
  }

  @Test
  fun `default password store encrypts payload without plaintext on disk and persists edits`() =
    runBlocking {
      val (store, file, provider) = createTempPasswordStore("encrypt")
      try {
        assertFalse(store.status.value.isConfigured)
        assertEquals(PasswordSaveResult.Empty, store.savePassword(""))
        assertEquals(PasswordSaveResult.TooShort, store.savePassword("short"))

        val secret = "SuperSecure!99"
        val saveResult = store.savePassword(secret)
        assertTrue(saveResult is PasswordSaveResult.Saved)
        assertTrue(store.status.value.isConfigured)
        assertEquals(secret.length, store.status.value.length)

        // Verify disk file never contains plaintext password
        val rawDiskContent = file.readText(Charsets.UTF_8)
        assertFalse(rawDiskContent.contains(secret))

        // Reopen with same cipher provider -> decrypts accurately
        val reopened = DefaultPasswordStore(file, provider)
        assertEquals(secret, reopened.loadPassword())

        // Update password
        val updatedSecret = "AnotherStrong#2026"
        assertTrue(reopened.savePassword(updatedSecret) is PasswordSaveResult.Saved)
        assertEquals(updatedSecret, reopened.loadPassword())

        // Clear password
        reopened.clearPassword()
        assertFalse(reopened.status.value.isConfigured)
        assertNull(reopened.loadPassword())
      } finally {
        file.delete()
        File("${file.absolutePath}.lock").delete()
      }
    }

  @Test
  fun `trusted host check and input validators enforce security boundaries`() {
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://m.facebook.com/reg/"))
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://www.facebook.com/home.php"))
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://fb.com/reg/"))
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://auth.meta.com/signup"))
    assertTrue(XAccountAutomationBridge.isOfficialSignupUrl("https://auth.meta.com/signup"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("http://m.facebook.com/reg/"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("https://evil-facebook.com/reg/"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("https://facebook.com.phish.example/"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("javascript:alert(1)"))

    assertTrue(AutomationInputValidator.isValidPhoneNumber("+8801712345678"))
    assertTrue(AutomationInputValidator.isValidPhoneNumber("01712345678"))
    assertFalse(AutomationInputValidator.isValidPhoneNumber(""))
    assertFalse(AutomationInputValidator.isValidPhoneNumber("bad-phone"))
    assertFalse(AutomationInputValidator.isValidPhoneNumber("123"))
    assertEquals("+8801712345678", AutomationInputValidator.normalizePhoneNumber("+880 1712-345678"))

    assertTrue(AutomationInputValidator.isValidOtp("482913"))
    assertFalse(AutomationInputValidator.isValidOtp(""))
    assertFalse(AutomationInputValidator.isValidOtp("12"))
    assertFalse(AutomationInputValidator.isValidOtp("abc-!@#"))

    // Verify all 8 exact OTP lifecycle status labels
    assertEquals("Not Started", BulkOtpStatus.NOT_STARTED.label)
    assertEquals("Sending OTP...", BulkOtpStatus.SENDING_OTP.label)
    assertEquals("OTP Sent", BulkOtpStatus.OTP_SENT.label)
    assertEquals("Waiting for OTP", BulkOtpStatus.PENDING.label)
    assertEquals("Verifying OTP...", BulkOtpStatus.VERIFYING.label)
    assertEquals("OTP Verified", BulkOtpStatus.VERIFIED.label)
    assertEquals("Request Failed", BulkOtpStatus.REQUEST_FAILED.label)
    assertEquals("Verification Failed", BulkOtpStatus.FAILED.label)

    // Verify bridge parses extended SPA & OTP confirmation metadata safely
    val raw =
      "\"{\\\"isAllowedHost\\\":true,\\\"pageStage\\\":\\\"OTP_STEP\\\",\\\"otpConfirmationDetected\\\":true,\\\"hasOtpField\\\":true,\\\"hasResendButton\\\":true,\\\"documentReadyState\\\":\\\"complete\\\"}\""
    val parsed = XAccountAutomationBridge.parseInspectionResult(raw)
    assertTrue(parsed.isAllowedHost)
    assertEquals("OTP_STEP", parsed.pageStage)
    assertTrue(parsed.otpConfirmationDetected)
    assertTrue(parsed.hasOtpField)
    assertTrue(parsed.hasResendButton)
    assertEquals("complete", parsed.documentReadyState)
  }

  @Test
  fun `settings account automation manages default password independently of client sessions`() {
    val (prefs, userFile) = createTempUserPreferences("settings_auto")
    val (repo, clientFile) = createTempClientRepository("settings_auto")
    val (pwStore, pwFile, _) = createTempPasswordStore("settings_auto")
    try {
      val viewModel =
        XFlowViewModel(
          userPreferences = prefs,
          clientAccountRepository = repo,
          defaultPasswordStore = pwStore,
        )
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      // Open Settings -> Account Automation -> Default Password
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_settings_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("settings_cat_automation").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_default_password_row").performScrollTo().performClick()
      waitForCondition { viewModel.uiState.value.isDefaultPasswordDialogOpen }

      composeTestRule.onNodeWithTag("default_password_dialog").assertIsDisplayed()
      composeTestRule.onNodeWithTag("default_password_input").performTextInput("ClientPass!42")
      composeTestRule.onNodeWithTag("default_password_visibility_toggle").performClick()
      composeTestRule.onNodeWithTag("default_password_save_button").performClick()

      waitForCondition { viewModel.uiState.value.defaultPasswordStatus.isConfigured }
      assertEquals("ClientPass!42", pwStore.loadPasswordBlocking())

      // Add a client and switch to it -> Default Password stays intact
      runBlocking {
        val client = repo.addClient("North Star", "@northstar")
        repo.setActiveClient(client.id)
      }
      waitForCondition { viewModel.uiState.value.activeClientId != null }
      assertTrue(pwStore.refreshStatus().isConfigured)
      assertEquals("ClientPass!42", pwStore.loadPasswordBlocking())

      // Edit password
      composeTestRule.onNodeWithTag("settings_default_password_row").performScrollTo().performClick()
      waitForCondition { viewModel.uiState.value.isDefaultPasswordDialogOpen }
      composeTestRule.onNodeWithTag("default_password_input").performTextReplacement("UpdatedPass!99")
      composeTestRule.onNodeWithTag("default_password_save_button").performClick()
      waitForCondition { !viewModel.uiState.value.isDefaultPasswordDialogOpen }
      assertEquals("UpdatedPass!99", pwStore.loadPasswordBlocking())
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
      pwFile.delete()
      File("${pwFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun `drawer auto create hub routes to single and bulk modes and validates workflow errors`() {
    val (prefs, userFile) = createTempUserPreferences("zap_flow")
    val (repo, clientFile) = createTempClientRepository("zap_flow")
    val (pwStore, pwFile, _) = createTempPasswordStore("zap_flow")
    try {
      runBlocking {
        repo.addClient("Existing Client", "@existing_handle", "+8801711112222")
      }
      val viewModel =
        XFlowViewModel(
          userPreferences = prefs,
          clientAccountRepository = repo,
          defaultPasswordStore = pwStore,
        )
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      // Drawer -> separate Auto Account Create menu item -> Hub screen
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_auto_create_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("auto_create_hub_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("auto_create_mode_single_card").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("auto_create_mode_bulk_card").performScrollTo().assertIsDisplayed()

      // Navigate into Bulk Create Screen and confirm inline dashboard
      composeTestRule.onNodeWithTag("auto_create_mode_bulk_card").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("bulk_create_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("bulk_create_dashboard_card").assertIsDisplayed()
      composeTestRule.onNodeWithTag("bulk_create_back_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("auto_create_hub_screen").assertIsDisplayed()

      // Navigate into Single Create Screen
      composeTestRule.onNodeWithTag("auto_create_mode_single_card").performScrollTo().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("auto_create_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("auto_create_password_status_card").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("central_otp_card").performScrollTo().assertIsDisplayed()

      val initialPw = viewModel.accountCreationController.state.value.generatedPassword
      val daySuffix = viewModel.accountCreationController.state.value.passwordDaySuffix
      assertTrue("Generated password should end with -$daySuffix: $initialPw", initialPw.endsWith("-$daySuffix"))

      // Regenerate password requires confirmation dialog
      composeTestRule.onNodeWithTag("single_password_regen_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("single_password_regen_confirm_button").performClick()
      composeTestRule.waitForIdle()
      val regeneratedPw = viewModel.accountCreationController.state.value.generatedPassword
      assertTrue(regeneratedPw.endsWith("-$daySuffix"))
      assertTrue(regeneratedPw != initialPw)

      // Send OTP button must be visible and disabled while email is empty
      composeTestRule.onNodeWithTag("single_send_otp_button").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
      // Verify & Continue must stay disabled while OTP input is empty
      composeTestRule.onNodeWithTag("auto_create_verify_otp_button").performScrollTo().assertIsNotEnabled()
      composeTestRule.onNodeWithTag("auto_create_otp_input").performScrollTo().assertIsNotEnabled()

      // 1. Start with empty email -> EmailEmpty error
      composeTestRule.onNodeWithTag("auto_create_start_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.EmailEmpty,
        viewModel.accountCreationController.state.value.error,
      )
      composeTestRule.onNodeWithTag("auto_create_error_banner").performScrollTo().assertIsDisplayed()

      // 2. Start with invalid phone number -> Send OTP stays disabled & EmailInvalid error
      composeTestRule.onNodeWithTag("auto_create_email_input").performScrollTo().performTextInput("bad-phone")
      composeTestRule.onNodeWithTag("single_send_otp_button").performScrollTo().assertIsNotEnabled()
      composeTestRule.onNodeWithTag("auto_create_start_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.EmailInvalid,
        viewModel.accountCreationController.state.value.error,
      )

      // 3. Valid phone number enables Send OTP; duplicate number already in Client Account Manager -> DuplicateEmail error
      composeTestRule.onNodeWithTag("auto_create_email_input").performScrollTo().performTextReplacement("+8801711112222")
      composeTestRule.onNodeWithTag("single_send_otp_button").performScrollTo().assertIsEnabled()
      composeTestRule.onNodeWithTag("auto_create_start_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.DuplicateEmail,
        viewModel.accountCreationController.state.value.error,
      )

      // 4. Empty OTP submission via controller returns OtpEmpty; invalid OTP returns OtpInvalid
      val context = ApplicationProvider.getApplicationContext<Context>()
      viewModel.accountCreationController.submitOtpVerification(context)
      assertEquals(
        AccountCreationError.OtpEmpty,
        viewModel.accountCreationController.state.value.error,
      )
      viewModel.accountCreationController.onOtpChanged("1!")
      viewModel.accountCreationController.submitOtpVerification(context)
      assertEquals(
        AccountCreationError.OtpInvalid,
        viewModel.accountCreationController.state.value.error,
      )
      assertEquals(BulkOtpStatus.FAILED, viewModel.accountCreationController.state.value.otpStatus)

      // 5. Open Live Verification banner & close cleanly back to Single Create
      composeTestRule.onNodeWithTag("auto_create_open_webview_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("live_verification_banner").assertIsDisplayed()
      composeTestRule.onNodeWithTag("live_verification_done_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("auto_create_screen").assertIsDisplayed()

      // Back from Single Create returns to Hub
      composeTestRule.onNodeWithTag("auto_create_back_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("auto_create_hub_screen").assertIsDisplayed()
      assertEquals(AccountCreationStage.ERROR, viewModel.accountCreationController.state.value.stage)
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
      pwFile.delete()
      File("${pwFile.absolutePath}.lock").delete()
    }
  }
}
