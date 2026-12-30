# Changelog

Todos los cambios notables de este proyecto se documentarán en este archivo. Para el registro detallado orientado a Google Play (tracks, `versionCode` y resultados de subida), consulta [`BITACORA.md`](BITACORA.md).

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y este proyecto adhiere a [Versionado Semántico](https://semver.org/lang/es/).

## [Unreleased]

## [1.1.0] - 2026-12-29

### Added
- Migración de paquete y `applicationId` a `com.giutaca123.syncmusic` (`1.1.0`, `versionCode = 3`).
- Detección y resolución de playlists duplicadas por nombre normalizado en destino (4 opciones: actualizar existente, borrar duplicados seleccionados, crear otra con el mismo nombre o crear con otro nombre).
- Caché local persistente de coincidencias (`TrackMatchCache`) para acelerar transferencias repetidas sin repetir búsquedas.
- Eliminación de playlists seleccionadas con diálogo de confirmación (nunca elimina «Canciones que me gustan»).
- Botón **«Abrir en YT Music»** en el resumen final de transferencia y soporte de edge-to-edge (`navigationBarsPadding`) en Android 16.

### Changed
- **YouTube Music (distribución directa por APK):** migración a WebView local (`YouTubeMusicLoginDialog`, confirmación explícita con **«Usar esta cuenta»**) + InnerTube (`SAPISIDHASH`, `X-Goog-AuthUser`, `X-Goog-PageId` / `context.user.onBehalfOfUser`) para soportar cuentas de marca (*Brand Accounts*) y eliminar el límite de cuota diaria de YouTube Data API v3.
- **Spotify:** autenticación exclusivamente vía OAuth 2.0 PKCE (eliminados WebView y cliente Pathfinder), con scope `user-library-modify` y `playlist-modify-public` para permitir gestión y eliminación de playlists.
- **Actualización de stack y dependencias:** Gradle `9.9.4`, AGP `9.5.3` (Kotlin integrado), Kotlin `2.5.0`, `compileSdk = 37.1` (`targetSdk = 36`), Compose BOM `2026.12.00`, AndroidX Core `1.20.0`, Activity Compose `1.13.1`, Lifecycle `2.11.1`, Browser `1.10.0`, OkHttp `5.5.1`, Kotlinx Coroutines `1.11.0` y Kotlinx Serialization JSON `1.13.0`.
- Documentación y plantillas de repositorio actualizadas para reflejar la arquitectura y distribución `1.1.0` (`README.md`, `SECURITY.md`, `SUPPORT.md`, `CONTRIBUTING.md`, `PRIVACY_POLICY.md`, `docs/*.html` y `.github/ISSUE_TEMPLATE/01-bug-report.yml`).

### Fixed
- Reconciliación del conteo de canciones en Spotify cuando `/me/playlists` devuelve `0` o un valor obsoleto tras transferir (`Cache-Control: no-cache` + verificación de `/playlists/{id}/items?limit=1`).
- Migración del borrado de playlists en Spotify a `DELETE /me/library?uris=spotify:playlist:{id}` con fallback a `DELETE /playlists/{id}/followers` y mensaje claro en `403 Insufficient client scope`.
- Mejoras en el emparejamiento de canciones (`TrackMatcher`): canales `VEVO` / `- Topic`, limpieza de etiquetas en español, coincidencia artista-en-título y penalización de variantes (`Remix`, `8D`, `Live`).
- Carrera `APP_BACKGROUND`/DNS al volver de Custom Tabs en Android 15/16 durante el intercambio OAuth de Spotify.

Ver detalle cronológico completo en [`BITACORA.md`](BITACORA.md).

## [1.0.1] - 2026-12-25

### Added
- Aplicación Android (`com.syncmusic`, `versionCode = 2`) en Kotlin + Jetpack Compose (`minSdk = 26`, `targetSdk = 36`).
- Autenticación con Spotify (OAuth 2.0 PKCE con receptor loopback local y respaldo de sesión web) y YouTube Music (WebView e InnerTube `WEB_REMIX`).
- Selección de dirección de transferencia (`Spotify ↔ YT Music`), selección de playlists (incluyendo *Canciones que me gustan*) y transferencia con resumen de canciones encontradas y no encontradas.
- Almacenamiento cifrado local con Android Keystore (AES-256-GCM), `allowBackup="false"`, reglas de extracción/backup y configuración de red segura (`cleartextTrafficPermitted="false"` excepto loopback `127.0.0.1`).
- Suite de pruebas unitarias para sesiones cifradas, PKCE, clientes de Spotify y YouTube Music, emparejamiento de pistas, servicio de transferencia y `MainViewModel`.
- Preparación de repositorio público en GitHub: `LICENSE` (MIT), `SECURITY.md`, `CODE_OF_CONDUCT.md`, `SUPPORT.md`, `.gitattributes`, plantillas YAML de issues/PR, `CODEOWNERS`, Dependabot y workflow de **Android CI** en GitHub Actions.
- Sitio estático bilingüe (ES/EN) para GitHub Pages en `docs/` (`index.html`, `privacy-policy.html`, `data-deletion.html`) junto con `PRIVACY_POLICY.md`, `docs/GOOGLE_PLAY_COMPLIANCE.md` y `docs/PLAY_STORE_LISTING.md`.

[Unreleased]: https://github.com/gtamayoc/SyncMusic/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/gtamayoc/SyncMusic/compare/v1.0.1...v1.1.0
[1.0.1]: https://github.com/gtamayoc/SyncMusic/releases/tag/v1.0.1
