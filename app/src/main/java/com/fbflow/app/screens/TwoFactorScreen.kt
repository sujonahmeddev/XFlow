package com.fbflow.app.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
fun TwoFactorScreen(modifier: Modifier = Modifier) {
  // 2FA displays Facebook's official security and account access page directly inside the shared WebView.
  Box(modifier = modifier.fillMaxSize().testTag("two_factor_screen"))
}
