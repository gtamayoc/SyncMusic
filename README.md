# SyncMusic

Aplicación Android minimalista y **100 % local (client-first)** en **Kotlin + Jetpack Compose** para transferir playlists —incluyendo *«Canciones que me gustan»*— entre **Spotify** y **YouTube Music**, sin backend propio, analítica ni anuncios.

[![Android CI](https://github.com/gtamayoc/SyncMusic/actions/workflows/android-ci.yml/badge.svg)](https://github.com/gtamayoc/SyncMusic/actions/workflows/android-ci.yml)
[![Release](https://img.shields.io/github/v/release/gtamayoc/SyncMusic?display_name=tag)](https://github.com/gtamayoc/SyncMusic/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Android API](https://img.shields.io/badge/API-26%E2%80%9336-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)

[Características](#-características) · [Inicio rápido](#-inicio-rápido) · [Privacidad y seguridad](#-privacidad-y-seguridad) · [Google Play](#-preparación-para-google-play) · [Contribuir](#-contribución)

---

## Características

- **Transferencia bidireccional:** `Spotify → YouTube Music` y `YouTube Music → Spotify`.
- **Incluye «Canciones que me gustan»:** trátala como una lista seleccionable más.
- **Copias seguras:** crea nuevas playlists en el destino sin borrar ni alterar las originales.
- **Resumen transparente:** muestra cuántas canciones se emparejaron y cuáles no se encontraron.
- **100 % en el dispositivo:** OAuth 2.0 PKCE de Spotify + WebView/InnerTube de YouTube Music; sin servidores intermediarios.
- **Seguridad por defecto:** credenciales cifradas con **Android Keystore (AES-256-GCM)**, copias de seguridad deshabilitadas (`allowBackup="false"`) y tráfico externo solo HTTPS.

## Capturas de pantalla

> Próximamente se agregarán capturas reales de la build `1.0.1 (2)` en [`docs/assets/`](docs/assets/) antes del lanzamiento en Google Play.

## Requisitos

- **JDK 17**
- **Android SDK 36** (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`)
- **Android Studio** o el Gradle Wrapper incluido (`gradlew.bat` / `gradlew`)

## Inicio rápido

1. **Clona el repositorio y configura `local.properties`:**
   Copia [`local.properties.example`](local.properties.example) a `local.properties` y completa tu `sdk.dir` y tu `SPOTIFY_CLIENT_ID` (obtenido en el [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) con la URI `http://127.0.0.1:43219/callback`).
   ```properties
   sdk.dir=C\:\\Users\\<tu-usuario>\\AppData\\Local\\Android\\Sdk
   SPOTIFY_CLIENT_ID=tu_client_id_de_spotify
   SPOTIFY_REDIRECT_URI=http://127.0.0.1:43219/callback
   ```
   *(Deja `SPOTIFY_CLIENT_ID` vacío si solo deseas probar la sesión web de Spotify.)*

2. **Ejecuta pruebas, Lint y compila el APK debug:**
   - Windows (PowerShell):
     ```powershell
     .\gradlew.bat testDebugUnitTest lintDebug assembleDebug
     ```
   - macOS / Linux:
     ```bash
     ./gradlew testDebugUnitTest lintDebug assembleDebug
     ```

3. **Instala en tu dispositivo Android (opcional):**
   ```powershell
   .\gradlew.bat :app:installDebug
   ```
   El APK debug también queda en `app/build/outputs/apk/debug/app-debug.apk`.

## Privacidad y seguridad

- **Política de Privacidad (web pública para Google Play):** [https://gtamayoc.github.io/SyncMusic/privacy-policy.html](https://gtamayoc.github.io/SyncMusic/privacy-policy.html) (fuente: [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md))
- **Eliminación de datos:** [https://gtamayoc.github.io/SyncMusic/data-deletion.html](https://gtamayoc.github.io/SyncMusic/data-deletion.html)
- **Seguridad y reporte privado de vulnerabilidades:** consulta [`SECURITY.md`](SECURITY.md).

La app únicamente solicita el permiso `android.permission.INTERNET` y no incluye SDKs de analítica, publicidad ni reporte de fallos de terceros.

## Configuración avanzada

<details>
<summary><strong>Autorización oficial de Spotify (OAuth 2.0 PKCE) y pruebas por ADB</strong></summary>

En el [panel de Spotify](https://developer.spotify.com/dashboard), registra **SyncMusic** y escribe una descripción como *«Aplicación Android para copiar mis propias listas de reproducción entre servicios de música, sin descargar audio»*. Agrega `http://127.0.0.1:43219/callback` con **Add** y confirma que aparezca en la lista antes de pulsar **Save**. Si no tienes sitio web, deja ese campo vacío.

Para usar la Web API, guarda solo el **Client ID** en `SPOTIFY_CLIENT_ID` y vuelve a compilar. El flujo PKCE no necesita el Client Secret. Pulsa **Autorizar** si ya hay una sesión web o **Conectar** si es la primera vez. La autorización se completa en el navegador externo, que vuelve a SyncMusic al aceptar. El identificador de paquete actual es `com.syncmusic`.

El [nivel Personal de Spotify](https://developer.spotify.com/personal/documentation/web-api/concepts/access-tiers) requiere que el titular tenga Premium y permite invitar hasta cinco cuentas más en **User Management**. Una app para el público general requiere acceso Business aprobado por Spotify.

### Probar en un teléfono por ADB

```powershell
adb devices
.\gradlew.bat :app:installDebug
```

1. Pulsa **Autorizar** o **Conectar** en Spotify. El navegador externo puede pedirte iniciar sesión aunque SyncMusic muestre **Sesión web iniciada**.
2. Revisa los permisos y, si los aceptas, permite que el navegador abra SyncMusic.
3. Elige **Spotify → YT Music** y comprueba que Spotify muestre **Conectado** y que aparezcan tus listas.

Mantén `http://127.0.0.1:43219/callback` exactamente igual tanto en el panel de Spotify como en `local.properties`. Al recibir la respuesta local, SyncMusic redirige el navegador a `syncmusic://spotify-callback` únicamente para volver al primer plano sin exponer parámetros OAuth.

Si Spotify muestra **Invalid redirect URI**, comprueba que esa dirección esté guardada en la misma app del panel que corresponde al Client ID instalado. Si recibe un **403 al consultar el perfil**, comprueba que el titular de la app Personal tenga Premium y que la cuenta esté añadida en [User Management](https://developer.spotify.com/personal/documentation/web-api/concepts/user-management).

</details>

<details>
<summary><strong>Verificar la sesión web de Spotify</strong></summary>

Pulsa **Conectar** e inicia sesión en Spotify. Cuando Spotify vuelva al reproductor, SyncMusic comprobará la cookie de sesión y cerrará la ventana de acceso.

- **Sesión web detectada:** el navegador conserva una cookie. Pulsa **Verificar** para comprobar el acceso.
- **Sesión web iniciada:** Spotify volvió al reproductor con la cookie. Si rechaza la consulta del perfil, la app muestra el aviso de permisos y mantiene las transferencias deshabilitadas.
- **Conectado:** junto al nombre de la cuenta indica que Spotify confirmó el perfil. La app carga las listas cuando Spotify es el origen.

La cookie permanece cifrada en el dispositivo. No la copies a `local.properties` ni la compartas. El botón de salida desvincula esa cuenta y conserva la de YouTube Music.

</details>

## Preparación para Google Play

- **Auditoría de cumplimiento (`targetSdk = 36`, R8, Keystore, red, backup):** [`docs/GOOGLE_PLAY_COMPLIANCE.md`](docs/GOOGLE_PLAY_COMPLIANCE.md)
- **Ficha de tienda, respuestas de Data Safety y checklist de lanzamiento:** [`docs/PLAY_STORE_LISTING.md`](docs/PLAY_STORE_LISTING.md)
- **Políticas externas a revisar antes de distribuir:**
  - [Límites de transferencia de metadatos de Spotify](https://developer.spotify.com/policy)
  - [Políticas para desarrolladores de YouTube](https://developers.google.com/youtube/terms/developer-policies)
  - [Políticas de OAuth de Google](https://developers.google.com/identity/protocols/oauth2/policies)
  - [Requisitos de revisión de Google Play](https://support.google.com/googleplay/android-developer/answer/9859455)

## Contribución

Consulta [`CONTRIBUTING.md`](CONTRIBUTING.md) para el flujo de trabajo, estilo de código y verificación obligatoria; [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md) para nuestras normas de comunidad; [`SUPPORT.md`](SUPPORT.md) para ayuda y preguntas frecuentes; y [`CHANGELOG.md`](CHANGELOG.md) para el historial de cambios.

## Licencia

Distribuido bajo la licencia **MIT**. Consulta [`LICENSE`](LICENSE) para más información.
