package com.fbflow.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.DefaultPasswordStore
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SurfaceDark

@Composable
fun DefaultPasswordDialog(
  isAlreadyConfigured: Boolean,
  initialPassword: String,
  saveError: String?,
  onDismiss: () -> Unit,
  onSave: (String) -> Unit,
  onClear: () -> Unit,
) {
  var passwordInput by remember(initialPassword) { mutableStateOf(initialPassword) }
  var isPasswordVisible by remember { mutableStateOf(false) }
  var localError by remember { mutableStateOf<String?>(null) }

  val emptyError = stringResource(R.string.dialog_default_password_error_empty)
  val shortError = stringResource(R.string.dialog_default_password_error_short)
  val activeError = localError ?: saveError

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = SurfaceDark,
    titleContentColor = PrimaryTextWhite,
    textContentColor = SecondaryTextGray,
    icon = {
      Icon(
        imageVector = Icons.Outlined.Lock,
        contentDescription = null,
        tint = AccentBlue,
        modifier = Modifier.size(26.dp),
      )
    },
    title = {
      Text(
        text =
          stringResource(
            if (isAlreadyConfigured) R.string.dialog_default_password_title_edit
            else R.string.dialog_default_password_title_add,
          ),
        style = MaterialTheme.typography.titleMedium,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = stringResource(R.string.dialog_default_password_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )

        OutlinedTextField(
          value = passwordInput,
          onValueChange = {
            passwordInput = it
            localError = null
          },
          label = { Text(stringResource(R.string.dialog_default_password_label)) },
          placeholder = { Text(stringResource(R.string.dialog_default_password_placeholder)) },
          singleLine = true,
          isError = activeError != null,
          supportingText = activeError?.let { message -> { Text(message, color = ErrorRed) } },
          visualTransformation =
            if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          trailingIcon = {
            IconButton(
              onClick = { isPasswordVisible = !isPasswordVisible },
              modifier = Modifier.testTag("default_password_visibility_toggle"),
            ) {
              Icon(
                imageVector =
                  if (isPasswordVisible) Icons.Outlined.VisibilityOff
                  else Icons.Outlined.Visibility,
                contentDescription =
                  stringResource(
                    if (isPasswordVisible) R.string.dialog_default_password_hide_cd
                    else R.string.dialog_default_password_show_cd,
                  ),
                tint = SecondaryTextGray,
              )
            }
          },
          colors =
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
            ),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().testTag("default_password_input"),
        )

        if (isAlreadyConfigured) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
            TextButton(
              onClick = onClear,
              modifier = Modifier.testTag("default_password_clear_button"),
            ) {
              Text(
                text = stringResource(R.string.dialog_default_password_clear),
                color = ErrorRed,
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          when {
            passwordInput.isEmpty() -> localError = emptyError
            passwordInput.length < DefaultPasswordStore.MIN_PASSWORD_LENGTH -> localError = shortError
            else -> onSave(passwordInput)
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.testTag("default_password_save_button"),
      ) {
        Text(
          text = stringResource(R.string.dialog_default_password_save),
          color = PrimaryTextWhite,
        )
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("default_password_cancel_button"),
      ) {
        Text(
          text = stringResource(R.string.action_cancel),
          color = SecondaryTextGray,
        )
      }
    },
    modifier = Modifier.testTag("default_password_dialog"),
  )
}
