package com.fbflow.app.webview

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.fbflow.app.data.ClientProxyConfig
import java.util.concurrent.Executor

/**
 * Applies or clears per-client WebView proxy routing using AndroidX [ProxyController].
 * Each client gets a distinct sticky session username via [ClientProxyConfig.proxyUrlForClient].
 */
object XWebViewProxyController {

  private val directExecutor = Executor { it.run() }

  fun isSupported(): Boolean =
    WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

  fun applyProxyForClient(
    config: ClientProxyConfig,
    clientKey: String,
    phoneNumber: String? = null,
    onApplied: (Boolean) -> Unit = {},
  ) {
    if (!isSupported()) {
      onApplied(false)
      return
    }
    val proxyUrl = config.proxyUrlForClient(clientKey, phoneNumber)
    if (proxyUrl.isNullOrBlank()) {
      clearProxy { onApplied(it) }
      return
    }
    try {
      val proxyConfig =
        ProxyConfig.Builder()
          .addProxyRule(proxyUrl)
          .addDirect()
          .build()
      ProxyController.getInstance().setProxyOverride(
        proxyConfig,
        directExecutor,
      ) {
        onApplied(true)
      }
    } catch (_: Exception) {
      onApplied(false)
    }
  }

  fun clearProxy(onCleared: (Boolean) -> Unit = {}) {
    if (!isSupported()) {
      onCleared(false)
      return
    }
    try {
      ProxyController.getInstance().clearProxyOverride(directExecutor) {
        onCleared(true)
      }
    } catch (_: Exception) {
      onCleared(false)
    }
  }
}
