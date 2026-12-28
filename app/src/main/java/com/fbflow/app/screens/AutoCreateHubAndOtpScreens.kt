package com.fbflow.app.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.automation.BulkAutomationState
import com.fbflow.app.data.BulkDashboardStats
import com.fbflow.app.data.BulkOtpStatus
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.HeaderBackground
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SuccessGreen
import com.fbflow.app.ui.theme.SurfaceDark

private val HubAmber = Color(0xFFF59E0B)

/**
 * Reusable Central OTP Verification Card shared by both Single Create and Bulk Create workflows.
 * Strictly binds OTP submission to a single client email at a time — never creates a separate tab.
 */
@Composable
fun CentralOtpVerificationCard(
  title: String,
  clientEmail: String,
  otpValue: String,
  otpStatus: BulkOtpStatus,
  isBusy: Boolean,
  isError: Boolean,
  errorMessage: String?,
  statusMessage: String?,
  clientBadge: String? = null,
  isSendingOtp: Boolean = false,
  canSendOtp: Boolean = true,
  isOtpInputEnabled: Boolean = true,
  resendCooldownSeconds: Int = 0,
  statusLabelOverride: String? = null,
  statusColorOverride: Color? = null,
  detectedPageStateLabel: String? = null,
  detectedPageStateColor: Color? = null,
  resendInstructions: String? = null,
  onSendOtpClick: (() -> Unit)? = null,
  onOtpChanged: (String) -> Unit,
  onVerifyClick: () -> Unit,
  onResendClick: (() -> Unit)? = null,
  onOpenLiveView: (() -> Unit)? = null,
  onOpenSignupPage: (() -> Unit)? = null,
  onRetryNavigation: (() -> Unit)? = null,
  onVerifyCompletion: (() -> Unit)? = null,
  sendButtonTestTag: String = "central_otp_send_button",
  inputTestTag: String = "central_otp_input",
  verifyButtonTestTag: String = "central_otp_verify_button",
  modifier: Modifier = Modifier,
) {
  val statusColor =
    statusColorOverride ?: when (otpStatus) {
      BulkOtpStatus.VERIFIED -> SuccessGreen
      BulkOtpStatus.REQUEST_FAILED,
      BulkOtpStatus.FAILED -> ErrorRed
      BulkOtpStatus.SENDING_OTP,
      BulkOtpStatus.VERIFYING,
      BulkOtpStatus.OTP_SENT -> AccentBlue
      BulkOtpStatus.PENDING -> HubAmber
      BulkOtpStatus.NOT_STARTED -> SecondaryTextGray
    }
  val effectiveStatusLabel = statusLabelOverride ?: otpStatus.label

  val isOtpAlreadySent =
    otpStatus == BulkOtpStatus.OTP_SENT ||
      otpStatus == BulkOtpStatus.PENDING ||
      otpStatus == BulkOtpStatus.VERIFYING ||
      otpStatus == BulkOtpStatus.VERIFIED

  val sendButtonEnabled =
    canSendOtp && !isBusy && !isSendingOtp && (!isOtpAlreadySent || otpStatus == BulkOtpStatus.REQUEST_FAILED)

  val sendButtonLabel =
    when {
      isSendingOtp || otpStatus == BulkOtpStatus.SENDING_OTP -> stringResource(R.string.otp_sending_button)
      otpStatus == BulkOtpStatus.REQUEST_FAILED -> stringResource(R.string.otp_retry_send_button)
      isOtpAlreadySent -> stringResource(R.string.otp_sent_button)
      else -> stringResource(R.string.otp_send_button)
    }

  val resendEnabled =
    canSendOtp &&
      !isBusy &&
      !isSendingOtp &&
      (resendCooldownSeconds <= 0 || otpStatus == BulkOtpStatus.REQUEST_FAILED || otpStatus == BulkOtpStatus.FAILED)

  val resendLabel =
    if (resendCooldownSeconds > 0 && otpStatus != BulkOtpStatus.REQUEST_FAILED && otpStatus != BulkOtpStatus.FAILED) {
      stringResource(R.string.otp_resend_cooldown, resendCooldownSeconds)
    } else if (otpStatus == BulkOtpStatus.REQUEST_FAILED) {
      stringResource(R.string.otp_retry_send_button)
    } else {
      stringResource(R.string.otp_resend_button)
    }

  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border =
      BorderStroke(
        width = 1.dp,
        color =
          when {
            isError ||
              !errorMessage.isNullOrBlank() ||
              otpStatus == BulkOtpStatus.REQUEST_FAILED ||
              otpStatus == BulkOtpStatus.FAILED -> ErrorRed.copy(alpha = 0.65f)
            otpStatus == BulkOtpStatus.PENDING || otpStatus == BulkOtpStatus.OTP_SENT ->
              HubAmber.copy(alpha = 0.65f)
            otpStatus == BulkOtpStatus.VERIFIED -> SuccessGreen.copy(alpha = 0.6f)
            else -> DividerSubtle
          },
      ),
    modifier = modifier.fillMaxWidth().testTag("central_otp_card"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Outlined.Security,
            contentDescription = null,
            tint = if (otpStatus == BulkOtpStatus.VERIFIED) SuccessGreen else AccentBlue,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = PrimaryTextWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        SummaryBadge(text = effectiveStatusLabel, color = statusColor)
      }

      if (!detectedPageStateLabel.isNullOrBlank()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = stringResource(R.string.live_view_state_label, ""),
            style = MaterialTheme.typography.labelSmall,
            color = SecondaryTextGray,
          )
          SummaryBadge(
            text = detectedPageStateLabel,
            color = detectedPageStateColor ?: SecondaryTextGray,
          )
        }
      }

      if (clientEmail.isNotBlank()) {
        Surface(
          color = SecondarySurfaceDark,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (!clientBadge.isNullOrBlank()) {
              Text(
                text = clientBadge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = AccentBlue,
              )
            }
            Text(
              text = clientEmail,
              style = MaterialTheme.typography.bodyMedium,
              color = PrimaryTextWhite,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.testTag("central_otp_email_text"),
            )
          }
        }
      }

      if (!statusMessage.isNullOrBlank() && errorMessage.isNullOrBlank()) {
        Text(
          text = statusMessage,
          style = MaterialTheme.typography.bodySmall,
          color =
            when (otpStatus) {
              BulkOtpStatus.VERIFIED,
              BulkOtpStatus.OTP_SENT -> SuccessGreen
              BulkOtpStatus.REQUEST_FAILED,
              BulkOtpStatus.FAILED -> ErrorRed
              else -> SecondaryTextGray
            },
        )
      }

      if (!errorMessage.isNullOrBlank()) {
        Surface(
          color = ErrorRed.copy(alpha = 0.14f),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth().testTag("central_otp_error_banner"),
        ) {
          Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = PrimaryTextWhite,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      if (onSendOtpClick != null) {
        OutlinedButton(
          onClick = onSendOtpClick,
          enabled = sendButtonEnabled,
          shape = RoundedCornerShape(12.dp),
          border =
            BorderStroke(
              width = 1.dp,
              color =
                when {
                  otpStatus == BulkOtpStatus.REQUEST_FAILED -> ErrorRed
                  isOtpAlreadySent -> SuccessGreen.copy(alpha = 0.55f)
                  sendButtonEnabled -> AccentBlue
                  else -> DividerSubtle
                },
            ),
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag(sendButtonTestTag),
        ) {
          if (isSendingOtp || otpStatus == BulkOtpStatus.SENDING_OTP) {
            CircularProgressIndicator(
              color = AccentBlue,
              strokeWidth = 2.dp,
              modifier = Modifier.size(16.dp),
            )
          } else {
            Icon(
              imageVector =
                if (otpStatus == BulkOtpStatus.REQUEST_FAILED) Icons.Outlined.Refresh
                else Icons.AutoMirrored.Outlined.Send,
              contentDescription = null,
              tint =
                when {
                  otpStatus == BulkOtpStatus.REQUEST_FAILED -> ErrorRed
                  isOtpAlreadySent -> SuccessGreen
                  sendButtonEnabled -> AccentBlue
                  else -> SecondaryTextGray
                },
              modifier = Modifier.size(18.dp),
            )
          }
          Spacer(modifier = Modifier.size(8.dp))
          Text(
            text = sendButtonLabel,
            style = MaterialTheme.typography.titleSmall,
            color =
              when {
                otpStatus == BulkOtpStatus.REQUEST_FAILED -> ErrorRed
                isOtpAlreadySent -> SuccessGreen
                sendButtonEnabled -> AccentBlue
                else -> SecondaryTextGray
              },
          )
        }
      }

      OutlinedTextField(
        value = otpValue,
        onValueChange = onOtpChanged,
        enabled = isOtpInputEnabled && !isSendingOtp,
        label = { Text(stringResource(R.string.bulk_otp_field_label)) },
        placeholder = { Text(stringResource(R.string.otp_field_6digit_placeholder)) },
        supportingText =
          if (!isOtpInputEnabled) {
            {
              Text(
                text = stringResource(R.string.otp_input_locked_hint),
                color = SecondaryTextGray,
              )
            }
          } else {
            null
          },
        singleLine = true,
        isError = isError || !errorMessage.isNullOrBlank(),
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.Key,
            contentDescription = null,
            tint = if (isOtpInputEnabled) AccentBlue else SecondaryTextGray,
            modifier = Modifier.size(20.dp),
          )
        },
        keyboardOptions =
          KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentBlue,
            unfocusedBorderColor = DividerSubtle,
            disabledBorderColor = DividerSubtle.copy(alpha = 0.5f),
            errorBorderColor = ErrorRed,
            focusedTextColor = PrimaryTextWhite,
            unfocusedTextColor = PrimaryTextWhite,
            disabledTextColor = SecondaryTextGray,
            focusedContainerColor = SecondarySurfaceDark,
            unfocusedContainerColor = SecondarySurfaceDark,
            disabledContainerColor = SecondarySurfaceDark.copy(alpha = 0.5f),
            cursorColor = AccentBlue,
          ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag(inputTestTag),
      )

      val verifyEnabled = !isBusy && !isSendingOtp && otpValue.trim().isNotEmpty()
      Button(
        onClick = onVerifyClick,
        enabled = verifyEnabled,
        colors =
          ButtonDefaults.buttonColors(
            containerColor = AccentBlue,
            disabledContainerColor = SecondarySurfaceDark,
          ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag(verifyButtonTestTag),
      ) {
        if (isBusy && otpStatus == BulkOtpStatus.VERIFYING) {
          CircularProgressIndicator(
            color = PrimaryTextWhite,
            strokeWidth = 2.dp,
            modifier = Modifier.size(18.dp),
          )
        } else {
          Icon(
            imageVector = Icons.Outlined.VerifiedUser,
            contentDescription = null,
            tint = if (verifyEnabled) PrimaryTextWhite else SecondaryTextGray,
            modifier = Modifier.size(18.dp),
          )
        }
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          text = stringResource(R.string.central_otp_verify_continue),
          style = MaterialTheme.typography.titleSmall,
          color = if (verifyEnabled) PrimaryTextWhite else SecondaryTextGray,
        )
      }

      if (onResendClick != null || onOpenLiveView != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (onResendClick != null) {
            OutlinedButton(
              onClick = onResendClick,
              enabled = resendEnabled,
              shape = RoundedCornerShape(12.dp),
              border =
                BorderStroke(
                  1.dp,
                  if (resendEnabled) DividerSubtle else DividerSubtle.copy(alpha = 0.45f),
                ),
              modifier = Modifier.weight(1f).height(48.dp).testTag("central_otp_resend_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                tint = if (resendEnabled) PrimaryTextWhite else SecondaryTextGray,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.size(4.dp))
              Text(
                text = resendLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (resendEnabled) PrimaryTextWhite else SecondaryTextGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          if (onOpenLiveView != null) {
            OutlinedButton(
              onClick = onOpenLiveView,
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, AccentBlue),
              modifier = Modifier.weight(1f).height(48.dp).testTag("central_otp_live_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.OpenInBrowser,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.size(4.dp))
              Text(
                text = stringResource(R.string.central_otp_live_view),
                style = MaterialTheme.typography.labelMedium,
                color = AccentBlue,
                maxLines = 1,
              )
            }
          }
        }
      }

      if (!resendInstructions.isNullOrBlank()) {
        Surface(
          color = SecondarySurfaceDark.copy(alpha = 0.7f),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth().testTag("central_otp_resend_instructions"),
        ) {
          Text(
            text = resendInstructions,
            style = MaterialTheme.typography.bodySmall,
            color = SecondaryTextGray,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      if (onOpenSignupPage != null || onRetryNavigation != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (onOpenSignupPage != null) {
            OutlinedButton(
              onClick = onOpenSignupPage,
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.8f)),
              modifier = Modifier.weight(1f).height(48.dp).testTag("central_otp_open_signup_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.OpenInBrowser,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.size(4.dp))
              Text(
                text = stringResource(R.string.action_open_signup_page),
                style = MaterialTheme.typography.labelSmall,
                color = AccentBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          if (onRetryNavigation != null) {
            OutlinedButton(
              onClick = onRetryNavigation,
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, DividerSubtle),
              modifier = Modifier.weight(1f).height(48.dp).testTag("central_otp_retry_nav_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                tint = PrimaryTextWhite,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.size(4.dp))
              Text(
                text = stringResource(R.string.action_retry_navigation),
                style = MaterialTheme.typography.labelSmall,
                color = PrimaryTextWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }

      if (onVerifyCompletion != null) {
        OutlinedButton(
          onClick = onVerifyCompletion,
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, SuccessGreen),
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("central_otp_complete_button"),
        ) {
          Text(
            text = stringResource(R.string.bulk_otp_check_complete_button),
            style = MaterialTheme.typography.titleSmall,
            color = SuccessGreen,
          )
        }
      }
    }
  }
}

/**
 * Auto Account Create Main Screen featuring two prominent AMOLED Dark mode cards:
 * 1. Single Create
 * 2. Bulk Create
 */
@Composable
fun AutoAccountCreateHubScreen(
  totalClientsCount: Int,
  bulkStats: BulkDashboardStats,
  onBack: () -> Unit,
  onSelectSingleCreate: () -> Unit,
  onSelectBulkCreate: () -> Unit,
  onOpenClientManager: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  Column(
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("auto_create_hub_screen"),
  ) {
    Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth()) {
      Column {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .windowInsetsPadding(WindowInsets.statusBars)
              .height(56.dp)
              .padding(horizontal = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("auto_create_hub_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
              tint = PrimaryTextWhite,
              modifier = Modifier.size(24.dp),
            )
          }
          Icon(
            imageVector = Icons.Filled.Bolt,
            contentDescription = null,
            tint = AccentBlue,
            modifier = Modifier.size(22.dp),
          )
          Text(
            text = stringResource(R.string.auto_create_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PrimaryTextWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp).testTag("auto_create_hub_title"),
          )
        }
        HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
      }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Text(
          text = stringResource(R.string.auto_create_hub_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = SecondaryTextGray,
        )

        // Large Mode Card 1: Single Create
        AutoCreateModeCard(
          icon = Icons.Outlined.PersonAdd,
          accent = AccentBlue,
          title = stringResource(R.string.auto_create_single_card_title),
          subtitle = stringResource(R.string.auto_create_single_card_subtitle),
          badgeText = stringResource(R.string.auto_create_single_badge),
          testTag = "auto_create_mode_single_card",
          onClick = onSelectSingleCreate,
        )

        // Large Mode Card 2: Bulk Create
        AutoCreateModeCard(
          icon = Icons.Outlined.Groups,
          accent = SuccessGreen,
          title = stringResource(R.string.auto_create_bulk_card_title),
          subtitle = stringResource(R.string.auto_create_bulk_card_subtitle),
          badgeText =
            if (bulkStats.total > 0) {
              stringResource(R.string.auto_create_bulk_badge_active, bulkStats.completed, bulkStats.total)
            } else {
              stringResource(R.string.auto_create_bulk_badge)
            },
          testTag = "auto_create_mode_bulk_card",
          onClick = onSelectBulkCreate,
        )

        // Summary + Quick link to Client Account Manager
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenClientManager)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("auto_create_hub_open_clients"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = stringResource(R.string.auto_create_hub_clients_summary, totalClientsCount),
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
              )
              Text(
                text = stringResource(R.string.auto_create_hub_clients_note),
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryTextGray,
              )
            }
            Icon(
              imageVector = Icons.Outlined.ChevronRight,
              contentDescription = null,
              tint = SecondaryTextGray,
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AutoCreateModeCard(
  icon: ImageVector,
  accent: Color,
  title: String,
  subtitle: String,
  badgeText: String,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(22.dp),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(22.dp))
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          color = accent.copy(alpha = 0.16f),
          shape = CircleShape,
          modifier = Modifier.size(52.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = accent,
              modifier = Modifier.size(26.dp),
            )
          }
        }
        SummaryBadge(text = badgeText, color = accent)
      }

      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = PrimaryTextWhite,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = stringResource(R.string.auto_create_mode_open),
          style = MaterialTheme.typography.labelLarge,
          color = accent,
        )
        Icon(
          imageVector = Icons.Outlined.ChevronRight,
          contentDescription = null,
          tint = accent,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

/**
 * Bulk Create Mode Screen with inline Progress Dashboard, inline Central OTP Input Card
 * (auto-switching email to whichever queued client currently needs OTP), and direct actions
 * for Excel/CSV Import, Creation Queue, and Export.
 */
@Composable
fun BulkCreateScreen(
  stats: BulkDashboardStats,
  bulkAutoState: BulkAutomationState,
  onBack: () -> Unit,
  onOpenImport: () -> Unit,
  onOpenQueue: () -> Unit,
  onOpenDashboard: () -> Unit,
  onOpenExportAll: () -> Unit,
  onSendOtp: () -> Unit = {},
  onOtpChanged: (String) -> Unit,
  onVerifyOtp: (String) -> Unit,
  onResendOtp: () -> Unit,
  onOpenLiveVerification: () -> Unit,
  onCheckCompletion: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val animatedProgress by
    animateFloatAsState(
      targetValue = stats.overallProgress,
      animationSpec = tween(durationMillis = 320),
      label = "bulkCreateProgress",
    )

  Column(
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("bulk_create_screen"),
  ) {
    BulkTopBar(
      title = stringResource(R.string.bulk_create_title),
      onBack = onBack,
      backTag = "bulk_create_back_button",
      titleTag = "bulk_create_title",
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
        // Inline Progress Dashboard
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth().testTag("bulk_create_dashboard_card"),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = stringResource(R.string.bulk_dash_overall_progress),
                style = MaterialTheme.typography.titleMedium,
                color = PrimaryTextWhite,
              )
              Text(
                text = stringResource(R.string.bulk_dash_completed_pct, stats.completedPercent),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = AccentBlue,
              )
            }
            LinearProgressIndicator(
              progress = { animatedProgress },
              color = if (stats.completedPercent == 100 && stats.total > 0) SuccessGreen else AccentBlue,
              trackColor = SecondarySurfaceDark,
              modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(6.dp)),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CompactStatPill(stringResource(R.string.bulk_dash_total), stats.total, PrimaryTextWhite, Modifier.weight(1f))
              CompactStatPill(stringResource(R.string.bulk_dash_completed), stats.completed, SuccessGreen, Modifier.weight(1f))
              CompactStatPill(stringResource(R.string.bulk_dash_waiting_otp), stats.waitingOtp, HubAmber, Modifier.weight(1f))
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CompactStatPill(stringResource(R.string.bulk_dash_processing), stats.processing, AccentBlue, Modifier.weight(1f))
              CompactStatPill(stringResource(R.string.bulk_dash_pending), stats.pending + stats.paused, SecondaryTextGray, Modifier.weight(1f))
              CompactStatPill(stringResource(R.string.bulk_dash_failed), stats.failed, ErrorRed, Modifier.weight(1f))
            }
          }
        }

        // Inline Central OTP Input Card (shown whenever a bulk client is active & awaiting OTP)
        val activeId = bulkAutoState.activeQueueItemId
        AnimatedVisibility(
          visible = activeId != null && bulkAutoState.activeEmail.isNotBlank(),
          enter = expandVertically(tween(220)) + fadeIn(tween(180)),
          exit = shrinkVertically(tween(160)) + fadeOut(tween(140)),
        ) {
          CentralOtpVerificationCard(
            title = stringResource(R.string.bulk_otp_title),
            clientEmail = bulkAutoState.activeEmail,
            clientBadge = stringResource(R.string.bulk_queue_client_num, bulkAutoState.activeClientNumber),
            otpValue = bulkAutoState.otpInput,
            otpStatus = bulkAutoState.activeOtpStatus,
            isBusy = bulkAutoState.isBusy,
            isSendingOtp = bulkAutoState.activeSendingOtp,
            canSendOtp = bulkAutoState.activeEmail.isNotBlank(),
            isOtpInputEnabled = bulkAutoState.isOtpInputActive,
            resendCooldownSeconds = bulkAutoState.activeResendCooldownSeconds,
            isError = !bulkAutoState.otpErrorMessage.isNullOrBlank(),
            errorMessage = bulkAutoState.otpErrorMessage,
            statusMessage = bulkAutoState.resendStatusMessage ?: bulkAutoState.statusMessage,
            onSendOtpClick = onSendOtp,
            onOtpChanged = onOtpChanged,
            onVerifyClick = { if (activeId != null) onVerifyOtp(activeId) },
            onResendClick = onResendOtp,
            onOpenLiveView = onOpenLiveVerification,
            onVerifyCompletion = onCheckCompletion,
            sendButtonTestTag = "bulk_create_send_otp_button",
            inputTestTag = "bulk_create_otp_input",
            verifyButtonTestTag = "bulk_create_otp_verify_button",
          )
        }

        // Primary Workflow Buttons
        Button(
          onClick = onOpenImport,
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(54.dp).testTag("bulk_create_import_button"),
        ) {
          Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(stringResource(R.string.bulk_import_title), style = MaterialTheme.typography.titleSmall, color = PrimaryTextWhite)
        }

        OutlinedButton(
          onClick = onOpenQueue,
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, AccentBlue),
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("bulk_create_queue_button"),
        ) {
          Icon(Icons.AutoMirrored.Outlined.ListAlt, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(
            text = "${stringResource(R.string.bulk_queue_title)} (${stats.total})",
            style = MaterialTheme.typography.titleSmall,
            color = AccentBlue,
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = onOpenDashboard,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.weight(1f).height(48.dp).testTag("bulk_create_full_dashboard_button"),
          ) {
            Icon(Icons.Outlined.Analytics, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.bulk_quick_dashboard), color = PrimaryTextWhite, style = MaterialTheme.typography.labelLarge)
          }
          OutlinedButton(
            onClick = onOpenExportAll,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SuccessGreen),
            modifier = Modifier.weight(1f).height(48.dp).testTag("bulk_create_export_button"),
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
private fun CompactStatPill(
  label: String,
  count: Int,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = SecondarySurfaceDark,
    shape = RoundedCornerShape(10.dp),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = count.toString(),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = accent,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = SecondaryTextGray,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
