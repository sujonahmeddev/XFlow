package com.xflow.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.xflow.app.R

/** Values are deliberately not rememberSaveable: credentials are not persisted with instance state. */
@Composable
fun FacebookSignupAssistDialog(onDismiss: () -> Unit, onFill: (String, String, String, String, String, Boolean) -> Unit, onAuto: (String, String, String, String, String) -> Unit) {
  var first by remember { mutableStateOf("") }
  var last by remember { mutableStateOf("") }
  var email by remember { mutableStateOf("") }
  var password by remember { mutableStateOf("") }
  var otp by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.facebook_assist_title)) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.facebook_assist_explanation))
        OutlinedTextField(first, { first = it }, label = { Text(stringResource(R.string.facebook_assist_first)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(last, { last = it }, label = { Text(stringResource(R.string.facebook_assist_last)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(email, { email = it }, label = { Text(stringResource(R.string.facebook_assist_email)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.facebook_assist_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(otp, { otp = it }, label = { Text(stringResource(R.string.facebook_assist_otp)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
      }
    },
    confirmButton = { Button(onClick = { onAuto(first, last, email, password, otp); onDismiss() }) { Text(stringResource(R.string.facebook_assist_auto)) } },
    dismissButton = {
      androidx.compose.foundation.layout.Row {
        TextButton(onClick = { onFill(first, last, email, password, otp, true); onDismiss() }) { Text(stringResource(R.string.facebook_assist_continue)) }
        TextButton(onClick = { onFill(first, last, email, password, otp, false); onDismiss() }) { Text(stringResource(R.string.facebook_assist_fill)) }
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
      }
    },
  )
}
