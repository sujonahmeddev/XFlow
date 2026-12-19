package com.xflow.app

import android.app.Application
import com.xflow.app.webview.XWebViewProcessManager

class XFlowApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    XWebViewProcessManager.initializeProcessWebView(this)
  }
}
