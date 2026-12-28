package com.fbflow.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.data.ClientAccount
import com.fbflow.app.data.DrawerExtensionItem
import com.fbflow.app.data.UsernameNormalizer
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.HeaderBackground
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SuccessGreen
import com.fbflow.app.ui.theme.SurfaceDark

@Composable
fun XFlowNavigationDrawerOverlay(
  isOpen: Boolean,
  username: String,
  activeClient: ClientAccount?,
  clientCount: Int,
  extensionItems: List<DrawerExtensionItem> = emptyList(),
  onDismiss: () -> Unit,
  onCopyUsername: () -> Unit,
  onOpenProfile: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenClientManager: () -> Unit,
  onOpenAutoAccountCreate: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = isOpen) {
    onDismiss()
  }

  Box(modifier = modifier.fillMaxSize()) {
    AnimatedVisibility(
      visible = isOpen,
      enter = fadeIn(tween(220)),
      exit = fadeOut(tween(180)),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .clickable(
              interactionSource = remember { MutableInteractionSource() },
              indication = null,
              onClick = onDismiss,
            )
            .testTag("drawer_scrim"),
      )
    }

    AnimatedVisibility(
      visible = isOpen,
      enter = slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(240)),
      exit = slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(200)),
      modifier = Modifier.align(Alignment.CenterStart),
    ) {
      NavigationDrawerContent(
        username = username,
        activeClient = activeClient,
        clientCount = clientCount,
        extensionItems = extensionItems,
        onDismiss = onDismiss,
        onCopyUsername = onCopyUsername,
        onOpenProfile = onOpenProfile,
        onOpenSettings = onOpenSettings,
        onOpenClientManager = onOpenClientManager,
        onOpenAutoAccountCreate = onOpenAutoAccountCreate,
      )
    }
  }
}

@Composable
private fun NavigationDrawerContent(
  username: String,
  activeClient: ClientAccount?,
  clientCount: Int,
  extensionItems: List<DrawerExtensionItem>,
  onDismiss: () -> Unit,
  onCopyUsername: () -> Unit,
  onOpenProfile: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenClientManager: () -> Unit,
  onOpenAutoAccountCreate: () -> Unit,
) {
  val normalizedUsername = UsernameNormalizer.normalize(username)
  val hasUsername = normalizedUsername.isNotEmpty()
  val displayHandle =
    if (hasUsername) UsernameNormalizer.toDisplayHandle(normalizedUsername)
    else stringResource(R.string.drawer_username_unset)
  val avatarText =
    when {
      activeClient != null -> activeClient.initials
      hasUsername -> normalizedUsername.take(2).uppercase()
      else -> "FB"
    }

  var isOtherXExpanded by rememberSaveable { mutableStateOf(false) }

  Surface(
    color = HeaderBackground,
    shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
    border = BorderStroke(1.dp, DividerSubtle),
    modifier =
      Modifier.fillMaxHeight()
        .fillMaxWidth(0.84f)
        .widthIn(max = 336.dp)
        .pointerInput(Unit) {
          detectTapGestures { /* absorb taps inside drawer without blocking or merging child semantics */ }
        }
        .testTag("navigation_drawer"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .windowInsetsPadding(WindowInsets.statusBars)
          .windowInsetsPadding(WindowInsets.navigationBars)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          XLogoMark(modifier = Modifier.size(22.dp))
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium,
            color = PrimaryTextWhite,
          )
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("drawer_close_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.drawer_close_cd),
            tint = SecondaryTextGray,
            modifier = Modifier.size(22.dp),
          )
        }
      }

      // Section 1: Profile
      Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, DividerSubtle),
        modifier = Modifier.fillMaxWidth().testTag("drawer_profile_section"),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              color = if (activeClient != null) AccentBlue else SecondarySurfaceDark,
              shape = CircleShape,
              border =
                BorderStroke(
                  width = 1.5.dp,
                  color = if (activeClient != null) PrimaryTextWhite.copy(alpha = 0.25f) else AccentBlue,
                ),
              modifier = Modifier.size(50.dp).testTag("drawer_profile_avatar"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(
                  text = avatarText,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = PrimaryTextWhite,
                )
              }
            }

            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Surface(
                color = SecondarySurfaceDark,
                shape = RoundedCornerShape(8.dp),
              ) {
                Text(
                  text =
                    if (activeClient != null) {
                      stringResource(R.string.drawer_active_client_label, activeClient.clientName)
                    } else {
                      stringResource(R.string.drawer_primary_session_label)
                    },
                  style = MaterialTheme.typography.labelSmall,
                  color = if (activeClient != null) SuccessGreen else AccentBlue,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
              }

              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onCopyUsername)
                    .padding(vertical = 2.dp)
                    .testTag("drawer_username_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = displayHandle,
                  style = MaterialTheme.typography.titleMedium,
                  color = if (hasUsername) PrimaryTextWhite else SecondaryTextGray,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f).testTag("drawer_username_text"),
                )
                IconButton(
                  onClick = onCopyUsername,
                  modifier = Modifier.testTag("drawer_copy_username_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.drawer_copy_username_cd),
                    tint = AccentBlue,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }

          HorizontalDivider(thickness = 1.dp, color = DividerSubtle)

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(SecondarySurfaceDark)
                .clickable(onClick = onOpenProfile)
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .testTag("drawer_open_profile_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Person,
              contentDescription = null,
              tint = PrimaryTextWhite,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = stringResource(R.string.drawer_view_profile),
              style = MaterialTheme.typography.titleSmall,
              color = PrimaryTextWhite,
              modifier = Modifier.weight(1f),
            )
            Icon(
              imageVector = Icons.Outlined.ChevronRight,
              contentDescription = null,
              tint = SecondaryTextGray,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }

      // Section 2: Other X Menu Items (Expandable & Extensible)
      Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().testTag("drawer_other_x_section"),
      ) {
        Column {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable { isOtherXExpanded = !isOtherXExpanded }
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .testTag("drawer_other_x_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              color = SecondarySurfaceDark,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.size(36.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Outlined.Extension,
                  contentDescription = null,
                  tint = AccentBlue,
                  modifier = Modifier.size(19.dp),
                )
              }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = stringResource(R.string.drawer_other_x_items),
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
              )
              Text(
                text = stringResource(R.string.drawer_other_x_items_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryTextGray,
              )
            }
            Icon(
              imageVector =
                if (isOtherXExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
              contentDescription = null,
              tint = SecondaryTextGray,
              modifier = Modifier.size(20.dp),
            )
          }

          AnimatedVisibility(
            visible = isOtherXExpanded,
            enter = expandVertically(tween(180)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
          ) {
            Column(
              modifier =
                Modifier.fillMaxWidth()
                  .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                  .testTag("drawer_other_x_content"),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
              if (extensionItems.isEmpty()) {
                Text(
                  text = stringResource(R.string.drawer_other_x_empty),
                  style = MaterialTheme.typography.bodySmall,
                  color = SecondaryTextGray,
                  modifier = Modifier.padding(top = 4.dp),
                )
              } else {
                extensionItems.forEach { item ->
                  DrawerMenuItem(
                    icon = item.icon,
                    iconTint = PrimaryTextWhite,
                    title = item.title,
                    subtitle = item.subtitle,
                    onClick = item.onClick,
                    testTag = "drawer_ext_${item.id}",
                  )
                }
              }
            }
          }
        }
      }

      // Section 3: Settings and Privacy
      DrawerMenuItem(
        icon = Icons.Outlined.Settings,
        iconTint = AccentBlue,
        title = stringResource(R.string.drawer_settings_privacy),
        subtitle = stringResource(R.string.drawer_settings_privacy_subtitle),
        onClick = onOpenSettings,
        testTag = "drawer_settings_item",
      )

      // Section 4: Client Account Manager (Completely separate & independent of Settings)
      DrawerMenuItem(
        icon = Icons.Outlined.ManageAccounts,
        iconTint = SuccessGreen,
        title = stringResource(R.string.drawer_client_manager),
        subtitle = stringResource(R.string.drawer_client_manager_subtitle, clientCount),
        onClick = onOpenClientManager,
        testTag = "drawer_client_manager_item",
      )

      // Section 5: Auto Account Create (Separate screen with Single + Bulk modes)
      DrawerMenuItem(
        icon = Icons.Filled.Bolt,
        iconTint = AccentBlue,
        title = stringResource(R.string.drawer_auto_create),
        subtitle = stringResource(R.string.drawer_auto_create_subtitle),
        onClick = onOpenAutoAccountCreate,
        testTag = "drawer_auto_create_item",
      )

      Spacer(modifier = Modifier.height(8.dp))
    }
  }
}

@Composable
private fun DrawerMenuItem(
  icon: ImageVector,
  iconTint: Color,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
  testTag: String,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(16.dp))
          .clickable(onClick = onClick)
          .padding(horizontal = 14.dp, vertical = 14.dp)
          .testTag(testTag),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Surface(
        color = SecondarySurfaceDark,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.size(36.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(19.dp),
          )
        }
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          color = PrimaryTextWhite,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Icon(
        imageVector = Icons.Outlined.ChevronRight,
        contentDescription = null,
        tint = SecondaryTextGray,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}
