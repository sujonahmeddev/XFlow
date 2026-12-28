package com.fbflow.app.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Web
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.fbflow.app.data.ClientProxyConfig
import com.fbflow.app.data.ClientProxyStore
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.fbflow.app.BuildConfig
import com.fbflow.app.R
import com.fbflow.app.data.AppPreferencesState
import com.fbflow.app.data.DefaultPasswordStatus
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
fun SettingsScreen(
  username: String,
  preferences: AppPreferencesState,
  defaultPasswordStatus: DefaultPasswordStatus = DefaultPasswordStatus(),
  onUpdatePreferences: ((AppPreferencesState) -> AppPreferencesState) -> Unit,
  onBack: () -> Unit,
  onConfigureUsername: () -> Unit,
  onConfigureDefaultPassword: () -> Unit = {},
  onClearCache: () -> Unit,
  onOpenXWebsite: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val normalizedUsername = UsernameNormalizer.normalize(username)
  val hasUsername = normalizedUsername.isNotEmpty()
  val displayHandle = UsernameNormalizer.toDisplayHandle(normalizedUsername)

  var webExpanded by rememberSaveable { mutableStateOf(true) }
  var webViewExpanded by rememberSaveable { mutableStateOf(false) }
  var websiteExpanded by rememberSaveable { mutableStateOf(false) }
  var appExpanded by rememberSaveable { mutableStateOf(true) }
  var automationExpanded by rememberSaveable { mutableStateOf(true) }
  var otherExpanded by rememberSaveable { mutableStateOf(false) }

  Column(
    modifier = modifier.fillMaxSize().background(AmoledBlack).testTag("settings_screen"),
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
            modifier = Modifier.testTag("settings_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.cd_back),
              tint = PrimaryTextWhite,
              modifier = Modifier.size(24.dp),
            )
          }
          Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PrimaryTextWhite,
            modifier = Modifier.padding(start = 4.dp).testTag("settings_screen_title"),
          )
        }
        HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
      }
    }

    Box(
      modifier = Modifier.fillMaxSize(),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // 1. Web Settings
        ExpandableSettingsCategory(
          icon = Icons.Outlined.Language,
          title = stringResource(R.string.settings_cat_web),
          description = stringResource(R.string.settings_cat_web_desc),
          expanded = webExpanded,
          onToggleExpand = { webExpanded = !webExpanded },
          testTag = "settings_cat_web",
        ) {
          SettingsSwitchRow(
            icon = Icons.Outlined.Code,
            title = stringResource(R.string.settings_js_title),
            subtitle = stringResource(R.string.settings_js_subtitle),
            checked = preferences.jsEnabled,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(jsEnabled = enabled) }
            },
            testTag = "settings_toggle_js",
          )
          CategoryDivider()
          SettingsSwitchRow(
            icon = Icons.Outlined.LinkOff,
            title = stringResource(R.string.settings_block_external_title),
            subtitle = stringResource(R.string.settings_block_external_subtitle),
            checked = preferences.blockExternalRedirects,
            onCheckedChange = { blocked ->
              onUpdatePreferences { it.copy(blockExternalRedirects = blocked) }
            },
            testTag = "settings_toggle_block_external",
          )
          CategoryDivider()
          SettingsSwitchRow(
            icon = Icons.Outlined.Security,
            title = stringResource(R.string.settings_safe_browsing_title),
            subtitle = stringResource(R.string.settings_safe_browsing_subtitle),
            checked = preferences.safeBrowsingEnabled,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(safeBrowsingEnabled = enabled) }
            },
            testTag = "settings_toggle_safe_browsing",
          )
        }

        // 2. WebView Settings
        ExpandableSettingsCategory(
          icon = Icons.Outlined.Web,
          title = stringResource(R.string.settings_cat_webview),
          description = stringResource(R.string.settings_cat_webview_desc),
          expanded = webViewExpanded,
          onToggleExpand = { webViewExpanded = !webViewExpanded },
          testTag = "settings_cat_webview",
        ) {
          SettingsSwitchRow(
            icon = Icons.Outlined.Storage,
            title = stringResource(R.string.settings_dom_storage_title),
            subtitle = stringResource(R.string.settings_dom_storage_subtitle),
            checked = preferences.domStorageEnabled,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(domStorageEnabled = enabled) }
            },
            testTag = "settings_toggle_dom_storage",
          )
          CategoryDivider()
          SettingsSwitchRow(
            icon = Icons.Outlined.AspectRatio,
            title = stringResource(R.string.settings_wide_viewport_title),
            subtitle = stringResource(R.string.settings_wide_viewport_subtitle),
            checked = preferences.wideViewportEnabled,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(wideViewportEnabled = enabled) }
            },
            testTag = "settings_toggle_wide_viewport",
          )
          CategoryDivider()
          SettingsActionRow(
            icon = Icons.Outlined.DeleteSweep,
            iconTint = AccentBlue,
            title = stringResource(R.string.settings_clear_cache_title),
            subtitle = stringResource(R.string.settings_clear_cache_subtitle),
            onClick = onClearCache,
            testTag = "settings_clear_cache_row",
          )
          CategoryDivider()
          SettingsActionRow(
            icon = Icons.Outlined.OpenInBrowser,
            iconTint = AccentBlue,
            title = stringResource(R.string.settings_open_x_title),
            subtitle = stringResource(R.string.settings_open_x_subtitle),
            onClick = onOpenXWebsite,
            testTag = "settings_open_x_row",
          )
        }

        // 3. Website Preferences
        ExpandableSettingsCategory(
          icon = Icons.Outlined.Tune,
          title = stringResource(R.string.settings_cat_website),
          description = stringResource(R.string.settings_cat_website_desc),
          expanded = websiteExpanded,
          onToggleExpand = { websiteExpanded = !websiteExpanded },
          testTag = "settings_cat_website",
        ) {
          SettingsSwitchRow(
            icon = Icons.Outlined.History,
            title = stringResource(R.string.settings_restore_session_title),
            subtitle = stringResource(R.string.settings_restore_session_subtitle),
            checked = preferences.restoreLastPageEnabled,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(restoreLastPageEnabled = enabled) }
            },
            testTag = "settings_toggle_restore_session",
          )
          CategoryDivider()
          SettingsSwitchRow(
            icon = Icons.Outlined.PlayCircle,
            title = stringResource(R.string.settings_media_autoplay_title),
            subtitle = stringResource(R.string.settings_media_autoplay_subtitle),
            checked = preferences.mediaAutoplayAllowed,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(mediaAutoplayAllowed = enabled) }
            },
            testTag = "settings_toggle_media_autoplay",
          )
        }

        // 4. App Preferences
        ExpandableSettingsCategory(
          icon = Icons.Outlined.AlternateEmail,
          title = stringResource(R.string.settings_cat_app),
          description = stringResource(R.string.settings_cat_app_desc),
          expanded = appExpanded,
          onToggleExpand = { appExpanded = !appExpanded },
          testTag = "settings_cat_app",
        ) {
          SettingsActionRow(
            icon = Icons.Outlined.AlternateEmail,
            iconTint = if (hasUsername) SuccessGreen else AccentBlue,
            title = stringResource(R.string.settings_username_title),
            subtitle =
              if (hasUsername) {
                stringResource(R.string.settings_username_hint, normalizedUsername)
              } else {
                stringResource(R.string.settings_username_not_set)
              },
            trailingBadge = if (hasUsername) displayHandle else null,
            onClick = onConfigureUsername,
            testTag = "settings_username_row",
          )
          CategoryDivider()
          SettingsSwitchRow(
            icon = Icons.Outlined.Refresh,
            title = stringResource(R.string.settings_double_tap_reload_title),
            subtitle = stringResource(R.string.settings_double_tap_reload_subtitle),
            checked = preferences.doubleTapHomeReloadEnabled,
            onCheckedChange = { enabled ->
              onUpdatePreferences { it.copy(doubleTapHomeReloadEnabled = enabled) }
            },
            testTag = "settings_toggle_double_tap_reload",
          )
        }

        // 5. Account Automation -> Default Password (Separate from Web Settings & Client Sessions)
        ExpandableSettingsCategory(
          icon = Icons.Outlined.Bolt,
          title = stringResource(R.string.settings_cat_automation),
          description = stringResource(R.string.settings_cat_automation_desc),
          expanded = automationExpanded,
          onToggleExpand = { automationExpanded = !automationExpanded },
          testTag = "settings_cat_automation",
        ) {
          SettingsActionRow(
            icon = Icons.Outlined.Lock,
            iconTint = if (defaultPasswordStatus.isConfigured) SuccessGreen else AccentBlue,
            title = stringResource(R.string.settings_default_password_title),
            subtitle =
              if (defaultPasswordStatus.isConfigured) {
                stringResource(R.string.settings_default_password_set, defaultPasswordStatus.length)
              } else {
                stringResource(R.string.settings_default_password_unset)
              },
            trailingBadge =
              stringResource(
                if (defaultPasswordStatus.isConfigured) R.string.settings_default_password_badge_set
                else R.string.settings_default_password_badge_unset,
              ),
            onClick = onConfigureDefaultPassword,
            testTag = "settings_default_password_row",
          )
          CategoryDivider()
          Text(
            text = stringResource(R.string.settings_default_password_note),
            style = MaterialTheme.typography.bodySmall,
            color = SecondaryTextGray,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
          )
        }

        // 6. Other Preferences & Info
        ExpandableSettingsCategory(
          icon = Icons.Outlined.Info,
          title = stringResource(R.string.settings_cat_other),
          description = stringResource(R.string.settings_cat_other_desc),
          expanded = otherExpanded,
          onToggleExpand = { otherExpanded = !otherExpanded },
          testTag = "settings_cat_other",
        ) {
          SettingsInfoRow(
            icon = Icons.Outlined.Verified,
            label = stringResource(R.string.settings_app_name_label),
            value = stringResource(R.string.app_name),
            testTag = "settings_app_name_row",
          )
          CategoryDivider()
          SettingsInfoRow(
            icon = Icons.Outlined.Tag,
            label = stringResource(R.string.settings_app_version_label),
            value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            testTag = "settings_app_version_row",
          )
          CategoryDivider()
          SettingsInfoBlock(
            icon = Icons.Outlined.PrivacyTip,
            title = stringResource(R.string.settings_privacy_title),
            body = stringResource(R.string.settings_privacy_body),
            testTag = "settings_privacy_card",
          )
          CategoryDivider()
          SettingsInfoBlock(
            icon = Icons.Outlined.Info,
            title = stringResource(R.string.settings_about_title),
            body = stringResource(R.string.settings_about_body),
            testTag = "settings_about_card",
          )
        }

        // 7. GB Proxy (Per-Client Sticky Sessions & Auto Country)
        ProxySettingsSection()

        Spacer(modifier = Modifier.height(12.dp))
      }
    }
  }
}

@Composable
private fun ExpandableSettingsCategory(
  icon: ImageVector,
  title: String,
  description: String,
  expanded: Boolean,
  onToggleExpand: () -> Unit,
  testTag: String,
  content: @Composable ColumnScope.() -> Unit,
) {
  Surface(
    color = SurfaceDark,
    shape = RoundedCornerShape(18.dp),
    modifier = Modifier.fillMaxWidth().testTag(testTag),
  ) {
    Column {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onToggleExpand)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("${testTag}_header"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Surface(
          color = SecondarySurfaceDark,
          shape = RoundedCornerShape(11.dp),
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = AccentBlue,
              modifier = Modifier.size(21.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = PrimaryTextWhite,
          )
          Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = SecondaryTextGray,
          )
        }
        Icon(
          imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
          contentDescription = null,
          tint = SecondaryTextGray,
          modifier = Modifier.size(22.dp),
        )
      }

      AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(tween(200)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
          content()
        }
      }
    }
  }
}

@Composable
private fun CategoryDivider() {
  HorizontalDivider(
    thickness = 1.dp,
    color = DividerSubtle,
    modifier = Modifier.padding(horizontal = 16.dp),
  )
}

@Composable
private fun SettingsSwitchRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .toggleable(
          value = checked,
          role = Role.Switch,
          onValueChange = onCheckedChange,
        )
        .padding(horizontal = 16.dp, vertical = 12.dp)
        .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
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
          tint = if (checked) AccentBlue else SecondaryTextGray,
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
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = null,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = PrimaryTextWhite,
          checkedTrackColor = AccentBlue,
          uncheckedThumbColor = SecondaryTextGray,
          uncheckedTrackColor = SecondarySurfaceDark,
        ),
    )
  }
}

@Composable
private fun SettingsActionRow(
  icon: ImageVector,
  iconTint: Color,
  title: String,
  subtitle: String,
  trailingBadge: String? = null,
  onClick: () -> Unit,
  testTag: String,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 14.dp)
        .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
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
      )
    }
    if (trailingBadge != null) {
      Surface(
        color = SecondarySurfaceDark,
        shape = RoundedCornerShape(8.dp),
      ) {
        Text(
          text = trailingBadge,
          style = MaterialTheme.typography.labelMedium,
          color = PrimaryTextWhite,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
      }
    }
    Icon(
      imageVector = Icons.Outlined.ChevronRight,
      contentDescription = null,
      tint = SecondaryTextGray,
      modifier = Modifier.size(20.dp),
    )
  }
}

@Composable
private fun SettingsInfoRow(
  icon: ImageVector,
  label: String,
  value: String,
  testTag: String,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp)
        .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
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
          tint = PrimaryTextWhite,
          modifier = Modifier.size(19.dp),
        )
      }
    }
    Text(
      text = label,
      style = MaterialTheme.typography.titleSmall,
      color = PrimaryTextWhite,
      modifier = Modifier.weight(1f),
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      color = SecondaryTextGray,
    )
  }
}

@Composable
private fun SettingsInfoBlock(
  icon: ImageVector,
  title: String,
  body: String,
  testTag: String,
) {
  Column(
    modifier = Modifier.fillMaxWidth().padding(16.dp).testTag(testTag),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = AccentBlue,
        modifier = Modifier.size(20.dp),
      )
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = PrimaryTextWhite,
      )
    }
    Text(
      text = body,
      style = MaterialTheme.typography.bodySmall,
      color = SecondaryTextGray,
    )
  }
}

@Composable
private fun ProxySettingsSection() {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val proxyStore = remember(context) { ClientProxyStore(context) }
  val savedConfig by proxyStore.configFlow.collectAsState(initial = ClientProxyConfig())

  var expanded by rememberSaveable { mutableStateOf(false) }
  var rawInput by rememberSaveable { mutableStateOf("") }
  var statusText by remember { mutableStateOf<String?>(null) }

  ExpandableSettingsCategory(
    icon = Icons.Outlined.PrivacyTip,
    title = "GB Proxy (Auto Country)",
    description =
      if (savedConfig.isUsable) {
        "Active: ${savedConfig.host}:${savedConfig.port}"
      } else {
        "Tap to configure per-client sticky proxy"
      },
    expanded = expanded,
    onToggleExpand = { expanded = !expanded },
    testTag = "settings_cat_proxy",
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      OutlinedTextField(
        value = rawInput,
        onValueChange = { rawInput = it },
        label = { Text("host:port:user:pass") },
        placeholder = { Text("gw.proxy.com:8000:user:pass") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = {
            val parsed = ClientProxyConfig.parse(rawInput, enabled = true)
            if (parsed == null) {
              statusText = "Invalid proxy format. Use host:port:user:pass"
            } else {
              scope.launch {
                proxyStore.saveConfig(parsed)
                statusText = "Saved! Country & session auto-assigned per client."
              }
            }
          },
          modifier = Modifier.weight(1f),
        ) {
          Text("Save Proxy")
        }
        OutlinedButton(
          onClick = {
            scope.launch {
              proxyStore.clear()
              rawInput = ""
              statusText = "Proxy cleared."
            }
          },
          modifier = Modifier.weight(1f),
        ) {
          Text("Clear")
        }
      }
      if (!statusText.isNullOrBlank()) {
        Text(
          text = statusText.orEmpty(),
          style = MaterialTheme.typography.bodySmall,
          color = SecondaryTextGray,
        )
      }
    }
  }
}
