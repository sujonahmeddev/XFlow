package com.fbflow.app.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
fun ProfileScreen(modifier: Modifier = Modifier) {
  // Profile displays the configured user's Facebook profile directly inside the shared WebView.
  Box(modifier = modifier.fillMaxSize().testTag("profile_screen"))
}
