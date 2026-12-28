# FBFlow

**FBFlow** is a native Android application built with Kotlin, Jetpack Compose, Room, DataStore, and Android WebView, featuring a minimal AMOLED-black interface for managing Facebook (`https://m.facebook.com`) sessions with multi-client process isolation, 2FA TOTP generation, cookie management, bulk import/export queues, and guided account creation.

## Key Features

- **Home (`https://m.facebook.com`)**: Persistent, session-preserving Android WebView with intelligent back navigation and dark theme.
- **2FA Security & TOTP**: Direct navigation to Facebook security settings, encrypted TOTP secret storage via Android Keystore (`AES/GCM/NoPadding`), and QR/manual setup key scanning.
- **Multi-Client Isolation**: Up to 12 isolated WebView process slots (`:client_1`..`:client_12`) with separate cookies and storage per client.
- **Cookie Management**: View, copy, import, and clear session cookies.
- **Bulk Queue & Spreadsheet Codec**: Import/export client queues in CSV, XLSX, and TXT formats with Room persistence and retry handling.
- **Auto Account Creation**: Guided WebView automation bridge supporting both English and Bengali UI labels.

## Tech Stack

- **Package Name**: `com.fbflow.app`
- **Minimum SDK**: Android 7.0 (API 24)
- **Target / Compile SDK**: Android API 36
- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3 (AMOLED Dark Theme)
- **Persistence**: Room Database + Jetpack DataStore Preferences
- **Build System**: Gradle (Kotlin DSL)

## Local Build & Testing

1. Open the repository in Android Studio (or use the CLI with JDK 21 and Android SDK configured).
2. Run unit and Robolectric tests:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```
3. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions CI

Every push and manual `workflow_dispatch` triggers `.github/workflows/android-build.yml`, which runs `./gradlew :app:testDebugUnitTest`, builds `./gradlew assembleDebug`, and uploads the **`FBFlow-APK`** artifact.
