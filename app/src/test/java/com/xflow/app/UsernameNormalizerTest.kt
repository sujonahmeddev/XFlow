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
    assertEquals(UsernameValidationResult.Invalid, UsernameNormalizer.validate("a".repeat(101)))
  }

  @Test
  fun `validate accepts valid handles and formats display handle and url`() {
    val result = UsernameNormalizer.validate(" @FBFlow.App99 ")
    assertEquals(UsernameValidationResult.Valid("FBFlow.App99"), result)
    assertEquals("@FBFlow.App99", UsernameNormalizer.toDisplayHandle("FBFlow.App99"))
    assertEquals("https://m.facebook.com/FBFlow.App99", UsernameNormalizer.toProfileUrl("@FBFlow.App99"))
    assertNull(UsernameNormalizer.toProfileUrl(""))
  }
}
