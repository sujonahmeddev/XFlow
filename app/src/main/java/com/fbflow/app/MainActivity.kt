package com.fbflow.app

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.fbflow.app.data.AutoCreateMode
import com.fbflow.app.data.BulkClientRepository
import com.fbflow.app.data.BulkOverlayRoute
import com.fbflow.app.data.ClientAccountRepository
import com.fbflow.app.data.DefaultPasswordStore
import com.fbflow.app.data.ExportMode
import com.fbflow.app.data.SetupCompletionStatus
import com.fbflow.app.data.UserPreferences
import com.fbflow.app.data.XFlowBulkDatabase
import com.fbflow.app.data.XSignupPageState
import com.fbflow.app.navigation.XFlowBottomNavigation
import com.fbflow.app.navigation.XFlowNavigationDrawerOverlay
import com.fbflow.app.navigation.XFlowTopHeader
import com.fbflow.app.screens.AutoAccountCreateHubScreen
import com.fbflow.app.screens.AutoAccountCreateScreen
import com.fbflow.app.screens.BulkCreateScreen
import com.fbflow.app.screens.BulkDashboardScreen
import com.fbflow.app.screens.BulkImportScreen
import com.fbflow.app.screens.BulkOtpVerificationScreen
import com.fbflow.app.screens.BulkQueueScreen
import com.fbflow.app.screens.ClientAccountManagerScreen
import com.fbflow.app.screens.ClientDetailsScreen
import com.fbflow.app.screens.ClientEditorScreen
import com.fbflow.app.screens.ClientProfileSetupScreen
import com.fbflow.app.screens.ClientTwoFactorSetupScreen
import com.fbflow.app.screens.CookieManagementScreen
import com.fbflow.app.screens.DefaultPasswordDialog
import com.fbflow.app.screens.ExportPreviewScreen
import com.fbflow.app.screens.HomeScreen
import com.fbflow.app.screens.ImportPreviewScreen
import com.fbflow.app.screens.PasswordGeneratorScreen
import com.fbflow.app.screens.ProfileScreen
import com.fbflow.app.screens.SettingsScreen
import com.fbflow.app.screens.TwoFactorScreen
import com.fbflow.app.screens.UidCopyDialog
import com.fbflow.app.screens.UsernameConfigDialog
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.ErrorRed
import com.fbflow.app.ui.theme.HeaderBackground
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SuccessGreen
import com.fbflow.app.ui.theme.XFlowTheme
import com.fbflow.app.webview.XFlowUrls
import com.fbflow.app.webview.XWebViewContainer
import com.fbflow.app.webview.XWebViewProcessManager
import com.fbflow.app.webview.openInExternalBrowser

open class MainActivity : ComponentActivity() {

  private val viewModel: XFlowViewModel by viewModels {
    val db = XFlowBulkDatabase.getInstance(applicationContext)
    XFlowViewModel.Factory(
      userPreferences = UserPreferences.create(applicationContext),
      clientAccountRepository =
        ClientAccountRepository.create(applicationContext) { slot ->
          XWebViewProcessManager.scheduleOrDeleteSlotData(applicationContext, slot)
        },
      defaultPasswordStore = DefaultPasswordStore.create(applicationContext),
      bulkClientRepository =
        BulkClientRepository(
          queueDao = db.bulkQueueDao(),
          metaDao = db.clientMetaDao(),
        ),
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
  val bulkState by viewModel.bulkWorkspace.state.collectAsStateWithLifecycle()
  val bulkAutoState by viewModel.bulkQueueController.state.collectAsStateWithLifecycle()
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
      bulkAutoState.isLiveVerificationOpen ||
      autoCreateState.isLiveWebViewSheetOpen ||
      uiState.isClientEditorOpen ||
      bulkState.route != BulkOverlayRoute.NONE ||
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
          XFlowTab.COOKIE -> {
            val activeLabel =
              uiState.activeClient?.clientName ?: stringResource(R.string.drawer_primary_session_label)
            val isConnected =
              uiState.detectedUid.isNotBlank() ||
                uiState.activeSessionCookies.contains("c_user=") ||
                uiState.activeSessionCookies.contains("xs=")
            CookieManagementScreen(
              activeSessionLabel = activeLabel,
              uid = uiState.detectedUid,
              fullCookie = uiState.activeSessionCookies,
              isConnected = isConnected,
              onRefreshCookies = { viewModel.refreshCookieState() },
              onCopyUid = { viewModel.copyUidToClipboard(context) },
              onCopyFullCookie = { viewModel.copyFullCookieToClipboard(context) },
              onImportCookies = { raw -> viewModel.importCookies(context, raw) },
              onClearCookies = { viewModel.clearCookies(context) },
            )
          }
          XFlowTab.TWO_FACTOR -> TwoFactorScreen()
          XFlowTab.PROFILE -> ProfileScreen()
        }
      }

      XFlowBottomNavigation(
        currentTab = uiState.currentTab,
        onSelectHome = { viewModel.onTabSelected(XFlowTab.HOME) },
        onHomeDoubleTap = { viewModel.onHomeDoubleTap() },
        onSelectCookie = { viewModel.onTabSelected(XFlowTab.COOKIE) },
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
      onOpenAutoAccountCreate = { viewModel.openAutoAccountCreate() },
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
          !uiState.isAutoAccountCreateOpen &&
          bulkState.route == BulkOverlayRoute.NONE,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      ClientAccountManagerScreen(
        clients = uiState.clients,
        activeClientId = uiState.activeClientId,
        clientMetaMap = bulkState.clientMetaMap,
        queueCount = bulkState.queueItems.size,
        searchQuery = bulkState.searchQuery,
        selectedFilter = bulkState.selectedFilter,
        onSearchQueryChange = { viewModel.bulkWorkspace.updateSearchQuery(it) },
        onFilterChange = { viewModel.bulkWorkspace.updateFilter(it) },
        onBack = { viewModel.closeClientManager() },
        onAddClient = { viewModel.openAddClient() },
        onOpenAutoAccountCreate = { viewModel.openAutoAccountCreate() },
        onOpenBulkImport = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_IMPORT) },
        onOpenBulkQueue = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_QUEUE) },
        onOpenBulkDashboard = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_DASHBOARD) },
        onOpenExportAll = {
          viewModel.bulkWorkspace.openExportPreview(ExportMode.ALL_COMPLETED, targetIds = null)
        },
        onOpenExportSelected = { selectedIds ->
          viewModel.bulkWorkspace.openExportPreview(ExportMode.SELECTED, targetIds = selectedIds)
        },
        onSwitchToPrimarySession = { viewModel.switchToPrimarySession(context, activity) },
        onSwitchClient = { client -> viewModel.switchClient(client, context, activity) },
        onOpenProfileSetup = { client -> viewModel.bulkWorkspace.openProfileSetup(client) },
        onOpenTwoFaSetup = { client -> viewModel.bulkWorkspace.openTwoFaSetup(client) },
        onViewClientDetails = { client -> viewModel.bulkWorkspace.openClientDetails(client) },
        onExportSingleClient = { client ->
          viewModel.bulkWorkspace.openExportPreview(ExportMode.SINGLE, targetIds = setOf(client.id))
        },
        onEditClient = { client -> viewModel.openEditClient(client) },
        onRemoveClient = { client -> viewModel.removeClient(client, context, activity) },
      )
    }

    // Bulk Client Creation & Management Screens
    AnimatedVisibility(
      visible =
        bulkState.route != BulkOverlayRoute.NONE &&
          !bulkAutoState.isLiveVerificationOpen &&
          !uiState.isClientEditorOpen,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      val focusedClient = uiState.clients.firstOrNull { it.id == bulkState.focusedClientId }
      val focusedMeta = focusedClient?.let { bulkState.clientMetaMap[it.id] }
      when (bulkState.route) {
        BulkOverlayRoute.BULK_IMPORT ->
          BulkImportScreen(
            importError = bulkState.importError,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onFilePicked = { uri, ctx -> viewModel.bulkWorkspace.importFromDocument(uri, ctx) },
            onPasteSubmitted = { text -> viewModel.bulkWorkspace.importFromPastedText(text, context) },
          )
        BulkOverlayRoute.IMPORT_PREVIEW ->
          ImportPreviewScreen(
            fileName = bulkState.importFileName,
            rows = bulkState.importRows,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onToggleRow = { rowNum -> viewModel.bulkWorkspace.toggleImportRow(rowNum) },
            onRemoveRow = { rowNum -> viewModel.bulkWorkspace.removeImportRow(rowNum) },
            onProceedToPasswords = { viewModel.bulkWorkspace.generatePasswordDraftsForSelectedRows() },
          )
        BulkOverlayRoute.PASSWORD_GENERATOR ->
          PasswordGeneratorScreen(
            drafts = bulkState.passwordDrafts,
            daySuffix = bulkState.generationDaySuffix,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onRegenerateOne = { id -> viewModel.bulkWorkspace.regenerateSingleDraftPassword(id) },
            onRegenerateAll = { viewModel.bulkWorkspace.regenerateAllDraftPasswords() },
            onEnqueueAll = { viewModel.bulkWorkspace.enqueuePasswordDrafts(context) },
          )
        BulkOverlayRoute.BULK_QUEUE ->
          BulkQueueScreen(
            items = bulkState.queueItems,
            automationState = bulkAutoState,
            revealedPasswords = bulkState.revealedQueuePasswords,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onOpenDashboard = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_DASHBOARD) },
            onOpenImport = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_IMPORT) },
            onStartNext = { viewModel.bulkQueueController.startOrNext(context) },
            onPause = { viewModel.bulkQueueController.pauseQueue() },
            onResume = { viewModel.bulkQueueController.resumeQueue(context) },
            onClearDone = { viewModel.bulkWorkspace.clearFinishedQueueItems() },
            onToggleRevealPassword = { id -> viewModel.bulkWorkspace.toggleRevealQueuePassword(id) },
            onEnterOtp = { item -> viewModel.bulkQueueController.openOtpForItem(item) },
            onRetryOtpItem = { item -> viewModel.bulkQueueController.retryOtpForItem(item, context) },
            onRetryItem = { item -> viewModel.bulkQueueController.retryItem(item, context) },
            onCancelItem = { item -> viewModel.bulkQueueController.cancelItem(item.id) },
            onOpenClient = { item ->
              val client = uiState.clients.firstOrNull { it.id == item.linkedClientId }
              if (client != null) {
                viewModel.bulkWorkspace.clearRoute()
                viewModel.switchClient(client, context, activity)
              }
            },
            onViewDetails = { item ->
              val client = uiState.clients.firstOrNull { it.id == item.linkedClientId }
              if (client != null) viewModel.bulkWorkspace.openClientDetails(client)
            },
            onOpenLiveVerification = { viewModel.bulkQueueController.openLiveVerification() },
            onSendActiveOtp = { viewModel.bulkQueueController.sendOtpForActiveClient(context) },
            onOtpChanged = { viewModel.bulkQueueController.onOtpInputChanged(it) },
            onVerifyActiveOtp = { id -> viewModel.bulkQueueController.submitOtpForActiveClient(context, id) },
            onResendActiveOtp = { viewModel.bulkQueueController.resendOtpForActiveClient(context) },
            onCheckActiveCompletion = { viewModel.bulkQueueController.checkAndFinalizeActiveClient(context) },
          )
        BulkOverlayRoute.OTP_VERIFICATION ->
          BulkOtpVerificationScreen(
            state = bulkAutoState,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onSendOtp = { viewModel.bulkQueueController.sendOtpForActiveClient(context) },
            onOtpChanged = { viewModel.bulkQueueController.onOtpInputChanged(it) },
            onVerifyOtp = { id -> viewModel.bulkQueueController.submitOtpForActiveClient(context, id) },
            onResendOtp = { viewModel.bulkQueueController.resendOtpForActiveClient(context) },
            onOpenLiveVerification = { viewModel.bulkQueueController.openLiveVerification() },
            onCheckCompletion = { viewModel.bulkQueueController.checkAndFinalizeActiveClient(context) },
          )
        BulkOverlayRoute.BULK_DASHBOARD ->
          BulkDashboardScreen(
            stats = bulkState.dashboardStats,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onOpenQueue = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_QUEUE) },
            onOpenImport = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_IMPORT) },
            onOpenExportAll = {
              viewModel.bulkWorkspace.openExportPreview(ExportMode.ALL_COMPLETED, targetIds = null)
            },
          )
        BulkOverlayRoute.CLIENT_DETAILS ->
          if (focusedClient != null) {
            ClientDetailsScreen(
              client = focusedClient,
              meta = focusedMeta,
              decryptedPassword = bulkState.focusedClientDecryptedPassword,
              onBack = { viewModel.bulkWorkspace.handleBack() },
              onOpenAccount = {
                viewModel.bulkWorkspace.clearRoute()
                viewModel.switchClient(focusedClient, context, activity)
              },
              onOpenProfileSetup = { viewModel.bulkWorkspace.openProfileSetup(focusedClient) },
              onOpenTwoFaSetup = { viewModel.bulkWorkspace.openTwoFaSetup(focusedClient) },
              onEditClient = { viewModel.openEditClient(focusedClient) },
              onExportSingle = {
                viewModel.bulkWorkspace.openExportPreview(ExportMode.SINGLE, targetIds = setOf(focusedClient.id))
              },
              onRegeneratePassword = { viewModel.bulkWorkspace.regenerateClientPassword(focusedClient) },
              onRemoveClient = {
                viewModel.bulkWorkspace.clearRoute()
                viewModel.removeClient(focusedClient, context, activity)
              },
            )
          }
        BulkOverlayRoute.PROFILE_SETUP ->
          if (focusedClient != null) {
            ClientProfileSetupScreen(
              client = focusedClient,
              meta = focusedMeta,
              onBack = { viewModel.bulkWorkspace.handleBack() },
              onSaveProfile = { name, handle, bio, photoUri, done ->
                viewModel.saveClientProfileUpdates(focusedClient, name, handle, bio, photoUri, done)
              },
              onOpenXProfileSettings = {
                viewModel.bulkWorkspace.clearRoute()
                viewModel.switchClient(focusedClient, context, activity)
              },
            )
          }
        BulkOverlayRoute.TWO_FA_SETUP ->
          if (focusedClient != null) {
            ClientTwoFactorSetupScreen(
              client = focusedClient,
              initialSecret = bulkState.focusedClientDecryptedTotp,
              isTwoFaComplete = focusedMeta?.twoFactorSetupStatus == SetupCompletionStatus.COMPLETE,
              onBack = { viewModel.bulkWorkspace.handleBack() },
              onSaveTotp = { secret, done -> viewModel.bulkWorkspace.saveClientTotpSetup(focusedClient, secret, done) },
              onClearTotp = { viewModel.bulkWorkspace.clearClientTotp(focusedClient) },
              onOpenXTwoFaSettings = {
                viewModel.bulkWorkspace.clearRoute()
                viewModel.switchClient(focusedClient, context, activity)
                viewModel.onTabSelected(XFlowTab.TWO_FACTOR)
              },
            )
          }
        BulkOverlayRoute.EXPORT_PREVIEW ->
          ExportPreviewScreen(
            mode = bulkState.exportMode,
            rows = bulkState.exportRows,
            selectedFormat = bulkState.exportFormat,
            lastExportPath = bulkState.lastExportPath,
            exportError = bulkState.exportError,
            onBack = { viewModel.bulkWorkspace.handleBack() },
            onSelectFormat = { fmt -> viewModel.bulkWorkspace.selectExportFormat(fmt) },
            onPerformExport = { uri, fmt, ctx -> viewModel.bulkWorkspace.performExport(uri, fmt, ctx) },
          )
        BulkOverlayRoute.NONE -> Unit
      }
    }

    AnimatedVisibility(
      visible =
        uiState.isAutoAccountCreateOpen &&
          !autoCreateState.isLiveWebViewSheetOpen &&
          !bulkAutoState.isLiveVerificationOpen &&
          bulkState.route == BulkOverlayRoute.NONE,
      enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(220)) + fadeIn(tween(180)),
      exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(200)) + fadeOut(tween(150)),
      modifier = Modifier.fillMaxSize(),
    ) {
      when (uiState.autoCreateMode) {
        AutoCreateMode.HUB ->
          AutoAccountCreateHubScreen(
            totalClientsCount = uiState.clients.size,
            bulkStats = bulkState.dashboardStats,
            onBack = { viewModel.closeAutoAccountCreate() },
            onSelectSingleCreate = { viewModel.selectAutoCreateMode(AutoCreateMode.SINGLE) },
            onSelectBulkCreate = { viewModel.selectAutoCreateMode(AutoCreateMode.BULK) },
            onOpenClientManager = {
              viewModel.closeAutoAccountCreate()
              viewModel.openClientManager()
            },
          )
        AutoCreateMode.SINGLE ->
          AutoAccountCreateScreen(
            state = autoCreateState,
            defaultPasswordStatus = uiState.defaultPasswordStatus,
            onBack = { viewModel.selectAutoCreateMode(AutoCreateMode.HUB) },
            onEditDefaultPassword = { viewModel.openDefaultPasswordDialog() },
            onEmailChange = { viewModel.accountCreationController.onEmailChanged(it) },
            onOtpChange = { viewModel.accountCreationController.onOtpChanged(it) },
            onRegeneratePassword = { viewModel.accountCreationController.regeneratePassword() },
            onDisplayNameChange = { viewModel.accountCreationController.onDisplayNameChanged(it) },
            onUsernameChange = { viewModel.accountCreationController.onUsernameChanged(it) },
            onRegenerateProfile = { viewModel.accountCreationController.regenerateProfileDraft() },
            onStartCreation = { viewModel.accountCreationController.startAccountCreation(context) },
            onSendOtp = { viewModel.accountCreationController.sendOtpRequest(context) },
            onVerifyOtp = { viewModel.accountCreationController.submitOtpVerification(context) },
            onResendOtp = { viewModel.accountCreationController.resendOtp(context) },
            onApplyPasswordAndContinue = {
              viewModel.accountCreationController.applyDefaultPasswordAndContinue(context)
            },
            onCheckOrResume = { viewModel.accountCreationController.checkOrResumeCurrentStep(context) },
            onOpenLiveWebView = { viewModel.accountCreationController.openLiveWebViewSheet(context) },
            onOpenSignupPage = { viewModel.accountCreationController.openSignupPage(context) },
            onRetryNavigation = { viewModel.accountCreationController.retrySignupNavigation(context) },
            onAddToClientManager = { viewModel.openClientEditorFromAutoCreate() },
            onResetFlow = { viewModel.accountCreationController.resetFlow() },
          )
        AutoCreateMode.BULK ->
          BulkCreateScreen(
            stats = bulkState.dashboardStats,
            bulkAutoState = bulkAutoState,
            onBack = { viewModel.selectAutoCreateMode(AutoCreateMode.HUB) },
            onOpenImport = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_IMPORT) },
            onOpenQueue = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_QUEUE) },
            onOpenDashboard = { viewModel.bulkWorkspace.navigateTo(BulkOverlayRoute.BULK_DASHBOARD) },
            onOpenExportAll = {
              viewModel.bulkWorkspace.openExportPreview(ExportMode.ALL_COMPLETED, targetIds = null)
            },
            onSendOtp = { viewModel.bulkQueueController.sendOtpForActiveClient(context) },
            onOtpChanged = { viewModel.bulkQueueController.onOtpInputChanged(it) },
            onVerifyOtp = { id -> viewModel.bulkQueueController.submitOtpForActiveClient(context, id) },
            onResendOtp = { viewModel.bulkQueueController.resendOtpForActiveClient(context) },
            onOpenLiveVerification = { viewModel.bulkQueueController.openLiveVerification() },
            onCheckCompletion = { viewModel.bulkQueueController.checkAndFinalizeActiveClient(context) },
          )
      }
    }

    AnimatedVisibility(
      visible =
        (uiState.isAutoAccountCreateOpen && autoCreateState.isLiveWebViewSheetOpen) ||
          bulkAutoState.isLiveVerificationOpen,
      enter = fadeIn(tween(160)),
      exit = fadeOut(tween(140)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Surface(color = HeaderBackground, modifier = Modifier.fillMaxWidth().testTag("live_verification_banner")) {
        val isSingleLive = uiState.isAutoAccountCreateOpen && autoCreateState.isLiveWebViewSheetOpen
        val debugUrl =
          if (isSingleLive) {
            autoCreateState.currentWebViewUrl.ifBlank { webViewController.currentUrl }
          } else {
            webViewController.currentUrl
          }
        val detectedState = autoCreateState.detectedPageState
        Column {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = stringResource(R.string.auto_create_live_webview_title),
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryTextWhite,
              )
              Text(
                text = stringResource(R.string.auto_create_live_webview_hint),
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryTextGray,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Button(
              onClick = {
                viewModel.accountCreationController.closeLiveWebViewSheet()
                viewModel.bulkQueueController.closeLiveVerification()
              },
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
          if (isSingleLive) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Surface(
                color = SecondarySurfaceDark,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("live_view_debug_strip"),
              ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                  Text(
                    text = stringResource(R.string.live_view_state_label, detectedState.label),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color =
                      when (detectedState) {
                        XSignupPageState.LOGIN_PAGE,
                        XSignupPageState.UNSUPPORTED_PAGE -> ErrorRed
                        XSignupPageState.SIGNUP_COMPLETED -> SuccessGreen
                        XSignupPageState.LOADING -> SecondaryTextGray
                        else -> AccentBlue
                      },
                  )
                  Text(
                    text = stringResource(R.string.live_view_url_label, debugUrl),
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryTextGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              if (autoCreateState.hasLoginRedirectError || detectedState == XSignupPageState.LOGIN_PAGE) {
                Surface(
                  color = ErrorRed.copy(alpha = 0.16f),
                  shape = RoundedCornerShape(8.dp),
                  border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.6f)),
                  modifier = Modifier.fillMaxWidth().testTag("live_view_login_warning"),
                ) {
                  Text(
                    text = stringResource(R.string.live_view_login_warning),
                    style = MaterialTheme.typography.labelSmall,
                    color = PrimaryTextWhite,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  )
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = { viewModel.accountCreationController.retrySignupNavigation(context) },
                  shape = RoundedCornerShape(10.dp),
                  border = BorderStroke(1.dp, AccentBlue),
                  modifier = Modifier.weight(1f).height(48.dp).testTag("live_view_retry_nav_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = AccentBlue,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.size(4.dp))
                  Text(
                    text = stringResource(R.string.action_retry_navigation),
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                OutlinedButton(
                  onClick = { viewModel.accountCreationController.refreshLiveWebView() },
                  shape = RoundedCornerShape(10.dp),
                  border = BorderStroke(1.dp, DividerSubtle),
                  modifier = Modifier.weight(1f).height(48.dp).testTag("live_view_refresh_button"),
                ) {
                  Text(
                    text = stringResource(R.string.action_refresh),
                    style = MaterialTheme.typography.labelSmall,
                    color = PrimaryTextWhite,
                    maxLines = 1,
                  )
                }
              }
            }
          } else {
            Column(
              modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Surface(
                color = SecondarySurfaceDark,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("live_view_bulk_debug_strip"),
              ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                  val bulkStageLabel =
                    buildString {
                      append(bulkAutoState.activePageStage.ifBlank { "ACTIVE" })
                      if (bulkAutoState.activePageHeading.isNotBlank()) {
                        append(" — ")
                        append(bulkAutoState.activePageHeading)
                      }
                    }
                  Text(
                    text = stringResource(R.string.live_view_state_label, bulkStageLabel),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (bulkAutoState.lastError != null) ErrorRed else AccentBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = stringResource(R.string.live_view_url_label, debugUrl),
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryTextGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  val statusLine = bulkAutoState.lastError ?: bulkAutoState.statusMessage
                  if (statusLine.isNotBlank()) {
                    Text(
                      text = statusLine,
                      style = MaterialTheme.typography.labelSmall,
                      color = if (bulkAutoState.lastError != null) ErrorRed else PrimaryTextWhite,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = { viewModel.bulkQueueController.continueFromLiveView(context) },
                  shape = RoundedCornerShape(10.dp),
                  border = BorderStroke(1.dp, AccentBlue),
                  modifier = Modifier.weight(1f).height(48.dp).testTag("live_view_bulk_run_step_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = AccentBlue,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(modifier = Modifier.size(4.dp))
                  Text(
                    text = stringResource(R.string.live_view_auto_step),
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentBlue,
                    maxLines = 1,
                  )
                }
                OutlinedButton(
                  onClick = { webViewController.reloadCurrentPage(bypassDebounce = true) },
                  shape = RoundedCornerShape(10.dp),
                  border = BorderStroke(1.dp, DividerSubtle),
                  modifier = Modifier.weight(1f).height(48.dp).testTag("live_view_bulk_refresh_button"),
                ) {
                  Text(
                    text = stringResource(R.string.action_refresh),
                    style = MaterialTheme.typography.labelSmall,
                    color = PrimaryTextWhite,
                    maxLines = 1,
                  )
                }
              }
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

    if (uiState.isUidDialogVisible) {
      UidCopyDialog(
        uid = uiState.detectedUid,
        onCopyUid = { viewModel.copyUidToClipboard(context, uiState.detectedUid) },
        onDismiss = { viewModel.dismissUidDialog() },
      )
    }
  }
}
