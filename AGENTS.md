# AGENTS.md

## Scope & Constraints

- **Target platform**: Android only (`Kotlin + Jetpack Compose`), package/applicationId `com.giutaca123.syncmusic`.
- **Core feature only**: Log in to Spotify and YouTube Music, pick direction and playlists (including Liked Songs), transfer them creating new playlists on destination with an unmatched-tracks summary, and delete selected non-Liked playlists to support testing.
- **Keep it minimal**: Do not add extra features (no background auto-sync, no social features, no analytics, no extra streaming providers, no custom backend, no Hilt/Room bloat) unless explicitly requested.
- **Play-Store-safe, client-first**: On-device official OAuth only — Spotify OAuth 2.0 PKCE (`CustomTabsIntent` + local loopback receiver + `https://api.spotify.com/v1`) and Google Play Services `AuthorizationClient` + official **YouTube Data API v3** (`https://www.googleapis.com/youtube/v3`). Do **not** reintroduce WebViews, `CookieManager`, `androidx.webkit`, altered User-Agents, InnerTube (`youtubei`), or Spotify Pathfinder endpoints. Credentials live in `local.properties` (and Google Cloud Console for the Android OAuth Client SHA-1).

## Build & Workflow Landmines

- **Windows SDK path**: `ANDROID_HOME` / `ANDROID_SDK_ROOT` may be unset in PowerShell; `local.properties` must define `sdk.dir` (plus `SPOTIFY_CLIENT_ID` and `SPOTIFY_REDIRECT_URI`).
- **Quality gate command (Windows PowerShell)**: `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` (PowerShell 5.1 does not support `&&`).
- **Release tracking**: Update `BITACORA.md` (with `versionCode`, `versionName`, track, and result) and review `CHECKLIST-LANZAMIENTO.md` before generating/uploading a release AAB.
- **Secrets**: Never commit keystores (`*.jks`, `*.keystore`, `*.p12`, `*.pem`), `key.properties`, `local.properties`, `.env*`, `service-account*.json`, or `google-services.json`.
- **YouTube Data API v3**: Free quota is 10,000 units/day (`search.list` = 100 units, `playlists.insert`/`playlistItems.insert` = 50 units). Liked Songs uses `videos.list(myRating=like)` filtered to `snippet.categoryId == "10"`.
