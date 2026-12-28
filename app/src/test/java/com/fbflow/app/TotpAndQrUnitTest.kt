package com.fbflow.app

import com.fbflow.app.totp.Base32Codec
import com.fbflow.app.totp.OtpAuthParser
import com.fbflow.app.totp.PageScanResult
import com.fbflow.app.totp.QrCodeScanner
import com.fbflow.app.totp.ScanSource
import com.fbflow.app.totp.TotpGenerator
import com.fbflow.app.totp.TotpResult
import com.fbflow.app.totp.WebPageDomSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TotpAndQrUnitTest {

  @Test
  fun `rfc 6238 sha1 vector generates exact 6-digit code and countdown`() {
    // RFC 6238 ASCII "12345678901234567890" -> Base32 "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    // At epoch = 59s (T = 1), 8-digit SHA1 is 94287082 -> 6-digit is 287082
    val secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    val result = TotpGenerator.evaluate(secret, currentTimeMillis = 59_000L)
    assertTrue(result is TotpResult.Valid)
    val valid = result as TotpResult.Valid
    assertEquals("287082", valid.code)
    assertEquals(6, valid.code.length)
    assertEquals(1, valid.secondsRemaining) // 30 - (59 % 30) = 1s remaining
  }

  @Test
  fun `countdown rolls over at 30-second boundary and updates code`() {
    val secret = "JBSWY3DPEHPK3PXP"
    val beforeBoundary = TotpGenerator.evaluate(secret, currentTimeMillis = 29_000L) as TotpResult.Valid
    val atBoundary = TotpGenerator.evaluate(secret, currentTimeMillis = 30_000L) as TotpResult.Valid

    assertEquals(1, beforeBoundary.secondsRemaining)
    assertEquals(30, atBoundary.secondsRemaining)
    assertNotEquals(beforeBoundary.code, atBoundary.code)
  }

  @Test
  fun `base32 normalization and invalid secret error handling`() {
    assertEquals("JBSWY3DPEHPK3PXP", Base32Codec.normalize(" jbsw y3dp-ehpk 3pxp = "))
    assertTrue(TotpGenerator.evaluate("") is TotpResult.Empty)
    assertTrue(TotpGenerator.evaluate("INVALID!189") is TotpResult.Invalid)
    assertTrue(TotpGenerator.evaluate("A") is TotpResult.Invalid)
  }

  @Test
  fun `otpauth uri parser extracts secret and algorithm`() {
    val parsed =
      OtpAuthParser.parse("otpauth://totp/FBFlow:test_user?secret=JBSWY3DPEHPK3PXP&issuer=FBFlow&algorithm=SHA1")
    assertNotNull(parsed)
    assertEquals("JBSWY3DPEHPK3PXP", parsed?.secret)
    assertEquals("FBFlow", parsed?.issuer)
    assertNull(OtpAuthParser.parse("https://m.facebook.com"))
    assertNull(OtpAuthParser.parse("otpauth://hotp/FBFlow:test?secret=JBSWY3DPEHPK3PXP"))
  }

  @Test
  fun `dom snapshot scanner extracts otpauth uri and base32 fallback`() {
    val otpSnapshot =
      WebPageDomSnapshot(
        otpAuthUris = listOf("otpauth://totp/FBFlow:alice?secret=JBSWY3DPEHPK3PXP&issuer=FBFlow"),
        imageDataUrls = emptyList(),
        pageText = "",
      )
    val foundOtp = QrCodeScanner.scanDomSnapshot(otpSnapshot) as PageScanResult.Found
    assertEquals("JBSWY3DPEHPK3PXP", foundOtp.secret)
    assertEquals(ScanSource.PAGE_OTPAUTH, foundOtp.source)

    val textSnapshot =
      WebPageDomSnapshot(
        otpAuthUris = emptyList(),
        imageDataUrls = emptyList(),
        pageText = "Enter setup key manually: JBSW Y3DP EHPK 3PXP into your authenticator app.",
      )
    val foundText = QrCodeScanner.scanDomSnapshot(textSnapshot) as PageScanResult.Found
    assertEquals("JBSWY3DPEHPK3PXP", foundText.secret)
    assertEquals(ScanSource.PAGE_TEXT_KEY, foundText.source)
  }
}
