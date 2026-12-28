package com.fbflow.app.data

import android.util.Base64
import java.security.SecureRandom

/**
 * Encrypts per-client passwords and per-client TOTP secrets using AES-256-GCM backed by
 * Android Keystore (via SecretCipherProvider). Never falls back to plaintext and never logs secrets.
 */
class SecretBox(
  private val cipherProvider: SecretCipherProvider =
    AndroidKeystoreCipherProvider(keyAlias = BULK_KEY_ALIAS),
) {
  fun encrypt(plaintext: String): String {
    if (plaintext.isEmpty()) return ""
    val bytes = plaintext.toByteArray(Charsets.UTF_8)
    return try {
      val encrypted = cipherProvider.encrypt(bytes)
      val ivB64 = Base64.encodeToString(encrypted.iv, Base64.NO_WRAP)
      val ctB64 = Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP)
      "$PREFIX$ivB64:$ctB64"
    } finally {
      bytes.fill(0)
    }
  }

  fun decrypt(blob: String): String? {
    if (blob.isEmpty()) return null
    if (!blob.startsWith(PREFIX)) return null
    val parts = blob.removePrefix(PREFIX).split(':')
    if (parts.size != 2) return null
    return try {
      val iv = Base64.decode(parts[0], Base64.NO_WRAP)
      val ct = Base64.decode(parts[1], Base64.NO_WRAP)
      val decrypted = cipherProvider.decrypt(EncryptedPayload(iv = iv, ciphertext = ct))
      try {
        String(decrypted, Charsets.UTF_8).takeIf { it.isNotEmpty() }
      } finally {
        decrypted.fill(0)
      }
    } catch (_: Exception) {
      null
    }
  }

  companion object {
    private const val BULK_KEY_ALIAS = "xflow_bulk_client_secrets_key_v1"
    private const val PREFIX = "enc:v1:"
  }
}

/**
 * Cryptographically secure random password generator producing unique per-client passwords
 * containing uppercase, lowercase, digits, and special characters, ending with `-DD` using
 * the device's local day of month. Starts with an ASCII letter so exported spreadsheet cells
 * are never interpreted as formulas.
 */
object RandomPasswordGenerator {
  private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
  private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
  private const val DIGITS = "23456789"
  private const val SPECIAL = "@#!$%&*"
  private const val ALL_BODY = UPPER + LOWER + DIGITS + SPECIAL
  private const val BODY_LENGTH = 8

  fun currentLocalDaySuffix(
    calendar: java.util.Calendar = java.util.Calendar.getInstance(),
  ): String {
    val day = calendar.get(java.util.Calendar.DAY_OF_MONTH)
    return day.toString().padStart(2, '0')
  }

  fun generate(
    daySuffix: String = currentLocalDaySuffix(),
    existingPasswords: Set<String> = emptySet(),
    random: java.security.SecureRandom = SecureRandom(),
  ): String {
    val normalizedDay = normalizeDaySuffix(daySuffix)
    repeat(64) {
      val body = buildPasswordBody(random)
      val candidate = "$body-$normalizedDay"
      if (candidate !in existingPasswords) {
        return candidate
      }
    }
    // Ultra-unlikely fallback with extra entropy
    val extendedBody = buildPasswordBody(random, extraChars = 4)
    return "$extendedBody-$normalizedDay"
  }

  fun generateBatch(
    count: Int,
    daySuffix: String = currentLocalDaySuffix(),
    existingPasswords: Set<String> = emptySet(),
    random: java.security.SecureRandom = SecureRandom(),
  ): List<String> {
    if (count <= 0) return emptyList()
    val used = existingPasswords.toMutableSet()
    val results = ArrayList<String>(count)
    repeat(count) {
      val next = generate(daySuffix = daySuffix, existingPasswords = used, random = random)
      used.add(next)
      results.add(next)
    }
    return results
  }

  fun normalizeDaySuffix(raw: String): String {
    val digits = raw.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 31)
      ?: java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH)
    return digits.toString().padStart(2, '0')
  }

  private fun buildPasswordBody(random: SecureRandom, extraChars: Int = 0): String {
    val totalLength = BODY_LENGTH + extraChars
    val chars = ArrayList<Char>(totalLength)
    // Guarantee at least one of each required character class
    val firstUpper = UPPER[random.nextInt(UPPER.length)]
    chars.add(LOWER[random.nextInt(LOWER.length)])
    chars.add(DIGITS[random.nextInt(DIGITS.length)])
    chars.add(SPECIAL[random.nextInt(SPECIAL.length)])
    // Ensure remaining chars cover variety
    while (chars.size < totalLength - 1) {
      chars.add(ALL_BODY[random.nextInt(ALL_BODY.length)])
    }
    // Fisher-Yates shuffle on tail characters so first character is always an uppercase letter
    for (i in chars.lastIndex downTo 1) {
      val j = random.nextInt(i + 1)
      val tmp = chars[i]
      chars[i] = chars[j]
      chars[j] = tmp
    }
    return buildString(totalLength) {
      append(firstUpper)
      chars.forEach { append(it) }
    }
  }
}
