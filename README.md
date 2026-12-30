# SyncMusic

Aplicación Android minimalista y **100 % local (client-first)** en **Kotlin + Jetpack Compose** (`com.giutaca123.syncmusic`) para transferir playlists —incluyendo *«Canciones que me gustan»*— entre **Spotify** y **YouTube Music** sin backend propio, analítica ni anuncios.

[![Android CI](https://github.com/gtamayoc/SyncMusic/actions/workflows/android-ci.yml/badge.svg)](https://github.com/gtamayoc/SyncMusic/actions/workflows/android-ci.yml)
[![Release](https://img.shields.io/github/v/release/gtamayoc/SyncMusic?display_name=tag)](https://github.com/gtamayoc/SyncMusic/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Android API](https://img.shields.io/badge/API-26%E2%80%9336-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)

[Características](#características) · [Inicio rápido](#inicio-rápido) · [Privacidad y seguridad](#privacidad-y-seguridad) · [Distribución y documentación](#distribución-y-documentación) · [Contribución](#contribución)

---

## Características

- **Transferencia bidireccional:** `Spotify → YouTube Music` y `YouTube Music → Spotify`.
- **Incluye «Canciones que me gustan»:** en YouTube Music lee directamente tu biblioteca y tus canciones con «Me gusta» (`VLLM`).
- **Copias seguras y resolución de duplicados:** detecta playlists con nombre repetido en destino y ofrece actualizar la existente, borrar duplicados seleccionados, crear otra con el mismo nombre o renombrarla.
- **Caché local de coincidencias:** `TrackMatchCache` guarda emparejamientos en el dispositivo para acelerar transferencias repetidas.
- **Eliminación de listas de prueba y conteo fiel:** botón **Eliminar** con confirmación (`DELETE /me/library` en Spotify y `POST /playlist/delete` en YouTube Music; nunca elimina «Canciones que me gustan») y reconciliación de conteo tras transferir.
- **100 % en el dispositivo:** Spotify OAuth 2.0 PKCE oficial (`https://api.spotify.com/v1`) y YouTube Music vía InnerTube (`https://music.youtube.com/youtubei/v1`) con inicio de sesión local y soporte de cuentas de marca (*Brand Accounts*), sin límite de cuota diaria de YouTube Data API v3.
- **Seguridad por defecto:** tokens y sesiones cifrados con **Android Keystore (AES-256-GCM)**, copias de seguridad deshabilitadas (`allowBackup="false"`) y tráfico externo solo HTTPS.

## Requisitos

- **JDK 17**
- **Android SDK 37.1** (`compileSdk = 37.1`, `targetSdk = 36`, `minSdk = 26`)
- **Gradle 9.9.4**, **AGP 9.5.3** (Kotlin integrado) y **Kotlin 2.5.0** (incluidos vía Gradle Wrapper)

## Inicio rápido

1. **Configura `local.properties`:**
   Copia [`local.properties.example`](local.properties.example) a `local.properties` y completa `sdk.dir` y tu `SPOTIFY_CLIENT_ID` (obtenido en el [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) con la URI `http://127.0.0.1:43219/callback`).
   ```properties
   sdk.dir=C\:\\Users\\<tu-usuario>\\AppData\\Local\\Android\\Sdk
   SPOTIFY_CLIENT_ID=tu_client_id_de_spotify
   SPOTIFY_REDIRECT_URI=http://127.0.0.1:43219/callback
   ```

2. **Ejecuta pruebas, Lint y compila/instala el APK debug:**
   ```powershell
   .\gradlew.bat testDebugUnitTest lintDebug assembleDebug
   .\gradlew.bat :app:installDebug
   ```

3. **Inicia sesión en ambos servicios:**
   Conecta Spotify (OAuth 2.0 PKCE en navegador) y YouTube Music (inicio de sesión local en WebView; elige tu canal personal o cuenta de marca y pulsa **«Usar esta cuenta»**).

## Privacidad y seguridad

- **Política de Privacidad (web pública):** [https://gtamayoc.github.io/SyncMusic/privacy-policy.html](https://gtamayoc.github.io/SyncMusic/privacy-policy.html) (fuente: [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md))
- **Eliminación de datos:** [https://gtamayoc.github.io/SyncMusic/data-deletion.html](https://gtamayoc.github.io/SyncMusic/data-deletion.html)
- **Seguridad y reporte privado de vulnerabilidades:** consulta [`SECURITY.md`](SECURITY.md).

La app únicamente solicita el permiso `android.permission.INTERNET` y no incluye SDKs de analítica, publicidad ni servidor propio.

## Distribución y documentación

La versión `1.1.0 (versionCode = 3)` está orientada a **distribución directa por APK** desde [GitHub Releases](https://github.com/gtamayoc/SyncMusic/releases), ya que el cliente de YouTube Music utiliza inicio de sesión local en WebView + InnerTube para evitar el límite de cuota diaria de YouTube Data API v3 y soportar cuentas de marca (*Brand Accounts*).

- **Bitácora de versiones y cambios:** [`BITACORA.md`](BITACORA.md) y [`CHANGELOG.md`](CHANGELOG.md)

<details>
<summary>Documentación archivada de referencia (Google Play)</summary>

Estos documentos se conservan como referencia histórica en caso de evaluar una futura variante exclusiva para Google Play:

- **Checklist de lanzamiento:** [`CHECKLIST-LANZAMIENTO.md`](CHECKLIST-LANZAMIENTO.md)
- **Auditoría de cumplimiento:** [`docs/GOOGLE_PLAY_COMPLIANCE.md`](docs/GOOGLE_PLAY_COMPLIANCE.md)
- **Ficha de tienda y Data Safety:** [`docs/PLAY_STORE_LISTING.md`](docs/PLAY_STORE_LISTING.md)

</details>

## Contribución

Consulta [`CONTRIBUTING.md`](CONTRIBUTING.md), [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md), [`SUPPORT.md`](SUPPORT.md) y [`CHANGELOG.md`](CHANGELOG.md).

## Licencia

Distribuido bajo la licencia **MIT**. Consulta [`LICENSE`](LICENSE) para más información.
