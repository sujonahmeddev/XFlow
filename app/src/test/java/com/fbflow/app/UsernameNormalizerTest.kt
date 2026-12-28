package com.fbflow.app

import com.fbflow.app.data.UsernameNormalizer
import com.fbflow.app.data.UsernameValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsernameNormalizerTest {

  @Test
  fun `normalize strips at prefix and surrounding spaces`() {
    assertEquals("username123", UsernameNormalizer.normalize("  @username123  "))
    assertEquals("fbflow_user", UsernameNormalizer.normalize("@@  fbflow_user "))
    assertEquals("john.doe.99", UsernameNormalizer.normalize("john.doe.99"))
  }

  @Test
  fun `validate rejects empty and invalid handles`() {
    assertEquals(UsernameValidationResult.Empty, UsernameNormalizer.validate("   "))
    assertEquals(UsernameValidationResult.Empty, UsernameNormalizer.validate("@"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("bad user"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("user!name"))
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("a".repeat(51)))
  }

  @Test
  fun `validate accepts valid handles and formats display handle and url`() {
    val result = UsernameNormalizer.validate(" @FBFlow.App_99 ")
    assertEquals(UsernameValidationResult.Valid("FBFlow.App_99"), result)
    assertEquals("@FBFlow.App_99", UsernameNormalizer.toDisplayHandle("FBFlow.App_99"))
    assertEquals(
      "https://www.facebook.com/FBFlow.App_99",
      UsernameNormalizer.toProfileUrl("@FBFlow.App_99"),
    )
    assertNull(UsernameNormalizer.toProfileUrl(""))
  }
}
