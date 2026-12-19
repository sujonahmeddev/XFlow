package com.xflow.app

import com.xflow.app.data.UsernameNormalizer
import com.xflow.app.data.UsernameValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsernameNormalizerTest {

  @Test
  fun `normalize strips at prefix and surrounding spaces`() {
    assertEquals("username123", UsernameNormalizer.normalize("  @username123  "))
    assertEquals("xflow_user", UsernameNormalizer.normalize("@@  xflow_user "))
    assertEquals("elonmusk", UsernameNormalizer.normalize("elonmusk"))
  }

  @Test
  fun `validate rejects empty and invalid handles`() {
    assertEquals(UsernameValidationResult.Empty, UsernameNormalizer.validate("   "))
    assertEquals(UsernameValidationResult.Empty, UsernameNormalizer.validate("@"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("bad user"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("user!name"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("1234567890123456"))
  }

  @Test
  fun `validate accepts valid handles and formats display handle and url`() {
    val result = UsernameNormalizer.validate(" @XFlow_App99 ")
    assertEquals(UsernameValidationResult.Valid("XFlow_App99"), result)
    assertEquals("@XFlow_App99", UsernameNormalizer.toDisplayHandle("XFlow_App99"))
    assertEquals("https://x.com/XFlow_App99", UsernameNormalizer.toProfileUrl("@XFlow_App99"))
    assertNull(UsernameNormalizer.toProfileUrl(""))
  }
}
