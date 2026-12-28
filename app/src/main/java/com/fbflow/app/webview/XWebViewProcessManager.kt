package com.fbflow.app.webview

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.WebView
import com.fbflow.app.ClientSlot10Activity
import com.fbflow.app.ClientSlot11Activity
import com.fbflow.app.ClientSlot12Activity
import com.fbflow.app.ClientSlot1Activity
import com.fbflow.app.ClientSlot2Activity
import com.fbflow.app.ClientSlot3Activity
import com.fbflow.app.ClientSlot4Activity
import com.fbflow.app.ClientSlot5Activity
import com.fbflow.app.ClientSlot6Activity
import com.fbflow.app.ClientSlot7Activity
import com.fbflow.app.ClientSlot8Activity
import com.fbflow.app.ClientSlot9Activity
import com.fbflow.app.MainActivity
import com.fbflow.app.data.ClientAccountRepository
import java.io.File

object XWebViewProcessManager {
  const val EXTRA_ACTIVE_CLIENT_ID = "extra_active_client_id"

  fun currentProcessSlot(context: Context): Int {
    val processName = resolveProcessName(context) ?: return 0
    val marker = ":client_"
    val index = processName.indexOf(marker)
    if (index == -1) return 0
    return processName.substring(index + marker.length).toIntOrNull()?.coerceIn(1, 12) ?: 0
  }

  /**
   * Must be invoked in Application.onCreate() BEFORE any WebView or CookieManager class is touched.
   * Assigns an isolated WebView data directory suffix per OS process on API 28+ and cleans any
   * retired client slot directory prior to initialization.
   */
  fun initializeProcessWebView(application: Application) {
    val slot = currentProcessSlot(application)
    if (slot <= 0) return

    val suffix = ClientAccountRepository.suffixForSlot(slot)
    val flag = wipeFlagFile(application, slot)
    if (flag.exists()) {
      deleteSlotDataDirectory(application, suffix)
      flag.delete()
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      try {
        WebView.setDataDirectorySuffix(suffix)
      } catch (_: IllegalStateException) {
        // WebView already initialized in this process (e.g., Robolectric single-process test runner)
      }
    }
  }

  fun scheduleOrDeleteSlotData(context: Context, slot: Int) {
    if (slot <= 0) return
    val currentSlot = currentProcessSlot(context)
    val suffix = ClientAccountRepository.suffixForSlot(slot)
    if (currentSlot == slot) {
      // Mark for cleanup on next process initialization before WebView touches this directory
      val flag = wipeFlagFile(context, slot)
      flag.parentFile?.mkdirs()
      flag.writeText("pending_wipe")
    } else {
      deleteSlotDataDirectory(context, suffix)
      wipeFlagFile(context, slot).delete()
    }
  }

  fun switchToProcessForSlot(
    activity: Activity,
    targetSlot: Int,
    activeClientId: String?,
  ): Boolean {
    val currentSlot = currentProcessSlot(activity)
    if (currentSlot == targetSlot) {
      return false
    }
    val targetClass = activityClassForSlot(targetSlot)
    val intent =
      Intent(activity, targetClass).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        putExtra(EXTRA_ACTIVE_CLIENT_ID, activeClientId.orEmpty())
      }
    activity.startActivity(intent)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
    } else {
      @Suppress("DEPRECATION")
      activity.overridePendingTransition(0, 0)
    }
    activity.finish()
    return true
  }

  fun activityClassForSlot(slot: Int): Class<out MainActivity> =
    when (slot) {
      1 -> ClientSlot1Activity::class.java
      2 -> ClientSlot2Activity::class.java
      3 -> ClientSlot3Activity::class.java
      4 -> ClientSlot4Activity::class.java
      5 -> ClientSlot5Activity::class.java
      6 -> ClientSlot6Activity::class.java
      7 -> ClientSlot7Activity::class.java
      8 -> ClientSlot8Activity::class.java
      9 -> ClientSlot9Activity::class.java
      10 -> ClientSlot10Activity::class.java
      11 -> ClientSlot11Activity::class.java
      12 -> ClientSlot12Activity::class.java
      else -> MainActivity::class.java
    }

  private fun wipeFlagFile(context: Context, slot: Int): File {
    val dir = File(context.applicationContext.filesDir, "xflow_pending_wipes")
    return File(dir, "slot_$slot.flag")
  }

  private fun deleteSlotDataDirectory(context: Context, suffix: String) {
    val appCtx = context.applicationContext
    val dataRoot =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appCtx.dataDir
      else appCtx.filesDir.parentFile ?: appCtx.filesDir
    File(dataRoot, "app_webview_$suffix").deleteRecursively()
    File(appCtx.cacheDir, "WebView_$suffix").deleteRecursively()
  }

  private fun resolveProcessName(context: Context): String? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val name = Application.getProcessName()
      if (!name.isNullOrBlank()) return name
    }
    return try {
      File("/proc/self/cmdline")
        .readText(Charsets.UTF_8)
        .trim { it <= ' ' || it == '\u0000' }
        .ifBlank { context.packageName }
    } catch (_: Exception) {
      context.packageName
    }
  }
}
