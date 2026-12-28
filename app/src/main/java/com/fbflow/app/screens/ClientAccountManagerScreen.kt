package com.fbflow.app.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.ClientAccount
import com.fbflow.app.data.ClientAccountStatus
import com.fbflow.app.data.ClientFilterOption
import com.fbflow.app.data.ClientMetaUi
import com.fbflow.app.data.SetupCompletionStatus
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

private val BadgeAmber = Color(0xFFF59E0B)

@Composable
fun ClientAccountManagerScreen(
  clients: List<ClientAccount>,
  activeClientId: String?,
  clientMetaMap: Map<String, ClientMetaUi> = emptyMap(),
  queueCount: Int = 0,
  searchQuery: String = "",
  selectedFilter: ClientFilterOption = ClientFilterOption.ALL,
  onSearchQueryChange: (String) -> Unit = {},
  onFilterChange: (ClientFilterOption) -> Unit = {},
  onBack: () -> Unit,
  onAddClient: () -> Unit,
  onOpenAutoAccountCreate: () -> Unit = {},
  onOpenBulkImport: () -> Unit = {},
  onOpenBulkQueue: () -> Unit = {},
  onOpenBulkDashboard: () -> Unit = {},
  onOpenExportAll: () -> Unit = {},
  onOpenExportSelected: (Set<String>) -> Unit = {},
  onSwitchToPrimarySession: () -> Unit,
  onSwitchClient: (ClientAccount) -> Unit,
  onOpenProfileSetup: (ClientAccount) -> Unit = {},
  onOpenTwoFaSetup: (ClientAccount) -> Unit = {},
  onViewClientDetails: (ClientAccount) -> Unit = {},
  onExportSingleClient: (ClientAccount) -> Unit = {},
  onEditClient: (ClientAccount) -> Unit,
  onRemoveClient: (ClientAccount) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  var pendingRemovalClient by remember { mutableStateOf<ClientAccount?>(null) }
  var isSelectionMode by remember { mutableStateOf(false) }
  var selectedClientIds by remember { mutableStateOf(setOf<String>()) }

  val filteredClients =
    remember(clients, clientMetaMap, searchQuery, selectedFilter) {
      val q = searchQuery.trim().lowercase()
      clients.filter { client ->
        val meta = clientMetaMap[client.id]
        val matchesQuery =
          q.isEmpty() ||
            client.email.lowercase().contains(q) ||
            client.username.lowercase().contains(q) ||
            client.clientName.lowercase().contains(q)
        val accountStatus = meta?.accountStatus ?: ClientAccountStatus.CREATED
        val profileDone = meta?.profileSetupStatus == SetupCompletionStatus.COMPLETE
        val twoFaDone = meta?.twoFactorSetupStatus == SetupCompletionStatus.COMPLETE
        val matchesFilter =
          when (selectedFilter) {
            ClientFilterOption.ALL -> true
            ClientFilterOption.COMPLETED -> accountStatus == ClientAccountStatus.CREATED
            ClientFilterOption.PENDING -> accountStatus == ClientAccountStatus.PENDING
            ClientFilterOption.FAILED -> accountStatus == ClientAccountStatus.FAILED
            ClientFilterOption.PROFILE_COMPLETE -> profileDone
            ClientFilterOption.TWO_FA_COMPLETE -> twoFaDone
            ClientFilterOption.SETUP_INCOMPLETE -> !profileDone || !twoFaDone
          }
        matchesQuery && matchesFilter
      }
    }

  Column(
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("client_manager_screen"),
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
            modifier = Modifier.testTag("client_manager_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
              tint = PrimaryTextWhite,
              modifier = Modifier.size(24.dp),
            )
          }
          Text(
            text = stringResource(R.string.client_manager_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PrimaryTextWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).testTag("client_manager_title"),
          )
          IconButton(
            onClick = onOpenAutoAccountCreate,
            modifier = Modifier.testTag("client_manager_auto_create_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Bolt,
              contentDescription = stringResource(R.string.cd_auto_account_create),
              tint = AccentBlue,
              modifier = Modifier.size(24.dp),
            )
          }
          IconButton(
            onClick = onAddClient,
            modifier = Modifier.testTag("client_manager_add_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Add,
              contentDescription = stringResource(R.string.cd_add_client),
              tint = AccentBlue,
              modifier = Modifier.size(26.dp),
            )
          }
        }
        HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
      }
    }

    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
      LazyColumn(
        modifier =
          Modifier.fillMaxSize()
            .widthIn(max = 600.dp)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("client_manager_list"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // Bulk Quick Action Strip
        item(key = "bulk_quick_bar") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            BulkShortcutPill(
              icon = Icons.Outlined.UploadFile,
              label = stringResource(R.string.bulk_quick_import),
              accent = AccentBlue,
              testTag = "client_manager_bulk_import_button",
              onClick = onOpenBulkImport,
              modifier = Modifier.weight(1f),
            )
            BulkShortcutPill(
              icon = Icons.AutoMirrored.Outlined.ListAlt,
              label = if (queueCount > 0) "${stringResource(R.string.bulk_quick_queue)} ($queueCount)" else stringResource(R.string.bulk_quick_queue),
              accent = BadgeAmber,
              testTag = "client_manager_bulk_queue_button",
              onClick = onOpenBulkQueue,
              modifier = Modifier.weight(1f),
            )
            BulkShortcutPill(
              icon = Icons.Outlined.Analytics,
              label = stringResource(R.string.bulk_quick_dashboard),
              accent = PrimaryTextWhite,
              testTag = "client_manager_bulk_dashboard_button",
              onClick = onOpenBulkDashboard,
              modifier = Modifier.weight(1f),
            )
            BulkShortcutPill(
              icon = Icons.Outlined.Download,
              label = stringResource(R.string.bulk_quick_export),
              accent = SuccessGreen,
              testTag = "client_manager_export_button",
              onClick = onOpenExportAll,
              modifier = Modifier.weight(1f),
            )
          }
        }

        item(key = "primary_session_banner") {
          PrimarySessionBannerCard(
            isPrimaryActive = activeClientId == null,
            onSwitchToPrimary = onSwitchToPrimarySession,
          )
        }

        if (clients.isNotEmpty()) {
          // Search Bar + Selection Toggle
          item(key = "search_and_select") {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text(stringResource(R.string.client_search_placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = SecondaryTextGray, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                  if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                      Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = SecondaryTextGray, modifier = Modifier.size(18.dp))
                    }
                  }
                },
                singleLine = true,
                colors =
                  OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    unfocusedBorderColor = DividerSubtle,
                    focusedTextColor = PrimaryTextWhite,
                    unfocusedTextColor = PrimaryTextWhite,
                    focusedContainerColor = SurfaceDark,
                    unfocusedContainerColor = SurfaceDark,
                    cursorColor = AccentBlue,
                  ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("client_search_input"),
              )
              TextButton(
                onClick = {
                  isSelectionMode = !isSelectionMode
                  if (!isSelectionMode) selectedClientIds = emptySet()
                },
                modifier = Modifier.height(48.dp).testTag("client_select_mode_button"),
              ) {
                Text(
                  text = stringResource(if (isSelectionMode) R.string.select_mode_done else R.string.select_mode_toggle),
                  color = AccentBlue,
                  style = MaterialTheme.typography.labelLarge,
                )
              }
            }
          }

          // Filter Chips Row
          item(key = "filter_chips") {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              val chipDefs =
                listOf(
                  ClientFilterOption.ALL to R.string.filter_all,
                  ClientFilterOption.COMPLETED to R.string.filter_completed,
                  ClientFilterOption.PENDING to R.string.filter_pending,
                  ClientFilterOption.FAILED to R.string.filter_failed,
                  ClientFilterOption.PROFILE_COMPLETE to R.string.filter_profile_complete,
                  ClientFilterOption.TWO_FA_COMPLETE to R.string.filter_two_fa_complete,
                  ClientFilterOption.SETUP_INCOMPLETE to R.string.filter_setup_incomplete,
                )
              chipDefs.forEach { (option, labelRes) ->
                FilterChip(
                  selected = selectedFilter == option,
                  onClick = { onFilterChange(option) },
                  label = { Text(stringResource(labelRes), style = MaterialTheme.typography.labelSmall) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = AccentBlue.copy(alpha = 0.22f),
                      selectedLabelColor = AccentBlue,
                      containerColor = SurfaceDark,
                      labelColor = SecondaryTextGray,
                    ),
                  modifier = Modifier.testTag("client_filter_${option.name.lowercase()}"),
                )
              }
            }
          }
        }

        if (clients.isEmpty()) {
          item(key = "empty_clients_card") {
            EmptyClientListCard(onAddClient = onAddClient)
          }
        } else if (filteredClients.isEmpty()) {
          item(key = "no_match_card") {
            Surface(
              color = SurfaceDark,
              shape = RoundedCornerShape(16.dp),
              border = BorderStroke(1.dp, DividerSubtle),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "No clients match your search or filter.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryTextGray,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(20.dp),
              )
            }
          }
        } else {
          items(filteredClients, key = { it.id }) { client ->
            ClientProfileCard(
              client = client,
              meta = clientMetaMap[client.id],
              isActive = client.id == activeClientId,
              isSelectionMode = isSelectionMode,
              isSelected = client.id in selectedClientIds,
              onToggleSelect = {
                selectedClientIds =
                  if (client.id in selectedClientIds) selectedClientIds - client.id
                  else selectedClientIds + client.id
              },
              onSwitchClick = { onSwitchClient(client) },
              onProfileSetupClick = { onOpenProfileSetup(client) },
              onTwoFaSetupClick = { onOpenTwoFaSetup(client) },
              onDetailsClick = { onViewClientDetails(client) },
              onExportOneClick = { onExportSingleClient(client) },
              onEditClick = { onEditClient(client) },
              onRemoveClick = { pendingRemovalClient = client },
            )
          }
        }
      }
    }

    if (isSelectionMode && selectedClientIds.isNotEmpty()) {
      Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth()) {
        Column {
          HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
          Box(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(14.dp)) {
            Button(
              onClick = {
                onOpenExportSelected(selectedClientIds)
                isSelectionMode = false
                selectedClientIds = emptySet()
              },
              colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("client_export_selected_button"),
            ) {
              Icon(Icons.Outlined.Download, contentDescription = null, tint = PrimaryTextWhite, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.size(8.dp))
              Text(stringResource(R.string.export_mode_selected, selectedClientIds.size), color = PrimaryTextWhite)
            }
          }
        }
      }
    }
  }

  pendingRemovalClient?.let { clientToDelete ->
    RemoveClientConfirmationDialog(
      client = clientToDelete,
      onDismiss = { pendingRemovalClient = null },
      onConfirmRemove = {
        pendingRemovalClient = null
        onRemoveClient(clientToDelete)
      },
    )
  }
}

@Composable
private fun BulkShortcutPill(
  icon: ImageVector,
  label: String,
  accent: Color,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(12.dp),
    border = BorderStroke(1.dp, DividerSubtle),
    modifier = modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).testTag(testTag),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      modifier = Modifier.padding(horizontal = 4.dp),
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = PrimaryTextWhite,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun PrimarySessionBannerCard(
  isPrimaryActive: Boolean,
  onSwitchToPrimary: () -> Unit,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(width = 1.dp, color = if (isPrimaryActive) AccentBlue else DividerSubtle),
    modifier = Modifier.fillMaxWidth().testTag("client_primary_banner"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        color = if (isPrimaryActive) AccentBlue.copy(alpha = 0.2f) else SecondarySurfaceDark,
        shape = CircleShape,
        modifier = Modifier.size(44.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Outlined.PersonOutline,
            contentDescription = null,
            tint = if (isPrimaryActive) AccentBlue else PrimaryTextWhite,
            modifier = Modifier.size(22.dp),
          )
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = stringResource(R.string.client_primary_banner_title),
          style = MaterialTheme.typography.titleSmall,
          color = PrimaryTextWhite,
        )
        Text(
          text =
            stringResource(
              if (isPrimaryActive) R.string.client_primary_banner_active
              else R.string.client_primary_banner_inactive,
            ),
          style = MaterialTheme.typography.bodySmall,
          color = if (isPrimaryActive) AccentBlue else SecondaryTextGray,
        )
      }
      if (!isPrimaryActive) {
        OutlinedButton(
          onClick = onSwitchToPrimary,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, AccentBlue),
          modifier = Modifier.testTag("client_switch_primary_button"),
        ) {
          Text(
            text = stringResource(R.string.client_switch_to_primary),
            style = MaterialTheme.typography.labelMedium,
            color = AccentBlue,
          )
        }
      } else {
        StatusPill(
          text = stringResource(R.string.client_status_active),
          containerColor = AccentBlue.copy(alpha = 0.18f),
          contentColor = AccentBlue,
        )
      }
    }
  }
}

@Composable
private fun EmptyClientListCard(onAddClient: () -> Unit) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(20.dp),
    border = BorderStroke(1.dp, DividerSubtle),
    modifier = Modifier.fillMaxWidth().testTag("client_empty_state"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(color = SecondarySurfaceDark, shape = RoundedCornerShape(16.dp), modifier = Modifier.size(56.dp)) {
        Box(contentAlignment = Alignment.Center) {
          Icon(imageVector = Icons.Outlined.ManageAccounts, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(28.dp))
        }
      }
      Text(text = stringResource(R.string.client_empty_title), style = MaterialTheme.typography.titleMedium, color = PrimaryTextWhite, textAlign = TextAlign.Center)
      Text(text = stringResource(R.string.client_empty_subtitle), style = MaterialTheme.typography.bodySmall, color = SecondaryTextGray, textAlign = TextAlign.Center)
      Spacer(modifier = Modifier.height(4.dp))
      Button(
        onClick = onAddClient,
        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.testTag("client_empty_add_button"),
      ) {
        Icon(imageVector = Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(6.dp))
        Text(text = stringResource(R.string.client_add_cta), color = PrimaryTextWhite)
      }
    }
  }
}

@Composable
private fun ClientProfileCard(
  client: ClientAccount,
  meta: ClientMetaUi?,
  isActive: Boolean,
  isSelectionMode: Boolean,
  isSelected: Boolean,
  onToggleSelect: () -> Unit,
  onSwitchClick: () -> Unit,
  onProfileSetupClick: () -> Unit,
  onTwoFaSetupClick: () -> Unit,
  onDetailsClick: () -> Unit,
  onExportOneClick: () -> Unit,
  onEditClick: () -> Unit,
  onRemoveClick: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }
  val profileDone = meta?.profileSetupStatus == SetupCompletionStatus.COMPLETE
  val twoFaDone = meta?.twoFactorSetupStatus == SetupCompletionStatus.COMPLETE

  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(1.dp, if (isSelected || isActive) AccentBlue else DividerSubtle),
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .clickable(onClick = { if (isSelectionMode) onToggleSelect() else onSwitchClick() })
        .testTag("client_card_${client.id}"),
  ) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (isSelectionMode) {
          Checkbox(
            checked = isSelected,
            onCheckedChange = { onToggleSelect() },
            colors = CheckboxDefaults.colors(checkedColor = AccentBlue, uncheckedColor = SecondaryTextGray),
          )
        }
        Surface(
          color = if (isActive) AccentBlue else SecondarySurfaceDark,
          shape = CircleShape,
          border = BorderStroke(1.dp, if (isActive) PrimaryTextWhite.copy(alpha = 0.25f) else DividerSubtle),
          modifier = Modifier.size(46.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(text = client.initials, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = PrimaryTextWhite)
          }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(text = client.clientName, style = MaterialTheme.typography.titleMedium, color = PrimaryTextWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(text = client.displayHandle, style = MaterialTheme.typography.bodyMedium, color = SecondaryTextGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
          if (client.email.isNotBlank()) {
            Text(text = client.email, style = MaterialTheme.typography.bodySmall, color = SecondaryTextGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }

        Box {
          IconButton(onClick = { menuExpanded = true }, modifier = Modifier.testTag("client_menu_${client.id}")) {
            Icon(imageVector = Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_client_actions), tint = PrimaryTextWhite)
          }
          DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier.background(SecondarySurfaceDark),
          ) {
            DropdownMenuItem(
              text = { Text(stringResource(if (isActive) R.string.client_action_open else R.string.client_action_switch), color = PrimaryTextWhite) },
              leadingIcon = { Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = AccentBlue) },
              onClick = { menuExpanded = false; onSwitchClick() },
              modifier = Modifier.testTag("client_menu_switch_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.client_action_profile_setup), color = PrimaryTextWhite) },
              leadingIcon = { Icon(Icons.Outlined.PersonOutline, contentDescription = null, tint = AccentBlue) },
              onClick = { menuExpanded = false; onProfileSetupClick() },
              modifier = Modifier.testTag("client_menu_profile_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.client_action_two_fa_setup), color = PrimaryTextWhite) },
              leadingIcon = { Icon(Icons.Outlined.Security, contentDescription = null, tint = SuccessGreen) },
              onClick = { menuExpanded = false; onTwoFaSetupClick() },
              modifier = Modifier.testTag("client_menu_2fa_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.client_action_edit), color = PrimaryTextWhite) },
              leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null, tint = PrimaryTextWhite) },
              onClick = { menuExpanded = false; onEditClick() },
              modifier = Modifier.testTag("client_menu_edit_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.client_action_details), color = PrimaryTextWhite) },
              leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null, tint = PrimaryTextWhite) },
              onClick = { menuExpanded = false; onDetailsClick() },
              modifier = Modifier.testTag("client_menu_details_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.client_action_export_one), color = SuccessGreen) },
              leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null, tint = SuccessGreen) },
              onClick = { menuExpanded = false; onExportOneClick() },
              modifier = Modifier.testTag("client_menu_export_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(stringResource(R.string.client_action_remove), color = ErrorRed) },
              leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = ErrorRed) },
              onClick = { menuExpanded = false; onRemoveClick() },
              modifier = Modifier.testTag("client_menu_remove_${client.id}"),
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StatusPill(
          text = stringResource(if (isActive) R.string.client_status_active else R.string.client_status_inactive),
          containerColor = if (isActive) AccentBlue.copy(alpha = 0.2f) else SecondarySurfaceDark,
          contentColor = if (isActive) AccentBlue else SecondaryTextGray,
          testTag = "client_active_badge_${client.id}",
        )
        StatusPill(
          text = stringResource(if (client.isConnected) R.string.client_connection_connected else R.string.client_connection_pending),
          containerColor = if (client.isConnected) SuccessGreen.copy(alpha = 0.18f) else SecondarySurfaceDark,
          contentColor = if (client.isConnected) SuccessGreen else SecondaryTextGray,
          testTag = "client_connection_badge_${client.id}",
        )
        StatusPill(
          text = stringResource(if (profileDone) R.string.client_badge_profile_done else R.string.client_badge_profile_pending),
          containerColor = if (profileDone) SuccessGreen.copy(alpha = 0.16f) else BadgeAmber.copy(alpha = 0.14f),
          contentColor = if (profileDone) SuccessGreen else BadgeAmber,
        )
        StatusPill(
          text = stringResource(if (twoFaDone) R.string.client_badge_2fa_done else R.string.client_badge_2fa_pending),
          containerColor = if (twoFaDone) SuccessGreen.copy(alpha = 0.16f) else BadgeAmber.copy(alpha = 0.14f),
          contentColor = if (twoFaDone) SuccessGreen else BadgeAmber,
        )
      }
      Text(
        text = stringResource(R.string.client_isolated_slot, client.processSlot),
        style = MaterialTheme.typography.labelSmall,
        color = SecondaryTextGray,
      )
    }
  }
}

@Composable
private fun StatusPill(
  text: String,
  containerColor: Color,
  contentColor: Color,
  testTag: String? = null,
) {
  Surface(
    color = containerColor,
    shape = RoundedCornerShape(8.dp),
    modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      color = contentColor,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
  }
}

@Composable
private fun RemoveClientConfirmationDialog(
  client: ClientAccount,
  onDismiss: () -> Unit,
  onConfirmRemove: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = SurfaceDark,
    titleContentColor = PrimaryTextWhite,
    textContentColor = SecondaryTextGray,
    title = { Text(text = stringResource(R.string.client_remove_title), style = MaterialTheme.typography.titleMedium) },
    text = { Text(text = stringResource(R.string.client_remove_message, client.clientName, client.username), style = MaterialTheme.typography.bodyMedium) },
    confirmButton = {
      Button(
        onClick = onConfirmRemove,
        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.testTag("confirm_remove_client_button"),
      ) { Text(text = stringResource(R.string.client_remove_confirm), color = PrimaryTextWhite) }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.testTag("cancel_remove_client_button")) {
        Text(text = stringResource(R.string.action_cancel), color = SecondaryTextGray)
      }
    },
    modifier = Modifier.testTag("remove_client_dialog"),
  )
}
