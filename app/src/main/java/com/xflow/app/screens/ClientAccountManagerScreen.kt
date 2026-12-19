package com.xflow.app.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xflow.app.R
import com.xflow.app.data.ClientAccount
import com.xflow.app.ui.theme.AccentBlue
import com.xflow.app.ui.theme.AmoledBlack
import com.xflow.app.ui.theme.DividerSubtle
import com.xflow.app.ui.theme.ErrorRed
import com.xflow.app.ui.theme.HeaderBackground
import com.xflow.app.ui.theme.PrimaryTextWhite
import com.xflow.app.ui.theme.SecondarySurfaceDark
import com.xflow.app.ui.theme.SecondaryTextGray
import com.xflow.app.ui.theme.SuccessGreen
import com.xflow.app.ui.theme.SurfaceDark

@Composable
fun ClientAccountManagerScreen(
  clients: List<ClientAccount>,
  activeClientId: String?,
  onBack: () -> Unit,
  onAddClient: () -> Unit,
  onOpenAutoAccountCreate: () -> Unit = {},
  onSwitchToPrimarySession: () -> Unit,
  onSwitchClient: (ClientAccount) -> Unit,
  onEditClient: (ClientAccount) -> Unit,
  onRemoveClient: (ClientAccount) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  var pendingRemovalClient by remember { mutableStateOf<ClientAccount?>(null) }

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

    Box(
      modifier = Modifier.fillMaxSize(),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier =
          Modifier.fillMaxSize()
            .widthIn(max = 600.dp)
            .windowInsetsPadding(WindowInsets.navigationBars),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        item(key = "primary_session_banner") {
          PrimarySessionBannerCard(
            isPrimaryActive = activeClientId == null,
            onSwitchToPrimary = onSwitchToPrimarySession,
          )
        }

        if (clients.isEmpty()) {
          item(key = "empty_clients_card") {
            EmptyClientListCard(onAddClient = onAddClient)
          }
        } else {
          items(clients, key = { it.id }) { client ->
            ClientProfileCard(
              client = client,
              isActive = client.id == activeClientId,
              onSwitchClick = { onSwitchClient(client) },
              onEditClick = { onEditClient(client) },
              onRemoveClick = { pendingRemovalClient = client },
            )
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
private fun PrimarySessionBannerCard(
  isPrimaryActive: Boolean,
  onSwitchToPrimary: () -> Unit,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border =
      BorderStroke(
        width = 1.dp,
        color = if (isPrimaryActive) AccentBlue else DividerSubtle,
      ),
    modifier = Modifier.fillMaxWidth().testTag("client_primary_banner"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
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
      Surface(
        color = SecondarySurfaceDark,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.size(56.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Outlined.ManageAccounts,
            contentDescription = null,
            tint = AccentBlue,
            modifier = Modifier.size(28.dp),
          )
        }
      }
      Text(
        text = stringResource(R.string.client_empty_title),
        style = MaterialTheme.typography.titleMedium,
        color = PrimaryTextWhite,
        textAlign = TextAlign.Center,
      )
      Text(
        text = stringResource(R.string.client_empty_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = SecondaryTextGray,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Button(
        onClick = onAddClient,
        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.testTag("client_empty_add_button"),
      ) {
        Icon(
          imageVector = Icons.Filled.Add,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.size(6.dp))
        Text(text = stringResource(R.string.client_add_cta), color = PrimaryTextWhite)
      }
    }
  }
}

@Composable
private fun ClientProfileCard(
  client: ClientAccount,
  isActive: Boolean,
  onSwitchClick: () -> Unit,
  onEditClick: () -> Unit,
  onRemoveClick: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    border = BorderStroke(1.dp, if (isActive) AccentBlue else DividerSubtle),
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
        .clickable(onClick = onSwitchClick)
        .testTag("client_card_${client.id}"),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          color = if (isActive) AccentBlue else SecondarySurfaceDark,
          shape = CircleShape,
          border = BorderStroke(1.dp, if (isActive) PrimaryTextWhite.copy(alpha = 0.25f) else DividerSubtle),
          modifier = Modifier.size(48.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = client.initials,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = PrimaryTextWhite,
            )
          }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = client.clientName,
            style = MaterialTheme.typography.titleMedium,
            color = PrimaryTextWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = client.displayHandle,
            style = MaterialTheme.typography.bodyMedium,
            color = SecondaryTextGray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (client.email.isNotBlank()) {
            Text(
              text = client.email,
              style = MaterialTheme.typography.bodySmall,
              color = SecondaryTextGray,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Box {
          IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.testTag("client_menu_${client.id}"),
          ) {
            Icon(
              imageVector = Icons.Filled.MoreVert,
              contentDescription = stringResource(R.string.cd_client_actions),
              tint = PrimaryTextWhite,
            )
          }
          DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier.background(SecondarySurfaceDark),
          ) {
            DropdownMenuItem(
              text = {
                Text(
                  text =
                    stringResource(
                      if (isActive) R.string.client_action_open else R.string.client_action_switch,
                    ),
                  color = PrimaryTextWhite,
                )
              },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.SwapHoriz,
                  contentDescription = null,
                  tint = AccentBlue,
                )
              },
              onClick = {
                menuExpanded = false
                onSwitchClick()
              },
              modifier = Modifier.testTag("client_menu_switch_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(text = stringResource(R.string.client_action_edit), color = PrimaryTextWhite) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.Edit,
                  contentDescription = null,
                  tint = PrimaryTextWhite,
                )
              },
              onClick = {
                menuExpanded = false
                onEditClick()
              },
              modifier = Modifier.testTag("client_menu_edit_${client.id}"),
            )
            DropdownMenuItem(
              text = { Text(text = stringResource(R.string.client_action_remove), color = ErrorRed) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.DeleteOutline,
                  contentDescription = null,
                  tint = ErrorRed,
                )
              },
              onClick = {
                menuExpanded = false
                onRemoveClick()
              },
              modifier = Modifier.testTag("client_menu_remove_${client.id}"),
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StatusPill(
          text =
            stringResource(
              if (isActive) R.string.client_status_active else R.string.client_status_inactive,
            ),
          containerColor = if (isActive) AccentBlue.copy(alpha = 0.2f) else SecondarySurfaceDark,
          contentColor = if (isActive) AccentBlue else SecondaryTextGray,
          testTag = "client_active_badge_${client.id}",
        )
        StatusPill(
          text =
            stringResource(
              if (client.isConnected) R.string.client_connection_connected
              else R.string.client_connection_pending,
            ),
          containerColor =
            if (client.isConnected) SuccessGreen.copy(alpha = 0.18f) else SecondarySurfaceDark,
          contentColor = if (client.isConnected) SuccessGreen else SecondaryTextGray,
          testTag = "client_connection_badge_${client.id}",
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
          text = stringResource(R.string.client_isolated_slot, client.processSlot),
          style = MaterialTheme.typography.labelSmall,
          color = SecondaryTextGray,
        )
      }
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
      style = MaterialTheme.typography.labelMedium,
      fontWeight = FontWeight.SemiBold,
      color = contentColor,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
    title = {
      Text(
        text = stringResource(R.string.client_remove_title),
        style = MaterialTheme.typography.titleMedium,
      )
    },
    text = {
      Text(
        text =
          stringResource(
            R.string.client_remove_message,
            client.clientName,
            client.username,
          ),
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirmRemove,
        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.testTag("confirm_remove_client_button"),
      ) {
        Text(text = stringResource(R.string.client_remove_confirm), color = PrimaryTextWhite)
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("cancel_remove_client_button"),
      ) {
        Text(text = stringResource(R.string.action_cancel), color = SecondaryTextGray)
      }
    },
    modifier = Modifier.testTag("remove_client_dialog"),
  )
}
