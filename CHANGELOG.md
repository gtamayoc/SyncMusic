# Changelog

Todos los cambios notables de este proyecto se documentarán en este archivo. Para el registro detallado orientado a Google Play (tracks, `versionCode` y resultados de subida), consulta [`BITACORA.md`](BITACORA.md).

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y este proyecto adhiere a [Versionado Semántico](https://semver.org/lang/es/).

## [Unreleased]

- Preparación **Play-Store-safe (`1.1.0`, `versionCode = 3`)**: migración de paquete a `com.giutaca123.syncmusic`, eliminación de WebViews/APIs privadas (InnerTube y Pathfinder), autenticación oficial con Google Play Services `AuthorizationClient` + **YouTube Data API v3**, Spotify únicamente vía OAuth 2.0 PKCE, eliminación de playlists seleccionadas para pruebas y adopción de plantillas (`BITACORA.md`, `CHECKLIST-LANZAMIENTO.md`). Ver detalle completo en [`BITACORA.md`](BITACORA.md).

## [1.0.1] - 2026-12-25

### Added
- Aplicación Android (`com.syncmusic`, `versionCode = 2`) en Kotlin + Jetpack Compose (`minSdk = 26`, `targetSdk = 36`).
- Autenticación con Spotify (OAuth 2.0 PKCE con receptor loopback local y respaldo de sesión web) y YouTube Music (WebView e InnerTube `WEB_REMIX`).
- Selección de dirección de transferencia (`Spotify ↔ YT Music`), selección de playlists (incluyendo *Canciones que me gustan*) y transferencia con resumen de canciones encontradas y no encontradas.
- Almacenamiento cifrado local con Android Keystore (AES-256-GCM), `allowBackup="false"`, reglas de extracción/backup y configuración de red segura (`cleartextTrafficPermitted="false"` excepto loopback `127.0.0.1`).
- Suite de pruebas unitarias para sesiones cifradas, PKCE, clientes de Spotify y YouTube Music, emparejamiento de pistas, servicio de transferencia y `MainViewModel`.
- Preparación de repositorio público en GitHub: `LICENSE` (MIT), `SECURITY.md`, `CODE_OF_CONDUCT.md`, `SUPPORT.md`, `.gitattributes`, plantillas YAML de issues/PR, `CODEOWNERS`, Dependabot y workflow de **Android CI** en GitHub Actions.
- Sitio estático bilingüe (ES/EN) para GitHub Pages en `docs/` (`index.html`, `privacy-policy.html`, `data-deletion.html`) junto con `PRIVACY_POLICY.md`, `docs/GOOGLE_PLAY_COMPLIANCE.md` y `docs/PLAY_STORE_LISTING.md`.

[Unreleased]: https://github.com/gtamayoc/SyncMusic/compare/v1.0.1...HEAD
[1.0.1]: https://github.com/gtamayoc/SyncMusic/releases/tag/v1.0.1
