package com.fbflow.app.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.ClientAccount
import com.fbflow.app.data.ClientAccountStatus
import com.fbflow.app.data.ClientMetaUi
import com.fbflow.app.data.SetupCompletionStatus
import com.fbflow.app.totp.TotpGenerator
import com.fbflow.app.totp.TotpResult
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SuccessGreen
import com.fbflow.app.ui.theme.SurfaceDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val SetupAmber = Color(0xFFF59E0B)

@Composable
fun ClientDetailsScreen(
  client: ClientAccount,
  meta: ClientMetaUi?,
  decryptedPassword: String?,
  onBack: () -> Unit,
  onOpenAccount: () -> Unit,
  onOpenProfileSetup: () -> Unit,
  onOpenTwoFaSetup: () -> Unit,
  onEditClient: () -> Unit,
  onExportSingle: () -> Unit,
  onRegeneratePassword: () -> Unit,
  onRemoveClient: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current
  var showPassword by remember { mutableStateOf(false) }
  var showRegenConfirm by remember { mutableStateOf(false) }
  var showDeleteConfirm by remember { mutableStateOf(false) }

  val accountStatus = meta?.accountStatus ?: ClientAccountStatus.CREATED
  val profileDone = meta?.profileSetupStatus == SetupCompletionStatus.COMPLETE
  val twoFaDone = meta?.twoFactorSetupStatus == SetupCompletionStatus.COMPLETE
  val thumbnailBitmap = rememberThumbnailBitmap(context, meta?.profilePictureUri.orEmpty())

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("client_details_screen")) {
    BulkTopBar(
      title = stringResource(R.string.client_details_title),
      onBack = onBack,
      backTag = "client_details_back_button",
      titleTag = "client_details_title",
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
        // Profile Overview Card
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              ClientAvatarBox(initials = client.initials, bitmap = thumbnailBitmap, sizeDp = 56)
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(client.clientName, style = MaterialTheme.typography.titleMedium, color = PrimaryTextWhite)
                Text(client.displayHandle, style = MaterialTheme.typography.bodyMedium, color = AccentBlue)
                if (client.email.isNotBlank()) {
                  Text(client.email, style = MaterialTheme.typography.bodySmall, color = SecondaryTextGray)
                }
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              SummaryBadge(
                text = if (accountStatus == ClientAccountStatus.CREATED) stringResource(R.string.client_badge_created) else accountStatus.label,
                color = if (accountStatus == ClientAccountStatus.CREATED) SuccessGreen else SetupAmber,
              )
              SummaryBadge(
                text = stringResource(if (profileDone) R.string.client_badge_profile_done else R.string.client_badge_profile_pending),
                color = if (profileDone) SuccessGreen else SetupAmber,
              )
              SummaryBadge(
                text = stringResource(if (twoFaDone) R.string.client_badge_2fa_done else R.string.client_badge_2fa_pending),
                color = if (twoFaDone) SuccessGreen else SetupAmber,
              )
            }
            val formattedDate =
              remember(client.createdAtMillis, meta?.createdAtMillis) {
                val ts = meta?.createdAtMillis?.takeIf { it > 0L } ?: client.createdAtMillis
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(ts))
              }
            Text(
              text = stringResource(R.string.client_details_id_label, client.id.take(8)) +
                " • " + stringResource(R.string.client_details_created_date, formattedDate),
              style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
              color = SecondaryTextGray,
            )
            Text(
              text = stringResource(R.string.client_isolated_slot, client.processSlot) +
                (meta?.creationDateDay?.takeIf { it.isNotBlank() }?.let { " • Day $it" }.orEmpty()),
              style = MaterialTheme.typography.labelSmall,
              color = SecondaryTextGray,
            )
            if (!meta?.bio.isNullOrBlank()) {
              Text(meta!!.bio, style = MaterialTheme.typography.bodySmall, color = PrimaryTextWhite)
            }
            if (client.notes.isNotBlank()) {
              Text("Notes: ${client.notes}", style = MaterialTheme.typography.bodySmall, color = SecondaryTextGray)
            }
          }
        }

        // Encrypted Password Card
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.client_details_password_title), style = MaterialTheme.typography.titleSmall, color = PrimaryTextWhite)
            if (!decryptedPassword.isNullOrEmpty()) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = if (showPassword) decryptedPassword else "${"•".repeat(10)}${meta?.creationDateDay?.takeIf { it.isNotBlank() }?.let { "-$it" }.orEmpty()}",
                  style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                  color = AccentBlue,
                  modifier = Modifier.weight(1f).testTag("client_details_password_value"),
                )
                IconButton(onClick = { showPassword = !showPassword }) {
                  Icon(
                    imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "Toggle password",
                    tint = SecondaryTextGray,
                    modifier = Modifier.size(20.dp),
                  )
                }
                IconButton(onClick = { copyText(context, "Password", decryptedPassword, context.getString(R.string.toast_password_copied)) }) {
                  Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.client_details_copy_password), tint = AccentBlue, modifier = Modifier.size(20.dp))
                }
              }
            } else {
              Text(stringResource(R.string.client_details_password_none), style = MaterialTheme.typography.bodySmall, color = SecondaryTextGray)
            }
            OutlinedButton(
              onClick = { showRegenConfirm = true },
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, DividerSubtle),
              modifier = Modifier.height(48.dp),
            ) {
              Icon(Icons.Outlined.Refresh, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.size(6.dp))
              Text(stringResource(R.string.client_details_regen_password), color = AccentBlue, style = MaterialTheme.typography.labelMedium)
            }
          }
        }

        // Actions
        Button(
          onClick = onOpenAccount,
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().height(50.dp).testTag("client_details_open_button"),
        ) {
          Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(stringResource(R.string.client_action_open), color = PrimaryTextWhite)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = onOpenProfileSetup,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, AccentBlue),
            modifier = Modifier.weight(1f).height(48.dp).testTag("client_details_profile_setup_button"),
          ) {
            Text(stringResource(R.string.client_action_profile_setup), color = AccentBlue, style = MaterialTheme.typography.labelLarge)
          }
          OutlinedButton(
            onClick = onOpenTwoFaSetup,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SuccessGreen),
            modifier = Modifier.weight(1f).height(48.dp).testTag("client_details_2fa_setup_button"),
          ) {
            Text(stringResource(R.string.client_action_two_fa_setup), color = SuccessGreen, style = MaterialTheme.typography.labelLarge)
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = onEditClient,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Icon(Icons.Outlined.Edit, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.client_action_edit), color = PrimaryTextWhite, style = MaterialTheme.typography.labelLarge)
          }
          OutlinedButton(
            onClick = onExportSingle,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.weight(1f).height(48.dp).testTag("client_details_export_button"),
          ) {
            Icon(Icons.Outlined.Download, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(R.string.bulk_quick_export), color = AccentBlue, style = MaterialTheme.typography.labelLarge)
          }
        }

        TextButton(
          onClick = { showDeleteConfirm = true },
          modifier = Modifier.align(Alignment.CenterHorizontally).height(48.dp),
        ) {
          Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.size(4.dp))
          Text(stringResource(R.string.client_action_remove), color = ErrorRed)
        }
      }
    }
  }

  if (showRegenConfirm) {
    AlertDialog(
      onDismissRequest = { showRegenConfirm = false },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.pw_gen_confirm_title)) },
      text = { Text("Replace the stored encrypted password for ${client.clientName} with a new random password ending in today's day?") },
      confirmButton = {
        Button(
          onClick = {
            onRegeneratePassword()
            showRegenConfirm = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        ) { Text(stringResource(R.string.pw_gen_confirm_button), color = PrimaryTextWhite) }
      },
      dismissButton = {
        TextButton(onClick = { showRegenConfirm = false }) { Text(stringResource(R.string.action_cancel), color = SecondaryTextGray) }
      },
    )
  }

  if (showDeleteConfirm) {
    AlertDialog(
      onDismissRequest = { showDeleteConfirm = false },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.client_remove_title)) },
      text = { Text(stringResource(R.string.client_remove_message, client.clientName, client.username)) },
      confirmButton = {
        Button(
          onClick = {
            onRemoveClient()
            showDeleteConfirm = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
        ) { Text(stringResource(R.string.client_remove_confirm), color = PrimaryTextWhite) }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.action_cancel), color = SecondaryTextGray) }
      },
    )
  }
}

@Composable
fun ClientProfileSetupScreen(
  client: ClientAccount,
  meta: ClientMetaUi?,
  onBack: () -> Unit,
  onSaveProfile: (displayName: String, username: String, bio: String, photoUri: String, markComplete: Boolean) -> Unit,
  onOpenXProfileSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current

  var displayName by rememberSaveable(client.id) { mutableStateOf(client.clientName) }
  var username by rememberSaveable(client.id) { mutableStateOf(client.username) }
  var bio by rememberSaveable(client.id) { mutableStateOf(meta?.bio.orEmpty()) }
  var photoUri by rememberSaveable(client.id) { mutableStateOf(meta?.profilePictureUri.orEmpty()) }
  var markComplete by rememberSaveable(client.id) {
    mutableStateOf(meta?.profileSetupStatus == SetupCompletionStatus.COMPLETE)
  }

  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        photoUri = uri.toString()
      }
    }

  val bitmap = rememberThumbnailBitmap(context, photoUri)

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("client_profile_setup_screen")) {
    BulkTopBar(
      title = stringResource(R.string.client_profile_setup_title),
      onBack = onBack,
      backTag = "profile_setup_back_button",
      titleTag = "profile_setup_title",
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
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            ClientAvatarBox(initials = client.initials, bitmap = bitmap, sizeDp = 76)
            OutlinedButton(
              onClick = {
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
              },
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, AccentBlue),
              modifier = Modifier.height(48.dp).testTag("profile_setup_pick_photo_button"),
            ) {
              Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.size(6.dp))
              Text(stringResource(R.string.client_profile_pick_photo), color = AccentBlue)
            }
          }
        }

        val fieldColors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentBlue,
            unfocusedBorderColor = DividerSubtle,
            focusedTextColor = PrimaryTextWhite,
            unfocusedTextColor = PrimaryTextWhite,
            focusedContainerColor = SecondarySurfaceDark,
            unfocusedContainerColor = SecondarySurfaceDark,
            cursorColor = AccentBlue,
          )

        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
              value = displayName,
              onValueChange = { displayName = it },
              label = { Text(stringResource(R.string.auto_create_field_display_name)) },
              singleLine = true,
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("profile_setup_name_input"),
            )
            OutlinedTextField(
              value = username,
              onValueChange = { username = it },
              label = { Text(stringResource(R.string.client_field_username)) },
              singleLine = true,
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("profile_setup_username_input"),
            )
            OutlinedTextField(
              value = bio,
              onValueChange = { bio = it },
              label = { Text(stringResource(R.string.client_profile_bio_label)) },
              placeholder = { Text(stringResource(R.string.client_profile_bio_placeholder)) },
              minLines = 3,
              maxLines = 5,
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("profile_setup_bio_input"),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(stringResource(R.string.client_profile_mark_complete), style = MaterialTheme.typography.bodyMedium, color = PrimaryTextWhite)
              Switch(
                checked = markComplete,
                onCheckedChange = { markComplete = it },
                colors = SwitchDefaults.colors(checkedThumbColor = PrimaryTextWhite, checkedTrackColor = SuccessGreen),
                modifier = Modifier.testTag("profile_setup_complete_switch"),
              )
            }
          }
        }

        OutlinedButton(
          onClick = onOpenXProfileSettings,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("profile_setup_open_x_button"),
        ) {
          Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(stringResource(R.string.client_profile_open_x), color = AccentBlue)
        }

        Button(
          onClick = {
            onSaveProfile(displayName, username, bio, photoUri, markComplete)
            Toast.makeText(context, context.getString(R.string.client_profile_saved_toast), Toast.LENGTH_SHORT).show()
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("profile_setup_save_button"),
        ) {
          Text(stringResource(R.string.action_save), color = PrimaryTextWhite, style = MaterialTheme.typography.titleSmall)
        }
      }
    }
  }
}

@Composable
fun ClientTwoFactorSetupScreen(
  client: ClientAccount,
  initialSecret: String,
  isTwoFaComplete: Boolean,
  onBack: () -> Unit,
  onSaveTotp: (secret: String, markComplete: Boolean) -> Unit,
  onClearTotp: () -> Unit,
  onOpenXTwoFaSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current

  var secretInput by remember(client.id, initialSecret) { mutableStateOf(initialSecret) }
  var showSecret by remember { mutableStateOf(false) }
  var tickMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

  LaunchedEffect(Unit) {
    while (true) {
      tickMillis = System.currentTimeMillis()
      delay(1000L)
    }
  }

  val totpResult = remember(secretInput, tickMillis) { TotpGenerator.evaluate(secretInput, tickMillis) }

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("client_2fa_setup_screen")) {
    BulkTopBar(
      title = stringResource(R.string.client_two_fa_title),
      onBack = onBack,
      backTag = "client_2fa_back_button",
      titleTag = "client_2fa_title",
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
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, if (isTwoFaComplete) SuccessGreen.copy(alpha = 0.6f) else DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Outlined.Security, contentDescription = null, tint = if (isTwoFaComplete) SuccessGreen else AccentBlue, modifier = Modifier.size(20.dp))
              Text(client.clientName, style = MaterialTheme.typography.titleSmall, color = PrimaryTextWhite)
            }
            Text(
              text = stringResource(R.string.client_two_fa_isolated_note, client.clientName, client.username),
              style = MaterialTheme.typography.bodySmall,
              color = SecondaryTextGray,
            )
          }
        }

        // Live TOTP Preview Card
        if (totpResult is TotpResult.Valid) {
          Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = totpResult.code.chunked(3).joinToString(" "),
                  style = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Monospace),
                  fontWeight = FontWeight.Bold,
                  color = SuccessGreen,
                  modifier = Modifier.testTag("client_2fa_live_code"),
                )
                IconButton(onClick = { copyText(context, "2FA Code", totpResult.code, "2FA code copied!") }) {
                  Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy code", tint = AccentBlue)
                }
              }
              LinearProgressIndicator(
                progress = { totpResult.progress },
                color = SuccessGreen,
                trackColor = SecondarySurfaceDark,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
              )
              Text(
                text = "Refreshes in ${totpResult.secondsRemaining}s",
                style = MaterialTheme.typography.labelSmall,
                color = SecondaryTextGray,
              )
            }
          }
        }

        OutlinedTextField(
          value = secretInput,
          onValueChange = { secretInput = it },
          label = { Text(stringResource(R.string.totp_token_label)) },
          placeholder = { Text(stringResource(R.string.totp_token_placeholder)) },
          singleLine = true,
          visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { showSecret = !showSecret }) {
              Icon(
                imageVector = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = "Toggle secret visibility",
                tint = SecondaryTextGray,
              )
            }
          },
          isError = totpResult is TotpResult.Invalid,
          supportingText = {
            if (totpResult is TotpResult.Invalid) {
              Text(totpResult.reason, color = ErrorRed)
            }
          },
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = AccentBlue,
              unfocusedBorderColor = DividerSubtle,
              focusedTextColor = PrimaryTextWhite,
              unfocusedTextColor = PrimaryTextWhite,
              focusedContainerColor = SecondarySurfaceDark,
              unfocusedContainerColor = SecondarySurfaceDark,
              cursorColor = AccentBlue,
            ),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().testTag("client_2fa_secret_input"),
        )

        OutlinedButton(
          onClick = onOpenXTwoFaSettings,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("client_2fa_open_x_button"),
        ) {
          Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(stringResource(R.string.client_two_fa_open_x), color = AccentBlue)
        }

        Button(
          onClick = {
            onSaveTotp(secretInput.trim(), totpResult is TotpResult.Valid)
            Toast.makeText(context, context.getString(R.string.client_two_fa_saved_toast), Toast.LENGTH_SHORT).show()
          },
          enabled = totpResult is TotpResult.Valid,
          colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("client_2fa_save_button"),
        ) {
          Text(stringResource(R.string.client_two_fa_save_complete), color = PrimaryTextWhite, style = MaterialTheme.typography.titleSmall)
        }

        if (initialSecret.isNotBlank()) {
          TextButton(
            onClick = {
              secretInput = ""
              onClearTotp()
            },
            modifier = Modifier.align(Alignment.CenterHorizontally).height(48.dp),
          ) {
            Text(stringResource(R.string.client_two_fa_clear), color = ErrorRed)
          }
        }
      }
    }
  }
}

@Composable
private fun ClientAvatarBox(
  initials: String,
  bitmap: Bitmap?,
  sizeDp: Int,
) {
  Surface(
    color = AccentBlue,
    shape = CircleShape,
    modifier = Modifier.size(sizeDp.dp),
  ) {
    if (bitmap != null) {
      Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().clip(CircleShape),
      )
    } else {
      Box(contentAlignment = Alignment.Center) {
        Text(
          text = initials,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = PrimaryTextWhite,
        )
      }
    }
  }
}

@Composable
private fun rememberThumbnailBitmap(context: Context, uriString: String): Bitmap? {
  var bitmap by remember(uriString) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(uriString) {
    bitmap =
      if (uriString.isBlank()) {
        null
      } else {
        withContext(Dispatchers.IO) {
          try {
            val uri = Uri.parse(uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val sample = (maxOf(bounds.outWidth, bounds.outHeight) / 256).coerceAtLeast(1)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
          } catch (_: Exception) {
            null
          }
        }
      }
  }
  return bitmap
}

internal fun copyText(context: Context, label: String, text: String, toastMessage: String) {
  try {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
  } catch (_: Exception) {
    Toast.makeText(context, "Unable to copy to clipboard.", Toast.LENGTH_SHORT).show()
  }
}
