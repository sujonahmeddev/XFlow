package com.fbflow.app.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.BulkSheetFormat
import com.fbflow.app.data.BulkSpreadsheetCodec
import com.fbflow.app.data.ExportMode
import com.fbflow.app.data.ExportRow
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

private val ExportAmber = Color(0xFFF59E0B)

@Composable
fun ExportPreviewScreen(
  mode: ExportMode,
  rows: List<ExportRow>,
  selectedFormat: BulkSheetFormat,
  lastExportPath: String?,
  exportError: String?,
  onBack: () -> Unit,
  onSelectFormat: (BulkSheetFormat) -> Unit,
  onPerformExport: (uri: android.net.Uri, format: BulkSheetFormat, context: android.content.Context) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current

  var revealPasswords by remember { mutableStateOf(false) }
  var showConfirmDialog by remember { mutableStateOf(false) }

  val createDocumentLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(selectedFormat.mimeType)) { uri ->
      if (uri != null) {
        onPerformExport(uri, selectedFormat, context)
      }
    }

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("export_preview_screen")) {
    BulkTopBar(
      title = stringResource(R.string.export_preview_title),
      onBack = onBack,
      backTag = "export_preview_back_button",
      titleTag = "export_preview_title",
      actions = {
        IconButton(onClick = { revealPasswords = !revealPasswords }, modifier = Modifier.testTag("export_toggle_passwords")) {
          Icon(
            imageVector = if (revealPasswords) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = "Toggle password visibility",
            tint = PrimaryTextWhite,
            modifier = Modifier.size(22.dp),
          )
        }
      },
    )

    Column(
      modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 600.dp).align(Alignment.CenterHorizontally),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = stringResource(R.string.export_total_accounts, rows.size),
          style = MaterialTheme.typography.titleMedium,
          color = PrimaryTextWhite,
          modifier = Modifier.testTag("export_total_text"),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(stringResource(R.string.export_format_label), style = MaterialTheme.typography.labelMedium, color = SecondaryTextGray)
          BulkSheetFormat.entries.forEach { fmt ->
            FilterChip(
              selected = selectedFormat == fmt,
              onClick = { onSelectFormat(fmt) },
              label = { Text(fmt.displayName) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = AccentBlue.copy(alpha = 0.25f),
                  selectedLabelColor = AccentBlue,
                  containerColor = SurfaceDark,
                  labelColor = SecondaryTextGray,
                ),
              modifier = Modifier.testTag("export_format_${fmt.extension}"),
            )
          }
        }

        // Sensitive data notice
        Surface(
          color = ExportAmber.copy(alpha = 0.14f),
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, ExportAmber.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
          ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = ExportAmber, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.export_warning_banner), style = MaterialTheme.typography.labelSmall, color = PrimaryTextWhite)
          }
        }

        if (!lastExportPath.isNullOrBlank()) {
          Surface(
            color = SuccessGreen.copy(alpha = 0.14f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth().testTag("export_success_banner"),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
              Column {
                Text(stringResource(R.string.export_success_title), style = MaterialTheme.typography.labelLarge, color = SuccessGreen)
                Text(stringResource(R.string.export_success_location, lastExportPath), style = MaterialTheme.typography.labelSmall, color = PrimaryTextWhite)
              }
            }
          }
        }

        if (!exportError.isNullOrBlank()) {
          Surface(
            color = ErrorRed.copy(alpha = 0.14f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().testTag("export_error_banner"),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(18.dp))
              Text(exportError, style = MaterialTheme.typography.bodySmall, color = PrimaryTextWhite)
            }
          }
        }

        if (rows.isEmpty()) {
          Text(stringResource(R.string.export_error_none), style = MaterialTheme.typography.bodySmall, color = ErrorRed)
        }
      }

      if (rows.isNotEmpty()) {
        // Column header row
        Surface(color = SecondarySurfaceDark, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
          Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.export_col_uid), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue, modifier = Modifier.weight(0.95f))
            Text(stringResource(R.string.export_col_password), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue, modifier = Modifier.weight(0.95f))
            Text(stringResource(R.string.export_col_cookie), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue, modifier = Modifier.weight(1.4f))
          }
        }
      }

      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
      ) {
        itemsIndexed(rows, key = { _, row -> row.clientId }) { _, row ->
          Row(
            modifier = Modifier.fillMaxWidth().background(SurfaceDark).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = row.uid.ifBlank { "—" },
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = PrimaryTextWhite,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(0.95f),
            )
            Text(
              text = if (row.password.isBlank()) "—" else if (revealPasswords) row.password else "••••••••",
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = SecondaryTextGray,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(0.95f),
            )
            Text(
              text = if (row.fullCookie.isBlank()) "—" else if (revealPasswords) row.fullCookie else "••••••••••••",
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = SecondaryTextGray,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1.4f),
            )
          }
          HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
        }
      }

      Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp)) {
          Button(
            onClick = { showConfirmDialog = true },
            enabled = rows.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("export_confirm_launch_button"),
          ) {
            Icon(Icons.Outlined.Download, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(stringResource(R.string.export_action_button, rows.size), color = PrimaryTextWhite, style = MaterialTheme.typography.titleSmall)
          }
        }
      }
    }
  }

  if (showConfirmDialog) {
    AlertDialog(
      onDismissRequest = { showConfirmDialog = false },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.export_confirm_title)) },
      text = {
        Text(stringResource(R.string.export_confirm_message, rows.size, selectedFormat.displayName))
      },
      confirmButton = {
        Button(
          onClick = {
            showConfirmDialog = false
            val suggested =
              BulkSpreadsheetCodec.buildExportFilename(
                format = selectedFormat,
                mode = mode,
                singleUsername = rows.firstOrNull()?.uid?.ifBlank { rows.firstOrNull()?.username },
              )
            createDocumentLauncher.launch(suggested)
          },
          colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
          modifier = Modifier.testTag("export_dialog_confirm_button"),
        ) { Text(stringResource(R.string.export_confirm_proceed), color = PrimaryTextWhite) }
      },
      dismissButton = {
        TextButton(onClick = { showConfirmDialog = false }) {
          Text(stringResource(R.string.action_cancel), color = SecondaryTextGray)
        }
      },
    )
  }
}
