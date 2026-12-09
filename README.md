# TUNELY — Android Music Player
Developer: **azrinotdev**  
TikTok: **@realajriinii**  
Telegram: **@nobledevelopment**

Kotlin + Jetpack Compose + AndroidX Media3 starter with a dark iOS-inspired glass aesthetic.

## Features
- Home, Search, Library, Player, Guitar Chords and About screens
- Local audio discovery and full-length local playback
- Media3 background playback service and Android media notification support
- Guest-first optional sign-in entry point
- No emoji icons; uses vector Material icons

## Build
Requirements: Android Studio Ladybug+, JDK 17, Android SDK 35.
Open this folder in Android Studio, sync Gradle, then run.
Build debug APK with `gradle assembleDebug`; output: `app/build/outputs/apk/debug/app-debug.apk`.

Termux can push the source to GitHub. Building APK on Android also requires a complete JDK, Android SDK/build-tools and Gradle environment; Android Studio or GitHub Actions is the recommended build route.

## Music licensing
The starter plays local audio files in full. It does not bundle copyrighted streaming tracks. Full-length online catalog streaming, synchronized lyrics and time-synced chords require a licensed provider/API.

## Planned follow-ups
Persistent favorites/playlists, real authentication, online catalog integration, artwork fetching, playback queue and synchronized lyrics/chords are not connected in this starter yet.
