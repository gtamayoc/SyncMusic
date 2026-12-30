# Bitácora — SyncMusic

Paquete: `com.giutaca123.syncmusic` · Repo: `https://github.com/gtamayoc/SyncMusic`

Registro de cambios, mejoras, correcciones y subidas a Google Play. Formato basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/); las versiones siguen [SemVer](https://semver.org/lang/es/).

## Reglas

- Cada versión publicada lleva: `versionName`, `versionCode`, fecha, resumen de cambios, track(s) de Play y resultado.
- Los cambios no publicados se acumulan en `[Sin publicar]` hasta el release.
- Los cambios funcionales se registran en el mismo commit que el código (o en un `docs:` inmediato).

## [Sin publicar]

## [1.1.0] - 2026-12-29 — versionCode 3

> **Modo de distribución actual (`1.1.0`):** **APK directo** (GitHub Releases). YouTube Music utiliza inicio de sesión local en WebView + InnerTube (sin cuota diaria y con soporte de *Brand Accounts*), mientras que Spotify usa exclusivamente OAuth 2.0 PKCE.

### Agregado
- Migración completa de `applicationId`, `namespace` y todos los paquetes Kotlin a `com.giutaca123.syncmusic` (`versionCode = 3`, `versionName = "1.1.0"`).
- Inicio de sesión local de YouTube Music (`YouTubeMusicLoginDialog`, sin autocierre y con botón explícito **«Usar esta cuenta»**) + cliente InnerTube con `SAPISIDHASH`, `X-Goog-AuthUser` (`SESSION_INDEX`) y `X-Goog-PageId` + `context.user.onBehalfOfUser` (`DELEGATED_SESSION_ID`) para soportar Cuentas de Marca (*Brand Accounts*) sin límite de cuota diaria.
- Eliminación de playlists seleccionadas desde la interfaz principal con diálogo de confirmación (excluyendo siempre «Canciones que me gustan»), implementada en Spotify (`DELETE /me/library?uris=spotify:playlist:{id}` con fallback a `DELETE /playlists/{id}/followers`) y YouTube Music (`POST /playlist/delete`).
- Detección de playlists duplicadas por nombre normalizado en destino (ignorando la lista virtual «Canciones que me gustan») con diálogo de 4 opciones: **Actualizar existente**, **Borrar listas existentes**, **Crear otra con el mismo nombre** y **Crear con otro nombre**.
- Caché persistente local `TrackMatchCache` (`SharedPreferences`, LRU de 2,000 entradas) para no repetir búsquedas entre transferencias/reinicios.
- Botón **«Abrir en YT Music»** en `TransferReportDialog` y prevención de playlists vacías cuando no hay coincidencias.
- Plantillas y documentación: `BITACORA.md`, `CHECKLIST-LANZAMIENTO.md` (conservada como referencia de archivo para Play Store) y verificación automática de secretos + alineación de 16 KB (`zipalign -c -P 16 -v 4`) en `.github/workflows/release.yml`.

### Cambiado
- **Actualización de stack y dependencias (`2026-12-29`, validado con Context7):**
  - Gradle Wrapper `8.13` → `9.9.4`
  - Android Gradle Plugin `8.11.1` → `9.5.3` (Kotlin integrado: eliminados `org.jetbrains.kotlin.android` y `android.kotlinOptions`)
  - Kotlin `2.0.21` → `2.5.0`
  - `compileSdk` `36` → `37.1` (`targetSdk` permanece en `36`)
  - Compose BOM `2024.10.01` → `2026.12.00`
  - AndroidX Core KTX `1.13.1` → `1.20.0`, Activity Compose `1.9.3` → `1.13.1`, Lifecycle `2.8.7` → `2.11.1`, Browser `1.8.0` → `1.10.0`
  - OkHttp `4.12.0` → `5.5.1`, Kotlinx Coroutines `1.9.0` → `1.11.0`, Kotlinx Serialization JSON `1.7.3` → `1.13.0`
- **Auditoría `/github-repo` (`2026-12-29`):** sincronización de `README.md` (anchors corregidos, badge Kotlin 2.5.0, inicio rápido en 3 pasos, distribución APK directa), `CHANGELOG.md`, `SECURITY.md`, `SUPPORT.md`, `CONTRIBUTING.md`, `.github/ISSUE_TEMPLATE/01-bug-report.yml`, `docs/privacy-policy.html`, `docs/data-deletion.html`, `docs/GOOGLE_PLAY_COMPLIANCE.md` y `CHECKLIST-LANZAMIENTO.md`.
- `SpotifyAuthManager.SCOPES` ahora incluye `playlist-modify-public` y `user-library-modify`.
- Cumplimiento Android 16 edge-to-edge: `Modifier.navigationBarsPadding()` en el `bottomBar` de `MainScreen.kt` y diálogo de privacidad con enlace directo a GitHub Pages.

### Eliminado
- Fallback WebView y cliente privado Pathfinder de Spotify (`SpotifyLoginDialog.kt`, `SpotifyPathfinderClient.kt`, `SpotifyWebTokenExtractor.kt`).
- Implementación intermedia de YouTube Data API v3 / `AuthorizationClient` (`play-services-auth`) tras migrar a InnerTube sin cuota diaria.

### Corregido
- Error `Unable to resolve host "accounts.spotify.com"` al volver de Custom Tabs en Android 15/16 (`APP_BACKGROUND` firewall): `MainViewModel` espera a que `MainActivity` vuelva al primer plano antes de intercambiar el código OAuth y `SpotifyAuthManager` reintenta errores transitorios de pre-conexión.
- Matching de canciones en `TrackMatcher`: soporte para canales `VEVO` / espacios en nombres de artista, coincidencia simétrica artista-en-título, limpieza de etiquetas en español (`Video Oficial`, `Letra`, `Audio Oficial`, `Sin Censura`), penalización por variantes (`Remix`, `8D`, `Live`) y tie-breaker a favor de `- Topic` / `Official Audio` / `Official Video`.
- Spotify conteo en `0` y eliminación de playlists: `SpotifyApiClient` envía `Cache-Control: no-cache` en `GET`, toma el máximo entre `items.total` y `tracks.total`, verifica `/playlists/{id}/items?limit=1` cuando `/me/playlists` devuelve un conteo obsoleto menor al recién transferido (TTL 10 min) y migra `deletePlaylist` a `DELETE /me/library?uris=spotify:playlist:{id}` (con fallback automático a `DELETE /playlists/{id}/followers` ante `404`/`405`/`501`/`502`), mostrando aviso claro para reconectar Spotify ante `403 Insufficient client scope`.

### Verificado en dispositivo (`SM_A217M`, `2026-12-29`)
- Validación manual confirmada por el usuario antes de etiquetar `v1.1.0`: Spotify OAuth 2.0 PKCE, YouTube Music (InnerTube + *Brand Accounts*), transferencia bidireccional, resolución de duplicados, eliminación de playlists y stack actualizado (`Gradle 9.9.4`, `AGP 9.5.3`, `Kotlin 2.5.0`, `compileSdk 37.1`, `Compose BOM 2026.12.00`, `OkHttp 5.5.1`).
- **Seguridad:** confirmado que ningún `client_secret_*.json` se rastrea en git ni es necesario en el proyecto Android (excluido en `.gitignore` y CI).

## [1.0.1] - 2026-12-25 — versionCode 2

### Agregado
- Aplicación Android inicial (`com.syncmusic`, `versionCode = 2`) en Kotlin + Jetpack Compose (`minSdk = 26`, `targetSdk = 36`).
- Autenticación inicial con Spotify (OAuth 2.0 PKCE + fallback web) y YouTube Music (WebView/InnerTube).
- Transferencia bidireccional (`Spotify ↔ YT Music`), selección de playlists (incluyendo *Canciones que me gustan*) y resumen de canciones encontradas/no encontradas.
- Almacenamiento cifrado local con Android Keystore (AES-256-GCM), `allowBackup="false"`, reglas de extracción/backup y configuración de red segura.
- Preparación de repositorio en GitHub y sitio estático bilingüe en GitHub Pages (`docs/`).

### Subida a Play
| Fecha | Track | versionCode | Estado |
| --- | --- | --- | --- |
| Pendiente | Internal testing | 3 | En preparación (migración a APIs oficiales completada en código) |
