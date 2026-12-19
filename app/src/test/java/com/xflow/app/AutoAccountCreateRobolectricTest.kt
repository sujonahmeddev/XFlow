package com.xflow.app

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.xflow.app.data.AccountCreationError
import com.xflow.app.data.AccountCreationStage
import com.xflow.app.data.AutomationInputValidator
import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.DefaultPasswordStore
import com.xflow.app.data.EncryptedPayload
import com.xflow.app.data.PasswordSaveResult
import com.xflow.app.data.SecretCipherProvider
import com.xflow.app.data.UserPreferences
import com.xflow.app.ui.theme.XFlowTheme
import com.xflow.app.webview.XAccountAutomationBridge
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
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://x.com/i/flow/signup"))
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://mobile.x.com/home"))
    assertTrue(XAccountAutomationBridge.isTrustedAccountHost("https://twitter.com/i/flow/signup"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("http://x.com/i/flow/signup"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("https://evil-x.com/signup"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("https://x.com.phish.example/"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("javascript:alert(1)"))

    assertTrue(AutomationInputValidator.isValidEmail("client@studio.com"))
    assertFalse(AutomationInputValidator.isValidEmail(""))
    assertFalse(AutomationInputValidator.isValidEmail("not-an-email"))

    assertTrue(AutomationInputValidator.isValidOtp("482913"))
    assertFalse(AutomationInputValidator.isValidOtp(""))
    assertFalse(AutomationInputValidator.isValidOtp("12"))
    assertFalse(AutomationInputValidator.isValidOtp("abc-!@#"))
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
  fun `client manager zap shortcut opens auto account create and validates workflow errors`() {
    val (prefs, userFile) = createTempUserPreferences("zap_flow")
    val (repo, clientFile) = createTempClientRepository("zap_flow")
    val (pwStore, pwFile, _) = createTempPasswordStore("zap_flow")
    try {
      val viewModel =
        XFlowViewModel(
          userPreferences = prefs,
          clientAccountRepository = repo,
          defaultPasswordStore = pwStore,
        )
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      // Drawer -> Client Account Manager -> Zap Shortcut
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_client_manager_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_manager_auto_create_button").assertIsDisplayed().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("auto_create_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("auto_create_password_status_card").assertIsDisplayed()

      // 1. Start without default password -> shows DefaultPasswordMissing error
      composeTestRule.onNodeWithTag("auto_create_start_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.DefaultPasswordMissing,
        viewModel.accountCreationController.state.value.error,
      )
      composeTestRule.onNodeWithTag("auto_create_error_banner").performScrollTo().assertIsDisplayed()

      // 2. Use Password Edit Shortcut to set Default Password
      composeTestRule.onNodeWithTag("auto_create_password_edit_button").performScrollTo().performClick()
      waitForCondition { viewModel.uiState.value.isDefaultPasswordDialogOpen }
      composeTestRule.onNodeWithTag("default_password_input").performTextInput("AutoPass!2026")
      composeTestRule.onNodeWithTag("default_password_save_button").performClick()
      waitForCondition { viewModel.uiState.value.defaultPasswordStatus.isConfigured }

      // 3. Start with empty email -> EmailEmpty error
      composeTestRule.onNodeWithTag("auto_create_start_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.EmailEmpty,
        viewModel.accountCreationController.state.value.error,
      )

      // 4. Start with invalid email -> EmailInvalid error
      composeTestRule.onNodeWithTag("auto_create_email_input").performScrollTo().performTextInput("bad-email")
      composeTestRule.onNodeWithTag("auto_create_start_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.EmailInvalid,
        viewModel.accountCreationController.state.value.error,
      )

      // 5. Submit empty OTP -> OtpEmpty error
      composeTestRule.onNodeWithTag("auto_create_verify_otp_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.OtpEmpty,
        viewModel.accountCreationController.state.value.error,
      )

      // 6. Submit invalid OTP -> OtpInvalid error
      composeTestRule.onNodeWithTag("auto_create_otp_input").performScrollTo().performTextInput("1!")
      composeTestRule.onNodeWithTag("auto_create_verify_otp_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertEquals(
        AccountCreationError.OtpInvalid,
        viewModel.accountCreationController.state.value.error,
      )

      // 7. Open Live Verification banner & close cleanly back to Auto Account Create
      composeTestRule.onNodeWithTag("auto_create_open_webview_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("live_verification_banner").assertIsDisplayed()
      composeTestRule.onNodeWithTag("live_verification_done_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("auto_create_screen").assertIsDisplayed()

      // Back from Auto Account Create returns to Client Account Manager
      composeTestRule.onNodeWithTag("auto_create_back_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_manager_screen").assertIsDisplayed()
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
