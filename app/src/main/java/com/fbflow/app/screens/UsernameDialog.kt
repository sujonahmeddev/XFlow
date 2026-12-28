package com.fbflow.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.UsernameNormalizer
import com.fbflow.app.data.UsernameValidationResult
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SurfaceDark

@Composable
fun UsernameConfigDialog(
  initialUsername: String,
  validationError: UsernameValidationResult?,
  onDismiss: () -> Unit,
  onSave: (String) -> Unit,
) {
  var textValue by
    remember(initialUsername) {
      mutableStateOf(UsernameNormalizer.toDisplayHandle(initialUsername))
    }

  val errorMessage =
    when (validationError) {
      UsernameValidationResult.Empty -> stringResource(R.string.dialog_username_error_empty)
      UsernameValidationResult.Invalid -> stringResource(R.string.dialog_username_error_invalid)
      else -> null
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = SurfaceDark,
    shape = RoundedCornerShape(20.dp),
    title = {
      Text(
        text = stringResource(R.string.dialog_username_title),
        style = MaterialTheme.typography.titleMedium,
        color = PrimaryTextWhite,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = stringResource(R.string.dialog_username_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = SecondaryTextGray,
        )
        OutlinedTextField(
          value = textValue,
          onValueChange = { textValue = it },
          singleLine = true,
          label = { Text(stringResource(R.string.dialog_username_label)) },
          placeholder = { Text(stringResource(R.string.dialog_username_placeholder)) },
          isError = errorMessage != null,
          supportingText =
            errorMessage?.let { msg ->
              { Text(text = msg, color = ErrorRed, style = MaterialTheme.typography.bodySmall) }
            },
          keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
          keyboardActions = KeyboardActions(onDone = { onSave(textValue) }),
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
          modifier = Modifier.fillMaxWidth().testTag("username_input_field"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSave(textValue) },
        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.testTag("username_save_button"),
      ) {
        Text(text = stringResource(R.string.action_save), color = PrimaryTextWhite)
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("username_cancel_button"),
      ) {
        Text(text = stringResource(R.string.action_cancel), color = SecondaryTextGray)
      }
    },
  )
}
