# AGENTS.md

## Scope & Constraints

- **Target platform**: Android only (`Kotlin + Jetpack Compose`).
- **Core feature only**: Log in to Spotify and YouTube Music, pick direction and playlists (including Liked Songs), and transfer them creating new playlists on destination with an unmatched-tracks summary.
- **Keep it minimal**: Do not add extra features (no background auto-sync, no social features, no analytics, no extra streaming providers, no custom backend, no Hilt/Room bloat) unless explicitly requested.
- **Client-first**: On-device Spotify OAuth PKCE and YouTube Music WebView/InnerTube cookies only; credentials live in `local.properties`.

## Build & API Landmines

- **Windows SDK path**: `ANDROID_HOME` / `ANDROID_SDK_ROOT` may be unset in PowerShell; `local.properties` must define `sdk.dir` (plus `SPOTIFY_CLIENT_ID` and `SPOTIFY_REDIRECT_URI`).
- **Quality gate command (Windows PowerShell)**: `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` (PowerShell 5.1 does not support `&&`).
- **Google WebView login**: Google rejects login inside Android `WebView` when `userAgentString` contains `; wv` or `Version/4.0`; always sanitize via `sanitizeWebViewUserAgent`.
- **YouTube Music InnerTube (`WEB_REMIX`)**: Every authenticated request requires `Authorization: SAPISIDHASH ... SAPISID1PHASH ... SAPISID3PHASH ...` with `Origin: https://music.youtube.com`. Strip leading `VL` from `playlistId` before calling `browse/edit_playlist`.
