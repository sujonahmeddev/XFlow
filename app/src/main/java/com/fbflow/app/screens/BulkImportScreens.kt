package com.fbflow.app.screens

import kotlinx.coroutines.launch

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.fbflow.app.data.AutomationInputValidator
import com.fbflow.app.data.ImportPreviewRow
import com.fbflow.app.data.ImportRowStatus
import com.fbflow.app.data.PasswordDraftItem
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

private val WarningAmber = Color(0xFFF59E0B)

@Composable
internal fun BulkTopBar(
  title: String,
  onBack: () -> Unit,
  backTag: String,
  titleTag: String,
  actions: @Composable () -> Unit = {},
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
        IconButton(onClick = onBack, modifier = Modifier.testTag(backTag)) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.cd_back),
            tint = PrimaryTextWhite,
            modifier = Modifier.size(24.dp),
          )
        }
        Text(
          text = title,
          style = MaterialTheme.typography.headlineSmall,
          color = PrimaryTextWhite,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f).padding(horizontal = 4.dp).testTag(titleTag),
        )
        actions()
      }
      HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
    }
  }
}

@Composable
fun BulkImportScreen(
  importError: String?,
  onBack: () -> Unit,
  onFilePicked: (android.net.Uri, android.content.Context) -> Unit,
  onPasteSubmitted: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  val context = LocalContext.current
  var pastedText by rememberSaveable { mutableStateOf("") }

  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        onFilePicked(uri, context)
      }
    }

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("bulk_import_screen")) {
    BulkTopBar(
      title = stringResource(R.string.bulk_import_title),
      onBack = onBack,
      backTag = "bulk_import_back_button",
      titleTag = "bulk_import_title",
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
        Text(
          text = stringResource(R.string.bulk_import_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )

        if (!importError.isNullOrBlank()) {
          Surface(
            color = ErrorRed.copy(alpha = 0.14f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().testTag("bulk_import_error_banner"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(20.dp))
              Text(text = importError, style = MaterialTheme.typography.bodySmall, color = PrimaryTextWhite)
            }
          }
        }

        Button(
          onClick = {
            filePicker.launch(
              arrayOf(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "text/csv",
                "text/comma-separated-values",
                "text/plain",
                "application/csv",
                "application/octet-stream",
              )
            )
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().height(54.dp).testTag("bulk_import_pick_file_button"),
        ) {
          Icon(Icons.Outlined.UploadFile, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.size(8.dp))
          Text(stringResource(R.string.bulk_import_pick_button), style = MaterialTheme.typography.titleSmall, color = PrimaryTextWhite)
        }

        IvasFetchNumbersButton(onAddNumbers = onPasteSubmitted)

        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Outlined.Description, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
              Text(stringResource(R.string.bulk_import_format_title), style = MaterialTheme.typography.titleSmall, color = PrimaryTextWhite)
            }
            Text(stringResource(R.string.bulk_import_format_header), style = MaterialTheme.typography.labelMedium, color = AccentBlue)
            Surface(color = SecondarySurfaceDark, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
              Text(
                text = stringResource(R.string.bulk_import_format_example),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = PrimaryTextWhite,
                modifier = Modifier.padding(12.dp),
              )
            }
          }
        }

        Surface(
          color = SurfaceDark,
          shape = RoundedCornerShape(16.dp),
          border = BorderStroke(1.dp, DividerSubtle),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.bulk_import_paste_title), style = MaterialTheme.typography.titleSmall, color = PrimaryTextWhite)
            OutlinedTextField(
              value = pastedText,
              onValueChange = { pastedText = it },
              placeholder = { Text(stringResource(R.string.bulk_import_paste_placeholder)) },
              minLines = 4,
              maxLines = 8,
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
              modifier = Modifier.fillMaxWidth().testTag("bulk_import_paste_input"),
            )
            OutlinedButton(
              onClick = { onPasteSubmitted(pastedText) },
              enabled = pastedText.isNotBlank(),
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, AccentBlue),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("bulk_import_paste_button"),
            ) {
              Text(stringResource(R.string.bulk_import_paste_action), color = AccentBlue, style = MaterialTheme.typography.titleSmall)
            }
          }
        }

        Text(
          text = stringResource(R.string.bulk_import_privacy_note),
          style = MaterialTheme.typography.labelSmall,
          color = SecondaryTextGray,
        )
      }
    }
  }
}

@Composable
fun ImportPreviewScreen(
  fileName: String,
  rows: List<ImportPreviewRow>,
  onBack: () -> Unit,
  onToggleRow: (Int) -> Unit,
  onRemoveRow: (Int) -> Unit,
  onProceedToPasswords: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val validCount = rows.count { it.status == ImportRowStatus.VALID }
  val selectedCount = rows.count { it.canSelect && it.selected }
  val dupCount = rows.count { it.status == ImportRowStatus.DUPLICATE_IN_SHEET || it.status == ImportRowStatus.DUPLICATE_EXISTING }
  val invalidCount = rows.count { it.status == ImportRowStatus.INVALID }

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("import_preview_screen")) {
    BulkTopBar(
      title = stringResource(R.string.import_preview_title),
      onBack = onBack,
      backTag = "import_preview_back_button",
      titleTag = "import_preview_title",
    )

    Column(
      modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 600.dp).align(Alignment.CenterHorizontally),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(text = fileName, style = MaterialTheme.typography.labelMedium, color = SecondaryTextGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          SummaryBadge(stringResource(R.string.import_preview_summary_valid, validCount), SuccessGreen)
          SummaryBadge(stringResource(R.string.import_preview_summary_duplicate, dupCount), WarningAmber)
          SummaryBadge(stringResource(R.string.import_preview_summary_invalid, invalidCount), ErrorRed)
        }
      }

      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(rows, key = { "${it.rowNumber}_${it.rawEmail}" }) { row ->
          val statusColor =
            when (row.status) {
              ImportRowStatus.VALID -> SuccessGreen
              ImportRowStatus.DUPLICATE_IN_SHEET, ImportRowStatus.DUPLICATE_EXISTING -> WarningAmber
              ImportRowStatus.INVALID -> ErrorRed
              ImportRowStatus.EMPTY -> SecondaryTextGray
            }
          val statusText =
            when (row.status) {
              ImportRowStatus.VALID -> stringResource(R.string.import_preview_row_valid)
              ImportRowStatus.DUPLICATE_IN_SHEET -> stringResource(R.string.import_preview_row_dup_sheet)
              ImportRowStatus.DUPLICATE_EXISTING -> stringResource(R.string.import_preview_row_dup_existing)
              ImportRowStatus.INVALID -> stringResource(R.string.import_preview_row_invalid)
              ImportRowStatus.EMPTY -> "Empty"
            }

          Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (row.selected) AccentBlue.copy(alpha = 0.55f) else DividerSubtle),
            modifier = Modifier.fillMaxWidth().testTag("import_preview_row_${row.rowNumber}"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = row.selected,
                onCheckedChange = { onToggleRow(row.rowNumber) },
                enabled = row.canSelect,
                colors = CheckboxDefaults.colors(checkedColor = AccentBlue, uncheckedColor = SecondaryTextGray),
              )
              Column(modifier = Modifier.weight(1f)) {
                val parsedPhone =
                  if (row.rawEmail.isNotBlank()) {
                    AutomationInputValidator.parsePhoneNumber(row.rawEmail)
                  } else {
                    null
                  }
                Text(
                  text =
                    when {
                      row.rawEmail.isBlank() -> "(empty)"
                      parsedPhone != null && parsedPhone.isValid && parsedPhone.e164 != row.rawEmail ->
                        "${row.rawEmail} → ${parsedPhone.e164}"
                      else -> row.rawEmail
                    },
                  style = MaterialTheme.typography.bodyMedium,
                  color = PrimaryTextWhite,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                val countrySuffix =
                  if (parsedPhone != null && parsedPhone.isValid && parsedPhone.countryName.isNotBlank()) {
                    " • ${parsedPhone.flagEmoji} ${parsedPhone.countryName} (+${parsedPhone.callingCode})"
                  } else {
                    ""
                  }
                Text(
                  text = "Row ${row.rowNumber} • $statusText$countrySuffix",
                  style = MaterialTheme.typography.labelSmall,
                  color = statusColor,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              IconButton(
                onClick = { onRemoveRow(row.rowNumber) },
                modifier = Modifier.testTag("import_preview_remove_${row.rowNumber}"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Close,
                  contentDescription = stringResource(R.string.import_preview_remove_cd),
                  tint = SecondaryTextGray,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }

      Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp)) {
          if (selectedCount == 0) {
            Text(
              text = stringResource(R.string.import_preview_no_valid),
              style = MaterialTheme.typography.labelSmall,
              color = WarningAmber,
              modifier = Modifier.padding(bottom = 8.dp),
            )
          }
          Button(
            onClick = onProceedToPasswords,
            enabled = selectedCount > 0,
            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("import_preview_continue_button"),
          ) {
            Icon(Icons.Outlined.Key, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(
              text = stringResource(R.string.import_preview_continue, selectedCount),
              style = MaterialTheme.typography.titleSmall,
              color = PrimaryTextWhite,
            )
          }
        }
      }
    }
  }
}

@Composable
fun PasswordGeneratorScreen(
  drafts: List<PasswordDraftItem>,
  daySuffix: String,
  onBack: () -> Unit,
  onRegenerateOne: (String) -> Unit,
  onRegenerateAll: () -> Unit,
  onEnqueueAll: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  var revealAll by remember { mutableStateOf(false) }
  var pendingRegenItem by remember { mutableStateOf<PasswordDraftItem?>(null) }
  var showRegenAllDialog by remember { mutableStateOf(false) }

  Column(modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("password_generator_screen")) {
    BulkTopBar(
      title = stringResource(R.string.pw_gen_title),
      onBack = onBack,
      backTag = "pw_gen_back_button",
      titleTag = "pw_gen_title",
      actions = {
        IconButton(
          onClick = { revealAll = !revealAll },
          modifier = Modifier.testTag("pw_gen_toggle_visibility"),
        ) {
          Icon(
            imageVector = if (revealAll) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = if (revealAll) "Hide passwords" else "Show passwords",
            tint = PrimaryTextWhite,
            modifier = Modifier.size(22.dp),
          )
        }
        IconButton(
          onClick = { showRegenAllDialog = true },
          modifier = Modifier.testTag("pw_gen_regen_all_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Refresh,
            contentDescription = stringResource(R.string.pw_gen_regenerate_all),
            tint = AccentBlue,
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
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = stringResource(R.string.pw_gen_subtitle, daySuffix),
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )
        Surface(
          color = SuccessGreen.copy(alpha = 0.14f),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.pw_gen_encryption_note), style = MaterialTheme.typography.labelSmall, color = PrimaryTextWhite)
          }
        }
      }

      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(drafts, key = { it.id }) { item ->
          Surface(
            color = SurfaceDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DividerSubtle),
            modifier = Modifier.fillMaxWidth().testTag("pw_gen_item_${item.id}"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = item.email,
                  style = MaterialTheme.typography.bodyMedium,
                  color = PrimaryTextWhite,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = if (revealAll) item.password else "${"•".repeat(8)}-${item.creationDateDay}",
                  style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                  color = AccentBlue,
                )
                Text(
                  text = "@${item.profileDraft.normalizedUsername} • ${item.profileDraft.displayName}",
                  style = MaterialTheme.typography.labelSmall,
                  color = SecondaryTextGray,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              IconButton(
                onClick = { pendingRegenItem = item },
                modifier = Modifier.testTag("pw_gen_regen_${item.id}"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Refresh,
                  contentDescription = stringResource(R.string.pw_gen_regenerate_one),
                  tint = AccentBlue,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }
        }
      }

      Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp)) {
          Button(
            onClick = onEnqueueAll,
            enabled = drafts.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("pw_gen_enqueue_button"),
          ) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(
              text = stringResource(R.string.pw_gen_add_to_queue, drafts.size),
              style = MaterialTheme.typography.titleSmall,
              color = PrimaryTextWhite,
            )
          }
        }
      }
    }
  }

  pendingRegenItem?.let { item ->
    AlertDialog(
      onDismissRequest = { pendingRegenItem = null },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.pw_gen_confirm_title)) },
      text = { Text(stringResource(R.string.pw_gen_confirm_message, item.email, daySuffix)) },
      confirmButton = {
        Button(
          onClick = {
            onRegenerateOne(item.id)
            pendingRegenItem = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        ) { Text(stringResource(R.string.pw_gen_confirm_button), color = PrimaryTextWhite) }
      },
      dismissButton = {
        TextButton(onClick = { pendingRegenItem = null }) {
          Text(stringResource(R.string.action_cancel), color = SecondaryTextGray)
        }
      },
    )
  }

  if (showRegenAllDialog) {
    AlertDialog(
      onDismissRequest = { showRegenAllDialog = false },
      containerColor = SurfaceDark,
      titleContentColor = PrimaryTextWhite,
      textContentColor = SecondaryTextGray,
      title = { Text(stringResource(R.string.pw_gen_confirm_all_title)) },
      text = { Text(stringResource(R.string.pw_gen_confirm_all_message, drafts.size)) },
      confirmButton = {
        Button(
          onClick = {
            onRegenerateAll()
            showRegenAllDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        ) { Text(stringResource(R.string.pw_gen_confirm_button), color = PrimaryTextWhite) }
      },
      dismissButton = {
        TextButton(onClick = { showRegenAllDialog = false }) {
          Text(stringResource(R.string.action_cancel), color = SecondaryTextGray)
        }
      },
    )
  }
}

@Composable
internal fun SummaryBadge(
  text: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = color.copy(alpha = 0.16f),
    shape = RoundedCornerShape(8.dp),
    modifier = modifier,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      color = color,
      maxLines = 1,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

@Composable
private fun IvasFetchNumbersButton(
  onAddNumbers: (String) -> Unit,
) {
  val context = androidx.compose.ui.platform.LocalContext.current
  val scope = androidx.compose.runtime.rememberCoroutineScope()
  val ivasManager = androidx.compose.runtime.remember(context) { com.fbflow.app.sms.IvasSmsManager.create(context) }
  var isLoading by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
  var statusText by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
  var fetchedNumbers by androidx.compose.runtime.remember {
    androidx.compose.runtime.mutableStateOf<List<com.fbflow.app.sms.IvasAssignedNumber>>(emptyList())
  }

  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    OutlinedButton(
      onClick = {
        if (isLoading) return@OutlinedButton
        isLoading = true
        statusText = "Fetching up to 20 numbers from iVAS SMS…"
        scope.launch {
          when (val result = ivasManager.fetchNumbers(limit = com.fbflow.app.sms.IvasSmsApiClient.MAX_BULK_NUMBERS_PER_FETCH)) {
            is com.fbflow.app.sms.IvasApiResult.Success -> {
              fetchedNumbers = result.data
              statusText = "Fetched ${result.data.size} number(s) from iVAS SMS (limit 20)."
            }
            is com.fbflow.app.sms.IvasApiResult.Error -> {
              fetchedNumbers = emptyList()
              statusText = "iVAS error: ${result.message}"
            }
          }
          isLoading = false
        }
      },
      enabled = !isLoading,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier.fillMaxWidth().height(50.dp).testTag("bulk_import_ivas_fetch_button"),
    ) {
      Text(
        text = if (isLoading) "Fetching from iVAS…" else "Fetch Numbers from iVAS (Max 20)",
        style = MaterialTheme.typography.titleSmall,
        color = PrimaryTextWhite,
      )
    }
    if (!statusText.isNullOrBlank()) {
      Text(
        text = statusText.orEmpty(),
        style = MaterialTheme.typography.bodySmall,
        color = SecondaryTextGray,
      )
    }
    if (fetchedNumbers.isNotEmpty()) {
      Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DividerSubtle),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          fetchedNumbers.forEach { item ->
            Text(
              text = "${item.number} (${item.rangeName})",
              style = MaterialTheme.typography.bodySmall,
              color = PrimaryTextWhite,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          Button(
            onClick = {
              val formatted = fetchedNumbers.joinToString("\n") { "+${it.number.filter { ch -> ch.isDigit() }}" }
              onAddNumbers(formatted)
            },
            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(46.dp).testTag("bulk_import_ivas_add_button"),
          ) {
            Text(
              text = "Add All ${fetchedNumbers.size} Numbers to Queue",
              style = MaterialTheme.typography.titleSmall,
              color = androidx.compose.ui.graphics.Color.White,
            )
          }
        }
      }
    }
  }
}
