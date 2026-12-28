package com.fbflow.app

import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.fbflow.app.data.ClientAccountRepository
import com.fbflow.app.data.UserPreferences
import com.fbflow.app.ui.theme.XFlowTheme
import com.fbflow.app.webview.WebViewErrorState
import com.fbflow.app.webview.XFlowUrls
import com.fbflow.app.webview.XWebViewController
import com.fbflow.app.webview.XWebViewProcessManager
import com.fbflow.app.webview.isNetworkAvailable
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XFlowRobolectricTest {

  @get:Rule val composeTestRule = createComposeRule()

  private fun createTempUserPreferences(name: String): Pair<UserPreferences, File> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "test_${name}_${System.nanoTime()}.preferences_pb")
    val dataStore =
      PreferenceDataStoreFactory.create(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        produceFile = { file },
      )
    return UserPreferences(dataStore) to file
  }

  private fun createTempClientRepository(
    name: String,
    cleanedSlots: MutableList<Int> = mutableListOf(),
  ): Pair<ClientAccountRepository, File> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "clients_${name}_${System.nanoTime()}.json")
    val repo = ClientAccountRepository(storeFile = file) { slot -> cleanedSlots.add(slot) }
    return repo to file
  }

  private fun ensureOnlineNetwork(context: Context) {
    if (!isNetworkAvailable(context)) {
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
      val caps = ShadowNetworkCapabilities.newInstance()
      Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }
  }

  private fun waitForMainCondition(timeoutMillis: Long = 3_000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (!condition() && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      composeTestRule.waitForIdle()
      if (!condition()) {
        Thread.sleep(10L)
      }
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    composeTestRule.waitForIdle()
    assertTrue("Condition still not satisfied after ${timeoutMillis}ms", condition())
  }

  @Test
  fun `branding and package configuration match XFlow specification`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("FBFlow", context.getString(R.string.app_name))
    assertEquals("com.fbflow.app", context.packageName)
    assertEquals(
      ClientSlot1Activity::class.java,
      XWebViewProcessManager.activityClassForSlot(1),
    )
    assertEquals(MainActivity::class.java, XWebViewProcessManager.activityClassForSlot(0))
  }

  @Test
  fun `username and client accounts persist across storage restarts`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val userFile = File(context.filesDir, "persist_user_${System.nanoTime()}.preferences_pb")
    val clientFile = File(context.filesDir, "persist_clients_${System.nanoTime()}.json")
    val cleanedSlots = mutableListOf<Int>()
    val job1 = SupervisorJob()
    val job2 = SupervisorJob()
    try {
      val ds1 =
        PreferenceDataStoreFactory.create(scope = CoroutineScope(job1 + Dispatchers.IO)) {
          userFile
        }
      val prefs1 = UserPreferences(ds1)
      prefs1.saveUsername("  @xflow_tester ")
      assertEquals("xflow_tester", prefs1.usernameFlow.first())
      job1.cancel()
      job1.join()

      val repo1 = ClientAccountRepository(clientFile) { cleanedSlots.add(it) }
      val acme = repo1.addClient("Acme Studio", "@acme_dev", "acme@example.com", "Primary client")
      val beta = repo1.addClient("Beta Media", "@betamedia", "", "")
      assertNotEquals(acme.processSlot, beta.processSlot)
      assertNotEquals(acme.webviewDataSuffix, beta.webviewDataSuffix)
      repo1.setActiveClient(acme.id)
      repo1.updateClientSessionState(acme.id, "https://www.facebook.com/acme_dev", true)

      // Reopen repository from disk
      val ds2 =
        PreferenceDataStoreFactory.create(scope = CoroutineScope(job2 + Dispatchers.IO)) {
          userFile
        }
      assertEquals("xflow_tester", UserPreferences(ds2).usernameFlow.first())
      job2.cancel()
      job2.join()

      val repo2 = ClientAccountRepository(clientFile)
      val restored = repo2.state.value
      assertEquals(2, restored.clients.size)
      assertEquals(acme.id, restored.activeClientId)
      assertEquals("https://www.facebook.com/acme_dev", restored.activeClient?.lastVisitedUrl)
      assertTrue(restored.activeClient?.isConnected == true)

      // Removing Acme cleans only Acme's slot and preserves Beta completely
      val afterRemove =
        ClientAccountRepository(clientFile) { cleanedSlots.add(it) }.removeClient(acme.id)
      assertEquals(listOf(acme.processSlot), cleanedSlots)
      assertEquals(1, afterRemove.clients.size)
      assertEquals(beta.id, afterRemove.clients.first().id)
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun `header profile icon opens drawer copies username expands items and closes via scrim or back`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val (prefs, userFile) = createTempUserPreferences("drawer_user")
    val (repo, clientFile) = createTempClientRepository("drawer_clients")
    runBlocking { prefs.saveUsername("xflow_owner") }

    try {
      val viewModel = XFlowViewModel(prefs, repo)
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitUntil(timeoutMillis = 3_000L) {
        viewModel.uiState.value.username == "xflow_owner"
      }
      composeTestRule.waitForIdle()

      // Tap Profile icon in header -> opens left-side Navigation Drawer
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("navigation_drawer").assertIsDisplayed()
      composeTestRule.onNodeWithTag("drawer_scrim").assertIsDisplayed()
      composeTestRule.onNodeWithTag("drawer_profile_avatar").assertIsDisplayed()
      composeTestRule.onNodeWithText("@xflow_owner").assertIsDisplayed()

      // Copy username inside drawer
      composeTestRule.onNodeWithTag("drawer_copy_username_button").performClick()
      composeTestRule.waitForIdle()
      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      assertEquals("@xflow_owner", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
      assertEquals("Username Copied!", ShadowToast.getTextOfLatestToast())

      // Expand "Other X Menu Items" section
      composeTestRule.onNodeWithTag("drawer_other_x_toggle").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_other_x_content").assertIsDisplayed()

      // Scrim tap closes drawer
      composeTestRule.onNodeWithTag("drawer_scrim").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("navigation_drawer").assertDoesNotExist()

      // Reopen and close via Back
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("navigation_drawer").assertIsDisplayed()
      assertTrue(viewModel.handleSystemBack())
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("navigation_drawer").assertDoesNotExist()

      // Drawer "Open X Profile" closes drawer and navigates to Profile tab
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_open_profile_button").performClick()
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.PROFILE, viewModel.uiState.value.currentTab)
      assertEquals("https://m.facebook.com/xflow_owner", viewModel.webViewController.currentUrl)
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun `settings and privacy opens with expandable categories and live WebView toggles`() {
    val (prefs, userFile) = createTempUserPreferences("settings_user")
    val (repo, clientFile) = createTempClientRepository("settings_clients")
    try {
      val viewModel = XFlowViewModel(prefs, repo)
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_settings_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_cat_web").assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_cat_webview").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_cat_website").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_cat_app").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_cat_other").performScrollTo().assertIsDisplayed()

      // Client Account Manager is NOT inside Settings
      composeTestRule.onNodeWithText("Client Account Manager").assertDoesNotExist()

      // Toggle JavaScript and verify WebView settings update immediately
      assertTrue(viewModel.webViewController.webView?.settings?.javaScriptEnabled == true)
      composeTestRule.onNodeWithTag("settings_toggle_js").performScrollTo().performClick()
      waitForMainCondition {
        !viewModel.uiState.value.appPreferences.jsEnabled
      }
      assertFalse(viewModel.webViewController.webView?.settings?.javaScriptEnabled == true)

      // Expand Other Preferences & Info category -> displays Privacy and About cards
      composeTestRule.onNodeWithTag("settings_cat_other_header").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("settings_privacy_card").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("settings_about_card").performScrollTo().assertIsDisplayed()

      composeTestRule.onNodeWithTag("settings_back_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("settings_screen").assertDoesNotExist()
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun `client account manager supports add edit switch remove with isolated sessions and persistence`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val (prefs, userFile) = createTempUserPreferences("cm_user")
    val cleanedSlots = mutableListOf<Int>()
    val (repo, clientFile) = createTempClientRepository("cm_clients", cleanedSlots)
    try {
      ensureOnlineNetwork(context)
      val viewModel = XFlowViewModel(prefs, repo)
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      // Open Drawer -> Client Account Manager
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_client_manager_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("client_manager_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("client_empty_state").assertIsDisplayed()

      // 1. Add Client 1
      composeTestRule.onNodeWithTag("client_manager_add_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_editor_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("client_name_input").performTextInput("Acme Studio")
      composeTestRule.onNodeWithTag("client_username_input").performTextInput("@acme_dev")
      composeTestRule.onNodeWithTag("client_email_input").performTextInput("acme@example.com")
      composeTestRule.onNodeWithTag("client_save_button").performScrollTo().performClick()

      waitForMainCondition {
        viewModel.uiState.value.clients.size == 1
      }
      val client1 = viewModel.uiState.value.clients[0]
      assertEquals("Acme Studio", client1.clientName)
      assertEquals("acme_dev", client1.username)
      composeTestRule.onNodeWithTag("client_manager_list").performScrollToNode(hasTestTag("client_card_${client1.id}"))
      composeTestRule.onNodeWithTag("client_card_${client1.id}").assertIsDisplayed()

      // 2. Add Client 2
      composeTestRule.onNodeWithTag("client_manager_add_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_name_input").performTextInput("Beta Media")
      composeTestRule.onNodeWithTag("client_username_input").performTextInput("betamedia")
      composeTestRule.onNodeWithTag("client_save_button").performScrollTo().performClick()

      waitForMainCondition {
        viewModel.uiState.value.clients.size == 2
      }
      val client2 = viewModel.uiState.value.clients[1]
      assertNotEquals(client1.processSlot, client2.processSlot)
      assertNotEquals(client1.webviewDataSuffix, client2.webviewDataSuffix)

      // 3. Switch to Client 1 via three-dot menu -> updates active client & loads Client 1 session
      composeTestRule.onNodeWithTag("client_manager_list").performScrollToNode(hasTestTag("client_card_${client1.id}"))
      composeTestRule.onNodeWithTag("client_menu_${client1.id}").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_menu_switch_${client1.id}").performClick()
      waitForMainCondition {
        viewModel.uiState.value.activeClientId == client1.id
      }

      // Commit a session URL under Client 1
      viewModel.webViewController.onPageStarted("https://www.facebook.com/acme_dev")
      viewModel.webViewController.onPageFinished("https://www.facebook.com/acme_dev")
      waitForMainCondition {
        viewModel.uiState.value.activeClient?.lastVisitedUrl == "https://www.facebook.com/acme_dev"
      }

      // Open Drawer -> shows Client 1's handle @acme_dev
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithText("@acme_dev").assertIsDisplayed()

      // Reopen Client Manager and switch to Client 2 -> Client 1's URL is NOT overwritten
      composeTestRule.onNodeWithTag("drawer_client_manager_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_manager_list").performScrollToNode(hasTestTag("client_card_${client2.id}"))
      composeTestRule.onNodeWithTag("client_menu_${client2.id}").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_menu_switch_${client2.id}").performClick()
      waitForMainCondition {
        viewModel.uiState.value.activeClientId == client2.id
      }
      assertEquals(XFlowUrls.HOME, viewModel.uiState.value.clients.first { it.id == client2.id }.lastVisitedUrl)
      viewModel.switchClient(client2, context, activity = null)
      waitForMainCondition {
        viewModel.webViewController.currentUrl == XFlowUrls.HOME
      }
      assertEquals(
        "https://www.facebook.com/acme_dev",
        viewModel.uiState.value.clients.first { it.id == client1.id }.lastVisitedUrl,
      )

      // 4. Edit Client 2
      composeTestRule.onNodeWithTag("header_profile_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("drawer_client_manager_item").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_manager_list").performScrollToNode(hasTestTag("client_card_${client2.id}"))
      composeTestRule.onNodeWithTag("client_menu_${client2.id}").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_menu_edit_${client2.id}").performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("client_name_input").performTextReplacement("Beta Studio")
      composeTestRule.onNodeWithTag("client_save_button").performScrollTo().performClick()
      waitForMainCondition {
        viewModel.uiState.value.clients.any { it.id == client2.id && it.clientName == "Beta Studio" }
      }

      // 5. Remove Client 1 with confirmation dialog -> Client 2 remains untouched
      composeTestRule.onNodeWithTag("client_manager_list").performScrollToNode(hasTestTag("client_card_${client1.id}"))
      composeTestRule.onNodeWithTag("client_menu_${client1.id}").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("client_menu_remove_${client1.id}").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("remove_client_dialog").assertIsDisplayed()
      composeTestRule.onNodeWithTag("confirm_remove_client_button").performClick()
      waitForMainCondition {
        viewModel.uiState.value.clients.size == 1
      }
      assertEquals(listOf(client1.processSlot), cleanedSlots)
      assertEquals(client2.id, viewModel.uiState.value.clients.first().id)

      // Simulate restart with fresh ViewModel on same repository file
      val restartedRepo = ClientAccountRepository(clientFile)
      val restartedVm = XFlowViewModel(prefs, restartedRepo)
      assertEquals(1, restartedVm.uiState.value.clients.size)
      assertEquals("Beta Studio", restartedVm.uiState.value.clients.first().clientName)
      assertEquals(client2.id, restartedVm.uiState.value.activeClientId)
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun `existing home double tap reload 2fa and profile copy behaviors remain intact`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val (prefs, userFile) = createTempUserPreferences("existing_features")
    val (repo, clientFile) = createTempClientRepository("existing_clients")
    var nowMillis = 10_000L
    try {
      ensureOnlineNetwork(context)
      val controller = XWebViewController(timeProvider = { nowMillis })
      val viewModel = XFlowViewModel(prefs, repo, webViewController = controller)
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      // WebView cookies & storage enabled
      val webView = controller.webView
      assertNotNull(webView)
      assertTrue(webView!!.settings.javaScriptEnabled)
      assertTrue(webView.settings.domStorageEnabled)
      assertEquals(WebSettings.LOAD_DEFAULT, webView.settings.cacheMode)
      assertTrue(CookieManager.getInstance().acceptCookie())

      // Home double-tap reload preserves current URL & blocks duplicate reload within 700ms
      controller.onPageStarted("https://m.facebook.com/watch")
      controller.onPageFinished("https://m.facebook.com/watch")
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("nav_tab_home").performTouchInput { doubleClick() }
      composeTestRule.mainClock.advanceTimeBy(500L)
      composeTestRule.waitForIdle()
      assertEquals(1, controller.reloadCount)
      assertEquals("https://m.facebook.com/watch", controller.currentUrl)
      assertTrue(controller.isLoading)

      nowMillis += 200L
      viewModel.onHomeDoubleTap()
      assertEquals(1, controller.reloadCount)

      // Cookie Management tab navigation (Home -> Cookie -> 2FA -> Profile)
      composeTestRule.onNodeWithTag("nav_tab_cookie").performClick()
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.COOKIE, viewModel.uiState.value.currentTab)
      composeTestRule.onNodeWithTag("cookie_management_screen").assertIsDisplayed()

      // 2FA tab navigation
      composeTestRule.onNodeWithTag("nav_tab_2fa").performClick()
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.TWO_FACTOR, viewModel.uiState.value.currentTab)
      assertEquals(XFlowUrls.TWO_FACTOR_SECURITY, controller.currentUrl)

      // Single-tap Home returns to Home cleanly
      composeTestRule.onNodeWithTag("nav_tab_home").performClick()
      composeTestRule.mainClock.advanceTimeBy(500L)
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.HOME, viewModel.uiState.value.currentTab)
      assertEquals(1, controller.reloadCount)

      // Single-tap Profile opens Facebook profile page directly (even without username dialog)
      composeTestRule.onNodeWithTag("nav_tab_profile").performTouchInput { click() }
      composeTestRule.mainClock.advanceTimeBy(500L)
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.PROFILE, viewModel.uiState.value.currentTab)
      assertEquals("https://m.facebook.com/profile.php", controller.currentUrl)

      // Seed c_user UID cookie and return to Home
      CookieManager.getInstance().setCookie("https://m.facebook.com", "c_user=100098765432100; xs=test_xs")
      assertEquals("100098765432100", controller.extractFacebookUid(controller.readSessionCookies()))
      composeTestRule.onNodeWithTag("nav_tab_home").performClick()
      composeTestRule.mainClock.advanceTimeBy(500L)
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.HOME, viewModel.uiState.value.currentTab)

      // Double-tap Profile copies UID and shows UID copy dialog without leaving Home
      composeTestRule.onNodeWithTag("nav_tab_profile").performTouchInput { doubleClick() }
      composeTestRule.mainClock.advanceTimeBy(500L)
      composeTestRule.waitForIdle()
      assertEquals(XFlowTab.HOME, viewModel.uiState.value.currentTab)
      assertTrue(viewModel.uiState.value.isUidDialogVisible)
      composeTestRule.onNodeWithTag("uid_copy_dialog_value").assertIsDisplayed()
      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      assertEquals("100098765432100", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
      assertEquals("UID Copied!", ShadowToast.getTextOfLatestToast())
      viewModel.dismissUidDialog()

      // Activity Bundle state save & restore
      val bundle = Bundle()
      viewModel.onSaveInstanceState(bundle)
      val restoredVm = XFlowViewModel(prefs, repo)
      restoredVm.onRestoreInstanceState(bundle)
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      assertEquals(XFlowTab.HOME, restoredVm.uiState.value.currentTab)

      // Slow-network error + Retry
      controller.onMainFrameError(context, "net::ERR_TIMED_OUT")
      composeTestRule.waitForIdle()
      assertTrue(controller.errorState is WebViewErrorState.LoadFailed)
      composeTestRule.onNodeWithTag("webview_retry_button").performClick()
      composeTestRule.waitForIdle()
      assertEquals(2, controller.reloadCount)
      assertTrue(controller.errorState is WebViewErrorState.None)
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun `webview renderer crash auto recovers once with software fallback then shows retry overlay`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val (prefs, userFile) = createTempUserPreferences("renderer_crash")
    val (repo, clientFile) = createTempClientRepository("renderer_clients")
    try {
      ensureOnlineNetwork(context)
      val controller = XWebViewController()
      val viewModel = XFlowViewModel(prefs, repo, webViewController = controller)
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      val firstView = controller.webView
      assertNotNull(firstView)
      assertEquals(0, controller.webViewGeneration)
      assertFalse(controller.useSoftwareLayerFallback)

      // 1st renderer crash -> auto-recovers silently with fresh WebView & software fallback
      controller.onRendererGone(firstView!!, didCrash = true)
      composeTestRule.waitForIdle()
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      composeTestRule.waitForIdle()

      assertEquals(1, controller.webViewGeneration)
      assertTrue(controller.useSoftwareLayerFallback)
      assertTrue(controller.errorState is WebViewErrorState.None)
      assertNotNull(controller.webView)
      assertNotEquals(firstView, controller.webView)

      // Stale callback from the already-replaced WebView must be ignored
      controller.onRendererGone(firstView, didCrash = true)
      assertEquals(1, controller.webViewGeneration)
      assertTrue(controller.errorState is WebViewErrorState.None)

      // 2nd consecutive crash before page finish -> shows RendererCrashed overlay with Retry
      val secondView = controller.webView!!
      controller.onRendererGone(secondView, didCrash = true)
      composeTestRule.waitForIdle()
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      composeTestRule.waitForIdle()

      assertTrue(controller.errorState is WebViewErrorState.RendererCrashed)
      composeTestRule.onNodeWithTag("webview_retry_button").assertIsDisplayed().performClick()
      composeTestRule.waitForIdle()

      assertEquals(2, controller.webViewGeneration)
      assertTrue(controller.errorState is WebViewErrorState.None)
      assertNotNull(controller.webView)
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }
}
