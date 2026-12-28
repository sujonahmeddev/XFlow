package com.fbflow.app.sms

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class IvasAssignedNumber(
  val number: String,
  val rangeName: String,
  val a2pRate: Double,
  val currency: String,
  val assignedAt: String,
)

data class IvasInboundMessage(
  val source: String,
  val number: String,
  val message: String,
  val rate: Double,
  val currency: String,
  val status: String,
  val type: String,
  val rangeName: String,
  val receivedAt: String,
) {
  /** Deterministic SHA-256 fingerprint per iVAS docs (messages have no id field). */
  val fingerprint: String
    get() = sha256Hex("$receivedAt|$number|$source|$message")

  val digitsOnlyNumber: String
    get() = number.filter { it.isDigit() }
}

sealed interface IvasApiResult<out T> {
  data class Success<T>(
    val data: T,
    val rateLimitLimit: Int? = null,
    val rateLimitRemaining: Int? = null,
  ) : IvasApiResult<T>

  data class Error(
    val httpCode: Int,
    val code: String,
    val message: String,
    val retryAfterSeconds: Int? = null,
  ) : IvasApiResult<Nothing>
}

/**
 * Plain HTTPS GET client for the official iVAS SMS Developer API v1.
 * Base URL: https://www.ivasms.com/api/v1
 * - Never hardcodes API keys (always passed as Bearer token by caller from SecretBox).
 * - Parses X-RateLimit-Limit / X-RateLimit-Remaining and 429 Retry-After headers.
 */
class IvasSmsApiClient(
  private val baseUrl: String = DEFAULT_BASE_URL,
  private val connectTimeoutMs: Int = 15_000,
  private val readTimeoutMs: Int = 20_000,
) {
  suspend fun fetchAssignedNumbers(
    apiKey: String,
    rangeName: String? = null,
    perPage: Int = MAX_BULK_NUMBERS_PER_FETCH,
    page: Int = 1,
  ): IvasApiResult<List<IvasAssignedNumber>> =
    withContext(Dispatchers.IO) {
      val query = buildString {
        append("per_page=").append(perPage.coerceIn(1, MAX_BULK_NUMBERS_PER_FETCH))
        append("&page=").append(page.coerceAtLeast(1))
        if (!rangeName.isNullOrBlank()) {
          append("&range_name=").append(URLEncoder.encode(rangeName.trim(), "UTF-8"))
        }
      }
      when (val resp = executeGet("$baseUrl/numbers?$query", apiKey)) {
        is IvasApiResult.Error -> resp
        is IvasApiResult.Success -> {
          try {
            val arr = resp.data.optJSONArray("data")
            val list = ArrayList<IvasAssignedNumber>(arr?.length() ?: 0)
            if (arr != null) {
              for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val num = obj.optString("number").trim()
                if (num.isNotEmpty()) {
                  list.add(
                    IvasAssignedNumber(
                      number = num,
                      rangeName = obj.optString("range_name"),
                      a2pRate = obj.optDouble("a2p_rate", 0.0),
                      currency = obj.optString("currency", "USD"),
                      assignedAt = obj.optString("assigned_at"),
                    ),
                  )
                }
              }
            }
            IvasApiResult.Success(list, resp.rateLimitLimit, resp.rateLimitRemaining)
          } catch (_: Exception) {
            IvasApiResult.Error(0, "PARSE_ERROR", "Could not parse iVAS /numbers response.")
          }
        }
      }
    }

  /**
   * Fetches delivered inbound SMS messages. Passing startDate = yesterday (UTC) and
   * endDate = today (UTC) ensures codes arriving around midnight UTC are never missed.
   */
  suspend fun fetchMessages(
    apiKey: String,
    number: String? = null,
    startDateUtc: String = utcDateOffsetDays(-1),
    endDateUtc: String = utcDateOffsetDays(0),
    perPage: Int = 200,
  ): IvasApiResult<List<IvasInboundMessage>> =
    withContext(Dispatchers.IO) {
      val query = buildString {
        append("per_page=").append(perPage.coerceIn(1, 200))
        append("&start_date=").append(URLEncoder.encode(startDateUtc, "UTF-8"))
        append("&end_date=").append(URLEncoder.encode(endDateUtc, "UTF-8"))
        if (!number.isNullOrBlank()) {
          val cleanNum = number.filter { it.isDigit() }
          if (cleanNum.isNotEmpty()) {
            append("&number=").append(URLEncoder.encode(cleanNum, "UTF-8"))
          }
        }
      }
      when (val resp = executeGet("$baseUrl/messages?$query", apiKey)) {
        is IvasApiResult.Error -> resp
        is IvasApiResult.Success -> {
          try {
            val arr = resp.data.optJSONArray("data")
            val list = ArrayList<IvasInboundMessage>(arr?.length() ?: 0)
            if (arr != null) {
              for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val msgText = obj.optString("message")
                val num = obj.optString("number").trim()
                if (num.isNotEmpty() && msgText.isNotEmpty()) {
                  list.add(
                    IvasInboundMessage(
                      source = obj.optString("source"),
                      number = num,
                      message = msgText,
                      rate = obj.optDouble("rate", 0.0),
                      currency = obj.optString("currency", "USD"),
                      status = obj.optString("status"),
                      type = obj.optString("type"),
                      rangeName = obj.optString("range_name"),
                      receivedAt = obj.optString("received_at"),
                    ),
                  )
                }
              }
            }
            IvasApiResult.Success(list, resp.rateLimitLimit, resp.rateLimitRemaining)
          } catch (_: Exception) {
            IvasApiResult.Error(0, "PARSE_ERROR", "Could not parse iVAS /messages response.")
          }
        }
      }
    }

  private fun executeGet(fullUrl: String, apiKey: String): IvasApiResult<JSONObject> {
    val cleanKey = apiKey.trim()
    if (cleanKey.isEmpty()) {
      return IvasApiResult.Error(401, "MISSING_KEY", "iVAS API key is not configured.")
    }
    if (!fullUrl.startsWith("https://")) {
      return IvasApiResult.Error(0, "INSECURE_URL", "Refusing non-HTTPS API request.")
    }
    var conn: HttpURLConnection? = null
    return try {
      conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        setRequestProperty("Authorization", "Bearer $cleanKey")
        setRequestProperty("Accept", "application/json")
      }
      val status = conn.responseCode
      val limit = conn.getHeaderField("X-RateLimit-Limit")?.toIntOrNull()
      val remaining = conn.getHeaderField("X-RateLimit-Remaining")?.toIntOrNull()
      val retryHeader = conn.getHeaderField("Retry-After")?.toIntOrNull()
      val stream = if (status in 200..299) conn.inputStream else conn.errorStream
      val rawBody =
        if (stream != null) {
          BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
        } else {
          ""
        }
      val json = if (rawBody.isNotBlank()) JSONObject(rawBody) else JSONObject()
      if (status in 200..299 && json.optBoolean("success", true)) {
        IvasApiResult.Success(json, limit, remaining)
      } else {
        val errObj = json.optJSONObject("error")
        val code = errObj?.optString("code").orEmpty().ifBlank { "HTTP_$status" }
        val message =
          errObj?.optString("message").orEmpty().ifBlank {
            when (status) {
              401 -> "Invalid or deleted iVAS API key."
              403 -> "iVAS API access is disabled on your account."
              429 -> "iVAS rate limit reached (10 req/min)."
              else -> "iVAS API request failed (HTTP $status)."
            }
          }
        val bodyRetry = errObj?.optInt("retry_after", 0)?.takeIf { it > 0 }
        IvasApiResult.Error(
          httpCode = status,
          code = code,
          message = message,
          retryAfterSeconds = retryHeader ?: bodyRetry,
        )
      }
    } catch (e: Exception) {
      IvasApiResult.Error(0, "NETWORK_ERROR", e.message ?: "Network error contacting iVAS SMS API.")
    } finally {
      conn?.disconnect()
    }
  }

  companion object {
    const val DEFAULT_BASE_URL = "https://www.ivasms.com/api/v1"

    const val MAX_BULK_NUMBERS_PER_FETCH = 20

    fun utcDateOffsetDays(offsetDays: Int): String {
      val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
      sdf.timeZone = TimeZone.getTimeZone("UTC")
      val timeMs = System.currentTimeMillis() + offsetDays * 86_400_000L
      return sdf.format(Date(timeMs))
    }
  }
}

private fun sha256Hex(value: String): String {
  val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8))
  val sb = StringBuilder(digest.size * 2)
  for (b in digest) {
    sb.append(String.format(Locale.US, "%02x", b))
  }
  return sb.toString()
}
