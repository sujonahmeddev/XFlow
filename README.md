# FBFlow

FBFlow is an Android WebView client for Facebook, adapted from XFlow. It uses Kotlin, Jetpack Compose and Material 3.

## Features

- Facebook mobile home, profile shortcuts, a manual Facebook signup shortcut, and a link to Meta Accounts Center's two-factor authentication settings. Signup, OTP and any challenges must be completed directly by the user.
- Client profiles, local metadata, export, and per-client TOTP entry. The user signs in and completes security setup directly with Facebook.
- On Android 9 and later, up to 12 WebView process slots provide separate session directories. New profiles are limited to 12 slots; Android 7–8 cannot use client sessions. Legacy profiles sharing a slot cannot be switched to until duplicates are removed.

## Important limitations

- X signup/OTP automation and bulk-creation entry points remain disabled. An experimental single-account form assistant fills selected fields on supported Facebook registration pages after user action; it can attempt bounded recognized signup steps, pausing for OTP, challenges, ambiguous forms, session changes, or timeout. It does not verify OTP, declare account creation complete, or process bulk queues. Facebook pages and real-device behavior have not been verified.
- Existing XFlow account records, usernames and sessions are not Facebook accounts. Review or replace them before use. The application ID and local storage names remain unchanged to allow upgrades; old data is not deleted.
- Client profile setup information is stored locally and is not automatically applied to Facebook. Exported CSV/XLSX files can contain plaintext passwords.
- Facebook may change its web pages, block embedded browsers or require verification; the 2FA page may redirect to a different location.
- This is an independent project and is not affiliated with Meta or Facebook.

## Build

Use JDK 21 and an Android SDK with API 36 configured:

```sh
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
```

The legacy X-oriented tests require updating for FBFlow; their presence does not imply Facebook behavior has been verified. GitHub Actions builds the debug APK on push.

## UID and export

Client profile fields and the profile shortcut accept a numeric Facebook UID. Existing X usernames are not converted: edit each old client and enter its actual UID. The client editor accepts an optional password and cookie pasted by the user; these are encrypted using Android Keystore. Blank fields leave existing secrets unchanged. The app cannot recover a Facebook password from a WebView and does not automatically collect cookies across isolated client processes. Export includes all selected client records as UID, Password, Full Cookie, leaving unavailable values and old non-numeric UIDs blank. Cookies may expire. CSV/XLSX files are plaintext and can grant account access; protect them carefully. For formula-like secrets use XLSX; CSV export refuses unsafe values rather than modifying credentials.
