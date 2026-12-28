package com.fbflow.app.data

enum class BulkQueueStatus(val label: String) {
  READY("Ready"),
  PROCESSING("Processing"),
  OTP_SENT("OTP Sent"),
  WAITING_OTP("Waiting for OTP"),
  VERIFYING("Verifying"),
  COMPLETED("Completed"),
  NO_SMS("No SMS"),
  FAILED("Failed"),
  PAUSED("Paused"),
  CANCELLED("Cancelled"),
}

enum class BulkOtpStatus(val label: String) {
  NOT_STARTED("Not Started"),
  SENDING_OTP("Sending OTP..."),
  OTP_SENT("OTP Sent"),
  PENDING("Waiting for OTP"),
  VERIFYING("Verifying OTP..."),
  VERIFIED("OTP Verified"),
  REQUEST_FAILED("Request Failed"),
  FAILED("Verification Failed"),
}

enum class AutoCreateMode {
  HUB,
  SINGLE,
  BULK,
}

enum class ClientAccountStatus(val label: String) {
  PENDING("Pending"),
  CREATED("Account Created"),
  FAILED("Failed"),
}

enum class SetupCompletionStatus(val label: String) {
  PENDING("Pending"),
  COMPLETE("Complete"),
}

enum class BulkSheetFormat(
  val extension: String,
  val mimeType: String,
  val displayName: String,
) {
  XLSX(
    extension = "xlsx",
    mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    displayName = "Excel (.xlsx)",
  ),
  CSV(
    extension = "csv",
    mimeType = "text/csv",
    displayName = "CSV (.csv)",
  ),
  TXT(
    extension = "txt",
    mimeType = "text/plain",
    displayName = "Text (.txt)",
  ),
}

enum class ImportRowStatus {
  VALID,
  DUPLICATE_IN_SHEET,
  DUPLICATE_EXISTING,
  INVALID,
  EMPTY,
}

data class ImportPreviewRow(
  val rowNumber: Int,
  val rawEmail: String,
  val normalizedEmail: String,
  val status: ImportRowStatus,
  val selected: Boolean,
) {
  val canSelect: Boolean
    get() = status == ImportRowStatus.VALID
}

sealed interface ImportParseResult {
  data class Success(
    val fileName: String,
    val format: BulkSheetFormat,
    val rows: List<ImportPreviewRow>,
    val skippedHeader: Boolean,
  ) : ImportParseResult

  data class Error(val message: String) : ImportParseResult
}

data class PasswordDraftItem(
  val id: String,
  val email: String,
  val profileDraft: AutomationProfileDraft,
  val password: String,
  val creationDateDay: String,
)

data class BulkDashboardStats(
  val total: Int = 0,
  val completed: Int = 0,
  val processing: Int = 0,
  val waitingOtp: Int = 0,
  val pending: Int = 0,
  val failed: Int = 0,
  val noSms: Int = 0,
  val paused: Int = 0,
  val cancelled: Int = 0,
  val currentClientNumber: Int? = null,
  val currentClientEmail: String? = null,
) {
  val remaining: Int
    get() = (total - completed).coerceAtLeast(0)

  val overallProgress: Float
    get() = if (total <= 0) 0f else completed.toFloat() / total.toFloat()

  val completedPercent: Int
    get() = (overallProgress * 100f).toInt().coerceIn(0, 100)
}

enum class ClientFilterOption {
  ALL,
  COMPLETED,
  PENDING,
  FAILED,
  PROFILE_COMPLETE,
  TWO_FA_COMPLETE,
  SETUP_INCOMPLETE,
}

enum class ExportMode {
  ALL_COMPLETED,
  SELECTED,
  SINGLE,
}

data class ExportRow(
  val clientId: String,
  val clientName: String,
  val uid: String,
  val password: String,
  val fullCookie: String,
  val username: String = "",
  val email: String = "",
)

data class ClientMetaUi(
  val clientId: String,
  val email: String = "",
  val creationDateDay: String = "",
  val accountStatus: ClientAccountStatus = ClientAccountStatus.CREATED,
  val profileSetupStatus: SetupCompletionStatus = SetupCompletionStatus.PENDING,
  val twoFactorSetupStatus: SetupCompletionStatus = SetupCompletionStatus.PENDING,
  val hasPassword: Boolean = false,
  val hasTotpSecret: Boolean = false,
  val hasCookie: Boolean = false,
  val uid: String = "",
  val bio: String = "",
  val profilePictureUri: String = "",
  val createdAtMillis: Long = 0L,
  val updatedAtMillis: Long = 0L,
)

data class BulkQueueItemUi(
  val id: String,
  val clientNumber: Int,
  val batchId: String,
  val email: String,
  val displayName: String,
  val username: String,
  val birthYear: Int,
  val birthMonth: Int,
  val birthDay: Int,
  val creationDateDay: String,
  val hasPassword: Boolean,
  val queueStatus: BulkQueueStatus,
  val otpStatus: BulkOtpStatus,
  val accountCreationStatus: ClientAccountStatus,
  val profileSetupStatus: SetupCompletionStatus,
  val twoFactorSetupStatus: SetupCompletionStatus,
  val linkedClientId: String?,
  val lastError: String,
  val retryCount: Int,
  val createdAtMillis: Long,
  val updatedAtMillis: Long,
  val failReason: String = "",
  val lastStepTimestamp: Long = 0L,
) {
  val setupSummaryLabel: String
    get() =
      when {
        accountCreationStatus != ClientAccountStatus.CREATED -> "Not Created"
        profileSetupStatus == SetupCompletionStatus.COMPLETE &&
          twoFactorSetupStatus == SetupCompletionStatus.COMPLETE -> "Setup Complete"
        profileSetupStatus == SetupCompletionStatus.COMPLETE -> "2FA Pending"
        twoFactorSetupStatus == SetupCompletionStatus.COMPLETE -> "Profile Pending"
        else -> "Profile & 2FA Pending"
      }

  val profileDraft: AutomationProfileDraft
    get() =
      AutomationProfileDraft(
        displayName = displayName,
        username = username,
        birthYear = birthYear,
        birthMonth = birthMonth,
        birthDay = birthDay,
      )
}

enum class BulkOverlayRoute {
  NONE,
  BULK_IMPORT,
  IMPORT_PREVIEW,
  PASSWORD_GENERATOR,
  BULK_QUEUE,
  OTP_VERIFICATION,
  BULK_DASHBOARD,
  CLIENT_DETAILS,
  PROFILE_SETUP,
  TWO_FA_SETUP,
  EXPORT_PREVIEW,
}

data class BulkRunLogUi(
  val id: Long,
  val timestampMillis: Long,
  val clientNumber: Int,
  val level: String,
  val message: String,
)
