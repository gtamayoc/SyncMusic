# SyncMusic

Aplicación Android minimalista y **100 % local (client-first)** en **Kotlin + Jetpack Compose** (`com.giutaca123.syncmusic`) para transferir playlists —incluyendo *«Canciones que me gustan»*— entre **Spotify** y **YouTube Music** usando únicamente sus **APIs oficiales**, sin backend propio, WebViews, analítica ni anuncios.

[![Android CI](https://github.com/gtamayoc/SyncMusic/actions/workflows/android-ci.yml/badge.svg)](https://github.com/gtamayoc/SyncMusic/actions/workflows/android-ci.yml)
[![Release](https://img.shields.io/github/v/release/gtamayoc/SyncMusic?display_name=tag)](https://github.com/gtamayoc/SyncMusic/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Android API](https://img.shields.io/badge/API-26%E2%80%9336-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)

[Características](#-características) · [Inicio rápido](#-inicio-rápido) · [Privacidad y seguridad](#-privacidad-y-seguridad) · [Google Play](#-preparación-para-google-play) · [Contribuir](#-contribución)

---

## Características

- **Transferencia bidireccional:** `Spotify → YouTube Music` y `YouTube Music → Spotify`.
- **Incluye «Canciones que me gustan»:** en YouTube Data API v3 se filtran los videos con «Me gusta» de la categoría Música (`categoryId == "10"`).
- **Copias seguras:** crea nuevas playlists en el destino sin borrar ni alterar las originales.
- **Eliminación de listas de prueba:** botón **Eliminar** con confirmación para quitar playlists seleccionadas (nunca elimina «Canciones que me gustan»).
- **Resumen transparente:** muestra cuántas canciones se emparejaron y cuáles no se encontraron.
- **APIs oficiales 100 % en el dispositivo:** Spotify OAuth 2.0 PKCE (`https://api.spotify.com/v1`) y Google Play Services `AuthorizationClient` + **YouTube Data API v3** (`https://www.googleapis.com/youtube/v3`).
- **Seguridad por defecto:** tokens OAuth cifrados con **Android Keystore (AES-256-GCM)**, copias de seguridad deshabilitadas (`allowBackup="false"`) y tráfico externo solo HTTPS.

## Requisitos

- **JDK 17**
- **Android SDK 36** (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`)
- **Dispositivo/emulador con Google Play Services** (para `AuthorizationClient`)
- **Android Studio** o el Gradle Wrapper incluido (`gradlew.bat` / `gradlew`)

## Inicio rápido

1. **Configura `local.properties`:**
   Copia [`local.properties.example`](local.properties.example) a `local.properties` y completa `sdk.dir` y tu `SPOTIFY_CLIENT_ID` (obtenido en el [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) con la URI `http://127.0.0.1:43219/callback`).
   ```properties
   sdk.dir=C\:\\Users\\<tu-usuario>\\AppData\\Local\\Android\\Sdk
   SPOTIFY_CLIENT_ID=tu_client_id_de_spotify
   SPOTIFY_REDIRECT_URI=http://127.0.0.1:43219/callback
   ```

2. **Configura Google Cloud Console (YouTube Data API v3):**
   Sigue los pasos de la sección 1 en [`CHECKLIST-LANZAMIENTO.md`](CHECKLIST-LANZAMIENTO.md) para habilitar **YouTube Data API v3**, configurar la pantalla de consentimiento OAuth y registrar el OAuth Client ID Android de **`com.giutaca123.syncmusic`** con tu huella SHA-1 (`.\gradlew.bat signingReport`).

3. **Ejecuta pruebas, Lint y compila el APK debug:**
   ```powershell
   .\gradlew.bat testDebugUnitTest lintDebug assembleDebug
   ```

4. **Instala en tu dispositivo Android (opcional):**
   ```powershell
   .\gradlew.bat :app:installDebug
   ```

## Privacidad y seguridad

- **Política de Privacidad (web pública para Google Play):** [https://gtamayoc.github.io/SyncMusic/privacy-policy.html](https://gtamayoc.github.io/SyncMusic/privacy-policy.html) (fuente: [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md))
- **Eliminación de datos:** [https://gtamayoc.github.io/SyncMusic/data-deletion.html](https://gtamayoc.github.io/SyncMusic/data-deletion.html)
- **Seguridad y reporte privado de vulnerabilidades:** consulta [`SECURITY.md`](SECURITY.md).

La app únicamente solicita el permiso `android.permission.INTERNET` y utiliza `com.google.android.gms:play-services-auth` exclusivamente para autorización OAuth oficial.

## Preparación para Google Play

- **Checklist de lanzamiento (Google Cloud, Spotify, pruebas, assets y Play Console):** [`CHECKLIST-LANZAMIENTO.md`](CHECKLIST-LANZAMIENTO.md)
- **Bitácora de versiones y subidas:** [`BITACORA.md`](BITACORA.md)
- **Auditoría de cumplimiento (`targetSdk = 36`, 16 KB, R8, Keystore, edge-to-edge):** [`docs/GOOGLE_PLAY_COMPLIANCE.md`](docs/GOOGLE_PLAY_COMPLIANCE.md)
- **Ficha de tienda y respuestas de Data Safety:** [`docs/PLAY_STORE_LISTING.md`](docs/PLAY_STORE_LISTING.md)

## Contribución

Consulta [`CONTRIBUTING.md`](CONTRIBUTING.md), [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md), [`SUPPORT.md`](SUPPORT.md) y [`CHANGELOG.md`](CHANGELOG.md).

## Licencia

Distribuido bajo la licencia **MIT**. Consulta [`LICENSE`](LICENSE) para más información.
