package com.fbflow.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.fbflow.app.automation.AccountCreationController
import com.fbflow.app.data.AccountCreationError
import com.fbflow.app.data.AutoCreateMode
import com.fbflow.app.data.BulkOtpStatus
import com.fbflow.app.data.ClientAccountRepository
import com.fbflow.app.data.SingleOtpUiStatus
import com.fbflow.app.data.UserPreferences
import com.fbflow.app.data.XSignupPageState
import com.fbflow.app.ui.theme.XFlowTheme
import com.fbflow.app.webview.AutomationInspectionResult
import com.fbflow.app.webview.XAccountAutomationBridge
import com.fbflow.app.webview.XWebViewController
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SignupNavigationAndOtpFlowTest {

  @get:Rule val composeTestRule = createComposeRule()

  private fun createController(
    testScope: TestScope,
    clientRepo: ClientAccountRepository? = null,
    isOnline: Boolean = true,
  ): Pair<AccountCreationController, XWebViewController> {
    val wvController = XWebViewController()
    val controller =
      AccountCreationController(
        scope = testScope,
        passwordStore = null,
        webViewController = wvController,
        clientAccountRepository = clientRepo,
        networkChecker = { isOnline },
      )
    return controller to wvController
  }

  private fun createTempClientRepository(name: String): Pair<ClientAccountRepository, File> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "nav_clients_${name}_${System.nanoTime()}.json")
    return ClientAccountRepository(storeFile = file) to file
  }

  private fun createTempUserPreferences(name: String): Pair<UserPreferences, File> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.filesDir, "nav_prefs_${name}_${System.nanoTime()}.preferences_pb")
    val dataStore =
      PreferenceDataStoreFactory.create(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        produceFile = { file },
      )
    return UserPreferences(dataStore) to file
  }

  @Test
  fun test1_openLiveViewFromSingleCreate_navigatesToOfficialSignupUrl() = runTest {
    val (controller, wvController) = createController(this)
    val context = ApplicationProvider.getApplicationContext<Context>()

    // Initially on home/login URL
    assertEquals("https://m.facebook.com", wvController.currentUrl)
    controller.openLiveWebViewSheet(context)

    assertTrue(controller.state.value.isLiveWebViewSheetOpen)
    assertEquals(XAccountAutomationBridge.X_SIGNUP_URL, wvController.currentUrl)
    assertEquals(XAccountAutomationBridge.X_SIGNUP_URL, controller.state.value.currentWebViewUrl)
    assertEquals(XSignupPageState.LOADING, controller.state.value.detectedPageState)
    assertEquals(SingleOtpUiStatus.SIGNUP_PAGE_LOADING, controller.state.value.singleOtpStatus)
    assertFalse(controller.state.value.isSignupPageReady)
  }

  @Test
  fun test2_loginPageIsNeverMisclassifiedAsSignupPageOrReady() = runTest {
    val (controller, _) = createController(this)
    // Simulate X showing "Continue with phone / Google / Apple / Email or username"
    val parsed =
      XAccountAutomationBridge.parseInspectionResult(
        """
        {
          "isAllowedHost": true,
          "url": "https://m.facebook.com/reg/",
          "documentReadyState": "complete",
          "pageStage": "LOGIN_PAGE",
          "isLoginPage": true,
          "hasEmailField": true,
          "hasNameField": false,
          "hasBirthDateSelects": false
        }
        """.trimIndent(),
      )
    assertEquals(XSignupPageState.LOGIN_PAGE, parsed.detectedPageState)

    controller.applyInspectionResult(parsed)
    val st = controller.state.value
    assertEquals(XSignupPageState.LOGIN_PAGE, st.detectedPageState)
    assertFalse(st.isSignupPageReady)
    assertTrue(st.hasLoginRedirectError)
    assertEquals(AccountCreationError.LoginPageDetected, st.error)
    assertEquals(SingleOtpUiStatus.VERIFICATION_FAILED, st.singleOtpStatus)
    assertTrue(st.otpStatus != BulkOtpStatus.OTP_SENT)
  }

  @Test
  fun test3_signupPageDetection_classifiesAllEightStatesFromContentAndElements() {
    assertEquals(
      XSignupPageState.LOADING,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/reg/",
        documentReadyState = "loading",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
        bodyTextLength = 0,
      ),
    )
    assertEquals(
      XSignupPageState.LOGIN_PAGE,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/login.php",
        documentReadyState = "complete",
        isLoginPage = true,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = true,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = true,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
      ),
    )
    assertEquals(
      XSignupPageState.SIGNUP_ENTRY,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = true,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
      ),
    )
    assertEquals(
      XSignupPageState.CREATE_ACCOUNT_FORM,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/reg/",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = true,
        hasUsernameField = false,
        hasEmailField = true,
        hasBirthDateSelects = true,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
      ),
    )
    assertEquals(
      XSignupPageState.EMAIL_VERIFICATION_PAGE,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/reg/",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = true,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
      ),
    )
    assertEquals(
      XSignupPageState.OTP_VERIFICATION_PAGE,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/reg/",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = true,
        hasOtpField = true,
        otpConfirmationDetected = true,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
      ),
    )
    assertEquals(
      XSignupPageState.SIGNUP_COMPLETED,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/home.php",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = true,
        looksCompleted = true,
      ),
    )
    assertEquals(
      XSignupPageState.UNSUPPORTED_PAGE,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/watch",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
      ),
    )
  }

  @Test
  fun test4_phoneAndProfileDetailsPreparedWithoutPrematureOtpSent() = runTest {
    val (controller, _) = createController(this)
    controller.onEmailChanged("+8801712345678")
    controller.onDisplayNameChanged("Riley Brooks")
    controller.onUsernameChanged("riley_brooks")

    controller.applyInspectionResult(
      AutomationInspectionResult(
        isAllowedHost = true,
        url = XAccountAutomationBridge.X_SIGNUP_URL,
        documentReadyState = "complete",
        detectedPageState = XSignupPageState.CREATE_ACCOUNT_FORM,
        hasNameField = true,
        hasPhoneField = true,
        hasBirthDateSelects = true,
        hasGenderField = true,
        filledName = true,
        filledPhone = true,
        filledUsername = true,
        filledBirthDate = true,
        filledGender = true,
      ),
    )

    val st = controller.state.value
    assertTrue(st.isSignupPageReady)
    assertEquals(SingleOtpUiStatus.WAITING_FOR_USER_ACTION, st.singleOtpStatus)
    assertTrue(st.filledFieldsSummary.containsAll(listOf("Name", "Phone Number", "Username", "Birth Date", "Gender")))
    assertEquals(BulkOtpStatus.NOT_STARTED, st.otpStatus)
  }

  @Test
  fun test5_emailVerificationAndOtpPagesAreProperlyDetected() = runTest {
    val (controller, _) = createController(this)
    controller.onEmailChanged("+8801712345679")

    // Email verification prompt without OTP input yet MUST NOT say OTP Sent
    controller.applyInspectionResult(
      AutomationInspectionResult(
        isAllowedHost = true,
        url = XAccountAutomationBridge.X_SIGNUP_URL,
        documentReadyState = "complete",
        detectedPageState = XSignupPageState.EMAIL_VERIFICATION_PAGE,
        hasEmailVerificationPrompt = true,
        hasOtpField = false,
        otpConfirmationDetected = false,
      ),
    )
    assertEquals(XSignupPageState.EMAIL_VERIFICATION_PAGE, controller.state.value.detectedPageState)
    assertEquals(SingleOtpUiStatus.WAITING_FOR_USER_ACTION, controller.state.value.singleOtpStatus)
    assertFalse(controller.state.value.isOtpInputActive)
    assertTrue(controller.state.value.otpStatus != BulkOtpStatus.OTP_SENT)

    // Actual OTP verification page activates input & Waiting for OTP
    controller.applyInspectionResult(
      AutomationInspectionResult(
        isAllowedHost = true,
        url = XAccountAutomationBridge.X_SIGNUP_URL,
        documentReadyState = "complete",
        detectedPageState = XSignupPageState.OTP_VERIFICATION_PAGE,
        hasOtpField = true,
        otpConfirmationDetected = true,
      ),
    )
    assertEquals(XSignupPageState.OTP_VERIFICATION_PAGE, controller.state.value.detectedPageState)
    assertEquals(SingleOtpUiStatus.WAITING_FOR_OTP, controller.state.value.singleOtpStatus)
    assertEquals(BulkOtpStatus.OTP_SENT, controller.state.value.otpStatus)
    assertTrue(controller.state.value.isOtpInputActive)
  }

  @Test
  fun test6_and_test7_otpVerificationSucceedsOnlyWhenConfirmedAndFailureAllowsRetry() = runTest {
    val (controller, _) = createController(this)
    val context = ApplicationProvider.getApplicationContext<Context>()
    controller.onEmailChanged("otp@example.com")
    controller.onOtpChanged("654321")

    // Failure case 1: OTP input not visible on X
    controller.handleOtpSubmissionResult(
      AutomationInspectionResult(
        isAllowedHost = true,
        filledOtp = false,
      ),
    )
    assertEquals(SingleOtpUiStatus.VERIFICATION_FAILED, controller.state.value.singleOtpStatus)
    assertEquals(BulkOtpStatus.FAILED, controller.state.value.otpStatus)
    assertFalse(controller.state.value.hasVerifiedOtpInFlow)

    // Failure case 2: X returned error text
    controller.handleOtpSubmissionResult(
      AutomationInspectionResult(
        isAllowedHost = true,
        filledOtp = true,
        pageErrorText = "Incorrect verification code",
      ),
    )
    assertEquals(SingleOtpUiStatus.VERIFICATION_FAILED, controller.state.value.singleOtpStatus)
    assertFalse(controller.state.value.hasVerifiedOtpInFlow)

    // Retry navigation clears error and reloads official signup URL
    controller.retrySignupNavigation(context)
    assertFalse(controller.state.value.hasLoginRedirectError)
    assertEquals(SingleOtpUiStatus.SIGNUP_PAGE_LOADING, controller.state.value.singleOtpStatus)

    // Success case: filledOtp = true with no error & no CAPTCHA
    controller.handleOtpSubmissionResult(
      AutomationInspectionResult(
        isAllowedHost = true,
        filledOtp = true,
        pageErrorText = "",
      ),
    )
    assertEquals(SingleOtpUiStatus.OTP_VERIFIED, controller.state.value.singleOtpStatus)
    assertEquals(BulkOtpStatus.VERIFIED, controller.state.value.otpStatus)
    assertTrue(controller.state.value.hasVerifiedOtpInFlow)
  }

  @Test
  fun test8_webViewRefreshAndNavigationPreserveSingleCreateState() = runTest {
    val (controller, _) = createController(this)
    controller.onEmailChanged("persist@example.com")
    controller.onDisplayNameChanged("Taylor Morgan")
    controller.onOtpChanged("123456")

    controller.openLiveWebViewSheet(ApplicationProvider.getApplicationContext())
    controller.onWebViewPageStarted(XAccountAutomationBridge.X_SIGNUP_URL)
    assertTrue(controller.state.value.isWebViewPageLoading)
    assertEquals(XSignupPageState.LOADING, controller.state.value.detectedPageState)

    controller.refreshLiveWebView()
    assertEquals("persist@example.com", controller.state.value.email)
    assertEquals("Taylor Morgan", controller.state.value.profileDraft.displayName)
    assertEquals("123456", controller.state.value.otpCode)
    assertTrue(controller.state.value.isLiveWebViewSheetOpen)
  }

  @Test
  fun test9_accountNotSavedToClientManagerWithoutConfirmedSignupAndOtpVerification() = runTest {
    val (repo, clientFile) = createTempClientRepository("guard_save")
    try {
      val (controller, _) = createController(this, clientRepo = repo)
      controller.onEmailChanged("+8801712345680")

      // Even if Facebook reports SIGNUP_COMPLETED / /home without OTP verification in this flow, DO NOT save!
      controller.applyInspectionResult(
        AutomationInspectionResult(
          isAllowedHost = true,
          url = "https://m.facebook.com/home.php",
          documentReadyState = "complete",
          detectedPageState = XSignupPageState.SIGNUP_COMPLETED,
          hasAuthenticatedHomeIndicators = true,
          looksCompleted = true,
        ),
      )
      advanceUntilIdle()
      assertEquals(0, repo.state.value.clients.size)
      assertNull(controller.state.value.createdClientId)

      // Now simulate verified OTP -> then completion MUST save to Client Account Manager
      controller.handleOtpSubmissionResult(
        AutomationInspectionResult(
          isAllowedHost = true,
          filledOtp = true,
          pageErrorText = "",
        ),
      )
      controller.applyInspectionResult(
        AutomationInspectionResult(
          isAllowedHost = true,
          url = "https://m.facebook.com/home.php",
          documentReadyState = "complete",
          detectedPageState = XSignupPageState.SIGNUP_COMPLETED,
          hasAuthenticatedHomeIndicators = true,
          looksCompleted = true,
        ),
      )
      advanceUntilIdle()
      val deadline = System.currentTimeMillis() + 2_000L
      while (repo.state.value.clients.isEmpty() && System.currentTimeMillis() < deadline) {
        Thread.sleep(15L)
      }
      assertEquals(1, repo.state.value.clients.size)
      assertEquals("+8801712345680", repo.state.value.clients.first().email)
    } finally {
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }

  @Test
  fun test10_metaBirthdayStepClassificationAndParsing() = runTest {
    val parsedBirthday =
      XAccountAutomationBridge.parseInspectionResult(
        """
        {
          "isAllowedHost": true,
          "url": "https://m.facebook.com/reg/",
          "documentReadyState": "complete",
          "pageStage": "BIRTHDAY_STEP",
          "isLoginPage": false,
          "hasBirthDateSelects": true,
          "filledBirthDate": true,
          "clickedPrimaryAction": true
        }
        """.trimIndent(),
      )
    assertEquals("BIRTHDAY_STEP", parsedBirthday.pageStage)
    assertEquals(XSignupPageState.CREATE_ACCOUNT_FORM, parsedBirthday.detectedPageState)
    assertTrue(parsedBirthday.hasBirthDateSelects)
    assertTrue(parsedBirthday.filledBirthDate)
    assertTrue(parsedBirthday.clickedPrimaryAction)

    assertEquals(
      XSignupPageState.CREATE_ACCOUNT_FORM,
      XAccountAutomationBridge.classifyPageState(
        url = "https://www.meta.com/auth/signup",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
        rawPageStage = "BIRTHDAY_STEP",
      ),
    )
    assertEquals(
      XSignupPageState.CREATE_ACCOUNT_FORM,
      XAccountAutomationBridge.classifyPageState(
        url = "https://www.meta.com/auth/signup",
        documentReadyState = "complete",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
        rawPageStage = "SMS_CHANNEL_STEP",
      ),
    )
  }

  @Test
  fun test11_activeSignupSessionAndNativeTapMetadataParsing() = runTest {
    // Active signup URLs should continue from the current step instead of reloading back to Get started
    assertTrue(XAccountAutomationBridge.isActiveSignupSessionUrl("https://m.facebook.com/caa/reg/"))
    assertTrue(XAccountAutomationBridge.isActiveSignupSessionUrl("https://m.facebook.com/confirmemail.php"))
    assertTrue(XAccountAutomationBridge.isActiveSignupSessionUrl("https://www.meta.com/caa/signup"))
    assertFalse(XAccountAutomationBridge.isActiveSignupSessionUrl("https://m.facebook.com/login.php"))
    assertFalse(XAccountAutomationBridge.isActiveSignupSessionUrl("https://m.facebook.com/home.php"))
    assertFalse(XAccountAutomationBridge.isActiveSignupSessionUrl("https://evil.example.com/reg/"))

    val parsed =
      XAccountAutomationBridge.parseInspectionResult(
        """
        {
          "isAllowedHost": true,
          "url": "https://m.facebook.com/caa/reg/",
          "documentReadyState": "interactive",
          "pageStage": "LANDING",
          "pageHeading": "Get started on Facebook with a Meta Account",
          "tapLabel": "get started",
          "tapX": 180.5,
          "tapY": 420.0,
          "viewportW": 360.0,
          "viewportH": 780.0,
          "clickedCreateAccount": true,
          "clickedPrimaryAction": true
        }
        """.trimIndent(),
      )
    assertEquals("Get started on Facebook with a Meta Account", parsed.pageHeading)
    assertEquals("get started", parsed.tapLabel)
    assertEquals(180.5f, parsed.tapX, 0.01f)
    assertEquals(420.0f, parsed.tapY, 0.01f)
    assertEquals(360.0f, parsed.viewportW, 0.01f)
    assertEquals(780.0f, parsed.viewportH, 0.01f)
    assertEquals(XSignupPageState.SIGNUP_ENTRY, parsed.detectedPageState)
    assertTrue(parsed.clickedCreateAccount)
    assertTrue(parsed.clickedPrimaryAction)

    assertEquals(
      XSignupPageState.CREATE_ACCOUNT_FORM,
      XAccountAutomationBridge.classifyPageState(
        url = "https://m.facebook.com/ig/login_via/app/?lid=test",
        documentReadyState = "interactive",
        isLoginPage = false,
        hasCreateAccountButton = false,
        hasNameField = false,
        hasUsernameField = false,
        hasEmailField = false,
        hasBirthDateSelects = false,
        hasEmailVerificationPrompt = false,
        hasOtpField = false,
        otpConfirmationDetected = false,
        hasPasswordField = false,
        hasAuthenticatedHomeIndicators = false,
        looksCompleted = false,
        rawPageStage = "SAVE_INFO_STEP",
      ),
    )
  }

  @Test
  fun ui_singleCreateOtpCardAndLiveViewShowNavigationControlsAndDebugInfo() {
    val (prefs, userFile) = createTempUserPreferences("ui_nav")
    val (repo, clientFile) = createTempClientRepository("ui_nav")
    try {
      val viewModel = XFlowViewModel(userPreferences = prefs, clientAccountRepository = repo)
      composeTestRule.setContent { XFlowTheme { XFlowApp(viewModel = viewModel) } }
      composeTestRule.waitForIdle()

      viewModel.openAutoAccountCreate(AutoCreateMode.SINGLE)
      composeTestRule.waitForIdle()

      // Verify upgraded OTP Card elements
      composeTestRule.onNodeWithTag("central_otp_resend_instructions").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("central_otp_open_signup_button").performScrollTo().assertIsDisplayed()
      composeTestRule.onNodeWithTag("central_otp_retry_nav_button").performScrollTo().assertIsDisplayed()

      // Simulate Login Page redirect error and open Live View
      viewModel.accountCreationController.applyInspectionResult(
        AutomationInspectionResult(
          isAllowedHost = true,
          url = "https://m.facebook.com/login.php",
          documentReadyState = "complete",
          detectedPageState = XSignupPageState.LOGIN_PAGE,
          isLoginPage = true,
        ),
      )
      composeTestRule.onNodeWithTag("auto_create_open_webview_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("live_verification_banner").assertIsDisplayed()
      composeTestRule.onNodeWithTag("live_view_debug_strip").assertIsDisplayed()
      composeTestRule.onNodeWithTag("live_view_retry_nav_button").assertIsDisplayed()
      composeTestRule.onNodeWithTag("live_view_refresh_button").assertIsDisplayed()
    } finally {
      userFile.delete()
      clientFile.delete()
      File("${clientFile.absolutePath}.lock").delete()
    }
  }
}
