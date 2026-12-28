package com.fbflow.app.automation

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import com.fbflow.app.R
import com.fbflow.app.data.AutomationProfileDraft
import com.fbflow.app.data.BulkClientRepository
import com.fbflow.app.data.BulkDashboardStats
import com.fbflow.app.data.BulkOverlayRoute
import com.fbflow.app.data.BulkQueueItemUi
import com.fbflow.app.data.BulkSheetFormat
import com.fbflow.app.data.BulkSpreadsheetCodec
import com.fbflow.app.data.ClientAccount
import com.fbflow.app.data.ClientFilterOption
import com.fbflow.app.data.ClientMetaUi
import com.fbflow.app.data.ExportMode
import com.fbflow.app.data.ExportRow
import com.fbflow.app.data.ImportParseResult
import com.fbflow.app.data.ImportPreviewRow
import com.fbflow.app.data.PasswordDraftItem
import com.fbflow.app.data.RandomPasswordGenerator
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BulkWorkspaceUiState(
  val route: BulkOverlayRoute = BulkOverlayRoute.NONE,
  val importError: String? = null,
  val importFileName: String = "",
  val importRows: List<ImportPreviewRow> = emptyList(),
  val passwordDrafts: List<PasswordDraftItem> = emptyList(),
  val generationDaySuffix: String = RandomPasswordGenerator.currentLocalDaySuffix(),
  val queueItems: List<BulkQueueItemUi> = emptyList(),
  val clientMetaMap: Map<String, ClientMetaUi> = emptyMap(),
  val dashboardStats: BulkDashboardStats = BulkDashboardStats(),
  val revealedQueuePasswords: Map<String, String> = emptyMap(),
  val searchQuery: String = "",
  val selectedFilter: ClientFilterOption = ClientFilterOption.ALL,
  val focusedClientId: String? = null,
  val focusedClientDecryptedPassword: String? = null,
  val focusedClientDecryptedTotp: String = "",
  val exportMode: ExportMode = ExportMode.ALL_COMPLETED,
  val exportRows: List<ExportRow> = emptyList(),
  val exportFormat: BulkSheetFormat = BulkSheetFormat.XLSX,
  val lastExportPath: String? = null,
  val exportError: String? = null,
)

/**
 * Coordinates Bulk Import, Preview, Password Generation, Queue Navigation, Client Details,
 * Profile Setup, 2FA Setup, Search/Filter, and Export Preview/Write operations.
 */
class BulkWorkspaceCoordinator(
  private val scope: CoroutineScope,
  private val bulkRepository: BulkClientRepository?,
  private val getClients: () -> List<ClientAccount>,
  private val getActiveSessionCredentials: () -> Triple<String?, String, String> = { Triple(null, "", "") },
) {
  private val _state = MutableStateFlow(BulkWorkspaceUiState())
  val state: StateFlow<BulkWorkspaceUiState> = _state.asStateFlow()

  init {
    bulkRepository?.let { repo ->
      scope.launch {
        repo.queueItemsFlow.collect { items ->
          _state.update { it.copy(queueItems = items) }
        }
      }
      scope.launch {
        repo.clientMetaMapFlow.collect { metaMap ->
          _state.update { it.copy(clientMetaMap = metaMap) }
        }
      }
      scope.launch {
        repo.dashboardStatsFlow.collect { stats ->
          _state.update { it.copy(dashboardStats = stats) }
        }
      }
    }
  }

  fun navigateTo(route: BulkOverlayRoute) {
    _state.update { it.copy(route = route, importError = null, exportError = null) }
  }

  fun handleBack(): Boolean {
    val current = _state.value.route
    if (current == BulkOverlayRoute.NONE) return false
    val next =
      when (current) {
        BulkOverlayRoute.IMPORT_PREVIEW -> BulkOverlayRoute.BULK_IMPORT
        BulkOverlayRoute.PASSWORD_GENERATOR -> BulkOverlayRoute.IMPORT_PREVIEW
        BulkOverlayRoute.OTP_VERIFICATION -> BulkOverlayRoute.BULK_QUEUE
        BulkOverlayRoute.PROFILE_SETUP,
        BulkOverlayRoute.TWO_FA_SETUP ->
          if (_state.value.focusedClientId != null) BulkOverlayRoute.CLIENT_DETAILS
          else BulkOverlayRoute.NONE
        else -> BulkOverlayRoute.NONE
      }
    _state.update {
      it.copy(
        route = next,
        focusedClientDecryptedPassword = if (next == BulkOverlayRoute.NONE) null else it.focusedClientDecryptedPassword,
        focusedClientDecryptedTotp = if (next == BulkOverlayRoute.NONE) "" else it.focusedClientDecryptedTotp,
      )
    }
    return true
  }

  fun clearRoute() {
    _state.update {
      it.copy(
        route = BulkOverlayRoute.NONE,
        focusedClientDecryptedPassword = null,
        focusedClientDecryptedTotp = "",
      )
    }
  }

  fun updateSearchQuery(query: String) {
    _state.update { it.copy(searchQuery = query) }
  }

  fun updateFilter(filter: ClientFilterOption) {
    _state.update { it.copy(selectedFilter = filter) }
  }

  // region Import & Preview

  fun importFromDocument(uri: Uri, context: Context) {
    scope.launch {
      val fileName = resolveDisplayName(context, uri)
      val mimeType = context.contentResolver.getType(uri)
      val format = BulkSpreadsheetCodec.detectFormat(fileName, mimeType)
      if (format == null) {
        _state.update {
          it.copy(importError = context.getString(R.string.bulk_import_error_unsupported))
        }
        return@launch
      }

      val existingEmails = collectAllExistingEmails()
      val result =
        withContext(Dispatchers.IO) {
          context.contentResolver.openInputStream(uri)?.use { stream ->
            BulkSpreadsheetCodec.parseImportStream(
              inputStream = stream,
              fileName = fileName,
              format = format,
              existingEmails = existingEmails,
            )
          } ?: ImportParseResult.Error("Unable to open the selected file.")
        }

      when (result) {
        is ImportParseResult.Success -> {
          _state.update {
            it.copy(
              route = BulkOverlayRoute.IMPORT_PREVIEW,
              importFileName = result.fileName,
              importRows = result.rows,
              importError = null,
            )
          }
        }
        is ImportParseResult.Error -> {
          _state.update { it.copy(importError = result.message) }
        }
      }
    }
  }

  fun importFromPastedText(rawText: String, context: Context) {
    scope.launch {
      val trimmed = rawText.trim()
      if (trimmed.isEmpty()) {
        _state.update { it.copy(importError = context.getString(R.string.bulk_import_error_empty)) }
        return@launch
      }
      val existingEmails = collectAllExistingEmails()
      val rawCells =
        trimmed.lines().mapIndexed { index, line -> (index + 1) to line.trim() }.filter { it.second.isNotEmpty() }
      val result =
        BulkSpreadsheetCodec.classifyRows(
          fileName = "Pasted Phone List",
          format = BulkSheetFormat.CSV,
          rawCells = rawCells,
          existingEmails = existingEmails,
        )
      if (result.rows.isEmpty()) {
        _state.update { it.copy(importError = context.getString(R.string.bulk_import_error_empty)) }
        return@launch
      }
      _state.update {
        it.copy(
          route = BulkOverlayRoute.IMPORT_PREVIEW,
          importFileName = result.fileName,
          importRows = result.rows,
          importError = null,
        )
      }
    }
  }

  fun toggleImportRow(rowNumber: Int) {
    _state.update { current ->
      current.copy(
        importRows =
          current.importRows.map { row ->
            if (row.rowNumber == rowNumber && row.canSelect) row.copy(selected = !row.selected)
            else row
          }
      )
    }
  }

  fun removeImportRow(rowNumber: Int) {
    _state.update { current ->
      current.copy(importRows = current.importRows.filterNot { it.rowNumber == rowNumber })
    }
  }

  private suspend fun collectAllExistingEmails(): Set<String> {
    val fromClients = getClients().map { it.email.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    val fromQueue = bulkRepository?.getAllExistingEmails().orEmpty()
    return fromClients + fromQueue
  }

  private fun resolveDisplayName(context: Context, uri: Uri): String {
    return try {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
      } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "sheet.csv"
    } catch (_: Exception) {
      uri.lastPathSegment?.substringAfterLast('/') ?: "sheet.csv"
    }
  }

  // endregion

  // region Password Generation

  fun generatePasswordDraftsForSelectedRows() {
    val selected = _state.value.importRows.filter { it.canSelect && it.selected }
    if (selected.isEmpty()) return
    val day = RandomPasswordGenerator.currentLocalDaySuffix()
    val passwords = RandomPasswordGenerator.generateBatch(count = selected.size, daySuffix = day)
    val drafts =
      selected.mapIndexed { idx, row ->
        PasswordDraftItem(
          id = UUID.randomUUID().toString(),
          email = row.normalizedEmail,
          profileDraft = AutomationProfileDraft.generateDefault(),
          password = passwords[idx],
          creationDateDay = day,
        )
      }
    _state.update {
      it.copy(
        route = BulkOverlayRoute.PASSWORD_GENERATOR,
        passwordDrafts = drafts,
        generationDaySuffix = day,
      )
    }
  }

  fun regenerateSingleDraftPassword(draftId: String) {
    val current = _state.value
    val used = current.passwordDrafts.map { it.password }.toSet()
    val day = RandomPasswordGenerator.currentLocalDaySuffix()
    val nextPw = RandomPasswordGenerator.generate(daySuffix = day, existingPasswords = used)
    _state.update {
      it.copy(
        generationDaySuffix = day,
        passwordDrafts =
          it.passwordDrafts.map { draft ->
            if (draft.id == draftId) draft.copy(password = nextPw, creationDateDay = day) else draft
          },
      )
    }
  }

  fun regenerateAllDraftPasswords() {
    val current = _state.value
    val day = RandomPasswordGenerator.currentLocalDaySuffix()
    val freshPasswords = RandomPasswordGenerator.generateBatch(count = current.passwordDrafts.size, daySuffix = day)
    _state.update {
      it.copy(
        generationDaySuffix = day,
        passwordDrafts =
          it.passwordDrafts.mapIndexed { idx, draft ->
            draft.copy(password = freshPasswords[idx], creationDateDay = day)
          },
      )
    }
  }

  fun enqueuePasswordDrafts(context: Context) {
    val repo = bulkRepository ?: return
    val drafts = _state.value.passwordDrafts
    if (drafts.isEmpty()) return
    scope.launch {
      try {
        val inserted = repo.enqueueDraftBatch(drafts)
        Toast.makeText(context, context.getString(R.string.pw_gen_toast_enqueued, inserted), Toast.LENGTH_SHORT).show()
        _state.update {
          it.copy(
            route = BulkOverlayRoute.BULK_QUEUE,
            importRows = emptyList(),
            passwordDrafts = emptyList(),
          )
        }
      } catch (e: Exception) {
        Toast.makeText(context, e.message ?: "Failed to save queue items securely.", Toast.LENGTH_LONG).show()
      }
    }
  }

  fun toggleRevealQueuePassword(itemId: String) {
    val currentMap = _state.value.revealedQueuePasswords
    if (currentMap.containsKey(itemId)) {
      _state.update { it.copy(revealedQueuePasswords = currentMap - itemId) }
      return
    }
    val repo = bulkRepository ?: return
    scope.launch {
      val decrypted = repo.decryptQueueItemPassword(itemId)
      if (!decrypted.isNullOrEmpty()) {
        _state.update { it.copy(revealedQueuePasswords = it.revealedQueuePasswords + (itemId to decrypted)) }
      }
    }
  }

  fun clearFinishedQueueItems() {
    val repo = bulkRepository ?: return
    scope.launch { repo.clearFinishedQueueItems() }
  }

  // endregion

  // region Client Details / Profile Setup / 2FA Setup

  fun openClientDetails(client: ClientAccount) {
    scope.launch {
      val pw = bulkRepository?.decryptClientPassword(client.id)
      _state.update {
        it.copy(
          route = BulkOverlayRoute.CLIENT_DETAILS,
          focusedClientId = client.id,
          focusedClientDecryptedPassword = pw,
        )
      }
    }
  }

  fun openProfileSetup(client: ClientAccount) {
    _state.update {
      it.copy(
        route = BulkOverlayRoute.PROFILE_SETUP,
        focusedClientId = client.id,
      )
    }
  }

  fun openTwoFaSetup(client: ClientAccount) {
    scope.launch {
      val secret = bulkRepository?.decryptClientTotpSecret(client.id).orEmpty()
      _state.update {
        it.copy(
          route = BulkOverlayRoute.TWO_FA_SETUP,
          focusedClientId = client.id,
          focusedClientDecryptedTotp = secret,
        )
      }
    }
  }

  fun regenerateClientPassword(client: ClientAccount) {
    val repo = bulkRepository ?: return
    scope.launch {
      val day = RandomPasswordGenerator.currentLocalDaySuffix()
      val fresh = RandomPasswordGenerator.generate(daySuffix = day)
      repo.upsertClientMeta(
        clientId = client.id,
        email = client.email,
        plainPassword = fresh,
        creationDateDay = day,
      )
      _state.update { it.copy(focusedClientDecryptedPassword = fresh) }
    }
  }

  fun saveClientProfileSetup(
    client: ClientAccount,
    bio: String,
    photoUri: String,
    markComplete: Boolean,
  ) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.updateClientProfileSetup(
        clientId = client.id,
        email = client.email,
        bio = bio,
        profilePictureUri = photoUri,
        markComplete = markComplete,
      )
      _state.update { it.copy(route = BulkOverlayRoute.CLIENT_DETAILS) }
    }
  }

  fun saveClientTotpSetup(client: ClientAccount, secret: String, markComplete: Boolean) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.saveClientTotpSecret(
        clientId = client.id,
        email = client.email,
        rawSecret = secret,
        markComplete = markComplete,
      )
      _state.update {
        it.copy(
          focusedClientDecryptedTotp = secret,
          route = BulkOverlayRoute.CLIENT_DETAILS,
        )
      }
    }
  }

  fun clearClientTotp(client: ClientAccount) {
    val repo = bulkRepository ?: return
    scope.launch {
      repo.saveClientTotpSecret(
        clientId = client.id,
        email = client.email,
        rawSecret = "",
        markComplete = false,
      )
      _state.update { it.copy(focusedClientDecryptedTotp = "") }
    }
  }

  fun deleteClientMeta(clientId: String) {
    val repo = bulkRepository ?: return
    scope.launch { repo.deleteClientMeta(clientId) }
  }

  // endregion

  // region Export

  fun openExportPreview(mode: ExportMode, targetIds: Set<String>?) {
    val repo = bulkRepository ?: return
    scope.launch {
      val (activeClientId, liveUid, liveCookie) = getActiveSessionCredentials()
      val rows =
        repo.buildExportRows(
          clients = getClients(),
          targetIds = targetIds,
          activeClientId = activeClientId,
          liveUid = liveUid,
          liveCookie = liveCookie,
        )
      _state.update {
        it.copy(
          route = BulkOverlayRoute.EXPORT_PREVIEW,
          exportMode = mode,
          exportRows = rows,
          lastExportPath = null,
          exportError = null,
        )
      }
    }
  }

  fun selectExportFormat(format: BulkSheetFormat) {
    _state.update { it.copy(exportFormat = format, lastExportPath = null, exportError = null) }
  }

  fun performExport(uri: Uri, format: BulkSheetFormat, context: Context) {
    val rows = _state.value.exportRows
    if (rows.isEmpty()) {
      _state.update { it.copy(exportError = context.getString(R.string.export_error_none)) }
      return
    }
    scope.launch {
      try {
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { stream ->
            BulkSpreadsheetCodec.writeExport(stream, rows, format)
          } ?: throw IllegalStateException("Could not open destination file for writing.")
        }
        val display = resolveDisplayName(context, uri)
        _state.update { it.copy(lastExportPath = display, exportError = null) }
      } catch (e: Exception) {
        _state.update {
          it.copy(
            exportError = context.getString(R.string.export_error_failed, e.message ?: "Write error"),
          )
        }
      }
    }
  }

  // endregion
}
