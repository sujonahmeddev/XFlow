package com.fbflow.app.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
  // Home displays the shared X WebView directly with no dashboard cards or extra widgets.
  Box(modifier = modifier.fillMaxSize().testTag("home_screen"))
}
