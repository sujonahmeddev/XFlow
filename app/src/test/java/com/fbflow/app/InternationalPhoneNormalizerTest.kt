package com.fbflow.app

import com.fbflow.app.data.AutomationInputValidator
import com.fbflow.app.data.InternationalPhoneNormalizer
import com.fbflow.app.webview.XAccountAutomationBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InternationalPhoneNormalizerTest {

  @Test
  fun bangladeshVariants_allNormalizeToE164() {
    val cases = listOf(
      "01881580327",
      "1881580327",
      "8801881580327",
      "+8801881580327",
      "008801881580327",
      "+88001881580327",
      "+880 1881-580327",
    )
    for (input in cases) {
      val parsed = InternationalPhoneNormalizer.parse(input, defaultRegionIso = "US")
      assertTrue("Expected valid for $input", parsed.isValid)
      assertEquals("Failed E.164 for $input", "+8801881580327", parsed.e164)
      assertEquals("Failed country ISO for $input", "BD", parsed.countryIso)
      assertEquals("Failed calling code for $input", "880", parsed.callingCode)
    }
  }

  @Test
  fun globalCountries_withoutAndWithCallingCodes_detectCorrectly() {
    assertEquals("+919876543210", InternationalPhoneNormalizer.toE164("9876543210", "US"))
    assertEquals("IN", InternationalPhoneNormalizer.parse("9876543210", "US").countryIso)
    assertEquals("+919876543210", InternationalPhoneNormalizer.toE164("919876543210", "US"))

    assertEquals("+923001234567", InternationalPhoneNormalizer.toE164("03001234567", "US"))
    assertEquals("PK", InternationalPhoneNormalizer.parse("03001234567", "US").countryIso)
    assertEquals("+923001234567", InternationalPhoneNormalizer.toE164("923001234567", "US"))

    assertEquals("+6281234567890", InternationalPhoneNormalizer.toE164("081234567890", "US"))
    assertEquals("ID", InternationalPhoneNormalizer.parse("081234567890", "US").countryIso)

    assertEquals("+639171234567", InternationalPhoneNormalizer.toE164("09171234567", "US"))
    assertEquals("PH", InternationalPhoneNormalizer.parse("09171234567", "US").countryIso)

    assertEquals("+447700900123", InternationalPhoneNormalizer.toE164("07700900123", "US"))
    assertEquals("GB", InternationalPhoneNormalizer.parse("447700900123", "US").countryIso)

    assertEquals("+14155550199", InternationalPhoneNormalizer.toE164("4155550199", "US"))
    assertEquals("US", InternationalPhoneNormalizer.parse("14155550199", "BD").countryIso)

    assertEquals("+8613800138000", InternationalPhoneNormalizer.toE164("13800138000", "US"))
    assertEquals("CN", InternationalPhoneNormalizer.parse("13800138000", "US").countryIso)

    assertEquals("+9779801234567", InternationalPhoneNormalizer.toE164("9801234567", "US"))
    assertEquals("NP", InternationalPhoneNormalizer.parse("9801234567", "US").countryIso)

    assertEquals("+94771234567", InternationalPhoneNormalizer.toE164("0771234567", "LK"))
    assertEquals("LK", InternationalPhoneNormalizer.parse("0771234567", "LK").countryIso)
    assertEquals("+84771234567", InternationalPhoneNormalizer.toE164("0771234567", "VN"))
    assertEquals("VN", InternationalPhoneNormalizer.parse("0771234567", "VN").countryIso)

    assertEquals("+60123456789", InternationalPhoneNormalizer.toE164("0123456789", "US"))
    assertEquals("MY", InternationalPhoneNormalizer.parse("0123456789", "US").countryIso)

    assertEquals("+201012345678", InternationalPhoneNormalizer.toE164("01012345678", "US"))
    assertEquals("EG", InternationalPhoneNormalizer.parse("01012345678", "US").countryIso)

    assertEquals("+2348012345678", InternationalPhoneNormalizer.toE164("08012345678", "US"))
    assertEquals("NG", InternationalPhoneNormalizer.parse("08012345678", "US").countryIso)

    assertEquals("+79161234567", InternationalPhoneNormalizer.toE164("89161234567", "US"))
    assertEquals("RU", InternationalPhoneNormalizer.parse("89161234567", "US").countryIso)

    // Ambiguous Gulf 050 prefix respects default region hint
    assertEquals("+971501234567", InternationalPhoneNormalizer.toE164("0501234567", "AE"))
    assertEquals("+966501234567", InternationalPhoneNormalizer.toE164("0501234567", "SA"))
  }

  @Test
  fun invalidInputs_andIgMetaSignupUrlCheck() {
    assertFalse(AutomationInputValidator.isValidPhoneNumber(""))
    assertFalse(AutomationInputValidator.isValidPhoneNumber("123"))
    assertFalse(AutomationInputValidator.isValidPhoneNumber("bad-phone"))
    assertTrue(
      XAccountAutomationBridge.isOfficialSignupUrl(
        "https://m.facebook.com/ig/login_via/app/?lid=0qRrWcBr8N9jP"
      )
    )
    assertTrue(
      XAccountAutomationBridge.isActiveSignupSessionUrl(
        "https://m.facebook.com/ig/login_via/app/?lid=0qRrWcBr8N9jP"
      )
    )
  }
}
