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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.AccountCreationError
import com.fbflow.app.data.AccountCreationStage
import com.fbflow.app.data.AccountCreationUiState
import com.fbflow.app.data.AutomationInputValidator
import com.fbflow.app.data.BulkOtpStatus
import com.fbflow.app.data.DefaultPasswordStatus
import com.fbflow.app.data.SingleOtpUiStatus
import com.fbflow.app.data.XSignupPageState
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

@Composable
fun AutoAccountCreateScreen(
  state: AccountCreationUiState,
  defaultPasswordStatus: DefaultPasswordStatus,
  onBack: () -> Unit,
  onEditDefaultPassword: () -> Unit,
  onEmailChange: (String) -> Unit,
  onOtpChange: (String) -> Unit,
  onRegeneratePassword: () -> Unit = {},
  onDisplayNameChange: (String) -> Unit,
  onUsernameChange: (String) -> Unit,
  onRegenerateProfile: () -> Unit,
  onStartCreation: () -> Unit,
  onSendOtp: () -> Unit = onStartCreation,
  onVerifyOtp: () -> Unit,
  onResendOtp: () -> Unit = {},
  onApplyPasswordAndContinue: () -> Unit,
  onCheckOrResume: () -> Unit,
  onOpenLiveWebView: () -> Unit,
  onOpenSignupPage: () -> Unit = onOpenLiveWebView,
  onRetryNavigation: () -> Unit = onOpenLiveWebView,
  onAddToClientManager: () -> Unit,
  onResetFlow: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current
  var revealPassword by remember { mutableStateOf(false) }
  var showRegenPasswordConfirm by remember { mutableStateOf(false) }

  val animatedProgress by
    animateFloatAsState(
      targetValue = state.stage.progress,
      animationSpec = tween(durationMillis = 280),
      label = "autoCreateProgress",
    )

  val fieldColors =
    OutlinedTextFieldDefaults.colors(
      focusedBorderColor = AccentBlue,
      unfocusedBorderColor = DividerSubtle,
      errorBorderColor = ErrorRed,
      focusedTextColor = PrimaryTextWhite,
      unfocusedTextColor = PrimaryTextWhite,
      focusedContainerColor = SecondarySurfaceDark,
      unfocusedContainerColor = SecondarySurfaceDark,
      cursorColor = AccentBlue,
      focusedLabelColor = AccentBlue,
      unfocusedLabelColor = SecondaryTextGray,
    )

  Column(
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("auto_create_screen"),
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
            modifier = Modifier.testTag("auto_create_back_button"),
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
            text = stringResource(R.string.single_create_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PrimaryTextWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp).testTag("auto_create_title"),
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
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Text(
          text = stringResource(R.string.single_create_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )

        // Creation Status & Step Progress Indicator
        CreationStatusCard(
          state = state,
          animatedProgress = animatedProgress,
        )

        // Error Banner with clean description
        AnimatedVisibility(
          visible = state.error != null,
          enter = expandVertically(tween(200)) + fadeIn(tween(180)),
          exit = shrinkVertically(tween(160)) + fadeOut(tween(140)),
        ) {
          state.error?.let { err ->
            ErrorBannerCard(error = err)
          }
        }

        // Success Banner (auto-added to Client Account Manager!)
        AnimatedVisibility(
          visible = state.stage == AccountCreationStage.COMPLETED,
          enter = expandVertically(tween(220)) + fadeIn(tween(180)),
          exit = shrinkVertically(tween(160)) + fadeOut(tween(140)),
        ) {
          SuccessBannerCard(
            clientName = state.createdClientName,
            onOpenClientManager = onAddToClientManager,
            onStartNew = onResetFlow,
          )
        }

        // 1. Client Email Input Card
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Phone,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.auto_create_email_section_title),
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
              )
            }

            OutlinedTextField(
              value = state.email,
              onValueChange = onEmailChange,
              label = { Text(stringResource(R.string.auto_create_email_label)) },
              placeholder = { Text(stringResource(R.string.auto_create_email_placeholder)) },
              supportingText = {
                val parsedPhone = AutomationInputValidator.parsePhoneNumber(state.email)
                val helperText =
                  when {
                    !parsedPhone.isValid -> stringResource(R.string.otp_send_helper_invalid_email)
                    parsedPhone.countryName.isNotBlank() ->
                      "${parsedPhone.flagEmoji} ${parsedPhone.countryName} (+${parsedPhone.callingCode}) → ${parsedPhone.e164}"
                    else -> "${parsedPhone.e164} • ${stringResource(R.string.auto_create_email_helper)}"
                  }
                Text(
                  text = helperText,
                  color = if (parsedPhone.isValid && parsedPhone.countryName.isNotBlank()) AccentBlue else SecondaryTextGray,
                )
              },
              isError = state.emailError,
              singleLine = true,
              keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("auto_create_email_input"),
            )

            val isEmailValid = AutomationInputValidator.isValidPhoneNumber(state.email)
            val alreadySentForEmail =
              AutomationInputValidator.normalizePhoneNumber(state.otpSentForEmail)
                .let { it.isNotBlank() && it == AutomationInputValidator.normalizePhoneNumber(state.email) } &&
                (state.otpStatus == BulkOtpStatus.OTP_SENT ||
                  state.otpStatus == BulkOtpStatus.PENDING ||
                  state.otpStatus == BulkOtpStatus.VERIFYING ||
                  state.otpStatus == BulkOtpStatus.VERIFIED)
            val sendOtpEnabled =
              isEmailValid && !state.isBusy && !state.otpSending && !alreadySentForEmail
            Button(
              onClick = onSendOtp,
              enabled = sendOtpEnabled,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor =
                    when {
                      state.otpStatus == BulkOtpStatus.REQUEST_FAILED -> ErrorRed
                      alreadySentForEmail -> SuccessGreen
                      else -> AccentBlue
                    },
                  disabledContainerColor = SecondarySurfaceDark,
                ),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("single_send_otp_button"),
            ) {
              if (state.otpSending) {
                CircularProgressIndicator(
                  color = PrimaryTextWhite,
                  strokeWidth = 2.dp,
                  modifier = Modifier.size(16.dp),
                )
              } else {
                Icon(
                  imageVector =
                    if (state.otpStatus == BulkOtpStatus.REQUEST_FAILED) Icons.Outlined.Refresh
                    else Icons.AutoMirrored.Outlined.Send,
                  contentDescription = null,
                  tint = if (sendOtpEnabled || alreadySentForEmail) PrimaryTextWhite else SecondaryTextGray,
                  modifier = Modifier.size(18.dp),
                )
              }
              Spacer(modifier = Modifier.size(8.dp))
              Text(
                text =
                  when {
                    state.otpSending -> stringResource(R.string.otp_sending_button)
                    state.otpStatus == BulkOtpStatus.REQUEST_FAILED ->
                      stringResource(R.string.otp_retry_send_button)
                    alreadySentForEmail -> stringResource(R.string.otp_sent_button)
                    else -> stringResource(R.string.otp_send_button)
                  },
                style = MaterialTheme.typography.titleSmall,
                color = if (sendOtpEnabled || alreadySentForEmail) PrimaryTextWhite else SecondaryTextGray,
              )
            }
          }
        }

        // 2. Random Password Generator & Preview Card (ends with -DD)
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth().testTag("auto_create_password_status_card"),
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
              ) {
                Icon(
                  imageVector = Icons.Outlined.Lock,
                  contentDescription = null,
                  tint = SuccessGreen,
                  modifier = Modifier.size(20.dp),
                )
                Text(
                  text = stringResource(R.string.single_pw_card_title),
                  style = MaterialTheme.typography.titleSmall,
                  color = PrimaryTextWhite,
                )
              }
              SummaryBadge(text = "-${state.passwordDaySuffix}", color = SuccessGreen)
            }

            Surface(
              color = SecondarySurfaceDark,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                val displayed =
                  if (state.generatedPassword.isBlank()) "—"
                  else if (revealPassword) state.generatedPassword
                  else "${"•".repeat(8)}-${state.passwordDaySuffix}"
                Text(
                  text = displayed,
                  style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                  color = AccentBlue,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f).testTag("single_generated_password_text"),
                )
                IconButton(
                  onClick = { revealPassword = !revealPassword },
                  modifier = Modifier.testTag("single_password_toggle_visibility"),
                ) {
                  Icon(
                    imageVector = if (revealPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "Toggle password visibility",
                    tint = SecondaryTextGray,
                    modifier = Modifier.size(20.dp),
                  )
                }
                IconButton(
                  onClick = {
                    if (state.generatedPassword.isNotBlank()) {
                      copyText(
                        context,
                        "Password",
                        state.generatedPassword,
                        context.getString(R.string.toast_password_copied),
                      )
                    }
                  },
                  modifier = Modifier.testTag("single_password_copy_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.client_details_copy_password),
                    tint = AccentBlue,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = stringResource(R.string.single_pw_card_hint, state.passwordDaySuffix),
                style = MaterialTheme.typography.labelSmall,
                color = SecondaryTextGray,
                modifier = Modifier.weight(1f),
              )
              TextButton(
                onClick = { showRegenPasswordConfirm = true },
                enabled = !state.isBusy,
                modifier = Modifier.testTag("single_password_regen_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Refresh,
                  contentDescription = null,
                  tint = AccentBlue,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                  text = stringResource(R.string.pw_gen_regenerate_one),
                  style = MaterialTheme.typography.labelMedium,
                  color = AccentBlue,
                )
              }
            }
          }
        }

        // 3. Editable Profile Auto-Fill Card
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = stringResource(R.string.auto_create_profile_card_title),
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
              )
              TextButton(
                onClick = onRegenerateProfile,
                enabled = !state.isBusy,
                modifier = Modifier.testTag("auto_create_regenerate_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Refresh,
                  contentDescription = null,
                  tint = AccentBlue,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                  text = stringResource(R.string.auto_create_profile_regenerate),
                  style = MaterialTheme.typography.labelMedium,
                  color = AccentBlue,
                )
              }
            }

            OutlinedTextField(
              value = state.profileDraft.displayName,
              onValueChange = onDisplayNameChange,
              label = { Text(stringResource(R.string.auto_create_field_display_name)) },
              singleLine = true,
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("auto_create_name_input"),
            )

            OutlinedTextField(
              value = state.profileDraft.username,
              onValueChange = onUsernameChange,
              label = { Text(stringResource(R.string.auto_create_field_username)) },
              singleLine = true,
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("auto_create_username_input"),
            )

            Text(
              text =
                stringResource(
                  R.string.auto_create_field_birth_date,
                  state.profileDraft.formattedBirthDate,
                ),
              style = MaterialTheme.typography.bodySmall,
              color = SecondaryTextGray,
              modifier = Modifier.testTag("auto_create_birthdate_text"),
            )
          }
        }

        // 4. Primary Start Button
        Button(
          onClick = onStartCreation,
          enabled = !state.isBusy,
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("auto_create_start_button"),
        ) {
          if (state.isBusy) {
            CircularProgressIndicator(
              color = PrimaryTextWhite,
              strokeWidth = 2.dp,
              modifier = Modifier.size(20.dp),
            )
          } else {
            Icon(
              imageVector = Icons.Filled.Bolt,
              contentDescription = null,
              tint = PrimaryTextWhite,
              modifier = Modifier.size(20.dp),
            )
          }
          Spacer(modifier = Modifier.size(8.dp))
          Text(
            text = stringResource(R.string.auto_create_start_button),
            style = MaterialTheme.typography.titleSmall,
            color = PrimaryTextWhite,
          )
        }

        // 5. Shared Central OTP Verification Card (NO separate tab)
        val singleStatusColor =
          when (state.singleOtpStatus) {
            SingleOtpUiStatus.OTP_VERIFIED -> SuccessGreen
            SingleOtpUiStatus.VERIFICATION_FAILED -> ErrorRed
            SingleOtpUiStatus.SIGNUP_PAGE_LOADING,
            SingleOtpUiStatus.VERIFYING_OTP -> AccentBlue
            SingleOtpUiStatus.WAITING_FOR_USER_ACTION,
            SingleOtpUiStatus.WAITING_FOR_OTP -> AccentBlue
            SingleOtpUiStatus.NOT_STARTED -> SecondaryTextGray
          }
        val pageStateColor =
          when (state.detectedPageState) {
            XSignupPageState.SIGNUP_COMPLETED -> SuccessGreen
            XSignupPageState.OTP_VERIFICATION_PAGE,
            XSignupPageState.CREATE_ACCOUNT_FORM,
            XSignupPageState.SIGNUP_ENTRY,
            XSignupPageState.EMAIL_VERIFICATION_PAGE -> AccentBlue
            XSignupPageState.LOGIN_PAGE,
            XSignupPageState.UNSUPPORTED_PAGE -> ErrorRed
            XSignupPageState.LOADING -> SecondaryTextGray
          }
        CentralOtpVerificationCard(
          title = stringResource(R.string.bulk_otp_title),
          clientEmail = state.email.trim(),
          otpValue = state.otpCode,
          otpStatus = state.otpStatus,
          statusLabelOverride = state.singleOtpStatus.label,
          statusColorOverride = singleStatusColor,
          detectedPageStateLabel = state.detectedPageState.label,
          detectedPageStateColor = pageStateColor,
          resendInstructions = stringResource(R.string.otp_resend_instructions),
          isBusy = state.isBusy,
          isSendingOtp = state.otpSending,
          canSendOtp = AutomationInputValidator.isValidPhoneNumber(state.email),
          isOtpInputEnabled = state.isOtpInputActive,
          resendCooldownSeconds = state.otpResendCooldownSeconds,
          isError = state.otpError || state.hasLoginRedirectError,
          errorMessage =
            when {
              state.navigationErrorMessage.isNotBlank() -> state.navigationErrorMessage
              state.error == AccountCreationError.OtpEmpty -> stringResource(R.string.auto_create_error_otp_empty)
              state.error == AccountCreationError.OtpInvalid -> stringResource(R.string.auto_create_error_otp_invalid)
              state.error == AccountCreationError.OtpSendFailed -> stringResource(R.string.auto_create_error_otp_send_failed)
              state.error == AccountCreationError.LoginPageDetected -> stringResource(R.string.auto_create_error_login_page)
              state.error == AccountCreationError.SignupPageUnavailable -> stringResource(R.string.auto_create_error_signup_unavailable)
              else -> null
            },
          statusMessage = state.otpStatusMessage.ifBlank { null },
          onSendOtpClick = onSendOtp,
          onOtpChanged = onOtpChange,
          onVerifyClick = onVerifyOtp,
          onResendClick = onResendOtp,
          onOpenLiveView = onOpenLiveWebView,
          onOpenSignupPage = onOpenSignupPage,
          onRetryNavigation = onRetryNavigation,
          sendButtonTestTag = "central_otp_send_button",
          inputTestTag = "auto_create_otp_input",
          verifyButtonTestTag = "auto_create_verify_otp_button",
        )

        // Secondary guided actions
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = onOpenLiveWebView,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier =
              Modifier.weight(1f).height(48.dp).testTag("auto_create_open_webview_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.OpenInBrowser,
              contentDescription = null,
              tint = PrimaryTextWhite,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
              text = stringResource(R.string.auto_create_open_webview_button),
              style = MaterialTheme.typography.labelMedium,
              color = PrimaryTextWhite,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          OutlinedButton(
            onClick = onCheckOrResume,
            enabled = !state.isBusy,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.weight(1f).height(48.dp).testTag("auto_create_resume_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Security,
              contentDescription = null,
              tint = AccentBlue,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
              text = stringResource(R.string.auto_create_resume_check_button),
              style = MaterialTheme.typography.labelMedium,
              color = AccentBlue,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        if (
          state.stage == AccountCreationStage.COMPLETING_ACCOUNT ||
            state.stage == AccountCreationStage.VERIFICATION_REQUIRED ||
            state.stage == AccountCreationStage.AWAITING_EMAIL_OTP
        ) {
          OutlinedButton(
            onClick = onApplyPasswordAndContinue,
            enabled = !state.isBusy,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.7f)),
            modifier =
              Modifier.fillMaxWidth().height(48.dp).testTag("auto_create_apply_password_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Lock,
              contentDescription = null,
              tint = SuccessGreen,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
              text = stringResource(R.string.single_apply_password_button),
              style = MaterialTheme.typography.labelMedium,
              color = SuccessGreen,
            )
          }
        }

        Spacer(modifier = Modifier.height(12.dp))
      }
    }
  }

  if (showRegenPasswordConfirm) {
    AlertDialog(
      onDismissRequest = { showRegenPasswordConfirm = false },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.pw_gen_confirm_title)) },
      text = {
        Text(
          stringResource(
            R.string.pw_gen_confirm_message,
            state.email.ifBlank { "this account" },
            state.passwordDaySuffix,
          ),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onRegeneratePassword()
            showRegenPasswordConfirm = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          modifier = Modifier.testTag("single_password_regen_confirm_button"),
        ) { Text(stringResource(R.string.pw_gen_confirm_button), color = PrimaryTextWhite) }
      },
      dismissButton = {
        TextButton(onClick = { showRegenPasswordConfirm = false }) {
          Text(stringResource(R.string.action_cancel), color = SecondaryTextGray)
        }
      },
    )
  }
}

@Composable
private fun CreationStatusCard(
  state: AccountCreationUiState,
  animatedProgress: Float,
) {
  val stageText =
    when (state.stage) {
      AccountCreationStage.IDLE -> stringResource(R.string.auto_create_stage_idle)
      AccountCreationStage.CHECKING_PREREQUISITES -> stringResource(R.string.auto_create_stage_checking)
      AccountCreationStage.OPENING_SIGNUP -> stringResource(R.string.auto_create_stage_opening)
      AccountCreationStage.AUTOFILLING_DETAILS -> stringResource(R.string.auto_create_stage_autofilling)
      AccountCreationStage.AWAITING_EMAIL_OTP -> stringResource(R.string.auto_create_stage_awaiting_otp)
      AccountCreationStage.VERIFYING_OTP -> stringResource(R.string.auto_create_stage_verifying_otp)
      AccountCreationStage.VERIFICATION_REQUIRED ->
        stringResource(R.string.auto_create_stage_verification_required)
      AccountCreationStage.COMPLETING_ACCOUNT -> stringResource(R.string.auto_create_stage_completing)
      AccountCreationStage.COMPLETED -> stringResource(R.string.auto_create_stage_completed)
      AccountCreationStage.ERROR ->
        state.error?.let { resolveErrorMessage(it) } ?: stringResource(R.string.auto_create_stage_idle)
    }

  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(1.dp, DividerSubtle),
    modifier = Modifier.fillMaxWidth().testTag("auto_create_status_card"),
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
        Text(
          text = stringResource(R.string.auto_create_status_card_title),
          style = MaterialTheme.typography.titleSmall,
          color = PrimaryTextWhite,
        )
        if (state.stage.stepIndex > 0) {
          Surface(color = SecondarySurfaceDark, shape = RoundedCornerShape(8.dp)) {
            Text(
              text = stringResource(R.string.auto_create_step_counter, state.stage.stepIndex, 7),
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = if (state.stage == AccountCreationStage.COMPLETED) SuccessGreen else AccentBlue,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
        }
      }

      LinearProgressIndicator(
        progress = { animatedProgress },
        color = if (state.stage == AccountCreationStage.COMPLETED) SuccessGreen else AccentBlue,
        trackColor = SecondarySurfaceDark,
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)).testTag("auto_create_progress"),
      )

      Text(
        text = state.statusMessage.ifBlank { stageText },
        style = MaterialTheme.typography.bodySmall,
        color = PrimaryTextWhite,
        modifier = Modifier.testTag("auto_create_status_text"),
      )

      if (state.currentWebViewUrl.isNotBlank() || state.hasLoginRedirectError) {
        Surface(
          color = SecondarySurfaceDark,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth().testTag("auto_create_debug_status_strip"),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = stringResource(R.string.live_view_state_label, state.detectedPageState.label),
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color =
                when (state.detectedPageState) {
                  XSignupPageState.LOGIN_PAGE,
                  XSignupPageState.UNSUPPORTED_PAGE -> ErrorRed
                  XSignupPageState.SIGNUP_COMPLETED -> SuccessGreen
                  XSignupPageState.LOADING -> SecondaryTextGray
                  else -> AccentBlue
                },
            )
            if (state.currentWebViewUrl.isNotBlank()) {
              Text(
                text = stringResource(R.string.live_view_url_label, state.currentWebViewUrl),
                style = MaterialTheme.typography.labelSmall,
                color = SecondaryTextGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }

      if (state.filledFieldsSummary.isNotEmpty()) {
        Text(
          text =
            stringResource(
              R.string.auto_create_filled_fields,
              state.filledFieldsSummary.joinToString(", "),
            ),
          style = MaterialTheme.typography.labelSmall,
          color = SuccessGreen,
        )
      }
    }
  }
}

@Composable
private fun ErrorBannerCard(error: AccountCreationError) {
  val message = resolveErrorMessage(error)
  Surface(
    color = ErrorRed.copy(alpha = 0.14f),
    shape = RoundedCornerShape(14.dp),
    border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.5f)),
    modifier = Modifier.fillMaxWidth().testTag("auto_create_error_banner"),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Icon(
        imageVector = Icons.Outlined.ErrorOutline,
        contentDescription = null,
        tint = ErrorRed,
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = PrimaryTextWhite,
      )
    }
  }
}

@Composable
private fun resolveErrorMessage(error: AccountCreationError): String =
  when (error) {
    AccountCreationError.DefaultPasswordMissing ->
      stringResource(R.string.auto_create_error_password_missing)
    AccountCreationError.PasswordGenerationFailed ->
      stringResource(R.string.auto_create_error_pw_gen_failed)
    AccountCreationError.EmailEmpty -> stringResource(R.string.auto_create_error_email_empty)
    AccountCreationError.EmailInvalid -> stringResource(R.string.auto_create_error_email_invalid)
    AccountCreationError.DuplicateEmail -> stringResource(R.string.auto_create_error_duplicate_email)
    AccountCreationError.OtpSendFailed -> stringResource(R.string.auto_create_error_otp_send_failed)
    AccountCreationError.OtpEmpty -> stringResource(R.string.auto_create_error_otp_empty)
    AccountCreationError.OtpInvalid -> stringResource(R.string.auto_create_error_otp_invalid)
    AccountCreationError.NetworkError -> stringResource(R.string.auto_create_error_network)
    AccountCreationError.FormElementNotFound ->
      stringResource(R.string.auto_create_error_form_not_found)
    AccountCreationError.VerificationPending ->
      stringResource(R.string.auto_create_error_verification_pending)
    AccountCreationError.LoginPageDetected ->
      stringResource(R.string.auto_create_error_login_page)
    AccountCreationError.SignupPageUnavailable ->
      stringResource(R.string.auto_create_error_signup_unavailable)
    is AccountCreationError.CreationFailed ->
      stringResource(R.string.auto_create_error_creation_failed, error.detail)
  }

@Composable
private fun SuccessBannerCard(
  clientName: String?,
  onOpenClientManager: () -> Unit,
  onStartNew: () -> Unit,
) {
  Surface(
    color = SuccessGreen.copy(alpha = 0.14f),
    shape = RoundedCornerShape(16.dp),
    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)),
    modifier = Modifier.fillMaxWidth().testTag("auto_create_success_banner"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Filled.CheckCircle,
          contentDescription = null,
          tint = SuccessGreen,
          modifier = Modifier.size(22.dp),
        )
        Text(
          text = stringResource(R.string.auto_create_success_title),
          style = MaterialTheme.typography.titleSmall,
          color = PrimaryTextWhite,
        )
      }
      Text(
        text =
          if (!clientName.isNullOrBlank()) {
            stringResource(R.string.single_create_auto_saved_message, clientName)
          } else {
            stringResource(R.string.auto_create_success_message)
          },
        style = MaterialTheme.typography.bodySmall,
        color = SecondaryTextGray,
      )
      Button(
        onClick = onOpenClientManager,
        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("auto_create_add_client_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.ManageAccounts,
          contentDescription = null,
          tint = PrimaryTextWhite,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          text = stringResource(R.string.single_create_open_client_manager),
          style = MaterialTheme.typography.titleSmall,
          color = PrimaryTextWhite,
        )
      }
      TextButton(
        onClick = onStartNew,
        modifier = Modifier.align(Alignment.CenterHorizontally).testTag("auto_create_restart_button"),
      ) {
        Text(
          text = stringResource(R.string.auto_create_restart_button),
          style = MaterialTheme.typography.labelMedium,
          color = PrimaryTextWhite,
        )
      }
    }
  }
}
