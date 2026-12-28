package com.fbflow.app.webview

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fbflow.app.R
import com.fbflow.app.data.AppPreferencesState
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.AmoledBlack
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray
import com.fbflow.app.ui.theme.SurfaceDark

object XFlowUrls {
  const val HOME = "https://m.facebook.com"
  const val TWO_FACTOR_SECURITY = "https://accountscenter.facebook.com/password_and_security/two_factor"

  fun profileUrl(usernameOrUid: String): String {
    val clean = usernameOrUid.trim().removePrefix("@")
    return when {
      clean.isEmpty() -> "https://m.facebook.com/profile.php"
      clean.all { it.isDigit() } -> "https://m.facebook.com/profile.php?id=$clean"
      else -> "https://m.facebook.com/$clean"
    }
  }

  fun isHomeUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = Uri.parse(url)
    val host = uri.host?.lowercase() ?: return false
    val path = uri.path?.trimEnd('/').orEmpty().lowercase()
    val isMainFbHost =
      host == "facebook.com" ||
        host == "m.facebook.com" ||
        host == "www.facebook.com" ||
        host == "mbasic.facebook.com"
    return isMainFbHost && (path.isEmpty() || path == "/home.php" || path == "/home")
  }

  fun isAllowedInAppUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = Uri.parse(url)
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "https") return false
    val host = uri.host?.lowercase() ?: return false
    return isFacebookHost(host) ||
      host == "fb.com" ||
      host.endsWith(".fb.com") ||
      host == "meta.com" ||
      host.endsWith(".meta.com") ||
      host.endsWith(".fbcdn.net") ||
      host.endsWith(".fbsbx.com") ||
      host.endsWith(".messenger.com") ||
      host == "accounts.google.com" ||
      host.endsWith(".accounts.google.com") ||
      host == "appleid.apple.com" ||
      host.endsWith(".cloudflare.com") ||
      host == "challenges.cloudflare.com" ||
      host.endsWith(".arkoselabs.com") ||
      host.endsWith(".funcaptcha.com")
  }

  private fun isFacebookHost(host: String): Boolean {
    return host == "facebook.com" || host.endsWith(".facebook.com")
  }
}

sealed interface WebViewErrorState {
  data object None : WebViewErrorState

  data object Offline : WebViewErrorState

  data class LoadFailed(val description: String) : WebViewErrorState

  data object TwoFactorUnavailable : WebViewErrorState

  data object RendererCrashed : WebViewErrorState
}

@Stable
class XWebViewController(
  private val timeProvider: () -> Long = { System.currentTimeMillis() },
) {
  var webView: WebView? = null
    private set

  var currentUrl by mutableStateOf(XFlowUrls.HOME)
    private set

  var isLoading by mutableStateOf(true)
    private set

  var loadProgress by mutableIntStateOf(0)
    private set

  var canGoBack by mutableStateOf(false)
    private set

  var errorState by mutableStateOf<WebViewErrorState>(WebViewErrorState.None)
    private set

  var lastHomeUrl by mutableStateOf(XFlowUrls.HOME)
    private set

  var reloadCount by mutableIntStateOf(0)
    private set

  var activePreferences by mutableStateOf(AppPreferencesState())
    private set

  var webViewGeneration by mutableIntStateOf(0)
    private set

  var useSoftwareLayerFallback by mutableStateOf(false)
    private set

  private var rendererCrashCount: Int = 0
  private var pendingUrl: String? = XFlowUrls.HOME
  private var pendingRestoreBundle: Bundle? = null
  private var isTwoFactorMode: Boolean = false
  private var lastReloadTriggerMs: Long = 0L
  private var filePathCallback: ValueCallback<Array<Uri>>? = null
  var filePickerLauncher: ((String) -> Unit)? = null
  var onSessionPageCommitted: ((url: String, isConnected: Boolean) -> Unit)? = null
  var onPageLoadStartedListener: ((url: String) -> Unit)? = null
  var onPageLoadFinishedListener: ((url: String) -> Unit)? = null
  var onUrlVisitedListener: ((url: String) -> Unit)? = null
  var onPageLoadErrorListener: ((description: String) -> Unit)? = null

  @SuppressLint("SetJavaScriptEnabled")
  fun applyPreferences(prefs: AppPreferencesState) {
    activePreferences = prefs
    webView?.settings?.apply {
      javaScriptEnabled = prefs.jsEnabled
      domStorageEnabled = prefs.domStorageEnabled
      useWideViewPort = prefs.wideViewportEnabled
      loadWithOverviewMode = prefs.wideViewportEnabled
      mediaPlaybackRequiresUserGesture = !prefs.mediaAutoplayAllowed
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        safeBrowsingEnabled = prefs.safeBrowsingEnabled
      }
    }
  }

  fun setPendingInitialUrl(url: String) {
    if (pendingRestoreBundle != null) return
    val view = webView
    if (view == null) {
      pendingUrl = url
      currentUrl = url
    } else if (view.url.isNullOrBlank() || view.url?.trimEnd('/') == XFlowUrls.HOME) {
      loadUrl(url, force = false, twoFactorContext = url.startsWith(XFlowUrls.TWO_FACTOR_SECURITY))
    }
  }

  fun restoreSavedWebViewState(savedBundle: Bundle?) {
    if (savedBundle != null && webView == null) {
      pendingRestoreBundle = savedBundle
    }
  }

  fun saveWebViewState(outBundle: Bundle) {
    flushCookies()
    webView?.saveState(outBundle)
  }

  fun attachWebView(instance: WebView) {
    if (webView === instance) return
    webView = instance
    applyPreferences(activePreferences)
    val restoreBundle = pendingRestoreBundle
    pendingRestoreBundle = null
    if (instance.url == null) {
      val backForward = restoreBundle?.let { instance.restoreState(it) }
      if (backForward != null && backForward.size > 0) {
        currentUrl =
          instance.url ?: backForward.currentItem?.url ?: pendingUrl ?: XFlowUrls.HOME
        canGoBack = instance.canGoBack()
        isLoading = true
        loadProgress = 15
      } else {
        val initial = pendingUrl ?: XFlowUrls.HOME
        loadUrl(
          url = initial,
          force = true,
          twoFactorContext = initial.startsWith(XFlowUrls.TWO_FACTOR_SECURITY),
        )
      }
    } else {
      currentUrl = instance.url.orEmpty()
      canGoBack = instance.canGoBack()
    }
  }

  fun onFileChosen(uris: Array<Uri>?) {
    filePathCallback?.onReceiveValue(uris)
    filePathCallback = null
  }

  fun setFileChooserCallback(callback: ValueCallback<Array<Uri>>?) {
    filePathCallback?.onReceiveValue(null)
    filePathCallback = callback
  }

  fun loadUrl(url: String, force: Boolean = false, twoFactorContext: Boolean = false) {
    isTwoFactorMode = twoFactorContext
    val view = webView
    if (view == null) {
      pendingUrl = url
      currentUrl = url
      return
    }

    if (!isNetworkAvailable(view.context)) {
      pendingUrl = url
      currentUrl = url
      isLoading = false
      errorState =
        if (twoFactorContext) WebViewErrorState.TwoFactorUnavailable else WebViewErrorState.Offline
      return
    }

    val normalizedTarget = url.trimEnd('/')
    val normalizedCurrent = view.url?.trimEnd('/').orEmpty()
    if (!force && normalizedCurrent == normalizedTarget && errorState is WebViewErrorState.None) {
      return
    }

    errorState = WebViewErrorState.None
    isLoading = true
    loadProgress = 10
    currentUrl = url
    pendingUrl = url
    view.loadUrl(url)
  }

  fun navigateToHome() {
    isTwoFactorMode = false
    val view = webView
    if (view == null) {
      loadUrl(XFlowUrls.HOME, force = true, twoFactorContext = false)
      return
    }
    if (XFlowUrls.isHomeUrl(view.url) && errorState is WebViewErrorState.None) {
      return
    }
    val history = view.copyBackForwardList()
    val previousIndex = history.currentIndex - 1
    if (previousIndex >= 0 && XFlowUrls.isHomeUrl(history.getItemAtIndex(previousIndex).url)) {
      errorState = WebViewErrorState.None
      view.goBack()
      return
    }
    loadUrl(lastHomeUrl.ifBlank { XFlowUrls.HOME }, force = true, twoFactorContext = false)
  }

  fun navigateToTwoFactor() {
    val view = webView
    if (
      view != null &&
        view.url?.startsWith(XFlowUrls.TWO_FACTOR_SECURITY) == true &&
        errorState is WebViewErrorState.None
    ) {
      isTwoFactorMode = true
      return
    }
    loadUrl(XFlowUrls.TWO_FACTOR_SECURITY, force = true, twoFactorContext = true)
  }

  fun navigateToProfile(username: String) {
    val targetUrl = XFlowUrls.profileUrl(username)
    val view = webView
    if (
      view != null &&
        view.url?.trimEnd('/')?.equals(targetUrl, ignoreCase = true) == true &&
        errorState is WebViewErrorState.None
    ) {
      return
    }
    loadUrl(targetUrl, force = true, twoFactorContext = false)
  }

  fun reloadCurrentPage(bypassDebounce: Boolean = false) {
    val now = timeProvider()
    if (!bypassDebounce && now - lastReloadTriggerMs < RELOAD_DEBOUNCE_MS) {
      return
    }
    lastReloadTriggerMs = now
    val view = webView
    if (view == null) {
      errorState = WebViewErrorState.None
      isLoading = true
      loadProgress = 10
      reloadCount += 1
      return
    }
    if (!isNetworkAvailable(view.context)) {
      isLoading = false
      errorState =
        if (isTwoFactorMode) WebViewErrorState.TwoFactorUnavailable else WebViewErrorState.Offline
      return
    }
    errorState = WebViewErrorState.None
    isLoading = true
    loadProgress = 10
    reloadCount += 1
    if (view.url.isNullOrBlank()) {
      view.loadUrl(pendingUrl ?: currentUrl.ifBlank { XFlowUrls.HOME })
    } else {
      view.reload()
    }
  }

  fun reload() {
    reloadCurrentPage(bypassDebounce = true)
  }

  fun goBackInHistory(): Boolean {
    val view = webView ?: return false
    if (view.canGoBack()) {
      errorState = WebViewErrorState.None
      view.goBack()
      canGoBack = view.canGoBack()
      return true
    }
    return false
  }

  fun clearCache(context: Context) {
    webView?.clearCache(true)
    Toast.makeText(context, context.getString(R.string.toast_cache_cleared), Toast.LENGTH_SHORT)
      .show()
  }

  fun flushCookies() {
    try {
      CookieManager.getInstance().flush()
    } catch (_: Exception) {
      // Safe no-op if WebView provider is unavailable in unit test environment
    }
  }

  fun readSessionCookies(): String {
    return try {
      val cm = CookieManager.getInstance()
      val merged = LinkedHashMap<String, String>()
      listOf(
          cm.getCookie(XFlowUrls.HOME).orEmpty(),
          cm.getCookie("https://www.facebook.com").orEmpty(),
        )
        .forEach { raw ->
          raw.split(';').forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
              val key = part.substring(0, idx).trim()
              val value = part.substring(idx + 1).trim()
              if (key.isNotEmpty()) {
                merged[key] = value
              }
            }
          }
        }
      merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    } catch (_: Exception) {
      ""
    }
  }

  fun extractFacebookUid(cookieHeader: String = readSessionCookies()): String {
    if (cookieHeader.isBlank()) return ""
    cookieHeader.split(';').forEach { part ->
      val idx = part.indexOf('=')
      if (idx > 0) {
        val key = part.substring(0, idx).trim()
        val value = part.substring(idx + 1).trim()
        if (key == "c_user" && value.isNotEmpty() && value.all { it.isDigit() }) {
          return value
        }
      }
    }
    return ""
  }

  fun importSessionCookies(rawCookieString: String, onDone: (Int) -> Unit = {}) {
    val pairs =
      rawCookieString
        .replace('\n', ';')
        .replace('\r', ';')
        .split(';')
        .mapNotNull { part ->
          val idx = part.indexOf('=')
          if (idx <= 0) return@mapNotNull null
          val name = part.substring(0, idx).trim()
          val value = part.substring(idx + 1).trim()
          if (name.isEmpty() || value.isEmpty() || name.contains(' ')) return@mapNotNull null
          name to value
        }
    if (pairs.isEmpty()) {
      onDone(0)
      return
    }
    try {
      val cm = CookieManager.getInstance()
      cm.setAcceptCookie(true)
      val domains = listOf("https://m.facebook.com", "https://www.facebook.com")
      var applied = 0
      pairs.forEach { (name, value) ->
        val cookieHeader = "$name=$value; Domain=.facebook.com; Path=/; Secure"
        domains.forEach { url -> cm.setCookie(url, cookieHeader) }
        applied++
      }
      cm.flush()
      reloadCurrentPage(bypassDebounce = true)
      onDone(applied)
    } catch (_: Exception) {
      onDone(0)
    }
  }

  fun clearSessionCookies(onDone: () -> Unit = {}) {
    try {
      val cm = CookieManager.getInstance()
      cm.removeAllCookies {
        cm.flush()
        reloadCurrentPage(bypassDebounce = true)
        onDone()
      }
    } catch (_: Exception) {
      onDone()
    }
  }

  fun isXSessionConnected(): Boolean {
    return try {
      val cookies = readSessionCookies()
      cookies.contains("c_user=") || cookies.contains("xs=")
    } catch (_: Exception) {
      false
    }
  }

  fun onPageStarted(url: String?) {
    isLoading = true
    if (!url.isNullOrBlank()) {
      currentUrl = url
      if (XFlowUrls.isHomeUrl(url)) {
        lastHomeUrl = url
      }
      onPageLoadStartedListener?.invoke(url)
    }
    canGoBack = webView?.canGoBack() == true
  }

  fun onPageFinished(url: String?) {
    isLoading = false
    loadProgress = 100
    flushCookies()
    if (!url.isNullOrBlank()) {
      currentUrl = url
      if (XFlowUrls.isHomeUrl(url)) {
        lastHomeUrl = url
      }
      if (errorState is WebViewErrorState.None && XFlowUrls.isAllowedInAppUrl(url)) {
        rendererCrashCount = 0
        onSessionPageCommitted?.invoke(url, isXSessionConnected())
        onPageLoadFinishedListener?.invoke(url)
      }
    }
    canGoBack = webView?.canGoBack() == true
  }

  fun onProgressChanged(progress: Int) {
    loadProgress = progress
    if (progress >= 100) {
      isLoading = false
    }
  }

  fun onMainFrameError(context: Context, description: String) {
    isLoading = false
    errorState =
      when {
        isTwoFactorMode -> WebViewErrorState.TwoFactorUnavailable
        !isNetworkAvailable(context) -> WebViewErrorState.Offline
        else -> WebViewErrorState.LoadFailed(description)
      }
    onPageLoadErrorListener?.invoke(description)
  }

  fun onUrlVisited(url: String?) {
    if (!url.isNullOrBlank()) {
      currentUrl = url
      if (XFlowUrls.isHomeUrl(url)) {
        lastHomeUrl = url
      }
      if (XFlowUrls.isAllowedInAppUrl(url)) {
        onUrlVisitedListener?.invoke(url)
      }
    }
    canGoBack = webView?.canGoBack() == true
  }

  fun onMainFrameHttpError(statusCode: Int) {
    if (isTwoFactorMode && statusCode >= 400) {
      isLoading = false
      errorState = WebViewErrorState.TwoFactorUnavailable
    }
  }

  fun onRendererGone(failedView: WebView, didCrash: Boolean = true) {
    if (webView != null && webView !== failedView) {
      return
    }
    val resumeUrl =
      runCatching { failedView.url }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: pendingUrl
        ?: currentUrl.ifBlank { XFlowUrls.HOME }
    (failedView.parent as? ViewGroup)?.removeView(failedView)
    // Destroy asynchronously outside Chromium's onRenderProcessGone callback to avoid re-entrancy crashes
    val destroyAction = {
      runCatching {
        failedView.stopLoading()
        failedView.destroy()
      }
      Unit
    }
    val mainLooper = Looper.getMainLooper()
    if (mainLooper != null) {
      Handler(mainLooper).post(destroyAction)
    } else {
      destroyAction()
    }
    webView = null
    pendingUrl = resumeUrl
    rendererCrashCount += 1

    if (rendererCrashCount <= 1) {
      if (didCrash) {
        useSoftwareLayerFallback = true
      }
      errorState = WebViewErrorState.None
      isLoading = true
      loadProgress = 10
      webViewGeneration += 1
    } else {
      useSoftwareLayerFallback = true
      isLoading = false
      errorState = WebViewErrorState.RendererCrashed
    }
  }

  fun recoverFromCrash() {
    rendererCrashCount = 0
    useSoftwareLayerFallback = true
    errorState = WebViewErrorState.None
    isLoading = true
    loadProgress = 10
    webViewGeneration += 1
  }

  fun onResume() {
    webView?.onResume()
  }

  fun onPause() {
    webView?.onPause()
    flushCookies()
  }

  fun destroy() {
    filePathCallback?.onReceiveValue(null)
    filePathCallback = null
    webView?.let { view ->
      (view.parent as? ViewGroup)?.removeView(view)
      view.stopLoading()
      view.destroy()
    }
    webView = null
  }

  companion object {
    private const val RELOAD_DEBOUNCE_MS = 700L
  }
}

fun openInExternalBrowser(context: Context, url: String) {
  val intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
      addCategory(Intent.CATEGORY_BROWSABLE)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  try {
    context.startActivity(intent)
  } catch (_: ActivityNotFoundException) {
    Toast.makeText(
        context,
        context.getString(R.string.toast_browser_unavailable),
        Toast.LENGTH_SHORT,
      )
      .show()
  } catch (_: Exception) {
    Toast.makeText(
        context,
        context.getString(R.string.toast_browser_unavailable),
        Toast.LENGTH_SHORT,
      )
      .show()
  }
}

fun isNetworkAvailable(context: Context): Boolean {
  val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
  val network = cm.activeNetwork ?: return false
  val capabilities = cm.getNetworkCapabilities(network) ?: return false
  return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
  context: Context,
  controller: XWebViewController,
): WebView {
  val prefs = controller.activePreferences
  return WebView(context).apply {
    layoutParams =
      ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
      )
    setBackgroundColor(AndroidColor.BLACK)
    isFocusable = true
    isFocusableInTouchMode = true

    if (controller.useSoftwareLayerFallback) {
      setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
    }

    settings.apply {
      javaScriptEnabled = prefs.jsEnabled
      domStorageEnabled = prefs.domStorageEnabled
      @Suppress("DEPRECATION")
      databaseEnabled = prefs.domStorageEnabled
      cacheMode = WebSettings.LOAD_DEFAULT
      useWideViewPort = prefs.wideViewportEnabled
      loadWithOverviewMode = prefs.wideViewportEnabled
      setSupportZoom(true)
      builtInZoomControls = true
      displayZoomControls = false
      mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
      allowFileAccess = false
      allowContentAccess = false
      mediaPlaybackRequiresUserGesture = !prefs.mediaAutoplayAllowed
      javaScriptCanOpenWindowsAutomatically = true
      setSupportMultipleWindows(false)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        safeBrowsingEnabled = prefs.safeBrowsingEnabled
      }
    }

    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)
    cookieManager.setAcceptThirdPartyCookies(this, true)

    webViewClient =
      object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
          view: WebView?,
          request: WebResourceRequest?,
        ): Boolean {
          val url = request?.url?.toString() ?: return false
          return if (XFlowUrls.isAllowedInAppUrl(url)) {
            false
          } else {
            if (!controller.activePreferences.blockExternalRedirects) {
              val scheme = request.url?.scheme?.lowercase()
              if (scheme == "https" || scheme == "http") {
                openInExternalBrowser(context, url)
              }
            }
            true
          }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
          controller.onPageStarted(url)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
          CookieManager.getInstance().flush()
          controller.onPageFinished(url)
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
          super.doUpdateVisitedHistory(view, url, isReload)
          controller.onUrlVisited(url)
        }

        override fun onReceivedError(
          view: WebView?,
          request: WebResourceRequest?,
          error: WebResourceError?,
        ) {
          if (request?.isForMainFrame == true) {
            val message = error?.description?.toString().orEmpty()
            controller.onMainFrameError(context, message)
          }
        }

        override fun onReceivedHttpError(
          view: WebView?,
          request: WebResourceRequest?,
          errorResponse: WebResourceResponse?,
        ) {
          if (request?.isForMainFrame == true) {
            controller.onMainFrameHttpError(errorResponse?.statusCode ?: 500)
          }
        }

        override fun onRenderProcessGone(
          view: WebView?,
          detail: RenderProcessGoneDetail?,
        ): Boolean {
          if (view != null) {
            val didCrash =
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                detail?.didCrash() ?: true
              } else {
                true
              }
            controller.onRendererGone(view, didCrash = didCrash)
          }
          return true
        }
      }

    webChromeClient =
      object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
          controller.onProgressChanged(newProgress)
        }

        override fun onShowFileChooser(
          webView: WebView?,
          filePathCallback: ValueCallback<Array<Uri>>?,
          fileChooserParams: FileChooserParams?,
        ): Boolean {
          controller.setFileChooserCallback(filePathCallback)
          val acceptTypes = fileChooserParams?.acceptTypes?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "*/*"
          controller.filePickerLauncher?.invoke(acceptTypes)
          return true
        }
      }
  }
}

@Composable
fun XWebViewContainer(
  controller: XWebViewController,
  onRecreateRequested: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  val mediaPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
      controller.onFileChosen(if (uris.isEmpty()) null else uris.toTypedArray())
    }

  DisposableEffect(controller) {
    controller.filePickerLauncher = { mimeType ->
      try {
        mediaPicker.launch(mimeType)
      } catch (_: Exception) {
        controller.onFileChosen(null)
      }
    }
    onDispose { controller.filePickerLauncher = null }
  }

  DisposableEffect(lifecycleOwner, controller) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> controller.onResume()
        Lifecycle.Event.ON_PAUSE -> controller.onPause()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  Box(modifier = modifier.fillMaxSize().background(AmoledBlack)) {
    if (controller.errorState !is WebViewErrorState.RendererCrashed) {
      key(controller.webViewGeneration) {
        AndroidView(
          factory = { ctx ->
            controller.webView?.also { existing ->
              (existing.parent as? ViewGroup)?.removeView(existing)
            } ?: createConfiguredWebView(ctx, controller).also { created ->
              controller.attachWebView(created)
            }
          },
          update = { view ->
            if (controller.webView !== view) {
              controller.attachWebView(view)
            }
          },
          modifier = Modifier.fillMaxSize().testTag("x_webview"),
        )
      }
    }

    AnimatedVisibility(
      visible = controller.isLoading && controller.loadProgress in 1..99,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.TopCenter),
    ) {
      LinearProgressIndicator(
        progress = { controller.loadProgress / 100f },
        color = AccentBlue,
        trackColor = AmoledBlack,
        modifier = Modifier.fillMaxWidth().height(2.5.dp).testTag("webview_loading_indicator"),
      )
    }

    val errorState = controller.errorState
    if (errorState !is WebViewErrorState.None) {
      WebViewErrorOverlay(
        errorState = errorState,
        onRetry = {
          if (errorState is WebViewErrorState.RendererCrashed) {
            onRecreateRequested()
          } else {
            controller.reload()
          }
        },
        onOpenInBrowser = { openInExternalBrowser(context, XFlowUrls.TWO_FACTOR_SECURITY) },
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}

@Composable
private fun WebViewErrorOverlay(
  errorState: WebViewErrorState,
  onRetry: () -> Unit,
  onOpenInBrowser: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val icon =
    when (errorState) {
      is WebViewErrorState.Offline -> Icons.Outlined.CloudOff
      is WebViewErrorState.TwoFactorUnavailable -> Icons.Outlined.Security
      else -> Icons.Outlined.ErrorOutline
    }

  val title =
    when (errorState) {
      is WebViewErrorState.Offline -> stringResource(R.string.webview_offline_title)
      is WebViewErrorState.TwoFactorUnavailable ->
        stringResource(R.string.webview_2fa_unavailable_title)
      is WebViewErrorState.RendererCrashed -> stringResource(R.string.webview_error_render_title)
      is WebViewErrorState.LoadFailed -> stringResource(R.string.webview_error_title)
      is WebViewErrorState.None -> ""
    }

  val message =
    when (errorState) {
      is WebViewErrorState.Offline -> stringResource(R.string.webview_offline_message)
      is WebViewErrorState.TwoFactorUnavailable ->
        stringResource(R.string.webview_2fa_unavailable_message)
      is WebViewErrorState.RendererCrashed -> stringResource(R.string.webview_error_render_message)
      is WebViewErrorState.LoadFailed ->
        errorState.description.ifBlank { stringResource(R.string.webview_offline_message) }
      is WebViewErrorState.None -> ""
    }

  Box(
    modifier = modifier.background(AmoledBlack).padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      color = SurfaceDark,
      shape = RoundedCornerShape(20.dp),
      modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
    ) {
      Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          color = SecondarySurfaceDark,
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier.size(56.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = AccentBlue,
              modifier = Modifier.size(28.dp),
            )
          }
        }
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = PrimaryTextWhite,
          textAlign = TextAlign.Center,
        )
        Text(
          text = message,
          style = MaterialTheme.typography.bodyMedium,
          color = SecondaryTextGray,
          textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
          Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("webview_retry_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.action_retry), color = PrimaryTextWhite)
          }
          if (errorState is WebViewErrorState.TwoFactorUnavailable) {
            OutlinedButton(
              onClick = onOpenInBrowser,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.testTag("webview_open_browser_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.OpenInBrowser,
                contentDescription = null,
                tint = PrimaryTextWhite,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.size(8.dp))
              Text(text = stringResource(R.string.action_open_browser), color = PrimaryTextWhite)
            }
          }
        }
      }
    }
  }
}
