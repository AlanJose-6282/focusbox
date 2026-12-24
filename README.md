# ReelCounter

An Android app for on-device Reel counting and digital wellbeing.

## Open in Android Studio

1. Open this folder as a project in Android Studio.
2. Let Gradle sync. The project uses the Gradle wrapper and Android Gradle Plugin 8.13.2.
3. Install/run the `app` configuration on an Android device (min API 26).
4. In ReelCounter, use **Enable automatic tracking** and enable its accessibility service in Android Settings. For the floating counter, grant **Display over other apps** and enable it from Settings.

## Phase 1 included

- Accessibility service monitors Instagram's foreground accessibility tree and uses visible screen text/labels to infer a Reels feed and a creator/caption fingerprint.
- A candidate must remain stable briefly before a local event is recorded. Duplicate repeated events for the same fingerprint are suppressed.
- SQLite stores timestamps and visible creator/caption data. Home, weekly/monthly analytics, daily history and configurable limits are available.
- Manual blocking sends Android Back when the detected Reels feed is active. Reaching the daily limit also blocks the next detected Reel.
- Optional floating counter uses Android's overlay permission.

## Limitations

Instagram does not expose a supported public API for Reel viewing. Accessibility labels and view IDs vary by app version, account, locale, and content, so detection can miss Reels or occasionally misidentify a screen. If the visible accessibility tree does not expose enough creator/caption information, that Reel is not counted. Accessibility service and overlay access require explicit user opt-in. Android may stop background services, and OEM behavior differs. This version does not claim exact or tamper-proof counts. Test on the target device and current Instagram version before relying on it.

All recorded data stays in the app's local database. The app does not use Instagram private APIs, modify Instagram, or inject code.

## Build

Use Android Studio's Build > Build APK(s), or run `./gradlew assembleDebug` (Windows: `gradlew.bat assembleDebug`). The debug APK is written to `app/build/outputs/apk/debug/`.
## 📥 Download ReelCounter

Get the latest version of ReelCounter for Android.

### [⬇️ Download ReelCounter APK](https://github.com/AlanJose-6282/focusbox/releases/latest/download/app-release.apk)

1. Download the APK.
2. Open the downloaded file.
3. Allow installation from your browser if prompted.
4. Install and start using ReelCounter!
