package com.xflow.app.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xflow.app.R
import com.xflow.app.ui.theme.AccentBlue
import com.xflow.app.ui.theme.AmoledBlack
import com.xflow.app.ui.theme.DividerSubtle
import com.xflow.app.ui.theme.ErrorRed
import com.xflow.app.ui.theme.PrimaryTextWhite
import com.xflow.app.ui.theme.SecondarySurfaceDark
import com.xflow.app.ui.theme.SecondaryTextGray
import com.xflow.app.ui.theme.SuccessGreen
import com.xflow.app.ui.theme.SurfaceDark

@Composable
fun CookieManagementScreen(
  activeSessionLabel: String,
  uid: String,
  fullCookie: String,
  isConnected: Boolean,
  onRefreshCookies: () -> Unit,
  onCopyUid: () -> Unit,
  onCopyFullCookie: () -> Unit,
  onImportCookies: (String) -> Unit,
  onClearCookies: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var revealCookie by remember { mutableStateOf(false) }
  var importInput by remember { mutableStateOf("") }
  var showClearConfirm by remember { mutableStateOf(false) }

  val parsedPairs =
    remember(fullCookie) {
      fullCookie
        .split(';')
        .mapNotNull { part ->
          val idx = part.indexOf('=')
          if (idx <= 0) return@mapNotNull null
          val key = part.substring(0, idx).trim()
          val value = part.substring(idx + 1).trim()
          if (key.isEmpty()) null else key to value
        }
    }

  Box(
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("cookie_management_screen"),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .widthIn(max = 600.dp)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 16.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // Header row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.weight(1f),
        ) {
          Surface(
            color = AccentBlue.copy(alpha = 0.16f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.size(40.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Outlined.Cookie,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(22.dp),
              )
            }
          }
          Column {
            Text(
              text = stringResource(R.string.cookie_screen_title),
              style = MaterialTheme.typography.titleMedium,
              color = PrimaryTextWhite,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = activeSessionLabel,
              style = MaterialTheme.typography.labelSmall,
              color = SecondaryTextGray,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        IconButton(
          onClick = onRefreshCookies,
          modifier = Modifier.testTag("cookie_refresh_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Refresh,
            contentDescription = stringResource(R.string.action_refresh),
            tint = AccentBlue,
            modifier = Modifier.size(22.dp),
          )
        }
      }

      // Session Status & UID Card
      Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (isConnected) SuccessGreen.copy(alpha = 0.5f) else DividerSubtle),
        modifier = Modifier.fillMaxWidth().testTag("cookie_status_card"),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = stringResource(R.string.cookie_session_status_label),
              style = MaterialTheme.typography.labelMedium,
              color = SecondaryTextGray,
            )
            SummaryBadge(
              text =
                if (isConnected) stringResource(R.string.cookie_status_connected)
                else stringResource(R.string.cookie_status_disconnected),
              color = if (isConnected) SuccessGreen else SecondaryTextGray,
            )
          }

          Surface(
            color = SecondarySurfaceDark,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(R.string.cookie_uid_label),
                  style = MaterialTheme.typography.labelSmall,
                  color = SecondaryTextGray,
                )
                Text(
                  text = uid.ifBlank { stringResource(R.string.cookie_uid_not_found) },
                  style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                  color = if (uid.isNotBlank()) PrimaryTextWhite else SecondaryTextGray,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.testTag("cookie_uid_value"),
                )
              }
              IconButton(
                onClick = onCopyUid,
                enabled = uid.isNotBlank(),
                modifier = Modifier.testTag("cookie_copy_uid_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.ContentCopy,
                  contentDescription = stringResource(R.string.cookie_copy_uid_cd),
                  tint = if (uid.isNotBlank()) AccentBlue else SecondaryTextGray.copy(alpha = 0.5f),
                  modifier = Modifier.size(19.dp),
                )
              }
            }
          }

          Text(
            text = stringResource(R.string.cookie_count_label, parsedPairs.size),
            style = MaterialTheme.typography.labelSmall,
            color = SecondaryTextGray,
          )
        }
      }

      // Full Cookie Viewer & Copy Card
      Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerSubtle),
        modifier = Modifier.fillMaxWidth().testTag("cookie_full_card"),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = stringResource(R.string.cookie_full_title),
              style = MaterialTheme.typography.titleSmall,
              color = PrimaryTextWhite,
            )
            IconButton(
              onClick = { revealCookie = !revealCookie },
              modifier = Modifier.testTag("cookie_toggle_reveal_button"),
            ) {
              Icon(
                imageVector = if (revealCookie) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = stringResource(R.string.cookie_toggle_visibility_cd),
                tint = SecondaryTextGray,
                modifier = Modifier.size(20.dp),
              )
            }
          }

          Surface(
            color = SecondarySurfaceDark,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text =
                when {
                  fullCookie.isBlank() -> stringResource(R.string.cookie_empty_message)
                  revealCookie -> fullCookie
                  else -> parsedPairs.joinToString("; ") { (k, _) -> "$k=••••••" }
                },
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = if (fullCookie.isBlank()) SecondaryTextGray else PrimaryTextWhite,
              maxLines = 6,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(12.dp).testTag("cookie_full_value"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = onCopyFullCookie,
              enabled = fullCookie.isNotBlank(),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = AccentBlue,
                  disabledContainerColor = SecondarySurfaceDark,
                ),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f).height(48.dp).testTag("cookie_copy_full_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = if (fullCookie.isNotBlank()) PrimaryTextWhite else SecondaryTextGray,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.size(6.dp))
              Text(
                text = stringResource(R.string.cookie_copy_full_action),
                style = MaterialTheme.typography.labelLarge,
                color = if (fullCookie.isNotBlank()) PrimaryTextWhite else SecondaryTextGray,
              )
            }

            OutlinedButton(
              onClick = { showClearConfirm = true },
              enabled = fullCookie.isNotBlank(),
              border = BorderStroke(1.dp, if (fullCookie.isNotBlank()) ErrorRed.copy(alpha = 0.65f) else DividerSubtle),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.height(48.dp).testTag("cookie_clear_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.cookie_clear_action),
                tint = if (fullCookie.isNotBlank()) ErrorRed else SecondaryTextGray,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }

      // Import / Apply Cookie Card
      Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerSubtle),
        modifier = Modifier.fillMaxWidth().testTag("cookie_import_card"),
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
              imageVector = Icons.Outlined.Upload,
              contentDescription = null,
              tint = AccentBlue,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = stringResource(R.string.cookie_import_title),
              style = MaterialTheme.typography.titleSmall,
              color = PrimaryTextWhite,
            )
          }

          OutlinedTextField(
            value = importInput,
            onValueChange = { importInput = it },
            placeholder = { Text(stringResource(R.string.cookie_import_placeholder)) },
            minLines = 3,
            maxLines = 6,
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
            modifier = Modifier.fillMaxWidth().testTag("cookie_import_input"),
          )

          Button(
            onClick = {
              val text = importInput.trim()
              if (text.isNotEmpty()) {
                onImportCookies(text)
                importInput = ""
              }
            },
            enabled = importInput.isNotBlank(),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = SuccessGreen,
                disabledContainerColor = SecondarySurfaceDark,
              ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("cookie_apply_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.CheckCircle,
              contentDescription = null,
              tint = if (importInput.isNotBlank()) PrimaryTextWhite else SecondaryTextGray,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
              text = stringResource(R.string.cookie_apply_action),
              style = MaterialTheme.typography.labelLarge,
              color = if (importInput.isNotBlank()) PrimaryTextWhite else SecondaryTextGray,
            )
          }
        }
      }

      // Parsed Cookies List
      if (parsedPairs.isNotEmpty()) {
        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(18.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth().testTag("cookie_parsed_list_card"),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = stringResource(R.string.cookie_breakdown_title),
              style = MaterialTheme.typography.titleSmall,
              color = PrimaryTextWhite,
            )
            parsedPairs.forEachIndexed { idx, (key, value) ->
              val isHighlightKey = key == "c_user" || key == "xs" || key == "fr" || key == "datr"
              val displayValue =
                if (key == "c_user" || revealCookie) value else "••••••••"
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = key,
                  style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                  fontWeight = if (isHighlightKey) FontWeight.Bold else FontWeight.Normal,
                  color = if (isHighlightKey) AccentBlue else PrimaryTextWhite,
                  modifier = Modifier.weight(0.38f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = displayValue,
                  style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                  color = SecondaryTextGray,
                  modifier = Modifier.weight(0.62f),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              if (idx < parsedPairs.lastIndex) {
                HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
              }
            }
          }
        }
      }

      Text(
        text = stringResource(R.string.cookie_security_note),
        style = MaterialTheme.typography.labelSmall,
        color = SecondaryTextGray,
        modifier = Modifier.padding(horizontal = 4.dp),
      )

      Spacer(modifier = Modifier.height(12.dp))
    }
  }

  if (showClearConfirm) {
    AlertDialog(
      onDismissRequest = { showClearConfirm = false },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.cookie_clear_confirm_title)) },
      text = { Text(stringResource(R.string.cookie_clear_confirm_message)) },
      confirmButton = {
        Button(
          onClick = {
            showClearConfirm = false
            onClearCookies()
          },
          colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
          modifier = Modifier.testTag("cookie_clear_confirm_button"),
        ) {
          Text(stringResource(R.string.cookie_clear_action), color = PrimaryTextWhite)
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearConfirm = false }) {
          Text(stringResource(R.string.action_cancel), color = SecondaryTextGray)
        }
      },
    )
  }
}

@Composable
fun UidCopyDialog(
  uid: String,
  onCopyUid: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = SurfaceDark,
    titleContentColor = PrimaryTextWhite,
    textContentColor = SecondaryTextGray,
    title = { Text(stringResource(R.string.dialog_uid_copy_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text =
            if (uid.isNotBlank()) stringResource(R.string.dialog_uid_copy_subtitle)
            else stringResource(R.string.dialog_uid_missing_message),
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )
        if (uid.isNotBlank()) {
          Surface(
            color = SecondarySurfaceDark,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = uid,
              style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
              fontWeight = FontWeight.Bold,
              color = PrimaryTextWhite,
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).testTag("uid_copy_dialog_value"),
            )
          }
        }
      }
    },
    confirmButton = {
      if (uid.isNotBlank()) {
        Button(
          onClick = {
            onCopyUid()
            onDismiss()
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          modifier = Modifier.testTag("uid_copy_dialog_confirm_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = null,
            tint = PrimaryTextWhite,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.size(6.dp))
          Text(stringResource(R.string.dialog_uid_copy_action), color = PrimaryTextWhite)
        }
      } else {
        Button(
          onClick = onDismiss,
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        ) {
          Text(stringResource(R.string.action_ok), color = PrimaryTextWhite)
        }
      }
    },
    dismissButton = {
      if (uid.isNotBlank()) {
        TextButton(onClick = onDismiss) {
          Text(stringResource(R.string.action_cancel), color = SecondaryTextGray)
        }
      }
    },
  )
}
