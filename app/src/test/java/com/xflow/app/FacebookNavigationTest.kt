package com.xflow.app

import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.UsernameNormalizer
import com.xflow.app.data.UsernameValidationResult
import com.xflow.app.webview.FacebookSignupAssist
import com.xflow.app.webview.XAccountAutomationBridge
import com.xflow.app.webview.XFlowUrls
import org.junit.Assert.*
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FacebookNavigationTest {
  @Test fun facebookUrlsAndProfile() {
    assertEquals("https://m.facebook.com", XFlowUrls.HOME)
    assertTrue(XFlowUrls.isAllowedInAppUrl(XFlowUrls.SIGNUP))
    assertTrue(XFlowUrls.isAllowedInAppUrl(XFlowUrls.TWO_FACTOR_SECURITY))
    assertTrue(XFlowUrls.isAllowedInAppUrl("https://www.facebook.com/profile.php?id=123"))
    assertFalse(XFlowUrls.isAllowedInAppUrl("http://facebook.com"))
    assertFalse(XFlowUrls.isAllowedInAppUrl("https://facebook.com.example.org"))
    assertFalse(XFlowUrls.isAllowedInAppUrl("https://x.com"))
    assertEquals(UsernameValidationResult.Valid("123456789"), UsernameNormalizer.validate("123456789"))
    assertEquals("https://m.facebook.com/profile.php?id=123456789", UsernameNormalizer.toProfileUrl("123456789"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("jane.doe"))
  }

  @Test fun signupAssistOnlyTargetsOfficialRegistration() {
    assertTrue(FacebookSignupAssist.isRegistrationUrl("https://m.facebook.com/reg/"))
    assertTrue(FacebookSignupAssist.isRegistrationUrl("https://www.facebook.com/reg/step"))
    assertFalse(FacebookSignupAssist.isRegistrationUrl("http://facebook.com/reg/"))
    assertFalse(FacebookSignupAssist.isRegistrationUrl("https://facebook.com.evil.example/reg/"))
    assertFalse(FacebookSignupAssist.isRegistrationUrl("https://facebook.com/login/"))
    assertFalse(FacebookSignupAssist.isRegistrationUrl("javascript:alert(1)"))
    val script = FacebookSignupAssist.buildFillScript("Jane", "Doe", "j@example.com", "quote\"test", "123456")
    assertTrue(script.contains("location.protocol"))
    assertTrue(script.contains("captcha"))
    assertTrue(script.contains("quote\\\"test"))
    assertFalse(script.contains(".submit("))
    assertTrue(script.contains("data.continueAfterFill"))
  }

  @Test fun legacyAutomationIsDisabled() {
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("https://x.com/i/flow/signup"))
    assertFalse(XAccountAutomationBridge.isTrustedAccountHost("https://m.facebook.com"))
  }
  @Test fun clientSlotsDoNotWrapOrShare() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.cacheDir, "slots_${System.nanoTime()}.json")
    try {
      val repo = ClientAccountRepository(file)
      val clients = (1..12).map { repo.addClient("Client $it", "client$it") }
      assertEquals(12, clients.map { it.processSlot }.distinct().size)
      try {
        repo.addClient("Extra", "extra")
        fail("A 13th client must not reuse a session slot")
      } catch (expected: IllegalStateException) {
        assertEquals(12, repo.state.value.clients.size)
      }
      repo.removeClient(clients.first().id)
      assertEquals(clients.first().processSlot, repo.addClient("Replacement", "replacement").processSlot)
    } finally {
      file.delete()
      File("${file.absolutePath}.lock").delete()
    }
  }

}
