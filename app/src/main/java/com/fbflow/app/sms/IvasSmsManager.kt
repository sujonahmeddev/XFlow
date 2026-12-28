package com.fbflow.app.sms

import android.content.Context
import com.fbflow.app.data.IvasSmsConfigStore

/**
 * High-level facade coordinating iVAS SMS v1 number fetching (strictly capped at 20 per fetch)
 * and rate-limited auto OTP polling via [IvasOtpPoller].
 *
 * Reads the API key automatically from [IvasSmsConfigStore] (which falls back to
 * BuildConfig.IVAS_API_KEY injected via GitHub Actions Secrets).
 */
class IvasSmsManager(
  private val configStore: IvasSmsConfigStore,
  private val apiClient: IvasSmsApiClient = IvasSmsApiClient(),
  private val otpPoller: IvasOtpPoller = IvasOtpPoller(apiClient = apiClient, configStore = configStore),
) {
  suspend fun isConfigured(): Boolean = !configStore.loadApiKey().isNullOrBlank()

  /**
   * Fetches assigned numbers from iVAS SMS `/numbers`, strictly capped at
   * [IvasSmsApiClient.MAX_BULK_NUMBERS_PER_FETCH] (20) numbers per request.
   */
  suspend fun fetchNumbers(
    rangeName: String? = null,
    limit: Int = IvasSmsApiClient.MAX_BULK_NUMBERS_PER_FETCH,
    page: Int = 1,
  ): IvasApiResult<List<IvasAssignedNumber>> {
    val apiKey = configStore.loadApiKey()?.trim().orEmpty()
    if (apiKey.isEmpty()) {
      return IvasApiResult.Error(
        httpCode = 401,
        code = "NOT_CONFIGURED",
        message = "iVAS API key is not configured.",
      )
    }
    return apiClient.fetchAssignedNumbers(
      apiKey = apiKey,
      rangeName = rangeName,
      perPage = limit.coerceIn(1, IvasSmsApiClient.MAX_BULK_NUMBERS_PER_FETCH),
      page = page.coerceAtLeast(1),
    )
  }

  /**
   * Waits for an incoming Facebook/Meta OTP SMS for [targetE164] while respecting
   * iVAS's 10 req/min rate limit and HTTP 429 Retry-After delays.
   */
  suspend fun awaitOtpForNumber(
    targetE164: String,
    timeoutMs: Long = 90_000L,
    onTickRemainingSec: (Int) -> Unit = {},
  ): SmsOtpResult =
    otpPoller.awaitOtp(
      targetE164 = targetE164,
      timeoutMs = timeoutMs,
      onTickRemainingSec = onTickRemainingSec,
    )

  companion object {
    fun create(context: Context): IvasSmsManager =
      IvasSmsManager(configStore = IvasSmsConfigStore(context.applicationContext))
  }
}
