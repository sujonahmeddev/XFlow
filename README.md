# XFlow

**XFlow** is a native Android application built with Kotlin, Jetpack Compose, and Android WebView, featuring a minimal AMOLED-black interface for accessing X (`https://x.com`), navigating directly to X two-factor authentication security settings, opening your X profile, and copying your `@username` with a double tap.

## Key Features

- **Home (`https://x.com`)**: Full X experience inside a persistent, session-preserving Android WebView (timeline, search, notifications, messages, posts, login, and logout).
- **2FA (`https://x.com/settings/security_and_account_access`)**: Direct navigation to X's official security and account access settings while preserving the active session, with an external browser fallback if unavailable.
- **Profile (Single Tap & Double Tap)**:
  - **Single Tap**: Opens `https://x.com/<username>` inside the shared WebView (prompts to configure username if unset).
  - **Double Tap**: Copies `@<username>` to the Android clipboard and displays `"Username Copied!"` without navigating away.
- **Native Settings**: Configure and normalize your X username (persisted locally via Jetpack DataStore), clear WebView cache without losing login cookies, open X in an external browser, and inspect app/privacy details.
- **Intelligent Back Navigation**: Navigates backward through WebView history first, returns to Home if on another tab, and exits cleanly when at root.
- **Security & Privacy**: HTTPS-only (`usesCleartextTraffic="false"`), mixed content disabled, WebView Safe Browsing enabled, and zero collection or transmission of passwords, OTP codes, or backup codes.

## Project Structure

```
XFlow/
├── .github/workflows/android-build.yml
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/xflow/app/
│       │   ├── MainActivity.kt
│       │   ├── XFlowViewModel.kt
│       │   ├── data/UserPreferences.kt
│       │   ├── navigation/BottomNavigation.kt
│       │   ├── screens/
│       │   │   ├── HomeScreen.kt
│       │   │   ├── TwoFactorScreen.kt
│       │   │   ├── ProfileScreen.kt
│       │   │   ├── SettingsScreen.kt
│       │   │   └── UsernameDialog.kt
│       │   ├── webview/XWebView.kt
│       │   └── ui/theme/
│       └── res/
├── gradle/
├── build.gradle.kts
├── settings.gradle.kts
├── gradlew
└── gradlew.bat
```

## Tech Stack

- **Package Name**: `com.xflow.app`
- **Minimum SDK**: Android 7.0 (API 24)
- **Target / Compile SDK**: Android API 36
- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3 (AMOLED Dark Theme)
- **Persistence**: Jetpack DataStore Preferences
- **Build System**: Gradle (Kotlin DSL)

## Local Build & Testing

1. Open the repository in Android Studio (or use the CLI with JDK 21 and Android SDK configured).
2. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`
3. Run unit and Robolectric UI tests:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```

## GitHub Actions Automatic APK Build

Every push (and manual `workflow_dispatch`) triggers `.github/workflows/android-build.yml`, which sets up JDK 21 and Gradle caching, runs `./gradlew assembleDebug`, and uploads `app/build/outputs/apk/debug/app-debug.apk` as the downloadable **`XFlow-APK`** artifact in the GitHub Actions run summary.
