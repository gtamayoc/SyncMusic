# AGENTS.md

## Scope & Constraints

- **Target platform**: Android only (`Kotlin + Jetpack Compose`), package/applicationId `com.giutaca123.syncmusic`.
- **Core feature only**: Log in to Spotify and YouTube Music, pick direction and playlists (including Liked Songs), transfer them creating/updating playlists on destination with an unmatched-tracks summary, resolve duplicate playlist names, and delete selected non-Liked playlists.
- **Keep it minimal**: Do not add extra features (no background auto-sync, no social features, no analytics, no extra streaming providers, no custom backend, no Hilt/Room bloat) unless explicitly requested.
- **Client-first auth architecture (APK distribution)**:
  - **Spotify**: Official OAuth 2.0 PKCE (`CustomTabsIntent` + local loopback receiver + `https://api.spotify.com/v1`). Credentials live in `local.properties`.
  - **YouTube Music**: Local WebView login (`YouTubeMusicLoginDialog`) with explicit channel/Brand Account confirmation + InnerTube (`https://music.youtube.com/youtubei/v1`) authenticated with `SAPISIDHASH`, `X-Goog-AuthUser`, and `X-Goog-PageId` (`context.user.onBehalfOfUser` for Brand Accounts). Encrypted at rest with Android Keystore (`SessionStore`). This replaces YouTube Data API v3 to avoid the 10,000 units/day quota limit. Note: because of WebView + InnerTube, this build targets direct APK distribution rather than Google Play Store.

## Build & Workflow Landmines

- **Windows SDK path**: `ANDROID_HOME` / `ANDROID_SDK_ROOT` may be unset in PowerShell; `local.properties` must define `sdk.dir` (plus `SPOTIFY_CLIENT_ID` and `SPOTIFY_REDIRECT_URI`).
- **Quality gate command (Windows PowerShell)**: `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` (PowerShell 5.1 does not support `&&`).
- **Release tracking**: Update `BITACORA.md` (with `versionCode`, `versionName`, track, and result) before generating a release APK/AAB.
- **Secrets**: Never commit keystores (`*.jks`, `*.keystore`, `*.p12`, `*.pem`), `key.properties`, `local.properties`, `.env*`, `service-account*.json`, `client_secret*.json`, or `google-services.json`.
- **YouTube Music InnerTube**: No daily API quota limit. Always send `X-Goog-PageId` + `context.user.onBehalfOfUser` when `pageId` is present so playlists are created/read in the selected Brand Account. Never auto-close `YouTubeMusicLoginDialog` before the user confirms the active channel.
- **Device deploy & smoke test**: After any code or UI change, if an Android device/emulator is connected via ADB (`adb devices`), always install the debug build (`.\gradlew.bat :app:installDebug`) and launch the app (`adb shell am start -n com.giutaca123.syncmusic/.MainActivity`). In the final reply, always state clearly what build/device was installed and launched, plus a concise checklist of manual tests to run for the changes made.
