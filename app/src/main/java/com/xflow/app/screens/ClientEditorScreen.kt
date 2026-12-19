package com.xflow.app.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.xflow.app.R
import com.xflow.app.data.ClientAccount
import com.xflow.app.data.ClientEmailValidator
import com.xflow.app.data.UsernameNormalizer
import com.xflow.app.data.UsernameValidationResult
import com.xflow.app.ui.theme.AccentBlue
import com.xflow.app.ui.theme.AmoledBlack
import com.xflow.app.ui.theme.DividerSubtle
import com.xflow.app.ui.theme.ErrorRed
import com.xflow.app.ui.theme.HeaderBackground
import com.xflow.app.ui.theme.PrimaryTextWhite
import com.xflow.app.ui.theme.SecondarySurfaceDark
import com.xflow.app.ui.theme.SecondaryTextGray
import com.xflow.app.ui.theme.SurfaceDark

@Composable
fun ClientEditorScreen(
  existingClient: ClientAccount?,
  prefillClientName: String = "",
  prefillUsername: String = "",
  prefillEmail: String = "",
  onBack: () -> Unit,
  onSaveClient: (clientName: String, username: String, email: String, notes: String, password: String, cookie: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val isEditMode = existingClient != null
  val stateKey = existingClient?.id ?: "new_${prefillClientName}_${prefillUsername}_${prefillEmail}"
  var clientName by rememberSaveable(stateKey) {
    mutableStateOf(existingClient?.clientName ?: prefillClientName)
  }
  var username by rememberSaveable(stateKey) {
    mutableStateOf(existingClient?.username ?: prefillUsername)
  }
  var email by rememberSaveable(stateKey) {
    mutableStateOf(existingClient?.email ?: prefillEmail)
  }
  var notes by rememberSaveable(stateKey) {
    mutableStateOf(existingClient?.notes.orEmpty())
  }

  var password by remember(stateKey) { mutableStateOf("") }
  var cookie by remember(stateKey) { mutableStateOf("") }

  var nameError by rememberSaveable { mutableStateOf<String?>(null) }
  var usernameError by rememberSaveable { mutableStateOf<String?>(null) }
  var emailError by rememberSaveable { mutableStateOf<String?>(null) }

  val emptyNameMsg = stringResource(R.string.client_error_name_empty)
  val emptyUsernameMsg = stringResource(R.string.dialog_username_error_empty)
  val invalidUsernameMsg = stringResource(R.string.dialog_username_error_invalid)
  val invalidEmailMsg = stringResource(R.string.client_error_email_invalid)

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
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("client_editor_screen"),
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
            modifier = Modifier.testTag("client_editor_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
              tint = PrimaryTextWhite,
              modifier = Modifier.size(24.dp),
            )
          }
          Text(
            text =
              stringResource(
                if (isEditMode) R.string.client_editor_edit_title
                else R.string.client_editor_add_title,
              ),
            style = MaterialTheme.typography.headlineSmall,
            color = PrimaryTextWhite,
            modifier = Modifier.padding(start = 4.dp).testTag("client_editor_title"),
          )
        }
        HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
      }
    }

    Box(
      modifier = Modifier.fillMaxSize(),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            OutlinedTextField(
              value = clientName,
              onValueChange = {
                clientName = it
                nameError = null
              },
              label = { Text(stringResource(R.string.client_field_name)) },
              placeholder = { Text(stringResource(R.string.client_field_name_placeholder)) },
              isError = nameError != null,
              supportingText = nameError?.let { msg -> { Text(msg, color = ErrorRed) } },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("client_name_input"),
            )

            OutlinedTextField(
              value = username,
              onValueChange = {
                username = it
                usernameError = null
              },
              label = { Text(stringResource(R.string.client_field_username)) },
              placeholder = { Text(stringResource(R.string.client_field_username_placeholder)) },
              isError = usernameError != null,
              supportingText = usernameError?.let { msg -> { Text(msg, color = ErrorRed) } },
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("client_username_input"),
            )

            OutlinedTextField(
              value = email,
              onValueChange = {
                email = it
                emailError = null
              },
              label = { Text(stringResource(R.string.client_field_email)) },
              placeholder = { Text(stringResource(R.string.client_field_email_placeholder)) },
              isError = emailError != null,
              supportingText = emailError?.let { msg -> { Text(msg, color = ErrorRed) } },
              singleLine = true,
              keyboardOptions =
                KeyboardOptions(
                  keyboardType = KeyboardType.Email,
                  imeAction = ImeAction.Next,
                ),
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("client_email_input"),
            )

            OutlinedTextField(
              value = password,
              onValueChange = { password = it },
              label = { Text(stringResource(R.string.client_export_password)) },
              supportingText = { Text(stringResource(R.string.client_export_secret_hint)) },
              singleLine = true,
              visualTransformation = PasswordVisualTransformation(),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("client_export_password_input"),
            )
            OutlinedTextField(
              value = cookie,
              onValueChange = { cookie = it },
              label = { Text(stringResource(R.string.client_export_cookie)) },
              supportingText = { Text(stringResource(R.string.client_export_cookie_hint)) },
              minLines = 1,
              maxLines = 3,
              visualTransformation = PasswordVisualTransformation(),
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("client_export_cookie_input"),
            )

            OutlinedTextField(
              value = notes,
              onValueChange = { notes = it },
              label = { Text(stringResource(R.string.client_field_notes)) },
              placeholder = { Text(stringResource(R.string.client_field_notes_placeholder)) },
              minLines = 2,
              maxLines = 4,
              colors = fieldColors,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("client_notes_input"),
            )
          }
        }

        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
          ) {
            Icon(
              imageVector = Icons.Outlined.Security,
              contentDescription = null,
              tint = AccentBlue,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = stringResource(R.string.client_isolation_note),
              style = MaterialTheme.typography.bodySmall,
              color = SecondaryTextGray,
            )
          }
        }

        Button(
          onClick = {
            var hasError = false
            if (clientName.trim().isEmpty()) {
              nameError = emptyNameMsg
              hasError = true
            }
            when (UsernameNormalizer.validate(username)) {
              UsernameValidationResult.Empty -> {
                usernameError = emptyUsernameMsg
                hasError = true
              }
              UsernameValidationResult.Invalid -> {
                usernameError = invalidUsernameMsg
                hasError = true
              }
              is UsernameValidationResult.Valid -> Unit
            }
            if (!ClientEmailValidator.isValidOptionalEmail(email)) {
              emailError = invalidEmailMsg
              hasError = true
            }
            if (!hasError) {
              onSaveClient(clientName, username, email, notes, password, cookie)
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("client_save_button"),
        ) {
          Text(
            text =
              stringResource(
                if (isEditMode) R.string.client_save_changes_button
                else R.string.client_save_button,
              ),
            style = MaterialTheme.typography.titleSmall,
            color = PrimaryTextWhite,
          )
        }

        Spacer(modifier = Modifier.height(8.dp))
      }
    }
  }
}
