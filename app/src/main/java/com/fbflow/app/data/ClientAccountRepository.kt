package com.fbflow.app.data

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ClientAccountRepository(
  private val storeFile: File,
  private val onSlotCleaned: (Int) -> Unit = {},
) {
  private val lockFile = File(storeFile.parentFile ?: File("."), "${storeFile.name}.lock")
  private val _state = MutableStateFlow(readStoreLocked())
  val state: StateFlow<ClientStoreState> = _state.asStateFlow()

  fun refreshFromDisk(): ClientStoreState {
    val fresh = readStoreLocked()
    _state.value = fresh
    return fresh
  }

  suspend fun addClient(
    clientName: String,
    username: String,
    email: String = "",
    notes: String = "",
  ): ClientAccount =
    withContext(Dispatchers.IO) {
      val trimmedName = clientName.trim()
      val normalizedHandle = UsernameNormalizer.normalize(username)
      val trimmedEmail = email.trim()
      val trimmedNotes = notes.trim()
      var createdClient: ClientAccount? = null

      val updated =
        mutateStoreLocked { current ->
          val usedSlots = current.clients.map { it.processSlot }.toSet()
          val assignedSlot =
            (1..MAX_ISOLATED_SLOTS).firstOrNull { it !in usedSlots }
              ?: throw IllegalStateException(
                "Maximum of $MAX_ISOLATED_SLOTS isolated client slots are already in use. Remove a client before adding another."
              )
          val now = System.currentTimeMillis()
          val newClient =
            ClientAccount(
              id = UUID.randomUUID().toString(),
              clientName = trimmedName,
              username = normalizedHandle,
              email = trimmedEmail,
              notes = trimmedNotes,
              processSlot = assignedSlot,
              webviewDataSuffix = suffixForSlot(assignedSlot),
              isConnected = false,
              lastVisitedUrl = "https://m.facebook.com",
              createdAtMillis = now,
              updatedAtMillis = now,
            )
          createdClient = newClient
          current.copy(clients = current.clients + newClient)
        }
      _state.value = updated
      createdClient!!
    }

  suspend fun updateClient(
    clientId: String,
    clientName: String,
    username: String,
    email: String = "",
    notes: String = "",
  ): ClientAccount? =
    withContext(Dispatchers.IO) {
      val trimmedName = clientName.trim()
      val normalizedHandle = UsernameNormalizer.normalize(username)
      val trimmedEmail = email.trim()
      val trimmedNotes = notes.trim()
      var edited: ClientAccount? = null

      val updated =
        mutateStoreLocked { current ->
          val now = System.currentTimeMillis()
          val nextClients =
            current.clients.map { client ->
              if (client.id == clientId) {
                val updatedClient =
                  client.copy(
                    clientName = trimmedName,
                    username = normalizedHandle,
                    email = trimmedEmail,
                    notes = trimmedNotes,
                    updatedAtMillis = now,
                  )
                edited = updatedClient
                updatedClient
              } else {
                client
              }
            }
          current.copy(clients = nextClients)
        }
      _state.value = updated
      edited
    }

  suspend fun removeClient(clientId: String): ClientStoreState =
    withContext(Dispatchers.IO) {
      var slotToClean: Int? = null
      val updated =
        mutateStoreLocked { current ->
          val removed = current.clients.firstOrNull { it.id == clientId }
          val remaining = current.clients.filterNot { it.id == clientId }
          if (removed != null && remaining.none { it.processSlot == removed.processSlot }) {
            slotToClean = removed.processSlot
          }
          val nextActiveId = if (current.activeClientId == clientId) null else current.activeClientId
          current.copy(clients = remaining, activeClientId = nextActiveId)
        }
      slotToClean?.let(onSlotCleaned)
      _state.value = updated
      updated
    }

  suspend fun setActiveClient(clientId: String?): ClientStoreState =
    withContext(Dispatchers.IO) {
      val updated =
        mutateStoreLocked { current ->
          val validId =
            if (clientId != null && current.clients.any { it.id == clientId }) clientId else null
          current.copy(activeClientId = validId)
        }
      _state.value = updated
      updated
    }

  suspend fun updateClientSessionState(
    clientId: String,
    lastVisitedUrl: String? = null,
    isConnected: Boolean? = null,
  ) =
    withContext(Dispatchers.IO) {
      val updated =
        mutateStoreLocked { current ->
          val nextClients =
            current.clients.map { client ->
              if (client.id == clientId) {
                client.copy(
                  lastVisitedUrl = lastVisitedUrl?.takeIf { it.isNotBlank() } ?: client.lastVisitedUrl,
                  isConnected = isConnected ?: client.isConnected,
                  updatedAtMillis = System.currentTimeMillis(),
                )
              } else {
                client
              }
            }
          current.copy(clients = nextClients)
        }
      _state.value = updated
    }

  suspend fun updateAppPreferences(transform: (AppPreferencesState) -> AppPreferencesState) =
    withContext(Dispatchers.IO) {
      val updated =
        mutateStoreLocked { current ->
          current.copy(appPreferences = transform(current.appPreferences))
        }
      _state.value = updated
    }

  private inline fun <T> withProcessAndFileLock(block: () -> T): T {
    ensureParentDir()
    val jvmLock = inProcessLocks.getOrPut(lockFile.absolutePath) { ReentrantLock() }
    return jvmLock.withLock {
      RandomAccessFile(lockFile, "rw").use { raf ->
        raf.channel.lock().use {
          block()
        }
      }
    }
  }

  private inline fun mutateStoreLocked(
    transform: (ClientStoreState) -> ClientStoreState,
  ): ClientStoreState =
    withProcessAndFileLock {
      val current = readStoreUnlocked()
      val next = transform(current)
      writeStoreUnlocked(next)
      next
    }

  private fun readStoreLocked(): ClientStoreState =
    withProcessAndFileLock {
      readStoreUnlocked()
    }

  private fun readStoreUnlocked(): ClientStoreState {
    if (!storeFile.exists() || storeFile.length() == 0L) {
      return ClientStoreState()
    }
    return try {
      val root = JSONObject(storeFile.readText(Charsets.UTF_8))
      val activeId = root.optString("activeClientId").takeIf { it.isNotBlank() }
      val prefsJson = root.optJSONObject("appPreferences")
      val appPrefs =
        if (prefsJson != null) {
          AppPreferencesState(
            jsEnabled = prefsJson.optBoolean("jsEnabled", true),
            blockExternalRedirects = prefsJson.optBoolean("blockExternalRedirects", false),
            safeBrowsingEnabled = prefsJson.optBoolean("safeBrowsingEnabled", true),
            domStorageEnabled = prefsJson.optBoolean("domStorageEnabled", true),
            wideViewportEnabled = prefsJson.optBoolean("wideViewportEnabled", true),
            restoreLastPageEnabled = prefsJson.optBoolean("restoreLastPageEnabled", true),
            mediaAutoplayAllowed = prefsJson.optBoolean("mediaAutoplayAllowed", true),
            doubleTapHomeReloadEnabled = prefsJson.optBoolean("doubleTapHomeReloadEnabled", true),
          )
        } else {
          AppPreferencesState()
        }

      val clientsArray = root.optJSONArray("clients") ?: JSONArray()
      val clients = buildList {
        for (i in 0 until clientsArray.length()) {
          val item = clientsArray.optJSONObject(i) ?: continue
          val id = item.optString("id")
          if (id.isBlank()) continue
          val slot = item.optInt("processSlot", (i % MAX_ISOLATED_SLOTS) + 1)
          add(
            ClientAccount(
              id = id,
              clientName = item.optString("clientName"),
              username = UsernameNormalizer.normalize(item.optString("username")),
              email = item.optString("email"),
              notes = item.optString("notes"),
              processSlot = slot,
              webviewDataSuffix =
                item.optString("webviewDataSuffix").ifBlank { suffixForSlot(slot) },
              isConnected = item.optBoolean("isConnected", false),
              lastVisitedUrl = item.optString("lastVisitedUrl").ifBlank { "https://m.facebook.com" },
              createdAtMillis = item.optLong("createdAtMillis", 0L),
              updatedAtMillis = item.optLong("updatedAtMillis", 0L),
            )
          )
        }
      }
      ClientStoreState(
        clients = clients,
        activeClientId = activeId?.takeIf { id -> clients.any { it.id == id } },
        appPreferences = appPrefs,
      )
    } catch (_: Exception) {
      ClientStoreState()
    }
  }

  private fun writeStoreUnlocked(state: ClientStoreState) {
    val root = JSONObject()
    root.put("activeClientId", state.activeClientId ?: "")

    val prefsJson = JSONObject().apply {
      put("jsEnabled", state.appPreferences.jsEnabled)
      put("blockExternalRedirects", state.appPreferences.blockExternalRedirects)
      put("safeBrowsingEnabled", state.appPreferences.safeBrowsingEnabled)
      put("domStorageEnabled", state.appPreferences.domStorageEnabled)
      put("wideViewportEnabled", state.appPreferences.wideViewportEnabled)
      put("restoreLastPageEnabled", state.appPreferences.restoreLastPageEnabled)
      put("mediaAutoplayAllowed", state.appPreferences.mediaAutoplayAllowed)
      put("doubleTapHomeReloadEnabled", state.appPreferences.doubleTapHomeReloadEnabled)
    }
    root.put("appPreferences", prefsJson)

    val clientsArray = JSONArray()
    state.clients.forEach { client ->
      clientsArray.put(
        JSONObject().apply {
          put("id", client.id)
          put("clientName", client.clientName)
          put("username", client.username)
          put("email", client.email)
          put("notes", client.notes)
          put("processSlot", client.processSlot)
          put("webviewDataSuffix", client.webviewDataSuffix)
          put("isConnected", client.isConnected)
          put("lastVisitedUrl", client.lastVisitedUrl)
          put("createdAtMillis", client.createdAtMillis)
          put("updatedAtMillis", client.updatedAtMillis)
        }
      )
    }
    root.put("clients", clientsArray)

    val parent = storeFile.parentFile
    if (parent != null && !parent.exists()) {
      parent.mkdirs()
    }
    val tempFile = File(parent, "${storeFile.name}.tmp")
    tempFile.writeText(root.toString(), Charsets.UTF_8)
    if (!tempFile.renameTo(storeFile)) {
      storeFile.writeText(root.toString(), Charsets.UTF_8)
      tempFile.delete()
    }
  }

  private fun ensureParentDir() {
    val parent = storeFile.parentFile
    if (parent != null && !parent.exists()) {
      parent.mkdirs()
    }
  }

  companion object {
    const val MAX_ISOLATED_SLOTS = 12
    private val inProcessLocks = ConcurrentHashMap<String, ReentrantLock>()

    fun suffixForSlot(slot: Int): String =
      if (slot <= 0) "default" else "xflow_client_$slot"

    fun create(
      context: Context,
      onSlotCleaned: (Int) -> Unit = {},
    ): ClientAccountRepository {
      val appCtx = context.applicationContext
      val file = File(appCtx.filesDir, "xflow_clients_store.json")
      return ClientAccountRepository(storeFile = file, onSlotCleaned = onSlotCleaned)
    }
  }
}
