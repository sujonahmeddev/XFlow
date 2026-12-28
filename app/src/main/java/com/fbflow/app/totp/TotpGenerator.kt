package com.fbflow.app.totp

import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class TotpAlgorithm(val macName: String) {
  SHA1("HmacSHA1"),
  SHA256("HmacSHA256"),
  SHA512("HmacSHA512"),
}

data class ParsedOtpAuth(
  val secret: String,
  val label: String?,
  val issuer: String?,
  val algorithm: TotpAlgorithm,
)

sealed interface TotpResult {
  data object Empty : TotpResult

  data class Invalid(val reason: String) : TotpResult

  data class Valid(
    val code: String,
    val secondsRemaining: Int,
    val progress: Float,
    val normalizedSecret: String,
    val accountLabel: String? = null,
    val algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
  ) : TotpResult
}

object Base32Codec {
  private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

  fun normalize(input: String): String {
    return input
      .trim()
      .replace(" ", "")
      .replace("-", "")
      .replace("\n", "")
      .replace("\r", "")
      .replace("=", "")
      .uppercase()
  }

  fun decode(input: String): ByteArray? {
    val clean = normalize(input)
    if (clean.length < 2) return null

    var buffer = 0
    var bitsLeft = 0
    val output = ArrayList<Byte>((clean.length * 5) / 8)

    for (ch in clean) {
      val value = ALPHABET.indexOf(ch)
      if (value < 0) return null
      buffer = (buffer shl 5) or value
      bitsLeft += 5
      if (bitsLeft >= 8) {
        output.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
        bitsLeft -= 8
      }
    }

    if (output.isEmpty()) return null
    return output.toByteArray()
  }
}

object OtpAuthParser {
  fun parse(rawUri: String): ParsedOtpAuth? {
    val trimmed = rawUri.trim()
    if (!trimmed.startsWith("otpauth://", ignoreCase = true)) return null

    return try {
      val uri = URI(trimmed)
      val type = uri.host?.lowercase() ?: return null
      if (type != "totp") return null

      val rawQuery = uri.rawQuery ?: return null
      val params = LinkedHashMap<String, String>()
      for (pair in rawQuery.split("&")) {
        val idx = pair.indexOf('=')
        if (idx > 0) {
          val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8").lowercase()
          val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
          params[key] = value
        }
      }

      val rawSecret = params["secret"] ?: return null
      val normalizedSecret = Base32Codec.normalize(rawSecret)
      if (Base32Codec.decode(normalizedSecret) == null) return null

      val algorithm =
        when (params["algorithm"]?.uppercase()) {
          "SHA256" -> TotpAlgorithm.SHA256
          "SHA512" -> TotpAlgorithm.SHA512
          else -> TotpAlgorithm.SHA1
        }

      val pathLabel = uri.path?.removePrefix("/")?.takeIf { it.isNotBlank() }
      val issuer = params["issuer"]?.takeIf { it.isNotBlank() }

      ParsedOtpAuth(
        secret = normalizedSecret,
        label = pathLabel,
        issuer = issuer,
        algorithm = algorithm,
      )
    } catch (_: Exception) {
      null
    }
  }
}

object TotpGenerator {
  const val PERIOD_SECONDS = 30
  const val CODE_DIGITS = 6
  private const val MODULO = 1_000_000

  fun normalizeTokenInput(rawInput: String): String {
    val trimmed = rawInput.trim()
    if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
      return OtpAuthParser.parse(trimmed)?.secret ?: trimmed
    }
    return Base32Codec.normalize(trimmed)
  }

  fun evaluate(
    rawInput: String,
    currentTimeMillis: Long = System.currentTimeMillis(),
  ): TotpResult {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return TotpResult.Empty

    val secret: String
    val algorithm: TotpAlgorithm
    val label: String?

    if (trimmed.startsWith("otpauth://", ignoreCase = true)) {
      val parsed =
        OtpAuthParser.parse(trimmed)
          ?: return TotpResult.Invalid(
            "Invalid otpauth:// TOTP URI or Base32 secret."
          )
      secret = parsed.secret
      algorithm = parsed.algorithm
      label = parsed.label ?: parsed.issuer
    } else {
      secret = Base32Codec.normalize(trimmed)
      algorithm = TotpAlgorithm.SHA1
      label = null
    }

    val keyBytes =
      Base32Codec.decode(secret)
        ?: return TotpResult.Invalid(
          "Invalid Base32 secret. Use characters A–Z and 2–7."
        )

    val epochSeconds = (currentTimeMillis / 1000L).coerceAtLeast(0L)
    val counter = epochSeconds / PERIOD_SECONDS
    val secondsIntoInterval = (epochSeconds % PERIOD_SECONDS).toInt()
    val secondsRemaining = PERIOD_SECONDS - secondsIntoInterval
    val progress = secondsRemaining.toFloat() / PERIOD_SECONDS.toFloat()

    val code = generateHotp(keyBytes = keyBytes, counter = counter, algorithm = algorithm)
    return TotpResult.Valid(
      code = code,
      secondsRemaining = secondsRemaining,
      progress = progress,
      normalizedSecret = secret,
      accountLabel = label,
      algorithm = algorithm,
    )
  }

  fun generateHotp(
    keyBytes: ByteArray,
    counter: Long,
    algorithm: TotpAlgorithm = TotpAlgorithm.SHA1,
  ): String {
    val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()
    val mac = Mac.getInstance(algorithm.macName)
    mac.init(SecretKeySpec(keyBytes, algorithm.macName))
    val hash = mac.doFinal(counterBytes)

    val offset = hash[hash.size - 1].toInt() and 0x0F
    val binary =
      ((hash[offset].toInt() and 0x7F) shl 24) or
        ((hash[offset + 1].toInt() and 0xFF) shl 16) or
        ((hash[offset + 2].toInt() and 0xFF) shl 8) or
        (hash[offset + 3].toInt() and 0xFF)

    val otp = binary % MODULO
    return otp.toString().padStart(CODE_DIGITS, '0')
  }
}
