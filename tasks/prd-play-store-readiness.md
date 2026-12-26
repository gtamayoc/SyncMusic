# PRD: Preparación integral de SyncMusic para Google Play (Play-Store-Safe)

## 1. Overview
Refactorizar **SyncMusic** para eliminar los riesgos bloqueantes de políticas de Google Play y terceros (WebViews con User-Agent camuflado, captura de cookies `SAPISID`, API privada InnerTube de YouTube Music y API privada Pathfinder de Spotify), migrar a flujos de autenticación y APIs oficiales (**Google Play Services `AuthorizationClient` + YouTube Data API v3** y **Spotify OAuth 2.0 PKCE únicamente**), actualizar la identidad del paquete a `com.giutaca123.syncmusic`, corregir los detalles de edge-to-edge de Android 16 (API 36), agregar eliminación de playlists seleccionadas para facilitar pruebas previas al lanzamiento y adoptar las plantillas y estándares operativos de `C:\discolocal\PROYECTOS\001 - PLAY STORE\RECURSOS Y APRENDIZAJES`.

## 2. Goals
- Eliminar por completo todo acceso no oficial (WebViews de login, captura de cookies, InnerTube y Pathfinder) para cumplir con las políticas de Google Play, Google OAuth 2.0, YouTube API Services y Spotify Developer Terms.
- Migrar `applicationId`, `namespace` y todos los paquetes Kotlin a `com.giutaca123.syncmusic` antes de la primera publicación en Play Console.
- Agregar la capacidad de eliminar playlists seleccionadas (excluyendo «Canciones que me gustan») para facilitar las pruebas previas al lanzamiento.
- Garantizar cumplimiento técnico de Android 16 (`targetSdk = 36`, edge-to-edge con insets reales, 16 KB page sizes, 64 bits, R8/ProGuard, sin secretos en git).
- Integrar las plantillas de `RECURSOS Y APRENDIZAJES` (`BITACORA.md`, `CHECKLIST-LANZAMIENTO.md`, `.gitignore` ampliado y política de privacidad completa) en coherencia con la documentación existente en el repositorio público (`gtamayoc/SyncMusic`) y GitHub Pages.
- Dejar documentado y verificable el proceso de configuración en Google Cloud (YouTube Data API v3), Spotify Developer Dashboard, build release firmado (`.aab`) y declaraciones obligatorias de Google Play Console.

## 3. Quality Gates

These commands must pass for every user story:
- `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` - Pruebas unitarias, análisis estático Android Lint y compilación debug en Windows PowerShell.

For UI stories (US-004, US-006, US-008), also include:
- Prueba manual en dispositivo o emulador Android API 35/36 verificando: edge-to-edge con navegación por gestos (sin solapamiento en el `bottomBar`), flujo de autenticación oficial (Google Play Services `AuthorizationClient` + Custom Tabs de Spotify), eliminación de playlists de prueba con confirmación y borrado inmediato de sesiones locales al pulsar **Desconectar**.

## 4. User Stories

### US-001: Adoptar plantillas y reglas operativas de `RECURSOS Y APRENDIZAJES`
**Description:** As a developer preparing SyncMusic for Google Play, I want the repository to include the standard templates, secret-ignore rules, and release tracking docs from `RECURSOS Y APRENDIZAJES` so that every release follows a repeatable, compliant workflow.

**Acceptance Criteria:**
- [ ] Ampliar `.gitignore` en la raíz con todas las reglas faltantes de `gitignore-app`.
- [ ] Crear `BITACORA.md` en la raíz siguiendo la plantilla de `RECURSOS Y APRENDIZAJES`, con `Paquete: com.giutaca123.syncmusic`, sección `[Sin publicar]`, entrada histórica `[1.0.1] - 2026-12-25 — versionCode 2` y tabla de subidas a Google Play; referenciar `BITACORA.md` desde `CHANGELOG.md`.
- [ ] Crear `CHECKLIST-LANZAMIENTO.md` en la raíz adaptado a SyncMusic (`com.giutaca123.syncmusic`, `targetSdk = 36`, 16 KB, Play App Signing, Data Safety, cuenta personal nueva 12 testers / 14 días, pasos de Google Cloud + YouTube Data API v3, explicación de Spotify Personal vs Extended Quota/Business y assets gráficos diferidos al final).
- [ ] Actualizar `AGENTS.md` de SyncMusic para documentar la arquitectura Play-Store-safe, `com.giutaca123.syncmusic`, eliminación de playlists y la obligación de actualizar `BITACORA.md` y `CHECKLIST-LANZAMIENTO.md`.
- [ ] Confirmar que `git ls-files` no rastrea ningún secreto.

### US-002: Migrar `applicationId`, `namespace` y paquetes Kotlin a `com.giutaca123.syncmusic`
**Description:** As a developer publishing on Google Play, I want a globally unique `applicationId` and matching Kotlin package/namespace (`com.giutaca123.syncmusic`) so that the app can be registered cleanly in Play Console and Google Cloud Console.

**Acceptance Criteria:**
- [ ] Actualizar `app/build.gradle.kts` con `namespace = "com.giutaca123.syncmusic"`, `applicationId = "com.giutaca123.syncmusic"`, `versionCode = 3` y `versionName = "1.1.0"`.
- [ ] Mover todos los archivos fuente y pruebas de `com/syncmusic/` a `com/giutaca123/syncmusic/`, actualizando `package` e `import`.
- [ ] Actualizar `app/proguard-rules.pro` reemplazando `com.syncmusic.**` por `com.giutaca123.syncmusic.**`.
- [ ] Verificar que no queden directorios vacíos bajo `app/src/main/java/com/syncmusic/` ni `app/src/test/java/com/syncmusic/`.

### US-003: Eliminar fallback WebView y API privada Pathfinder de Spotify (solo OAuth 2.0 PKCE oficial)
**Description:** As a developer complying with Spotify Developer Terms and Google Play policies, I want Spotify authentication and playlist operations to use only the official OAuth 2.0 PKCE flow and official Spotify Web API so that no WebView token interception or private endpoints remain in the app.

**Acceptance Criteria:**
- [ ] Eliminar `SpotifyLoginDialog.kt`, `SpotifyPathfinderClient.kt`, `SpotifyWebTokenExtractor.kt` y sus pruebas.
- [ ] Remover `SpotifyWebStatus`, `spotifyWebStatus` y los campos `clientToken`/`isWebSession` de `SpotifyTokens`.
- [ ] Remover `authenticateWithWebAccessToken`, `fetchWebPlayerProfile`, `HASH_PROFILE_ATTRIBUTES`, `partnerBaseUrl` y la delegación a `SpotifyPathfinderClient`.
- [ ] Remover `hasSpotifyWebCookie()` y `clearSpotifyWebCookies()` de `AppContainer.kt` y toda lógica de sesión web de `MainViewModel.kt`, `MainActivity.kt` y `MainScreen.kt`.
- [ ] Cuando `BuildConfig.SPOTIFY_CLIENT_ID` esté vacío y se pulse **Conectar**, mostrar un `errorMessage` claro en español sin abrir WebView.
- [ ] Actualizar `SpotifyAuthManagerTest.kt`, `SpotifyApiClientTest.kt`, `SessionStoreTest.kt` y `MainViewModelTest.kt`.

### US-004: Reemplazar WebView de YouTube Music por autenticación oficial de Google (`AuthorizationClient`)
**Description:** As a user connecting my YouTube account, I want to authorize SyncMusic using Google Play Services official OAuth (`AuthorizationClient`) without embedded WebViews or cookie scraping.

**Acceptance Criteria:**
- [ ] Agregar `com.google.android.gms:play-services-auth` y eliminar `androidx.webkit`.
- [ ] Eliminar `YouTubeMusicLoginDialog.kt`, `SapisidHashGenerator.kt`, `SapisidHashGeneratorTest.kt`, `clearYtMusicWebCookies()` y las exclusiones de `app_webview`.
- [ ] Reemplazar `YouTubeMusicSession` por `YouTubeAuthSession` cifrado con `AndroidKeyStoreSessionCipher`.
- [ ] Crear `YouTubeAuthProvider` y `GoogleYouTubeAuthManager` basado en `Identity.getAuthorizationClient(context)` con scope `https://www.googleapis.com/auth/youtube`.
- [ ] Integrar `ActivityResultLauncher<IntentSenderRequest>` en `MainActivity.kt`.
- [ ] Agregar pruebas unitarias para `GoogleYouTubeAuthManager` y `MainViewModel`.

### US-005: Migrar `YouTubeMusicApiClient` de InnerTube a YouTube Data API v3 oficial
**Description:** As a user transferring playlists between Spotify and YouTube Music, I want all YouTube operations to use the official YouTube Data API v3.

**Acceptance Criteria:**
- [ ] Reescribir `YouTubeMusicApiClient.kt` contra `https://www.googleapis.com/youtube/v3` con `Authorization: Bearer <accessToken>`.
- [ ] Implementar `fetchAccountInfo()`, `listPlaylists()` paginado, `getPlaylistTracks()` (filtrando `snippet.categoryId == "10"` para Liked Songs y parseando duración ISO-8601), `searchCandidates()`, `createPlaylistWithTracks()` y `deletePlaylist()`.
- [ ] Mapear errores `401` (sesión expirada) y `403 quotaExceeded` a mensajes claros en español.
- [ ] Reescribir `YouTubeMusicApiClientTest.kt` con `MockWebServer`.

### US-006: Cumplimiento UI de Android 16 (edge-to-edge, insets y diálogo de privacidad actualizado)
**Description:** As a user on Android 16 (API 36), I want all controls and dialogs to respect system bars without overlap and clearly reflect the official OAuth privacy model.

**Acceptance Criteria:**
- [ ] Aplicar `Modifier.navigationBarsPadding()` al contenido del `bottomBar` en `MainScreen.kt`.
- [ ] Confirmar ausencia de `onBackPressed()` deprecado y de restricciones de orientación en `AndroidManifest.xml`.
- [ ] Actualizar `strings.xml` y `PrivacyPolicyDialog` con el modelo OAuth oficial y enlace a `https://gtamayoc.github.io/SyncMusic/privacy-policy.html`.
- [ ] Mantener altura táctil mínima de `48.dp` y `contentDescription` accesible.

### US-007: Actualizar documentación legal, Data Safety, CI de verificación 16 KB y guía de Play Console
**Description:** As a developer submitting SyncMusic to Google Play Console, I want the privacy policy, Data Safety answers, release workflow, and store listing docs to accurately reflect the Play-Store-safe architecture.

**Acceptance Criteria:**
- [ ] Actualizar `PRIVACY_POLICY.md`, `docs/privacy-policy.html` y `docs/data-deletion.html` (sin WebView/SAPISID/Pathfinder, agregando secciones Menores, Derechos del usuario y Cambios en la política).
- [ ] Actualizar `docs/GOOGLE_PLAY_COMPLIANCE.md`, `docs/PLAY_STORE_LISTING.md`, `README.md`, `SUPPORT.md` y `.app-review-readiness.json` con `com.giutaca123.syncmusic`, `1.1.0 (3)` y coherencia de Data Safety con `play-services-auth`.
- [ ] Actualizar `.github/workflows/release.yml` para verificar secretos en `git ls-files` y ejecutar `zipalign -c -P 16 -v 4` en builds release firmados.
- [ ] Actualizar `BITACORA.md` en `[Sin publicar]`.

### US-008: Eliminar playlists seleccionadas para facilitar pruebas previas al lanzamiento
**Description:** As a user testing playlist transfers before publishing, I want to delete selected playlists (never Liked Songs) from the active source service with confirmation so that I can clean up test playlists easily.

**Acceptance Criteria:**
- [ ] Agregar `suspend fun deletePlaylist(playlistId: String)` a `MusicServiceClient`.
- [ ] Implementar `SpotifyApiClient.deletePlaylist` (`DELETE /playlists/{id}/followers`, incluyendo `playlist-modify-public` en `SCOPES`) y `YouTubeMusicApiClient.deletePlaylist` (`DELETE /playlists?id={id}`), rechazando `LIKED_SONGS_PLAYLIST_ID`.
- [ ] En `MainViewModel.kt`, agregar `isDeletingPlaylists`, `deletableSelectedPlaylists`, `canDeleteSelected` y `deleteSelectedPlaylists()`.
- [ ] En `MainScreen.kt`, mostrar un botón accesible **Eliminar** con diálogo de confirmación explicando el efecto en Spotify (dejar de seguir/quitar de la biblioteca) y en YouTube Music (eliminar permanentemente), indicando que «Canciones que me gustan» nunca se elimina.
- [ ] Agregar pruebas unitarias en `SpotifyApiClientTest`, `YouTubeMusicApiClientTest` y `MainViewModelTest`.

## 5. Functional Requirements
- **FR-1:** `applicationId` y `namespace` unificados en `com.giutaca123.syncmusic`.
- **FR-2:** Sin `WebView`, `CookieManager`, `androidx.webkit`, `InnerTube`, `SAPISID`, `api-partner.spotify.com` ni `spclient.wg.spotify.com` en `app/src/main/`.
- **FR-3:** Spotify solo por OAuth 2.0 PKCE oficial y `https://api.spotify.com/v1`.
- **FR-4:** YouTube Music solo por `AuthorizationClient` (`https://www.googleapis.com/auth/youtube`) y `https://www.googleapis.com/youtube/v3`.
- **FR-5:** Liked Songs de YouTube filtrado a `snippet.categoryId == "10"`.
- **FR-6:** Eliminación de playlists seleccionadas con confirmación, excluyendo siempre `LIKED_SONGS_PLAYLIST_ID`.
- **FR-7:** Borrado inmediato de tokens cifrados al pulsar **Desconectar**.
- **FR-8:** `bottomBar` con `navigationBarsPadding()` en Android 16 edge-to-edge.
- **FR-9:** Coherencia total entre política de privacidad, diálogo in-app y Data Safety.
- **FR-10:** `BITACORA.md`, `CHECKLIST-LANZAMIENTO.md` y `.gitignore` alineados con `RECURSOS Y APRENDIZAJES`.

## 6. Non-Goals (Out of Scope)
- Sin backend propio, sincronización automática, cuentas propias de SyncMusic, analítica, anuncios, Play Billing, Hilt ni Room.
- Sin rediseño visual ni generación de assets gráficos de tienda en esta fase (se dejan para el final).
- Sin automatizar el registro en Google Cloud Console, Spotify Developer Dashboard ni Google Play Console.
- Sin pasar el repositorio a privado (se mantiene público para GitHub Pages).

## 7. Technical Considerations
- `com.google.android.gms:play-services-auth:21.3.0` requiere Google Play Services en el dispositivo y un **OAuth Client ID de tipo Android** en Google Cloud con `packageName = com.giutaca123.syncmusic` y las huellas SHA-1 de debug, upload keystore y Play App Signing.
- El scope `https://www.googleapis.com/auth/youtube` es sensible; requiere *Test users* durante pruebas y verificación OAuth de Google antes de producción pública.
- YouTube Data API v3 tiene una cuota diaria estándar de `10,000` unidades/día.
- Spotify en modo Personal permite hasta 5 usuarios en *User Management* (requiere Premium en el titular); público general requiere *Extended Quota / Business*.

## 8. Success Metrics
- `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` en verde.
- `0` referencias a WebView / APIs privadas en `app/src/main/`.
- `0` secretos rastreados en `git ls-files`.
- `zipalign -c -P 16 -v 4` exitoso sobre el APK release y alineación ELF `0x4000` confirmada para cualquier `.so`.
