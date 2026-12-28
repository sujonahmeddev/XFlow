package com.fbflow.app.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.automation.BulkAutomationState
import com.fbflow.app.data.BulkDashboardStats
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SuccessGreen
import com.fbflow.app.ui.theme.SurfaceDark

private val DashAmber = Color(0xFFF59E0B)

@Composable
fun BulkOtpVerificationScreen(
  state: BulkAutomationState,
  onBack: () -> Unit,
  onSendOtp: () -> Unit = {},
  onOtpChanged: (String) -> Unit,
  onVerifyOtp: (String) -> Unit,
  onResendOtp: () -> Unit,
  onOpenLiveVerification: () -> Unit,
  onCheckCompletion: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val activeId = state.activeQueueItemId.orEmpty()

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("bulk_otp_screen")) {
    BulkTopBar(
      title = stringResource(R.string.bulk_otp_title),
      onBack = onBack,
      backTag = "bulk_otp_back_button",
      titleTag = "bulk_otp_title",
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        CentralOtpVerificationCard(
          title = stringResource(R.string.bulk_otp_title),
          clientEmail = state.activeEmail,
          clientBadge = stringResource(R.string.bulk_queue_client_num, state.activeClientNumber),
          otpValue = state.otpInput,
          otpStatus = state.activeOtpStatus,
          isBusy = state.isBusy,
          isSendingOtp = state.activeSendingOtp,
          canSendOtp = state.activeEmail.isNotBlank(),
          isOtpInputEnabled = state.isOtpInputActive,
          resendCooldownSeconds = state.activeResendCooldownSeconds,
          isError = !state.otpErrorMessage.isNullOrBlank(),
          errorMessage = state.otpErrorMessage,
          statusMessage =
            state.resendStatusMessage?.takeIf { it.isNotBlank() }
              ?: state.statusMessage.takeIf { it.isNotBlank() }
              ?: stringResource(R.string.bulk_otp_isolated_note, state.activeClientNumber, state.activeEmail),
          onSendOtpClick = onSendOtp,
          onOtpChanged = onOtpChanged,
          onVerifyClick = { if (activeId.isNotEmpty()) onVerifyOtp(activeId) },
          onResendClick = onResendOtp,
          onOpenLiveView = onOpenLiveVerification,
          onVerifyCompletion = onCheckCompletion,
          sendButtonTestTag = "bulk_otp_send_button",
          inputTestTag = "bulk_otp_input",
          verifyButtonTestTag = "bulk_otp_verify_button",
        )
      }
    }
  }
}

@Composable
fun BulkDashboardScreen(
  stats: BulkDashboardStats,
  onBack: () -> Unit,
  onOpenQueue: () -> Unit,
  onOpenImport: () -> Unit,
  onOpenExportAll: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val animatedProgress by
    animateFloatAsState(
      targetValue = stats.overallProgress,
      animationSpec = tween(durationMillis = 320),
      label = "bulkDashboardProgress",
    )

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("bulk_dashboard_screen")) {
    BulkTopBar(
      title = stringResource(R.string.bulk_dash_title),
      onBack = onBack,
      backTag = "bulk_dash_back_button",
      titleTag = "bulk_dash_title",
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Overall Progress Card
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(stringResource(R.string.bulk_dash_overall_progress), style = MaterialTheme.typography.titleMedium, color = PrimaryTextWhite)
              Text(
                text = stringResource(R.string.bulk_dash_completed_pct, stats.completedPercent),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = AccentBlue,
                modifier = Modifier.testTag("bulk_dash_percent_text"),
              )
            }
            LinearProgressIndicator(
              progress = { animatedProgress },
              color = if (stats.completedPercent == 100 && stats.total > 0) SuccessGreen else AccentBlue,
              trackColor = SecondarySurfaceDark,
              modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp)),
            )
            Text(
              text = stringResource(R.string.bulk_dash_remaining, stats.remaining),
              style = MaterialTheme.typography.bodySmall,
              color = SecondaryTextGray,
            )
          }
        }

        // Current Active Client Card
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.bulk_dash_current_client), style = MaterialTheme.typography.labelMedium, color = SecondaryTextGray)
            if (stats.currentClientNumber != null && !stats.currentClientEmail.isNullOrBlank()) {
              Text(
                text = "Client #${stats.currentClientNumber} • ${stats.currentClientEmail}",
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            } else {
              Text(stringResource(R.string.bulk_dash_no_active), style = MaterialTheme.typography.bodySmall, color = SecondaryTextGray)
            }
          }
        }

        // Metrics Grid (2 columns)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          MetricTile(stringResource(R.string.bulk_dash_total), stats.total, PrimaryTextWhite, Modifier.weight(1f))
          MetricTile(stringResource(R.string.bulk_dash_completed), stats.completed, SuccessGreen, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          MetricTile(stringResource(R.string.bulk_dash_processing), stats.processing, AccentBlue, Modifier.weight(1f))
          MetricTile(stringResource(R.string.bulk_dash_waiting_otp), stats.waitingOtp, DashAmber, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          MetricTile(stringResource(R.string.bulk_dash_pending), stats.pending + stats.paused, SecondaryTextGray, Modifier.weight(1f))
          MetricTile(stringResource(R.string.bulk_dash_failed), stats.failed, ErrorRed, Modifier.weight(1f))
        }

        // Quick Actions
        Button(
          onClick = onOpenQueue,
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(50.dp).testTag("bulk_dash_open_queue_button"),
        ) {
          Icon(Icons.AutoMirrored.Outlined.ListAlt, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(stringResource(R.string.bulk_queue_title), color = PrimaryTextWhite, style = MaterialTheme.typography.titleSmall)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = onOpenImport,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.bulk_quick_import), color = PrimaryTextWhite, style = MaterialTheme.typography.labelLarge)
          }
          OutlinedButton(
            onClick = onOpenExportAll,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SuccessGreen),
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Icon(Icons.Outlined.Download, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.bulk_quick_export), color = SuccessGreen, style = MaterialTheme.typography.labelLarge)
          }
        }
      }
    }
  }
}

@Composable
private fun MetricTile(
  label: String,
  count: Int,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, DividerSubtle),
    modifier = modifier,
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(text = count.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = accent)
      Text(text = label, style = MaterialTheme.typography.labelMedium, color = SecondaryTextGray)
    }
  }
}
