package com.fbflow.app.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.automation.BulkAutomationState
import com.fbflow.app.data.BulkQueueItemUi
import com.fbflow.app.data.BulkQueueStatus
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SuccessGreen
import com.fbflow.app.ui.theme.SurfaceDark

private val QueueAmber = Color(0xFFF59E0B)

@Composable
fun BulkQueueScreen(
  items: List<BulkQueueItemUi>,
  automationState: BulkAutomationState,
  revealedPasswords: Map<String, String>,
  onBack: () -> Unit,
  onOpenDashboard: () -> Unit,
  onOpenImport: () -> Unit,
  onStartNext: () -> Unit,
  onPause: () -> Unit,
  onResume: () -> Unit,
  onClearDone: () -> Unit,
  onToggleRevealPassword: (String) -> Unit,
  onEnterOtp: (BulkQueueItemUi) -> Unit,
  onRetryOtpItem: (BulkQueueItemUi) -> Unit = {},
  onRetryItem: (BulkQueueItemUi) -> Unit,
  onCancelItem: (BulkQueueItemUi) -> Unit,
  onOpenClient: (BulkQueueItemUi) -> Unit,
  onViewDetails: (BulkQueueItemUi) -> Unit,
  onOpenLiveVerification: () -> Unit,
  onSendActiveOtp: () -> Unit = {},
  onOtpChanged: (String) -> Unit = {},
  onVerifyActiveOtp: (String) -> Unit = {},
  onResendActiveOtp: () -> Unit = {},
  onCheckActiveCompletion: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val hasReady = items.any { it.queueStatus == BulkQueueStatus.READY }
  val hasPaused = items.any { it.queueStatus == BulkQueueStatus.PAUSED }
  val hasDone = items.any { it.queueStatus == BulkQueueStatus.COMPLETED || it.queueStatus == BulkQueueStatus.CANCELLED }

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("bulk_queue_screen")) {
    BulkTopBar(
      title = stringResource(R.string.bulk_queue_title),
      onBack = onBack,
      backTag = "bulk_queue_back_button",
      titleTag = "bulk_queue_title",
      actions = {
        IconButton(onClick = onOpenDashboard, modifier = Modifier.testTag("bulk_queue_dashboard_button")) {
          Icon(Icons.Outlined.Analytics, contentDescription = stringResource(R.string.cd_bulk_dashboard), tint = AccentBlue, modifier = Modifier.size(22.dp))
        }
        if (hasDone) {
          IconButton(onClick = onClearDone, modifier = Modifier.testTag("bulk_queue_clear_done_button")) {
            Icon(Icons.Outlined.DeleteSweep, contentDescription = stringResource(R.string.bulk_queue_clear_done), tint = SecondaryTextGray, modifier = Modifier.size(22.dp))
          }
        }
      },
    )

    Column(
      modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 600.dp).align(Alignment.CenterHorizontally),
    ) {
      // Top Queue Action Bar
      if (items.isNotEmpty()) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = { if (hasPaused && !hasReady) onResume() else onStartNext() },
              enabled = (hasReady || hasPaused) && !automationState.isBusy,
              colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f).height(48.dp).testTag("bulk_queue_start_button"),
            ) {
              Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.size(4.dp))
              Text(
                text = stringResource(if (hasPaused && !hasReady) R.string.bulk_queue_resume else R.string.bulk_queue_start),
                color = PrimaryTextWhite,
                style = MaterialTheme.typography.labelLarge,
              )
            }
            OutlinedButton(
              onClick = { if (automationState.isPaused || (hasPaused && !hasReady)) onResume() else onPause() },
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, DividerSubtle),
              modifier = Modifier.height(48.dp).testTag("bulk_queue_pause_button"),
            ) {
              Icon(
                imageVector = if (hasPaused && !hasReady) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                contentDescription = null,
                tint = PrimaryTextWhite,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.size(4.dp))
              Text(
                text = stringResource(if (hasPaused && !hasReady) R.string.bulk_queue_resume else R.string.bulk_queue_pause),
                color = PrimaryTextWhite,
                style = MaterialTheme.typography.labelLarge,
              )
            }
            OutlinedButton(
              onClick = onOpenLiveVerification,
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, DividerSubtle),
              modifier = Modifier.height(48.dp).testTag("bulk_queue_live_button"),
            ) {
              Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Live Verification", tint = AccentBlue, modifier = Modifier.size(18.dp))
            }
          }

          // Status banner and inline OTP card live inside LazyColumn below so small screens scroll smoothly
        }
      }

      if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
          Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(40.dp))
              Text(stringResource(R.string.bulk_queue_empty_title), style = MaterialTheme.typography.titleMedium, color = PrimaryTextWhite)
              Text(
                stringResource(R.string.bulk_queue_empty_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryTextGray,
                textAlign = TextAlign.Center,
              )
              Button(
                onClick = onOpenImport,
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("bulk_queue_empty_import_button"),
              ) {
                Text(stringResource(R.string.bulk_import_title), color = PrimaryTextWhite)
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (automationState.statusMessage.isNotBlank() || !automationState.lastError.isNullOrBlank()) {
            item(key = "queue_status_banner") {
              Surface(
                color = if (!automationState.lastError.isNullOrBlank()) ErrorRed.copy(alpha = 0.14f) else SurfaceDark,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (!automationState.lastError.isNullOrBlank()) ErrorRed.copy(alpha = 0.45f) else DividerSubtle),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = automationState.lastError?.takeIf { it.isNotBlank() } ?: automationState.statusMessage,
                  style = MaterialTheme.typography.bodySmall,
                  color = PrimaryTextWhite,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }
          }

          val activeId = automationState.activeQueueItemId
          if (activeId != null && automationState.activeEmail.isNotBlank()) {
            item(key = "queue_central_otp_card") {
              CentralOtpVerificationCard(
                title = stringResource(R.string.bulk_otp_title),
                clientEmail = automationState.activeEmail,
                clientBadge = stringResource(R.string.bulk_queue_client_num, automationState.activeClientNumber),
                otpValue = automationState.otpInput,
                otpStatus = automationState.activeOtpStatus,
                isBusy = automationState.isBusy,
                isSendingOtp = automationState.activeSendingOtp,
                canSendOtp = automationState.activeEmail.isNotBlank(),
                isOtpInputEnabled = automationState.isOtpInputActive,
                resendCooldownSeconds = automationState.activeResendCooldownSeconds,
                isError = !automationState.otpErrorMessage.isNullOrBlank(),
                errorMessage = automationState.otpErrorMessage,
                statusMessage = automationState.resendStatusMessage ?: automationState.statusMessage,
                onSendOtpClick = onSendActiveOtp,
                onOtpChanged = onOtpChanged,
                onVerifyClick = { onVerifyActiveOtp(activeId) },
                onResendClick = onResendActiveOtp,
                onOpenLiveView = onOpenLiveVerification,
                onVerifyCompletion = onCheckActiveCompletion,
                sendButtonTestTag = "bulk_queue_send_otp_button",
                inputTestTag = "bulk_queue_otp_input",
                verifyButtonTestTag = "bulk_queue_otp_verify_button",
              )
            }
          }

          items(items, key = { it.id }) { item ->
            QueueItemCard(
              item = item,
              revealedPassword = revealedPasswords[item.id],
              onToggleReveal = { onToggleRevealPassword(item.id) },
              onEnterOtp = { onEnterOtp(item) },
              onRetryOtp = { onRetryOtpItem(item) },
              onRetry = { onRetryItem(item) },
              onCancel = { onCancelItem(item) },
              onOpenClient = { onOpenClient(item) },
              onViewDetails = { onViewDetails(item) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun QueueItemCard(
  item: BulkQueueItemUi,
  revealedPassword: String?,
  onToggleReveal: () -> Unit,
  onEnterOtp: () -> Unit,
  onRetryOtp: () -> Unit,
  onRetry: () -> Unit,
  onCancel: () -> Unit,
  onOpenClient: () -> Unit,
  onViewDetails: () -> Unit,
) {
  val statusColor =
    when (item.queueStatus) {
      BulkQueueStatus.READY -> AccentBlue
      BulkQueueStatus.PROCESSING -> AccentBlue
      BulkQueueStatus.OTP_SENT -> AccentBlue
      BulkQueueStatus.WAITING_OTP -> QueueAmber
      BulkQueueStatus.VERIFYING -> AccentBlue
      BulkQueueStatus.COMPLETED -> SuccessGreen
      BulkQueueStatus.FAILED -> ErrorRed
      BulkQueueStatus.NO_SMS -> QueueAmber
      BulkQueueStatus.PAUSED -> SecondaryTextGray
      BulkQueueStatus.CANCELLED -> SecondaryTextGray
    }

  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, if (item.queueStatus == BulkQueueStatus.WAITING_OTP) QueueAmber.copy(alpha = 0.65f) else DividerSubtle),
    modifier = Modifier.fillMaxWidth().testTag("bulk_queue_item_${item.id}"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = stringResource(R.string.bulk_queue_client_num, item.clientNumber),
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.Bold,
          color = AccentBlue,
        )
        SummaryBadge(text = item.queueStatus.label, color = statusColor)
      }

      Text(
        text = item.email,
        style = MaterialTheme.typography.titleSmall,
        color = PrimaryTextWhite,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        val displayedPw = revealedPassword ?: "${"•".repeat(8)}-${item.creationDateDay}"
        Text(
          text = stringResource(R.string.bulk_queue_password_label, displayedPw),
          style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
          color = SecondaryTextGray,
          modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onToggleReveal, modifier = Modifier.testTag("queue_pw_toggle_${item.id}")) {
          Icon(
            imageVector = if (revealedPassword != null) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = "Toggle password visibility",
            tint = SecondaryTextGray,
            modifier = Modifier.size(18.dp),
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = SecondarySurfaceDark, shape = RoundedCornerShape(6.dp)) {
          Text(
            text = stringResource(R.string.bulk_queue_otp_label, item.otpStatus.label),
            style = MaterialTheme.typography.labelSmall,
            color = SecondaryTextGray,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
        Surface(color = SecondarySurfaceDark, shape = RoundedCornerShape(6.dp)) {
          Text(
            text = stringResource(R.string.bulk_queue_setup_label, item.setupSummaryLabel),
            style = MaterialTheme.typography.labelSmall,
            color = SecondaryTextGray,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
      }

      if (item.lastError.isNotBlank()) {
        Text(text = item.lastError, style = MaterialTheme.typography.labelSmall, color = ErrorRed)
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (
          item.queueStatus == BulkQueueStatus.OTP_SENT ||
            item.queueStatus == BulkQueueStatus.WAITING_OTP ||
            item.queueStatus == BulkQueueStatus.PROCESSING ||
            item.queueStatus == BulkQueueStatus.VERIFYING
        ) {
          OutlinedButton(
            onClick = onEnterOtp,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, QueueAmber),
            modifier = Modifier.height(48.dp).testTag("queue_otp_button_${item.id}"),
          ) {
            Icon(Icons.Outlined.Key, contentDescription = null, tint = QueueAmber, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(4.dp))
            Text(stringResource(R.string.bulk_queue_open_otp), style = MaterialTheme.typography.labelMedium, color = QueueAmber)
          }
        }
        if (item.queueStatus == BulkQueueStatus.FAILED) {
          OutlinedButton(
            onClick = onRetryOtp,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, QueueAmber),
            modifier = Modifier.height(48.dp).testTag("queue_retry_otp_button_${item.id}"),
          ) {
            Icon(Icons.Outlined.Key, contentDescription = null, tint = QueueAmber, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(4.dp))
            Text(stringResource(R.string.bulk_queue_retry_otp), style = MaterialTheme.typography.labelMedium, color = QueueAmber)
          }
        }
        if (item.queueStatus == BulkQueueStatus.FAILED || item.queueStatus == BulkQueueStatus.PAUSED || item.queueStatus == BulkQueueStatus.CANCELLED) {
          OutlinedButton(
            onClick = onRetry,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, AccentBlue),
            modifier = Modifier.height(48.dp).testTag("queue_retry_button_${item.id}"),
          ) {
            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(4.dp))
            Text(stringResource(R.string.bulk_queue_retry_client), style = MaterialTheme.typography.labelMedium, color = AccentBlue)
          }
        }
        if (item.queueStatus == BulkQueueStatus.COMPLETED && item.linkedClientId != null) {
          OutlinedButton(
            onClick = onOpenClient,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, SuccessGreen),
            modifier = Modifier.height(48.dp).testTag("queue_open_client_${item.id}"),
          ) {
            Text(stringResource(R.string.bulk_queue_open_client), style = MaterialTheme.typography.labelMedium, color = SuccessGreen)
          }
          TextButton(onClick = onViewDetails, modifier = Modifier.height(48.dp)) {
            Text(stringResource(R.string.bulk_queue_view_details), style = MaterialTheme.typography.labelMedium, color = AccentBlue)
          }
        }
        Spacer(modifier = Modifier.weight(1f))
        if (item.queueStatus != BulkQueueStatus.COMPLETED && item.queueStatus != BulkQueueStatus.CANCELLED) {
          TextButton(onClick = onCancel, modifier = Modifier.height(48.dp).testTag("queue_cancel_${item.id}")) {
            Text(stringResource(R.string.bulk_queue_cancel), style = MaterialTheme.typography.labelMedium, color = ErrorRed)
          }
        }
      }
    }
  }
}
