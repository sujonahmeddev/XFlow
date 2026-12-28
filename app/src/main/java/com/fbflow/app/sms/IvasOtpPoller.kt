package com.fbflow.app.sms

import com.fbflow.app.data.IvasSmsConfigStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SmsOtpResult {
  data class Received(
    val code: String,
    val source: String,
    val rawMessage: String,
    val receivedAt: String,
  ) : SmsOtpResult

  data object TimeoutNoSms : SmsOtpResult
  data class Error(val reason: String, val code: String = "") : SmsOtpResult
  data object NotConfigured : SmsOtpResult
}

interface SmsOtpListener {
  suspend fun awaitOtp(
    targetE164: String,
    timeoutMs: Long = 90_000L,
    onTickRemainingSec: (Int) -> Unit = {},
  ): SmsOtpResult
}

/**
 * Pure-Kotlin extractor for 4–8 digit SMS OTP codes across Facebook, Meta, and common providers.
 * Prioritizes explicit prefixed formats (FB-12345, G-482913) and "code" context sentences
 * before falling back to standalone 4–8 digit tokens.
 */
object SmsOtpCodeParser {
  private val facebookHints = listOf("facebook", "meta", "fb-", "fb ", "fbook")
  private val prefixedCodeRegex = Regex("""\b(?:FB|G)-(\d{4,8})\b""", RegexOption.IGNORE_CASE)
  private val contextualCodeRegex =
    Regex(
      """(?:code|otp|pin|passcode|কোড|পিন)[^\d]{0,18}(\d{4,8})\b|\b(\d{4,8})[^\d]{0,24}(?:is your|your facebook|your confirmation|your verification|verification code|confirmation code|কোড)""",
      RegexOption.IGNORE_CASE,
    )
  private val standaloneCodeRegex = Regex("""(?<!\d)(\d{4,8})(?!\d)""")

  fun isFacebookMessage(message: IvasInboundMessage): Boolean {
    val hay = "${message.source} ${message.message}".lowercase()
    return facebookHints.any { it in hay }
  }

  fun extractCode(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null

    prefixedCodeRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

    contextualCodeRegex.find(trimmed)?.let { match ->
      val g1 = match.groupValues.getOrNull(1).orEmpty()
      val g2 = match.groupValues.getOrNull(2).orEmpty()
      val candidate = g1.ifBlank { g2 }
      if (candidate.length in 4..8) return candidate
    }

    // Fallback: pick first 4–8 digit token that isn't a standalone calendar year (19xx/20xx)
    val candidates =
      standaloneCodeRegex.findAll(trimmed)
        .map { it.groupValues[1] }
        .filter { tok ->
          !(tok.length == 4 && (tok.startsWith("19") || tok.startsWith("20")))
        }
        .toList()
    return candidates.firstOrNull { it.length in 5..6 } ?: candidates.firstOrNull()
  }

  /**
   * Matches unseen inbound messages against [targetE164] (digits-only comparison so
   * "+8801881580327" matches iVAS's "8801881580327"). Prefers Facebook/Meta messages first.
   */
  fun findBestOtpMessage(
    messages: List<IvasInboundMessage>,
    targetE164: String,
    seenFingerprints: Set<String>,
  ): Pair<IvasInboundMessage, String>? {
    val targetDigits = targetE164.filter { it.isDigit() }
    if (targetDigits.length < 7) return null

    val matchingUnseen =
      messages.filter { msg ->
        msg.fingerprint !in seenFingerprints &&
          numbersMatch(msg.digitsOnlyNumber, targetDigits)
      }
    if (matchingUnseen.isEmpty()) return null

    // Check Facebook/Meta sender/text first (messages are newest_first from iVAS)
    val ordered =
      matchingUnseen.sortedByDescending { if (isFacebookMessage(it)) 1 else 0 }
    for (msg in ordered) {
      val code = extractCode(msg.message)
      if (!code.isNullOrBlank()) {
        return msg to code
      }
    }
    return null
  }

  private fun numbersMatch(msgDigits: String, targetDigits: String): Boolean {
    if (msgDigits.isEmpty() || targetDigits.isEmpty()) return false
    if (msgDigits == targetDigits) return true
    return msgDigits.endsWith(targetDigits) || targetDigits.endsWith(msgDigits)
  }
}

/**
 * Shared rate-limited poller across the entire app so even with multiple callers we stay
 * safely below iVAS's strict 10 requests/minute account-wide limit.
 * Automatically honors HTTP 429 Retry-After delays and caches messages for 7 seconds.
 */
class IvasOtpPoller(
  private val apiClient: IvasSmsApiClient = IvasSmsApiClient(),
  private val configStore: IvasSmsConfigStore? = null,
  private val apiKeyProvider: suspend () -> String? = { configStore?.loadApiKey() },
  private val minPollSpacingMs: Long = DEFAULT_MIN_POLL_SPACING_MS,
) : SmsOtpListener {

  private val mutex = Mutex()
  private var lastFetchAtMs: Long = 0L
  private var blockedUntilMs: Long = 0L
  private var cachedMessages: List<IvasInboundMessage> = emptyList()
  private val inMemorySeen = mutableMapOf<String, Long>()
  private var loadedSeenFromStore = false

  @Volatile var lastRateLimitLimit: Int? = null
    private set

  @Volatile var lastRateLimitRemaining: Int? = null
    private set

  suspend fun fetchLatestSharedBatch(forceBypassCache: Boolean = false): IvasApiResult<List<IvasInboundMessage>> {
    val apiKey = apiKeyProvider()?.trim().orEmpty()
    if (apiKey.isEmpty()) {
      return IvasApiResult.Error(401, "MISSING_KEY", "iVAS API key is not configured.")
    }
    return mutex.withLock {
      val now = System.currentTimeMillis()
      if (now < blockedUntilMs) {
        val waitSec = ((blockedUntilMs - now) / 1000L).toInt().coerceAtLeast(1)
        return@withLock IvasApiResult.Error(
          httpCode = 429,
          code = "RATE_LIMIT_COOLDOWN",
          message = "Respecting iVAS rate limit. Retrying in ${waitSec}s.",
          retryAfterSeconds = waitSec,
        )
      }
      if (!forceBypassCache && cachedMessages.isNotEmpty() && (now - lastFetchAtMs) < minPollSpacingMs) {
        return@withLock IvasApiResult.Success(cachedMessages, lastRateLimitLimit, lastRateLimitRemaining)
      }
      val result = apiClient.fetchMessages(apiKey = apiKey, number = null, perPage = 200)
      lastFetchAtMs = System.currentTimeMillis()
      when (result) {
        is IvasApiResult.Success -> {
          cachedMessages = result.data
          lastRateLimitLimit = result.rateLimitLimit
          lastRateLimitRemaining = result.rateLimitRemaining
        }
        is IvasApiResult.Error -> {
          if (result.httpCode == 429) {
            val retrySec = (result.retryAfterSeconds ?: 45).coerceIn(5, 180)
            blockedUntilMs = System.currentTimeMillis() + retrySec * 1_000L
          }
        }
      }
      result
    }
  }

  suspend fun pollOnceForNumber(targetE164: String, forceBypassCache: Boolean = false): SmsOtpResult {
    val apiKey = apiKeyProvider()?.trim().orEmpty()
    if (apiKey.isEmpty()) return SmsOtpResult.NotConfigured

    ensureSeenLoaded()
    return when (val batch = fetchLatestSharedBatch(forceBypassCache = forceBypassCache)) {
      is IvasApiResult.Error -> {
        if (batch.httpCode == 401 || batch.httpCode == 403) {
          SmsOtpResult.Error(batch.message, batch.code)
        } else {
          // Treat transient network/429 errors as retryable while waiting
          SmsOtpResult.Error(batch.message, batch.code)
        }
      }
      is IvasApiResult.Success -> {
        val hit =
          mutex.withLock {
            val found = SmsOtpCodeParser.findBestOtpMessage(batch.data, targetE164, inMemorySeen.keys)
            if (found != null) {
              inMemorySeen[found.first.fingerprint] = System.currentTimeMillis()
              configStore?.saveSeenFingerprints(inMemorySeen)
            }
            found
          }
        if (hit != null) {
          SmsOtpResult.Received(
            code = hit.second,
            source = hit.first.source,
            rawMessage = hit.first.message,
            receivedAt = hit.first.receivedAt,
          )
        } else {
          SmsOtpResult.TimeoutNoSms
        }
      }
    }
  }

  override suspend fun awaitOtp(
    targetE164: String,
    timeoutMs: Long,
    onTickRemainingSec: (Int) -> Unit,
  ): SmsOtpResult {
    val apiKey = apiKeyProvider()?.trim().orEmpty()
    if (apiKey.isEmpty()) return SmsOtpResult.NotConfigured

    val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(10_000L)
    while (System.currentTimeMillis() < deadline) {
      val remSec = ((deadline - System.currentTimeMillis()) / 1_000L).toInt().coerceAtLeast(0)
      onTickRemainingSec(remSec)

      when (val res = pollOnceForNumber(targetE164)) {
        is SmsOtpResult.Received -> return res
        is SmsOtpResult.Error -> {
          if (res.code == "UNAUTHORIZED" || res.code == "API_DISABLED" || res.code == "MISSING_KEY") {
            return res
          }
        }
        is SmsOtpResult.NotConfigured -> return res
        is SmsOtpResult.TimeoutNoSms -> Unit
      }

      val sleepMs = minPollSpacingMs.coerceAtMost((deadline - System.currentTimeMillis()).coerceAtLeast(0L))
      if (sleepMs <= 0L) break
      delay(sleepMs)
    }
    return SmsOtpResult.TimeoutNoSms
  }

  suspend fun clearSeenCache() {
    mutex.withLock {
      inMemorySeen.clear()
      cachedMessages = emptyList()
      configStore?.clearSeenFingerprints()
    }
  }

  private suspend fun ensureSeenLoaded() {
    if (loadedSeenFromStore) return
    mutex.withLock {
      if (!loadedSeenFromStore) {
        val loaded = configStore?.loadSeenFingerprints().orEmpty()
        inMemorySeen.putAll(loaded)
        loadedSeenFromStore = true
      }
    }
  }

  companion object {
    /** 7.5s spacing = max ~8 req/min, safely under iVAS's 10 req/min limit. */
    const val DEFAULT_MIN_POLL_SPACING_MS = 7_500L
  }
}
