package com.fbflow.app.data

import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Repository abstracting Room DAOs and Android Keystore SecretBox encryption for the
 * Bulk Client Account Creation & Management system.
 * Never exposes plaintext passwords or TOTP secrets in database entities or logs.
 */
class BulkClientRepository(
  private val queueDao: BulkQueueDao,
  private val metaDao: ClientMetaDao,
  private val secretBox: SecretBox = SecretBox(),
) {

  val queueItemsFlow: Flow<List<BulkQueueItemUi>> =
    queueDao.observeAll().map { entities -> entities.map { it.toUi() } }

  val clientMetaMapFlow: Flow<Map<String, ClientMetaUi>> =
    metaDao.observeAll().map { entities ->
      entities.associate { it.clientId to it.toUi() }
    }

  val dashboardStatsFlow: Flow<BulkDashboardStats> =
    queueItemsFlow.map { items -> computeDashboardStats(items) }

  suspend fun getAllExistingEmails(): Set<String> =
    withContext(Dispatchers.IO) {
      queueDao.getAllOnce().map { it.emailNormalized }.filter { it.isNotBlank() }.toSet()
    }

  suspend fun enqueueDraftBatch(drafts: List<PasswordDraftItem>): Int =
    withContext(Dispatchers.IO) {
      if (drafts.isEmpty()) return@withContext 0
      val batchId = UUID.randomUUID().toString()
      val existingNumbers = queueDao.getMaxClientNumber()
      val existingEmails =
        queueDao.getAllOnce()
          .map { AutomationInputValidator.normalizePhoneNumber(it.emailNormalized).ifBlank { it.emailNormalized } }
          .toSet()
      val now = System.currentTimeMillis()
      var offset = 1
      val entities =
        drafts.mapNotNull { draft ->
          val normalizedPhone = AutomationInputValidator.normalizePhoneNumber(draft.email)
          val normalizedEmail = normalizedPhone.ifBlank { draft.email.trim().lowercase(Locale.US) }
          if (normalizedEmail.isEmpty() || normalizedEmail in existingEmails) {
            return@mapNotNull null
          }
          val encryptedBlob = secretBox.encrypt(draft.password)
          if (encryptedBlob.isBlank()) {
            throw IllegalStateException("Unable to encrypt generated password on this device.")
          }
          val number = existingNumbers + offset
          offset++
          BulkQueueItemEntity(
            id = draft.id,
            clientNumber = number,
            batchId = batchId,
            email = normalizedPhone.ifBlank { draft.email.trim() },
            emailNormalized = normalizedEmail,
            displayName = draft.profileDraft.displayName.trim(),
            username = draft.profileDraft.normalizedUsername,
            birthYear = draft.profileDraft.birthYear,
            birthMonth = draft.profileDraft.birthMonth,
            birthDay = draft.profileDraft.birthDay,
            creationDateDay = RandomPasswordGenerator.normalizeDaySuffix(draft.creationDateDay),
            encryptedPasswordBlob = encryptedBlob,
            queueStatus = BulkQueueStatus.READY.name,
            otpStatus = BulkOtpStatus.NOT_STARTED.name,
            accountCreationStatus = ClientAccountStatus.PENDING.name,
            profileSetupStatus = SetupCompletionStatus.PENDING.name,
            twoFactorSetupStatus = SetupCompletionStatus.PENDING.name,
            linkedClientId = null,
            lastError = "",
            retryCount = 0,
            createdAtMillis = now,
            updatedAtMillis = now,
          )
        }
      if (entities.isNotEmpty()) {
        queueDao.insertAll(entities)
      }
      entities.size
    }

  suspend fun getQueueItemEntity(id: String): BulkQueueItemEntity? =
    withContext(Dispatchers.IO) { queueDao.getById(id) }

  suspend fun getNextReadyQueueItem(): BulkQueueItemUi? =
    withContext(Dispatchers.IO) { queueDao.getNextReady()?.toUi() }

  suspend fun decryptQueueItemPassword(itemId: String): String? =
    withContext(Dispatchers.IO) {
      val entity = queueDao.getById(itemId) ?: return@withContext null
      secretBox.decrypt(entity.encryptedPasswordBlob)
    }

  suspend fun regenerateQueueItemPassword(itemId: String): String? =
    withContext(Dispatchers.IO) {
      val existing = queueDao.getById(itemId) ?: return@withContext null
      val allPasswords =
        queueDao.getAllOnce().mapNotNull { secretBox.decrypt(it.encryptedPasswordBlob) }.toSet()
      val day = RandomPasswordGenerator.currentLocalDaySuffix()
      val freshPassword = RandomPasswordGenerator.generate(daySuffix = day, existingPasswords = allPasswords)
      val encrypted = secretBox.encrypt(freshPassword)
      if (encrypted.isBlank()) return@withContext null
      queueDao.update(
        existing.copy(
          encryptedPasswordBlob = encrypted,
          creationDateDay = day,
          updatedAtMillis = System.currentTimeMillis(),
        )
      )
      existing.linkedClientId?.let { clientId ->
        val meta = metaDao.getById(clientId)
        if (meta != null) {
          metaDao.upsert(
            meta.copy(
              encryptedPasswordBlob = encrypted,
              creationDateDay = day,
              updatedAtMillis = System.currentTimeMillis(),
            )
          )
        }
      }
      freshPassword
    }

  suspend fun updateQueueItemState(
    itemId: String,
    queueStatus: BulkQueueStatus? = null,
    otpStatus: BulkOtpStatus? = null,
    accountCreationStatus: ClientAccountStatus? = null,
    username: String? = null,
    displayName: String? = null,
    linkedClientId: String? = null,
    lastError: String? = null,
    incrementRetry: Boolean = false,
  ): BulkQueueItemUi? =
    withContext(Dispatchers.IO) {
      val existing = queueDao.getById(itemId) ?: return@withContext null
      val updated =
        existing.copy(
          queueStatus = queueStatus?.name ?: existing.queueStatus,
          otpStatus = otpStatus?.name ?: existing.otpStatus,
          accountCreationStatus = accountCreationStatus?.name ?: existing.accountCreationStatus,
          username = username?.let { UsernameNormalizer.normalize(it) }?.ifBlank { existing.username } ?: existing.username,
          displayName = displayName?.trim()?.ifBlank { existing.displayName } ?: existing.displayName,
          linkedClientId = linkedClientId ?: existing.linkedClientId,
          lastError = lastError ?: existing.lastError,
          retryCount = if (incrementRetry) existing.retryCount + 1 else existing.retryCount,
          updatedAtMillis = System.currentTimeMillis(),
        )
      queueDao.update(updated)
      updated.toUi()
    }

  suspend fun pauseActiveQueueItems() =
    withContext(Dispatchers.IO) {
      queueDao.pauseActiveItems(System.currentTimeMillis())
    }

  suspend fun resumePausedQueueItems() =
    withContext(Dispatchers.IO) {
      queueDao.resumePausedItems(System.currentTimeMillis())
    }

  suspend fun removeQueueItem(itemId: String) =
    withContext(Dispatchers.IO) { queueDao.deleteById(itemId) }

  suspend fun clearFinishedQueueItems() =
    withContext(Dispatchers.IO) { queueDao.clearFinished() }

  // region Per-Client Encrypted Metadata

  suspend fun upsertClientMeta(
    clientId: String,
    email: String,
    plainPassword: String? = null,
    encryptedPasswordBlobOverride: String? = null,
    creationDateDay: String = RandomPasswordGenerator.currentLocalDaySuffix(),
    accountStatus: ClientAccountStatus = ClientAccountStatus.CREATED,
    profileSetupStatus: SetupCompletionStatus? = null,
    twoFactorSetupStatus: SetupCompletionStatus? = null,
    bio: String? = null,
    profilePictureUri: String? = null,
  ) =
    withContext(Dispatchers.IO) {
      val existing = metaDao.getById(clientId)
      val now = System.currentTimeMillis()
      val nextPasswordBlob =
        when {
          !encryptedPasswordBlobOverride.isNullOrBlank() -> encryptedPasswordBlobOverride
          !plainPassword.isNullOrBlank() -> secretBox.encrypt(plainPassword)
          else -> existing?.encryptedPasswordBlob.orEmpty()
        }
      val normalizedEmail = email.trim().lowercase(Locale.US)
      val entity =
        ClientMetaEntity(
          clientId = clientId,
          email = email.trim().ifBlank { existing?.email.orEmpty() },
          emailNormalized = normalizedEmail.ifBlank { existing?.emailNormalized.orEmpty() },
          encryptedPasswordBlob = nextPasswordBlob,
          creationDateDay =
            existing?.creationDateDay?.ifBlank { RandomPasswordGenerator.normalizeDaySuffix(creationDateDay) }
              ?: RandomPasswordGenerator.normalizeDaySuffix(creationDateDay),
          accountStatus = accountStatus.name,
          profileSetupStatus = (profileSetupStatus?.name ?: existing?.profileSetupStatus)
            ?: SetupCompletionStatus.PENDING.name,
          twoFactorSetupStatus = (twoFactorSetupStatus?.name ?: existing?.twoFactorSetupStatus)
            ?: SetupCompletionStatus.PENDING.name,
          encryptedTotpSecretBlob = existing?.encryptedTotpSecretBlob.orEmpty(),
          bio = bio ?: existing?.bio.orEmpty(),
          profilePictureUri = profilePictureUri ?: existing?.profilePictureUri.orEmpty(),
          uid = existing?.uid.orEmpty(),
          encryptedCookieBlob = existing?.encryptedCookieBlob.orEmpty(),
          createdAtMillis = existing?.createdAtMillis ?: now,
          updatedAtMillis = now,
        )
      metaDao.upsert(entity)
    }

  suspend fun saveClientSessionCredentials(
    clientId: String,
    uid: String,
    fullCookie: String,
  ) =
    withContext(Dispatchers.IO) {
      val cleanUid = uid.trim()
      val cleanCookie = fullCookie.trim()
      if (cleanUid.isEmpty() && cleanCookie.isEmpty()) return@withContext
      val existing = metaDao.getById(clientId)
      val now = System.currentTimeMillis()
      val nextCookieBlob =
        if (cleanCookie.isNotEmpty()) secretBox.encrypt(cleanCookie).ifBlank { existing?.encryptedCookieBlob.orEmpty() }
        else existing?.encryptedCookieBlob.orEmpty()
      metaDao.upsert(
        ClientMetaEntity(
          clientId = clientId,
          email = existing?.email.orEmpty(),
          emailNormalized = existing?.emailNormalized.orEmpty(),
          encryptedPasswordBlob = existing?.encryptedPasswordBlob.orEmpty(),
          creationDateDay = existing?.creationDateDay.orEmpty(),
          accountStatus = existing?.accountStatus ?: ClientAccountStatus.CREATED.name,
          profileSetupStatus = existing?.profileSetupStatus ?: SetupCompletionStatus.PENDING.name,
          twoFactorSetupStatus = existing?.twoFactorSetupStatus ?: SetupCompletionStatus.PENDING.name,
          encryptedTotpSecretBlob = existing?.encryptedTotpSecretBlob.orEmpty(),
          bio = existing?.bio.orEmpty(),
          profilePictureUri = existing?.profilePictureUri.orEmpty(),
          uid = cleanUid.ifBlank { existing?.uid.orEmpty() },
          encryptedCookieBlob = nextCookieBlob,
          createdAtMillis = existing?.createdAtMillis ?: now,
          updatedAtMillis = now,
        )
      )
    }

  suspend fun linkQueueItemToClient(
    queueItemId: String,
    clientId: String,
    finalUsername: String,
  ) =
    withContext(Dispatchers.IO) {
      val item = queueDao.getById(queueItemId) ?: return@withContext
      val normalizedUser = UsernameNormalizer.normalize(finalUsername).ifBlank { item.username }
      val now = System.currentTimeMillis()
      queueDao.update(
        item.copy(
          username = normalizedUser,
          queueStatus = BulkQueueStatus.COMPLETED.name,
          otpStatus = BulkOtpStatus.VERIFIED.name,
          accountCreationStatus = ClientAccountStatus.CREATED.name,
          linkedClientId = clientId,
          lastError = "",
          updatedAtMillis = now,
        )
      )
      upsertClientMeta(
        clientId = clientId,
        email = item.email,
        encryptedPasswordBlobOverride = item.encryptedPasswordBlob,
        creationDateDay = item.creationDateDay,
        accountStatus = ClientAccountStatus.CREATED,
      )
    }

  suspend fun decryptClientPassword(clientId: String): String? =
    withContext(Dispatchers.IO) {
      val meta = metaDao.getById(clientId) ?: return@withContext null
      secretBox.decrypt(meta.encryptedPasswordBlob)
    }

  suspend fun saveClientTotpSecret(
    clientId: String,
    email: String,
    rawSecret: String,
    markComplete: Boolean,
  ) =
    withContext(Dispatchers.IO) {
      val existing = metaDao.getById(clientId)
      val clean = rawSecret.trim()
      val encrypted = if (clean.isEmpty()) "" else secretBox.encrypt(clean)
      val now = System.currentTimeMillis()
      val nextStatus =
        when {
          clean.isEmpty() -> SetupCompletionStatus.PENDING.name
          markComplete -> SetupCompletionStatus.COMPLETE.name
          else -> existing?.twoFactorSetupStatus ?: SetupCompletionStatus.PENDING.name
        }
      metaDao.upsert(
        ClientMetaEntity(
          clientId = clientId,
          email = existing?.email?.ifBlank { email.trim() } ?: email.trim(),
          emailNormalized = existing?.emailNormalized?.ifBlank { email.trim().lowercase(Locale.US) }
            ?: email.trim().lowercase(Locale.US),
          encryptedPasswordBlob = existing?.encryptedPasswordBlob.orEmpty(),
          creationDateDay = existing?.creationDateDay.orEmpty(),
          accountStatus = existing?.accountStatus ?: ClientAccountStatus.CREATED.name,
          profileSetupStatus = existing?.profileSetupStatus ?: SetupCompletionStatus.PENDING.name,
          twoFactorSetupStatus = nextStatus,
          encryptedTotpSecretBlob = encrypted,
          bio = existing?.bio.orEmpty(),
          profilePictureUri = existing?.profilePictureUri.orEmpty(),
          uid = existing?.uid.orEmpty(),
          encryptedCookieBlob = existing?.encryptedCookieBlob.orEmpty(),
          createdAtMillis = existing?.createdAtMillis ?: now,
          updatedAtMillis = now,
        )
      )
      syncQueueSetupStatus(clientId, twoFaStatus = SetupCompletionStatus.valueOf(nextStatus))
    }

  suspend fun decryptClientTotpSecret(clientId: String): String? =
    withContext(Dispatchers.IO) {
      val meta = metaDao.getById(clientId) ?: return@withContext null
      secretBox.decrypt(meta.encryptedTotpSecretBlob)
    }

  suspend fun updateClientProfileSetup(
    clientId: String,
    email: String,
    bio: String,
    profilePictureUri: String,
    markComplete: Boolean,
  ) =
    withContext(Dispatchers.IO) {
      val existing = metaDao.getById(clientId)
      val now = System.currentTimeMillis()
      val nextStatus =
        if (markComplete) SetupCompletionStatus.COMPLETE.name else SetupCompletionStatus.PENDING.name
      metaDao.upsert(
        ClientMetaEntity(
          clientId = clientId,
          email = existing?.email?.ifBlank { email.trim() } ?: email.trim(),
          emailNormalized = existing?.emailNormalized?.ifBlank { email.trim().lowercase(Locale.US) }
            ?: email.trim().lowercase(Locale.US),
          encryptedPasswordBlob = existing?.encryptedPasswordBlob.orEmpty(),
          creationDateDay = existing?.creationDateDay.orEmpty(),
          accountStatus = existing?.accountStatus ?: ClientAccountStatus.CREATED.name,
          profileSetupStatus = nextStatus,
          twoFactorSetupStatus = existing?.twoFactorSetupStatus ?: SetupCompletionStatus.PENDING.name,
          encryptedTotpSecretBlob = existing?.encryptedTotpSecretBlob.orEmpty(),
          bio = bio.trim(),
          profilePictureUri = profilePictureUri,
          uid = existing?.uid.orEmpty(),
          encryptedCookieBlob = existing?.encryptedCookieBlob.orEmpty(),
          createdAtMillis = existing?.createdAtMillis ?: now,
          updatedAtMillis = now,
        )
      )
      syncQueueSetupStatus(clientId, profileStatus = SetupCompletionStatus.valueOf(nextStatus))
    }

  suspend fun deleteClientMeta(clientId: String) =
    withContext(Dispatchers.IO) { metaDao.deleteById(clientId) }

  suspend fun buildExportRows(
    clients: List<ClientAccount>,
    targetIds: Set<String>?,
    activeClientId: String? = null,
    liveUid: String = "",
    liveCookie: String = "",
  ): List<ExportRow> =
    withContext(Dispatchers.IO) {
      clients.mapNotNull { client ->
        if (targetIds != null && client.id !in targetIds) return@mapNotNull null
        val meta = metaDao.getById(client.id)
        val status =
          meta?.accountStatus?.let { parseEnum(it, ClientAccountStatus.CREATED) }
            ?: ClientAccountStatus.CREATED
        if (status != ClientAccountStatus.CREATED) return@mapNotNull null
        val decryptedPassword = meta?.let { secretBox.decrypt(it.encryptedPasswordBlob) }.orEmpty()
        val storedCookie = meta?.let { secretBox.decrypt(it.encryptedCookieBlob) }.orEmpty()
        val isActive = activeClientId != null && activeClientId == client.id
        val resolvedCookie = if (isActive && liveCookie.isNotBlank()) liveCookie else storedCookie
        val resolvedUid =
          when {
            isActive && liveUid.isNotBlank() -> liveUid
            !meta?.uid.isNullOrBlank() -> meta!!.uid
            client.username.all { it.isDigit() } && client.username.isNotBlank() -> client.username
            else -> ""
          }
        ExportRow(
          clientId = client.id,
          clientName = client.clientName,
          uid = resolvedUid,
          password = decryptedPassword,
          fullCookie = resolvedCookie,
          username = client.username,
          email = client.email.ifBlank { meta?.email.orEmpty() },
        )
      }
    }

  private suspend fun syncQueueSetupStatus(
    clientId: String,
    profileStatus: SetupCompletionStatus? = null,
    twoFaStatus: SetupCompletionStatus? = null,
  ) {
    val all = queueDao.getAllOnce()
    val linked = all.firstOrNull { it.linkedClientId == clientId } ?: return
    queueDao.update(
      linked.copy(
        profileSetupStatus = profileStatus?.name ?: linked.profileSetupStatus,
        twoFactorSetupStatus = twoFaStatus?.name ?: linked.twoFactorSetupStatus,
        updatedAtMillis = System.currentTimeMillis(),
      )
    )
  }

  // endregion

  private fun BulkQueueItemEntity.toUi(): BulkQueueItemUi =
    BulkQueueItemUi(
      id = id,
      clientNumber = clientNumber,
      batchId = batchId,
      email = email,
      displayName = displayName,
      username = username,
      birthYear = birthYear,
      birthMonth = birthMonth,
      birthDay = birthDay,
      creationDateDay = creationDateDay,
      hasPassword = encryptedPasswordBlob.isNotBlank(),
      queueStatus = parseEnum(queueStatus, BulkQueueStatus.READY),
      otpStatus = parseEnum(otpStatus, BulkOtpStatus.NOT_STARTED),
      accountCreationStatus = parseEnum(accountCreationStatus, ClientAccountStatus.PENDING),
      profileSetupStatus = parseEnum(profileSetupStatus, SetupCompletionStatus.PENDING),
      twoFactorSetupStatus = parseEnum(twoFactorSetupStatus, SetupCompletionStatus.PENDING),
      linkedClientId = linkedClientId,
      lastError = lastError,
      failReason = failReason,
      retryCount = retryCount,
      lastStepTimestamp = lastStepTimestamp,
      createdAtMillis = createdAtMillis,
      updatedAtMillis = updatedAtMillis,
    )

  private fun ClientMetaEntity.toUi(): ClientMetaUi =
    ClientMetaUi(
      clientId = clientId,
      email = email,
      creationDateDay = creationDateDay,
      accountStatus = parseEnum(accountStatus, ClientAccountStatus.CREATED),
      profileSetupStatus = parseEnum(profileSetupStatus, SetupCompletionStatus.PENDING),
      twoFactorSetupStatus = parseEnum(twoFactorSetupStatus, SetupCompletionStatus.PENDING),
      hasPassword = encryptedPasswordBlob.isNotBlank(),
      hasTotpSecret = encryptedTotpSecretBlob.isNotBlank(),
      hasCookie = encryptedCookieBlob.isNotBlank(),
      uid = uid,
      bio = bio,
      profilePictureUri = profilePictureUri,
      createdAtMillis = createdAtMillis,
      updatedAtMillis = updatedAtMillis,
    )

  companion object {
    fun computeDashboardStats(items: List<BulkQueueItemUi>): BulkDashboardStats {
      var completed = 0
      var processing = 0
      var waitingOtp = 0
      var pending = 0
      var failed = 0
      var paused = 0
      var cancelled = 0
      var noSms = 0
      var currentItem: BulkQueueItemUi? = null

      items.forEach { item ->
        when (item.queueStatus) {
          BulkQueueStatus.COMPLETED -> completed++
          BulkQueueStatus.PROCESSING,
          BulkQueueStatus.VERIFYING -> {
            processing++
            if (currentItem == null) currentItem = item
          }
          BulkQueueStatus.OTP_SENT,
          BulkQueueStatus.WAITING_OTP -> {
            waitingOtp++
            if (currentItem == null) currentItem = item
          }
          BulkQueueStatus.READY -> pending++
          BulkQueueStatus.FAILED -> failed++
          BulkQueueStatus.NO_SMS -> noSms++
          BulkQueueStatus.PAUSED -> paused++
          BulkQueueStatus.CANCELLED -> cancelled++
        }
      }
      return BulkDashboardStats(
        total = items.size,
        completed = completed,
        processing = processing,
        waitingOtp = waitingOtp,
        pending = pending,
        failed = failed,
        paused = paused,
        cancelled = cancelled,
        noSms = noSms,
        currentClientNumber = currentItem?.clientNumber,
        currentClientEmail = currentItem?.email,
      )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T =
      runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
  }
}
