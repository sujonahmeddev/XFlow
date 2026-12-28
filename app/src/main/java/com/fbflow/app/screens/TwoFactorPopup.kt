package com.fbflow.app.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Remove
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fbflow.app.R
import com.fbflow.app.totp.TotpResult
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
import kotlin.math.roundToInt

sealed interface PopupScanFeedback {
  data object None : PopupScanFeedback

  data object PageSuccess : PopupScanFeedback

  data object ImageSuccess : PopupScanFeedback

  data object PageNotFound : PopupScanFeedback

  data class Error(val message: String) : PopupScanFeedback
}

data class TwoFactorPopupState(
  val isVisible: Boolean = false,
  val isMinimized: Boolean = false,
  val tokenInput: String = "",
  val totpResult: TotpResult = TotpResult.Empty,
  val secondsRemaining: Int = 30,
  val progress: Float = 1f,
  val isScanningPage: Boolean = false,
  val scanFeedback: PopupScanFeedback = PopupScanFeedback.None,
  val hasCopiedInSession: Boolean = false,
  val offsetX: Float = 0f,
  val offsetY: Float = 0f,
  val widthDp: Float = 336f,
  val heightDp: Float = 470f,
  val isPositionInitialized: Boolean = false,
)

@Composable
fun TwoFactorAuthenticatorOverlay(
  state: TwoFactorPopupState,
  onMinimize: () -> Unit,
  onRestore: () -> Unit,
  onClose: () -> Unit,
  onTokenChange: (String) -> Unit,
  onClearToken: () -> Unit,
  onScanPage: () -> Unit,
  onImportQrImage: (Uri) -> Unit,
  onPasteFromClipboard: () -> Unit,
  onCopyCode: () -> Unit,
  onPositionInitialized: (Float, Float, Float, Float) -> Unit,
  onDragDelta: (dx: Float, dy: Float, maxX: Float, maxY: Float) -> Unit,
  onResizeDelta: (dwDp: Float, dhDp: Float, minW: Float, maxW: Float, minH: Float, maxH: Float, containerW: Float, containerH: Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val imagePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        onImportQrImage(uri)
      }
    }

  AnimatedVisibility(
    visible = state.isVisible,
    enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.95f, animationSpec = tween(180)),
    exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.95f, animationSpec = tween(150)),
    modifier = modifier.fillMaxSize(),
  ) {
    BoxWithConstraints(
      modifier =
        Modifier.fillMaxSize()
          .windowInsetsPadding(WindowInsets.safeDrawing)
          .padding(8.dp)
          .testTag("totp_popup_overlay"),
    ) {
      val density = LocalDensity.current
      val containerWidthPx = with(density) { maxWidth.toPx() }
      val containerHeightPx = with(density) { maxHeight.toPx() }
      val containerWidthDp = maxWidth.value
      val containerHeightDp = maxHeight.value

      val minW = minOf(260f, (containerWidthDp - 8f).coerceAtLeast(220f))
      val maxW = (containerWidthDp - 8f).coerceAtLeast(minW)
      val minH = minOf(300f, (containerHeightDp - 12f).coerceAtLeast(240f))
      val maxH = (containerHeightDp - 12f).coerceAtLeast(minH)

      val clampedW = state.widthDp.coerceIn(minW, maxW)
      val clampedH = state.heightDp.coerceIn(minH, maxH)
      val popupWidthPx = with(density) { clampedW.dp.toPx() }
      val popupHeightPx = with(density) { clampedH.dp.toPx() }

      LaunchedEffect(containerWidthPx, containerHeightPx, state.isPositionInitialized) {
        if (!state.isPositionInitialized && containerWidthPx > 0f && containerHeightPx > 0f) {
          val defaultW = minOf(336f, maxW)
          val defaultH = minOf(470f, maxH)
          val defaultWidthPx = with(density) { defaultW.dp.toPx() }
          val defaultHeightPx = with(density) { defaultH.dp.toPx() }
          val startX = ((containerWidthPx - defaultWidthPx) / 2f).coerceAtLeast(0f)
          val startY = ((containerHeightPx - defaultHeightPx) / 3f).coerceAtLeast(0f)
          onPositionInitialized(startX, startY, defaultW, defaultH)
        }
      }

      if (state.isMinimized) {
        val pillWidthDp = minOf(272f, maxW)
        val pillHeightDp = 58f
        val pillWidthPx = with(density) { pillWidthDp.dp.toPx() }
        val pillHeightPx = with(density) { pillHeightDp.dp.toPx() }
        val maxPillX = (containerWidthPx - pillWidthPx).coerceAtLeast(0f)
        val maxPillY = (containerHeightPx - pillHeightPx).coerceAtLeast(0f)

        MinimizedAuthenticatorPill(
          state = state,
          widthDp = pillWidthDp,
          onRestore = onRestore,
          onClose = onClose,
          modifier =
            Modifier.offset {
                IntOffset(
                  state.offsetX.coerceIn(0f, maxPillX).roundToInt(),
                  state.offsetY.coerceIn(0f, maxPillY).roundToInt(),
                )
              }
              .pointerInput(maxPillX, maxPillY) {
                detectDragGestures { change, dragAmount ->
                  change.consume()
                  onDragDelta(dragAmount.x, dragAmount.y, maxPillX, maxPillY)
                }
              },
        )
      } else {
        val maxPopupX = (containerWidthPx - popupWidthPx).coerceAtLeast(0f)
        val maxPopupY = (containerHeightPx - popupHeightPx).coerceAtLeast(0f)

        ExpandedAuthenticatorPopup(
          state = state,
          widthDp = clampedW,
          heightDp = clampedH,
          onMinimize = onMinimize,
          onClose = onClose,
          onTokenChange = onTokenChange,
          onClearToken = onClearToken,
          onScanPage = onScanPage,
          onPickQrImage = {
            imagePicker.launch(
              PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
          },
          onPasteFromClipboard = onPasteFromClipboard,
          onCopyCode = onCopyCode,
          onHeaderDrag = { dx, dy -> onDragDelta(dx, dy, maxPopupX, maxPopupY) },
          onResizeDrag = { dxPx, dyPx ->
            val dwDp = with(density) { dxPx.toDp().value }
            val dhDp = with(density) { dyPx.toDp().value }
            onResizeDelta(dwDp, dhDp, minW, maxW, minH, maxH, containerWidthPx, containerHeightPx)
          },
          modifier =
            Modifier.offset {
              IntOffset(
                state.offsetX.coerceIn(0f, maxPopupX).roundToInt(),
                state.offsetY.coerceIn(0f, maxPopupY).roundToInt(),
              )
            },
        )
      }
    }
  }
}

@Composable
private fun MinimizedAuthenticatorPill(
  state: TwoFactorPopupState,
  widthDp: Float,
  onRestore: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val validResult = state.totpResult as? TotpResult.Valid
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.55f)),
    shadowElevation = 12.dp,
    modifier = modifier.width(widthDp.dp).testTag("totp_minimized_pill"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.VerifiedUser,
        contentDescription = null,
        tint = AccentBlue,
        modifier = Modifier.size(18.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.totp_popup_title),
          style = MaterialTheme.typography.labelSmall,
          color = SecondaryTextGray,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text =
            if (validResult != null) {
              "${validResult.code} • ${stringResource(R.string.totp_seconds_remaining, state.secondsRemaining)}"
            } else {
              stringResource(R.string.totp_code_placeholder)
            },
          style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
          color = PrimaryTextWhite,
          maxLines = 1,
        )
      }
      IconButton(
        onClick = onRestore,
        modifier = Modifier.testTag("totp_restore_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.OpenInFull,
          contentDescription = stringResource(R.string.cd_totp_restore),
          tint = PrimaryTextWhite,
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(
        onClick = onClose,
        modifier = Modifier.testTag("totp_minimized_close_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = stringResource(R.string.cd_totp_close),
          tint = SecondaryTextGray,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun ExpandedAuthenticatorPopup(
  state: TwoFactorPopupState,
  widthDp: Float,
  heightDp: Float,
  onMinimize: () -> Unit,
  onClose: () -> Unit,
  onTokenChange: (String) -> Unit,
  onClearToken: () -> Unit,
  onScanPage: () -> Unit,
  onPickQrImage: () -> Unit,
  onPasteFromClipboard: () -> Unit,
  onCopyCode: () -> Unit,
  onHeaderDrag: (dx: Float, dy: Float) -> Unit,
  onResizeDrag: (dxPx: Float, dyPx: Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  val focusRequester = remember { FocusRequester() }
  val focusManager = LocalFocusManager.current
  val validResult = state.totpResult as? TotpResult.Valid
  val invalidResult = state.totpResult as? TotpResult.Invalid

  val animatedProgress by
    animateFloatAsState(
      targetValue = if (validResult != null) state.progress else 0f,
      animationSpec = tween(durationMillis = 250),
      label = "totpCountdownProgress",
    )

  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(20.dp),
    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f)),
    shadowElevation = 16.dp,
    modifier = modifier.width(widthDp.dp).height(heightDp.dp).testTag("totp_popup_card"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      Column(modifier = Modifier.fillMaxSize()) {
        // 1. Header: "2FA Authenticator", 2. Minimize button, 3. Close button
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(HeaderBackground)
              .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                  change.consume()
                  onHeaderDrag(dragAmount.x, dragAmount.y)
                }
              }
              .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
              .testTag("totp_popup_header"),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Outlined.DragIndicator,
            contentDescription = null,
            tint = SecondaryTextGray,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Icon(
            imageVector = Icons.Outlined.VerifiedUser,
            contentDescription = null,
            tint = AccentBlue,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.totp_popup_title),
            style = MaterialTheme.typography.titleSmall,
            color = PrimaryTextWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).testTag("totp_popup_title"),
          )
          IconButton(
            onClick = onMinimize,
            modifier = Modifier.testTag("totp_minimize_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Remove,
              contentDescription = stringResource(R.string.cd_totp_minimize),
              tint = PrimaryTextWhite,
              modifier = Modifier.size(20.dp),
            )
          }
          IconButton(
            onClick = onClose,
            modifier = Modifier.testTag("totp_close_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_totp_close),
              tint = PrimaryTextWhite,
              modifier = Modifier.size(20.dp),
            )
          }
        }

        HorizontalDivider(thickness = 1.dp, color = DividerSubtle)

        Column(
          modifier =
            Modifier.weight(1f)
              .fillMaxWidth()
              .verticalScroll(rememberScrollState())
              .padding(horizontal = 14.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          // 4. Token Input field
          OutlinedTextField(
            value = state.tokenInput,
            onValueChange = onTokenChange,
            singleLine = true,
            label = { Text(stringResource(R.string.totp_token_label)) },
            placeholder = { Text(stringResource(R.string.totp_token_placeholder)) },
            isError = invalidResult != null,
            trailingIcon = {
              if (state.tokenInput.isNotEmpty()) {
                IconButton(
                  onClick = onClearToken,
                  modifier = Modifier.testTag("totp_clear_token_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Clear,
                    contentDescription = stringResource(R.string.totp_clear_token),
                    tint = SecondaryTextGray,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            },
            keyboardOptions =
              KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
                autoCorrectEnabled = false,
              ),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentBlue,
                unfocusedBorderColor = SecondarySurfaceDark,
                focusedTextColor = PrimaryTextWhite,
                unfocusedTextColor = PrimaryTextWhite,
                focusedLabelColor = AccentBlue,
                unfocusedLabelColor = SecondaryTextGray,
                cursorColor = AccentBlue,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .focusRequester(focusRequester)
                .testTag("totp_token_input"),
          )

          if (invalidResult != null) {
            Text(
              text = invalidResult.reason,
              color = ErrorRed,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.fillMaxWidth().testTag("totp_error_text"),
            )
          }

          // 5. Edit Token functionality & 6. Scan Page button
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              onClick = { focusRequester.requestFocus() },
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
              border = BorderStroke(1.dp, DividerSubtle),
              modifier = Modifier.weight(0.9f).testTag("totp_edit_token_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                tint = PrimaryTextWhite,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = stringResource(R.string.totp_edit_token),
                color = PrimaryTextWhite,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
              )
            }

            OutlinedButton(
              onClick = onScanPage,
              enabled = !state.isScanningPage,
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
              border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.6f)),
              modifier = Modifier.weight(1.2f).testTag("totp_scan_page_button"),
            ) {
              if (state.isScanningPage) {
                CircularProgressIndicator(
                  color = AccentBlue,
                  strokeWidth = 2.dp,
                  modifier = Modifier.size(16.dp),
                )
              } else {
                Icon(
                  imageVector = Icons.Outlined.DocumentScanner,
                  contentDescription = null,
                  tint = AccentBlue,
                  modifier = Modifier.size(16.dp),
                )
              }
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (state.isScanningPage) stringResource(R.string.totp_scanning_page)
                  else stringResource(R.string.totp_scan_page),
                color = AccentBlue,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
              )
            }
          }

          // Scan feedback and fallbacks (QR image import + manual paste)
          when (val feedback = state.scanFeedback) {
            PopupScanFeedback.PageSuccess -> {
              Text(
                text = stringResource(R.string.totp_scan_success),
                style = MaterialTheme.typography.bodySmall,
                color = SuccessGreen,
                modifier = Modifier.testTag("totp_scan_feedback"),
              )
            }
            PopupScanFeedback.ImageSuccess -> {
              Text(
                text = stringResource(R.string.totp_scan_image_success),
                style = MaterialTheme.typography.bodySmall,
                color = SuccessGreen,
                modifier = Modifier.testTag("totp_scan_feedback"),
              )
            }
            PopupScanFeedback.PageNotFound -> {
              Surface(
                color = SecondarySurfaceDark,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("totp_scan_fallback_box"),
              ) {
                Column(
                  modifier = Modifier.padding(10.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Text(
                    text = stringResource(R.string.totp_scan_not_found),
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryTextGray,
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    TextButton(
                      onClick = onPickQrImage,
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                      modifier = Modifier.weight(1f).testTag("totp_scan_image_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(16.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = stringResource(R.string.totp_scan_qr_image),
                        style = MaterialTheme.typography.labelMedium,
                        color = AccentBlue,
                        maxLines = 1,
                      )
                    }
                    TextButton(
                      onClick = onPasteFromClipboard,
                      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                      modifier = Modifier.weight(1f).testTag("totp_paste_token_button"),
                    ) {
                      Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        tint = PrimaryTextWhite,
                        modifier = Modifier.size(16.dp),
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = stringResource(R.string.totp_paste_token),
                        style = MaterialTheme.typography.labelMedium,
                        color = PrimaryTextWhite,
                        maxLines = 1,
                      )
                    }
                  }
                }
              }
            }
            is PopupScanFeedback.Error -> {
              Text(
                text = feedback.message,
                style = MaterialTheme.typography.bodySmall,
                color = ErrorRed,
                modifier = Modifier.testTag("totp_scan_feedback"),
              )
            }
            PopupScanFeedback.None -> Unit
          }

          // 7. Large six-digit generated code & 8. Countdown timer with visual progress indicator
          Surface(
            color = AmoledBlack,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = validResult?.code ?: stringResource(R.string.totp_code_placeholder),
                style =
                  MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    letterSpacing = 6.sp,
                  ),
                color = if (validResult != null) PrimaryTextWhite else SecondaryTextGray,
                modifier = Modifier.testTag("totp_generated_code"),
              )

              if (validResult != null) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  LinearProgressIndicator(
                    progress = { animatedProgress },
                    color = if (state.secondsRemaining <= 5) ErrorRed else AccentBlue,
                    trackColor = SecondarySurfaceDark,
                    modifier =
                      Modifier.weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .testTag("totp_countdown_progress"),
                  )
                  Text(
                    text = stringResource(R.string.totp_seconds_remaining, state.secondsRemaining),
                    style =
                      MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                      ),
                    color = if (state.secondsRemaining <= 5) ErrorRed else AccentBlue,
                    modifier = Modifier.testTag("totp_countdown_timer"),
                  )
                }
              } else {
                Text(
                  text = stringResource(R.string.totp_enter_token_hint),
                  style = MaterialTheme.typography.bodySmall,
                  color = SecondaryTextGray,
                )
              }
            }
          }

          // 9. Copy Code button
          Button(
            onClick = onCopyCode,
            enabled = validResult != null,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = AccentBlue,
                disabledContainerColor = SecondarySurfaceDark,
              ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("totp_copy_code_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.ContentCopy,
              contentDescription = null,
              tint = PrimaryTextWhite,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(R.string.totp_copy_code),
              color = PrimaryTextWhite,
              style = MaterialTheme.typography.titleSmall,
            )
          }

          Spacer(modifier = Modifier.height(14.dp))
        }
      }

      // 10. Resize handle (bottom-right)
      Box(
        modifier =
          Modifier.align(Alignment.BottomEnd)
            .minimumInteractiveComponentSize()
            .size(32.dp)
            .pointerInput(Unit) {
              detectDragGestures { change, dragAmount ->
                change.consume()
                onResizeDrag(dragAmount.x, dragAmount.y)
              }
            }
            .testTag("totp_resize_handle"),
        contentAlignment = Alignment.BottomEnd,
      ) {
        Icon(
          imageVector = Icons.Outlined.DragIndicator,
          contentDescription = stringResource(R.string.cd_totp_resize),
          tint = SecondaryTextGray,
          modifier = Modifier.padding(6.dp).size(16.dp),
        )
      }
    }
  }
}
