package com.xflow.app

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.xflow.app.data.AutomationProfileDraft
import com.xflow.app.data.BulkClientRepository
import com.xflow.app.data.BulkOtpStatus
import com.xflow.app.data.BulkQueueStatus
import com.xflow.app.data.BulkSheetFormat
import com.xflow.app.data.BulkSpreadsheetCodec
import com.xflow.app.data.ClientAccount
import com.xflow.app.data.ClientAccountRepository
import com.xflow.app.data.EncryptedPayload
import com.xflow.app.data.ExportMode
import com.xflow.app.data.ExportRow
import com.xflow.app.data.ImportParseResult
import com.xflow.app.data.ImportRowStatus
import com.xflow.app.data.PasswordDraftItem
import com.xflow.app.data.RandomPasswordGenerator
import com.xflow.app.data.SecretBox
import com.xflow.app.data.SecretCipherProvider
import com.xflow.app.data.SetupCompletionStatus
import com.xflow.app.data.UserPreferences
import com.xflow.app.data.XFlowBulkDatabase
import com.xflow.app.ui.theme.XFlowTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BulkClientManagementTest {

  @get:Rule val composeTestRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var database: XFlowBulkDatabase
  private lateinit var testCipher: TestAesGcmCipherProvider
  private lateinit var secretBox: SecretBox
  private lateinit var bulkRepo: BulkClientRepository

  private class TestAesGcmCipherProvider : SecretCipherProvider {
    private val key: SecretKey =
      KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()

    override fun encrypt(plaintext: ByteArray): EncryptedPayload {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, key)
      return EncryptedPayload(iv = cipher.iv, ciphertext = cipher.doFinal(plaintext))
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload.iv))
      return cipher.doFinal(payload.ciphertext)
    }
  }

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    database =
      Room.inMemoryDatabaseBuilder(context, XFlowBulkDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    testCipher = TestAesGcmCipherProvider()
    secretBox = SecretBox(testCipher)
    bulkRepo = BulkClientRepository(database.bulkQueueDao(), database.clientMetaDao(), secretBox)
  }

  @After
  fun tearDown() {
    database.close()
  }

  @Test
  fun randomPasswordGenerator_includesRequiredClasses_daySuffix_andUniqueBatch() {
    val batch19 = RandomPasswordGenerator.generateBatch(count = 15, daySuffix = "19")
    assertEquals(15, batch19.size)
    assertEquals(15, batch19.toSet().size)

    batch19.forEach { pw ->
      assertTrue("Must end with -19: $pw", pw.endsWith("-19"))
      val body = pw.substringBeforeLast('-')
      assertTrue("Must start with ASCII letter: $pw", body.first().isLetter())
      assertTrue("Must contain uppercase: $pw", body.any { it.isUpperCase() })
      assertTrue("Must contain lowercase: $pw", body.any { it.isLowerCase() })
      assertTrue("Must contain digit: $pw", body.any { it.isDigit() })
      assertTrue("Must contain special char: $pw", body.any { !it.isLetterOrDigit() })
    }

    val pw20 = RandomPasswordGenerator.generate(daySuffix = "20")
    assertTrue(pw20.endsWith("-20"))
  }

  @Test
  fun spreadsheetCodec_csvImport_classifiesValidDuplicateAndInvalidEmails() {
    val csv =
      """
      Client Email
      alpha@example.com
      beta@example.com
      alpha@example.com
      existing@example.com
      not-an-email
      gamma@example.com
      """.trimIndent()

    val result =
      BulkSpreadsheetCodec.parseImportStream(
        inputStream = ByteArrayInputStream(csv.toByteArray(Charsets.UTF_8)),
        fileName = "clients.csv",
        format = BulkSheetFormat.CSV,
        existingEmails = setOf("existing@example.com"),
      ) as ImportParseResult.Success

    assertTrue(result.skippedHeader)
    assertEquals(6, result.rows.size)
    assertEquals(ImportRowStatus.VALID, result.rows[0].status)
    assertEquals(ImportRowStatus.VALID, result.rows[1].status)
    assertEquals(ImportRowStatus.DUPLICATE_IN_SHEET, result.rows[2].status)
    assertEquals(ImportRowStatus.DUPLICATE_EXISTING, result.rows[3].status)
    assertEquals(ImportRowStatus.INVALID, result.rows[4].status)
    assertEquals(ImportRowStatus.VALID, result.rows[5].status)
  }

  @Test
  fun spreadsheetCodec_xlsxExportAndCsvFormulaDefense_roundTripsColumnsCorrectly() {
    val exportRows =
      listOf(
        ExportRow("1", "Alex Carter", "123456", "Kx@7pL#29-19", "alex@example.com", "c_user=123456; xs=a,b"),
        ExportRow("2", "Jordan Brooks", "=evil", "Mq!4tZ$81-19", "jordan@example.com", "c_user=2; xs=xyz"),
      )

    val xlsxBytes = BulkSpreadsheetCodec.encodeXlsxBytes(exportRows)
    assertTrue(xlsxBytes.isNotEmpty())

    val reparsed =
      BulkSpreadsheetCodec.parseImportStream(
        inputStream = ByteArrayInputStream(xlsxBytes),
        fileName = "export.xlsx",
        format = BulkSheetFormat.XLSX,
        existingEmails = emptySet(),
      ) as ImportParseResult.Success

    // Header row in Column A is "Username", data rows are alexcarter and neutralized '=evil
    assertEquals("123456", reparsed.rows[1].rawEmail)
    assertTrue(reparsed.rows[2].rawEmail.startsWith("'="))

    val csvText = String(BulkSpreadsheetCodec.encodeCsvBytes(exportRows), Charsets.UTF_8)
    assertTrue(csvText.startsWith("UID,Password,Full Cookie"))
    assertTrue(csvText.contains("123456,Kx@7pL#29-19,\"c_user=123456; xs=a,b\""))
    assertTrue(csvText.contains("'=evil,Mq!4tZ\$81-19,c_user=2; xs=xyz"))

    val singleName = BulkSpreadsheetCodec.buildExportFilename(BulkSheetFormat.XLSX, ExportMode.SINGLE, "@alex_dev")
    assertTrue(singleName.startsWith("fbflow_client_alex_dev_") && singleName.endsWith(".xlsx"))
  }

  @Test
  fun roomRepository_encryptsPasswordsAndTotpPerClient_andComputesDashboardStats() = runBlocking {
    val passwords = RandomPasswordGenerator.generateBatch(10, daySuffix = "19")
    val drafts =
      (1..10).map { i ->
        PasswordDraftItem(
          id = "q-$i",
          email = "client$i@example.com",
          profileDraft = AutomationProfileDraft(displayName = "Client $i", username = "client$i"),
          password = passwords[i - 1],
          creationDateDay = "19",
        )
      }

    val inserted = bulkRepo.enqueueDraftBatch(drafts)
    assertEquals(10, inserted)

    // Verify password is NEVER stored in plaintext in Room
    val rawEntity = bulkRepo.getQueueItemEntity("q-1")!!
    assertNotEquals(passwords[0], rawEntity.encryptedPasswordBlob)
    assertFalse(rawEntity.encryptedPasswordBlob.contains(passwords[0]))
    assertEquals(passwords[0], bulkRepo.decryptQueueItemPassword("q-1"))

    // Simulate dashboard state: 4 Completed, 1 Waiting OTP, 1 OTP Sent, 1 Verifying, 2 Pending (Ready), 1 Failed
    (1..4).forEach { i ->
      bulkRepo.linkQueueItemToClient("q-$i", "client-id-$i", "client$i")
    }
    bulkRepo.updateQueueItemState("q-5", queueStatus = BulkQueueStatus.WAITING_OTP, otpStatus = BulkOtpStatus.PENDING)
    bulkRepo.updateQueueItemState("q-6", queueStatus = BulkQueueStatus.OTP_SENT, otpStatus = BulkOtpStatus.OTP_SENT)
    bulkRepo.updateQueueItemState("q-7", queueStatus = BulkQueueStatus.VERIFYING, otpStatus = BulkOtpStatus.PENDING)
    bulkRepo.updateQueueItemState("q-10", queueStatus = BulkQueueStatus.FAILED, lastError = "Network timeout")

    val stats = bulkRepo.dashboardStatsFlow.first()
    assertEquals(10, stats.total)
    assertEquals(4, stats.completed)
    assertEquals(1, stats.processing)
    assertEquals(2, stats.waitingOtp)
    assertEquals(2, stats.pending)
    assertEquals(1, stats.failed)
    assertEquals(40, stats.completedPercent)
    assertEquals(6, stats.remaining)

    // Per-client encrypted 2FA secret isolation
    bulkRepo.saveClientTotpSecret("client-id-1", "client1@example.com", "JBSWY3DPEHPK3PXP", markComplete = true)
    bulkRepo.saveClientTotpSecret("client-id-2", "client2@example.com", "MFRGGZDFMZTWQ2LK", markComplete = false)
    assertEquals("JBSWY3DPEHPK3PXP", bulkRepo.decryptClientTotpSecret("client-id-1"))
    assertEquals("MFRGGZDFMZTWQ2LK", bulkRepo.decryptClientTotpSecret("client-id-2"))
    val meta1 = bulkRepo.clientMetaMapFlow.first()["client-id-1"]!!
    assertEquals(SetupCompletionStatus.COMPLETE, meta1.twoFactorSetupStatus)

    // Export builds only linked/created clients with matching row-by-row password & email
    val clients =
      listOf(
        ClientAccount("client-id-1", "Client 1", "client1", "client1@example.com", processSlot = 1, webviewDataSuffix = "xflow_client_1"),
        ClientAccount("client-id-2", "Client 2", "client2", "client2@example.com", processSlot = 2, webviewDataSuffix = "xflow_client_2"),
      )
    val exportRows = bulkRepo.buildExportRows(clients, targetIds = null)
    assertEquals(2, exportRows.size)
    assertEquals(passwords[0], exportRows[0].password)
    assertEquals("client1@example.com", exportRows[0].email)
    assertEquals(passwords[1], exportRows[1].password)
  }

  @Test
  fun exportCredentials_areEncryptedPreservedAndScopedPerClient() = runBlocking {
    bulkRepo.saveExportCredentials("a", "a@example.com", "password1", "c_user=101; xs=secret")
    bulkRepo.saveExportCredentials("b", "b@example.com", "password2", "c_user=202; xs=other")
    val raw = database.clientMetaDao().getById("a")!!
    assertFalse(raw.encryptedPasswordBlob.contains("password1"))
    assertFalse(raw.encryptedCookieBlob.contains("xs=secret"))
    bulkRepo.saveClientTotpSecret("a", "a@example.com", "JBSWY3DPEHPK3PXP", true)
    bulkRepo.saveExportCredentials("a", "a@example.com", "", "")
    val clients = listOf(
      ClientAccount("a", "A", "101", processSlot = 1, webviewDataSuffix = "slot1"),
      ClientAccount("b", "B", "202", processSlot = 2, webviewDataSuffix = "slot2"),
      ClientAccount("c", "C", "old_username", processSlot = 3, webviewDataSuffix = "slot3"),
    )
    val rows = bulkRepo.buildExportRows(clients, null)
    assertEquals(listOf("101", "202", ""), rows.map { it.username })
    assertEquals(listOf("password1", "password2", ""), rows.map { it.password })
    assertEquals(listOf("c_user=101; xs=secret", "c_user=202; xs=other", ""), rows.map { it.cookie })
    assertEquals(listOf("b"), bulkRepo.buildExportRows(clients, setOf("b")).map { it.clientId })
    try {
      BulkSpreadsheetCodec.encodeCsvBytes(listOf(rows[0].copy(password = "=unsafe")))
      throw AssertionError("CSV must reject formula-like secrets")
    } catch (_: IllegalArgumentException) { }
    assertTrue(BulkSpreadsheetCodec.encodeXlsxBytes(listOf(rows[0].copy(password = "=unsafe"))).isNotEmpty())
  }

  @Test
  fun staleOtpCallbackDoesNotAlterAnotherClient() = runBlocking {
    val drafts = listOf("a", "b").mapIndexed { index, id ->
      PasswordDraftItem(id, "$id@example.com", AutomationProfileDraft(displayName = id, username = id),
        "Password${index + 1}!", "19")
    }
    bulkRepo.enqueueDraftBatch(drafts)
    val items = bulkRepo.queueItemsFlow.first()
    val controller = com.xflow.app.automation.BulkQueueController(
      scope = this, bulkRepository = bulkRepo, clientAccountRepository = null,
      webViewController = com.xflow.app.webview.XWebViewController(),
    )
    controller.openOtpForItem(items.first { it.id == "a" })
    controller.onOtpInputChanged("123456")
    controller.openOtpForItem(items.first { it.id == "b" })
    assertEquals("", controller.state.value.otpInput)
    val before = controller.state.value
    controller.handleOtpResult("a", com.xflow.app.webview.AutomationInspectionResult(
      isAllowedHost = true, filledOtp = true, otpVerifiedByServer = true,
    ))
    assertEquals(before, controller.state.value)
    assertEquals(BulkOtpStatus.NOT_STARTED.name, bulkRepo.getQueueItemEntity("a")!!.otpStatus)
    assertEquals(BulkOtpStatus.NOT_STARTED.name, bulkRepo.getQueueItemEntity("b")!!.otpStatus)
  }

  private fun waitForMainCondition(
    timeoutMillis: Long = 5_000L,
    description: () -> String = { "" },
    condition: () -> Boolean,
  ) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (!condition() && System.currentTimeMillis() < deadline) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      composeTestRule.waitForIdle()
      if (!condition()) {
        Thread.sleep(15L)
      }
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    composeTestRule.waitForIdle()
    assertTrue(
      "Condition still not satisfied after ${timeoutMillis}ms. ${description()}",
      condition(),
    )
  }

  @org.junit.Ignore("X-specific bulk creation UI is disabled pending Facebook implementation")
  @Test
  fun bulkUiFlow_importPasteToPreviewToPasswordGeneratorAndQueue() {
    val storeFile = File(context.cacheDir, "bulk_ui_${UUID.randomUUID()}.json")
    val clientRepo = ClientAccountRepository(storeFile)
    val vm =
      XFlowViewModel(
        userPreferences = UserPreferences.create(context),
        clientAccountRepository = clientRepo,
        bulkClientRepository = bulkRepo,
      )

    composeTestRule.setContent {
      XFlowTheme {
        XFlowApp(viewModel = vm)
      }
    }

    vm.openClientManager()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("client_manager_bulk_import_button").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("bulk_import_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("bulk_import_paste_input")
      .performScrollTo()
      .performTextInput("one@example.com\ntwo@example.com\ninvalid-email\none@example.com")
    composeTestRule.onNodeWithTag("bulk_import_paste_button").performScrollTo().performClick()
    waitForMainCondition(
      description = {
        "route=${vm.bulkWorkspace.state.value.route}, err=${vm.bulkWorkspace.state.value.importError}, rows=${vm.bulkWorkspace.state.value.importRows.size}"
      }
    ) {
      vm.bulkWorkspace.state.value.route == com.xflow.app.data.BulkOverlayRoute.IMPORT_PREVIEW
    }

    composeTestRule.onNodeWithTag("import_preview_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("import_preview_continue_button").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("password_generator_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("pw_gen_enqueue_button").performClick()
    waitForMainCondition(
      description = {
        "route=${vm.bulkWorkspace.state.value.route}, queueSize=${vm.bulkWorkspace.state.value.queueItems.size}"
      }
    ) {
      vm.bulkWorkspace.state.value.route == com.xflow.app.data.BulkOverlayRoute.BULK_QUEUE
    }

    composeTestRule.onNodeWithTag("bulk_queue_screen").assertIsDisplayed()
    storeFile.delete()
  }
}
