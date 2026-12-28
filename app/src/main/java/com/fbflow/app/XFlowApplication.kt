package com.fbflow.app

import android.app.Application
import com.fbflow.app.webview.XWebViewProcessManager

class XFlowApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    XWebViewProcessManager.initializeProcessWebView(this)
  }
}
