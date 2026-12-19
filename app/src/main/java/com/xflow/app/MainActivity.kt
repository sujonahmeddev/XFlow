package com.xflow.app

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.DefaultPasswordStore
import com.xflow.app.data.UserPreferences
import com.xflow.app.navigation.XFlowBottomNavigation
import com.xflow.app.navigation.XFlowNavigationDrawerOverlay
import com.xflow.app.navigation.XFlowTopHeader
import com.xflow.app.screens.AutoAccountCreateScreen
import com.xflow.app.screens.ClientAccountManagerScreen
import com.xflow.app.screens.ClientEditorScreen
import com.xflow.app.screens.DefaultPasswordDialog
import com.xflow.app.screens.HomeScreen
import com.xflow.app.screens.ProfileScreen
import com.xflow.app.screens.SettingsScreen
import com.xflow.app.screens.TwoFactorScreen
import com.xflow.app.screens.UsernameConfigDialog
import com.xflow.app.ui.theme.AccentBlue
import com.xflow.app.ui.theme.AmoledBlack
import com.xflow.app.ui.theme.DividerSubtle
import com.xflow.app.ui.theme.HeaderBackground
import com.xflow.app.ui.theme.PrimaryTextWhite
import com.xflow.app.ui.theme.SecondaryTextGray
import com.xflow.app.ui.theme.XFlowTheme
import com.xflow.app.webview.XFlowUrls
import com.xflow.app.webview.XWebViewContainer
import com.xflow.app.webview.XWebViewProcessManager
import com.xflow.app.webview.openInExternalBrowser

open class MainActivity : ComponentActivity() {

  private val viewModel: XFlowViewModel by viewModels {
    XFlowViewModel.Factory(
      userPreferences = UserPreferences.create(applicationContext),
      clientAccountRepository =
        ClientAccountRepository.create(applicationContext) { slot ->
          XWebViewProcessManager.scheduleOrDeleteSlotData(applicationContext, slot)
        },
      defaultPasswordStore = DefaultPasswordStore.create(applicationContext),
    )
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    viewModel.onRestoreInstanceState(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )

    setContent {
      XFlowTheme {
        XFlowApp(viewModel = viewModel)
      }
    }
  }

  override fun onSaveInstanceState(outState: Bundle) {
    super.onSaveInstanceState(outState)
    viewModel.onSaveInstanceState(outState)
  }
}

@Composable
fun XFlowApp(viewModel: XFlowViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val autoCreateState by viewModel.accountCreationController.state.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val activity = context as? Activity
  val lifecycleOwner = LocalLifecycleOwner.current
  val webViewController = viewModel.webViewController

  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> viewModel.onAppResumed()
        Lifecycle.Event.ON_PAUSE,
        Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val shouldInterceptBack =
    uiState.isDefaultPasswordDialogOpen ||
      autoCreateState.isLiveWebViewSheetOpen ||
      uiState.isClientEditorOpen ||
      uiState.isAutoAccountCreateOpen ||
      uiState.isClientManagerOpen ||
      uiState.isSettingsOpen ||
      uiState.isDrawerOpen ||
      webViewController.canGoBack ||
      uiState.currentTab != XFlowTab.HOME

  BackHandler(enabled = shouldInterceptBack) {
    viewModel.handleSystemBack()
  }

  Box(modifier = Modifier.fillMaxSize().background(AmoledBlack)) {
    Column(modifier = Modifier.fillMaxSize()) {
      XFlowTopHeader(
        onProfileMenuClick = { viewModel.openDrawer() },
      )

      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        // Single shared WebView instance preserved across all tab switches and settings navigation
        XWebViewContainer(
          controller = webViewController,
          onRecreateRequested = { webViewController.recoverFromCrash() },
          modifier = Modifier.fillMaxSize(),
        )

        when (uiState.currentTab) {
          XFlowTab.HOME -> HomeScreen()
          XFlowTab.TWO_FACTOR -> TwoFactorScreen()
          XFlowTab.PROFILE -> ProfileScreen()
        }
      }

      XFlowBottomNavigation(
        currentTab = uiState.currentTab,
        onSelectHome = { viewModel.onTabSelected(XFlowTab.HOME) },
        onHomeDoubleTap = { viewModel.onHomeDoubleTap() },
        onSelectTwoFactor = { viewModel.onTabSelected(XFlowTab.TWO_FACTOR) },
        onProfileSingleTap = { viewModel.onProfileSingleTap() },
        onProfileDoubleTap = { viewModel.onProfileDoubleTap(context) },
      )
    }

    XFlowNavigationDrawerOverlay(
      isOpen = uiState.isDrawerOpen,
      username = uiState.effectiveUsername,
      activeClient = uiState.activeClient,
      clientCount = uiState.clients.size,
      onDismiss = { viewModel.closeDrawer() },
      onCopyUsername = { viewModel.onDrawerCopyUsername(context) },
      onOpenProfile = { viewModel.onDrawerOpenProfile() },
      onOpenSettings = { viewModel.openSettings() },
      onOpenClientManager = { viewModel.openClientManager() },
    )

    AnimatedVisibility(
      visible = uiState.isSettingsOpen,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      SettingsScreen(
        username = uiState.username,
        preferences = uiState.appPreferences,
        defaultPasswordStatus = uiState.defaultPasswordStatus,
        onUpdatePreferences = { transform -> viewModel.updateAppPreferences(transform) },
        onBack = { viewModel.closeSettings() },
        onConfigureUsername = { viewModel.showUsernameDialog() },
        onConfigureDefaultPassword = { viewModel.openDefaultPasswordDialog() },
        onClearCache = { webViewController.clearCache(context) },
        onOpenXWebsite = { openInExternalBrowser(context, XFlowUrls.HOME) },
      )
    }

    AnimatedVisibility(
      visible =
        uiState.isClientManagerOpen &&
          !uiState.isClientEditorOpen &&
          !uiState.isAutoAccountCreateOpen,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      ClientAccountManagerScreen(
        clients = uiState.clients,
        activeClientId = uiState.activeClientId,
        onBack = { viewModel.closeClientManager() },
        onAddClient = { viewModel.openAddClient() },
        onOpenAutoAccountCreate = { viewModel.openAutoAccountCreate() },
        onSwitchToPrimarySession = { viewModel.switchToPrimarySession(context, activity) },
        onSwitchClient = { client -> viewModel.switchClient(client, context, activity) },
        onEditClient = { client -> viewModel.openEditClient(client) },
        onRemoveClient = { client -> viewModel.removeClient(client, context, activity) },
      )
    }

    AnimatedVisibility(
      visible = uiState.isAutoAccountCreateOpen && !autoCreateState.isLiveWebViewSheetOpen,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      AutoAccountCreateScreen(
        state = autoCreateState,
        defaultPasswordStatus = uiState.defaultPasswordStatus,
        onBack = { viewModel.closeAutoAccountCreate() },
        onEditDefaultPassword = { viewModel.openDefaultPasswordDialog() },
        onEmailChange = { viewModel.accountCreationController.onEmailChanged(it) },
        onOtpChange = { viewModel.accountCreationController.onOtpChanged(it) },
        onDisplayNameChange = { viewModel.accountCreationController.onDisplayNameChanged(it) },
        onUsernameChange = { viewModel.accountCreationController.onUsernameChanged(it) },
        onRegenerateProfile = { viewModel.accountCreationController.regenerateProfileDraft() },
        onStartCreation = { viewModel.accountCreationController.startAccountCreation(context) },
        onVerifyOtp = { viewModel.accountCreationController.submitOtpVerification(context) },
        onApplyPasswordAndContinue = {
          viewModel.accountCreationController.applyDefaultPasswordAndContinue(context)
        },
        onCheckOrResume = { viewModel.accountCreationController.checkOrResumeCurrentStep(context) },
        onOpenLiveWebView = { viewModel.accountCreationController.openLiveWebViewSheet() },
        onAddToClientManager = { viewModel.openClientEditorFromAutoCreate() },
        onResetFlow = { viewModel.accountCreationController.resetFlow() },
      )
    }

    AnimatedVisibility(
      visible = uiState.isAutoAccountCreateOpen && autoCreateState.isLiveWebViewSheetOpen,
      enter = fadeIn(tween(160)),
      exit = fadeOut(tween(140)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth().testTag("live_verification_banner")) {
        Column {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.auto_create_live_webview_title),
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
              )
              Text(
                text = stringResource(R.string.auto_create_live_webview_hint),
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryTextGray,
              )
            }
            Button(
              onClick = { viewModel.accountCreationController.closeLiveWebViewSheet() },
              colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
              modifier = Modifier.testTag("live_verification_done_button"),
            ) {
              Text(
                text = stringResource(R.string.auto_create_live_webview_done),
                style = MaterialTheme.typography.labelMedium,
                color = PrimaryTextWhite,
              )
            }
          }
          HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
        }
      }
    }

    AnimatedVisibility(
      visible = uiState.isClientEditorOpen,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      ClientEditorScreen(
        existingClient = uiState.editingClient,
        prefillClientName = uiState.prefillClientName,
        prefillUsername = uiState.prefillUsername,
        prefillEmail = uiState.prefillEmail,
        onBack = { viewModel.closeClientEditor() },
        onSaveClient = { name, handle, email, notes ->
          viewModel.saveClient(name, handle, email, notes)
        },
      )
    }

    if (uiState.isDefaultPasswordDialogOpen) {
      DefaultPasswordDialog(
        isAlreadyConfigured = uiState.defaultPasswordStatus.isConfigured,
        initialPassword = uiState.defaultPasswordInitialValue,
        saveError = uiState.defaultPasswordSaveError,
        onDismiss = { viewModel.dismissDefaultPasswordDialog() },
        onSave = { pw -> viewModel.saveDefaultPassword(pw, context) },
        onClear = { viewModel.clearDefaultPassword(context) },
      )
    }

    if (uiState.isUsernameDialogVisible) {
      UsernameConfigDialog(
        initialUsername = uiState.username,
        validationError = uiState.usernameInputError,
        onDismiss = { viewModel.dismissUsernameDialog() },
        onSave = { rawInput -> viewModel.saveUsername(rawInput, context) },
      )
    }
  }
}
