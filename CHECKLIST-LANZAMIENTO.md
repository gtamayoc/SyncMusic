# Checklist de lanzamiento — SyncMusic

> [!NOTE]
> La versión `1.1.0 (versionCode = 3)` está orientada a **distribución directa por APK** (GitHub Releases) mediante WebView local + InnerTube en YouTube Music para evitar el límite de cuota diaria de YouTube Data API v3 y soportar cuentas de marca (*Brand Accounts*). Esta checklist se conserva como referencia archivada para una eventual variante exclusiva de Google Play.

Paquete: `com.giutaca123.syncmusic` · Versión objetivo: `1.1.0 (versionCode 3)`

Basado en la plantilla de `RECURSOS Y APRENDIZAJES` y complementado con [`docs/GOOGLE_PLAY_COMPLIANCE.md`](docs/GOOGLE_PLAY_COMPLIANCE.md) y [`docs/PLAY_STORE_LISTING.md`](docs/PLAY_STORE_LISTING.md).

## 1. Configuración externa obligatoria — Google Cloud + YouTube Data API v3 (paso a paso)

Sin estos pasos, el botón **Conectar** de YouTube Music no podrá emitir un token OAuth en dispositivos reales:

- [x] **1. Crear proyecto en Google Cloud Console**: entra a <https://console.cloud.google.com/> y crea un proyecto nuevo (p. ej. `SyncMusic`).
- [x] **2. Habilitar YouTube Data API v3**: ve a *APIs & Services → Library*, busca **YouTube Data API v3** y pulsa **Enable**.
- [x] **3. Configurar la pantalla de consentimiento OAuth (OAuth consent screen)**:
  - Tipo de usuario: **External**.
  - Nombre de la app: `SyncMusic`.
  - Correo de soporte y contacto de desarrollador: `gtamayoc@ufpso.edu.co`.
  - Enlaces obligatorios (ya publicados en GitHub Pages):
    - Inicio: `https://gtamayoc.github.io/SyncMusic/`
    - Política de privacidad: `https://gtamayoc.github.io/SyncMusic/privacy-policy.html`
    - Eliminación de datos: `https://gtamayoc.github.io/SyncMusic/data-deletion.html`
  - **Scopes**: añade `https://www.googleapis.com/auth/youtube`.
  - **Test users**: mientras la app esté en modo *Testing*, agrega tu correo de Google y los correos de tus testers (máx. 100). En modo *Testing*, los usuarios aprobados verán *«Google no verificó esta app»* y deben pulsar **Continuar**.
- [x] **4. Obtener las huellas SHA-1 del APK** *(debug verificado; pendientes upload keystore y Play App Signing antes de producción)*:
  - Debug (verificado): `.\gradlew.bat signingReport` → `SHA1` de la variante `debug`.
  - Release (upload keystore — pendiente): `keytool -list -v -keystore <ruta-a-tu-upload.jks> -alias <alias>` y copia el `SHA1`.
  - Play App Signing (pendiente tras crear la app en Play Console): copia también el `SHA1` de *Play Console → Setup → App integrity → App signing key certificate*.
- [x] **5. Crear OAuth Client ID de tipo Android** *(debug verificado; pendientes credenciales de release/Play App Signing)*:
  - Ve a *APIs & Services → Credentials → Create credentials → OAuth client ID*.
  - Application type: **Android**.
  - Package name: **`com.giutaca123.syncmusic`**.
  - SHA-1 certificate fingerprint: pega la huella correspondiente (crea una credencial Android por cada SHA-1: debug, upload keystore y Play App Signing).
  - *Nota:* el archivo descargado `client_secret_*.json` **no** es necesario dentro del proyecto Android (`AuthorizationClient` valida el paquete y SHA-1 en los servidores de Google) y está ignorado en `.gitignore` y CI.
- [ ] **6. Cuota y verificación OAuth (antes de producción pública)**:
  - Cuota estándar gratuita: `10,000` unidades/día (`search.list` = 100, `playlists.insert` / `playlistItems.insert` = 50). Monitorea el uso en *APIs & Services → Dashboard*.
  - El scope `https://www.googleapis.com/auth/youtube` es **sensible**: antes de abrir la app a todo el público (fuera de *Test users*), envía la app a verificación OAuth de Google desde *OAuth consent screen*.

## 2. Configuración externa obligatoria — Spotify Developer Dashboard (Personal vs Extended Quota / Business)

- [x] **Crear/actualizar app en <https://developer.spotify.com/dashboard>**:
  - Redirect URI exacta: `http://127.0.0.1:43219/callback` (pulsar **Add** y **Save**).
  - Copiar el **Client ID** a `local.properties` (`SPOTIFY_CLIENT_ID=...`). **No** se usa Client Secret (flujo PKCE).
- [ ] **Entender los niveles de acceso de Spotify**:
  - **Modo Personal (Development Mode)**: es el modo por defecto. El titular de la app necesita **Spotify Premium** y solo pueden iniciar sesión el titular + hasta **5 cuentas** añadidas manualmente en **User Management**. Es suficiente para tus pruebas locales o un grupo muy pequeño.
  - **Extended Quota / Business**: es el permiso que otorga Spotify para que **cualquier usuario público** (y los revisores de Google Play) puedan iniciar sesión sin recibir `403`. Requiere solicitar revisión en el panel de Spotify y confirmar que el caso de uso cumple con sus políticas vigentes sobre transferencia de metadatos.

## 3. Antes de compilar release

- [x] `BITACORA.md` actualizada en `[Sin publicar]` y versión/versionCode incrementados (`1.1.0`, `versionCode = 3`).
- [x] Sin secretos ni archivos de firma en `git status` ni `git ls-files`: `*.jks`, `*.keystore`, `*.p12`, `*.pem`, `key.properties`, `local.properties`, `.env`, `service-account*.json`, `client_secret*.json`, `google-services.json`.
- [x] Quality gate local en verde: `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug`.
- [ ] Pruebas manuales en dispositivo/emulador API 35/36:
  - [x] Login oficial de Spotify (OAuth 2.0 PKCE en Custom Tabs).
  - [x] Login oficial de YouTube Music (Google Play Services `AuthorizationClient`).
  - [ ] Transferencia bidireccional de prueba (`Spotify ↔ YT Music`).
  - [ ] Eliminación de playlists de prueba con diálogo de confirmación (verificando que «Canciones que me gustan» nunca se elimina).
  - [ ] Borrado local inmediato al pulsar **Desconectar**.
  - [ ] Edge-to-edge en Android 16: botón inferior **Transferir** sin solapamiento con la barra de gestos.

## 4. Configuración Android y build AAB

- [x] `applicationId` y `namespace` definitivos: `com.giutaca123.syncmusic`.
- [x] `targetSdk = 36` y `compileSdk = 36`.
- [x] R8 / `isMinifyEnabled = true` y `isShrinkResources = true` activos en release.
- [ ] Keystore de subida guardado **fuera** del repo (con backup en gestor de contraseñas) y `RELEASE_STORE_*` configurado por variables de entorno o `local.properties`.
- [ ] AAB generado (`.\gradlew.bat bundleRelease`) con **Play App Signing** activo.
- [x] Verificación de 16 KB sobre el APK release (sin firmar): `zipalign -c -P 16 -v 4 app\build\outputs\apk\release\app-release-unsigned.apk` (`exit 0`; repetir sobre el APK release firmado final).

## 5. Play Console — App content

- [ ] **Data safety** completado y coherente con la app real y `com.google.android.gms:play-services-auth`.
- [ ] **Política de privacidad** pública (HTTP 200 sin login): `https://gtamayoc.github.io/SyncMusic/privacy-policy.html`.
- [ ] **Eliminación de datos** pública: `https://gtamayoc.github.io/SyncMusic/data-deletion.html`.
- [ ] **Content rating (IARC)**, **declaración de anuncios** (No) y **público objetivo** (13+/18+).
- [ ] **App access**: instrucciones de prueba y cuentas de prueba funcionales si aplica.
- [ ] Actualizar `.app-review-readiness.json` cambiando los `"todo"` a `"pass"`.

## 6. Rediseño visual y assets gráficos (fase final, antes de enviar a revisión)

- [ ] Rediseño/pulido visual final de la app (cuando todas las pruebas funcionales estén cerradas).
- [ ] Icono de alta resolución: PNG `512 × 512 px` (`docs/assets/`).
- [ ] Feature graphic: PNG/JPEG `1024 × 500 px`.
- [ ] Al menos 2 capturas reales de teléfono de la build final (sin placeholders).

## 7. Subida y lanzamiento

- [ ] Subir AAB a **Internal testing** y validar instalación y flujo completo.
- [ ] **Closed testing** (obligatorio si la cuenta personal es nueva creada después del 13-nov-2023: ≥ 12 testers opt-in continuos durante 14 días).
- [ ] Pre-review checks y Pre-launch report en Play Console revisados.
- [ ] Rollout gradual en Producción (10–20 % inicial).
- [ ] Registrar subida en `BITACORA.md` (fecha, track, `versionCode`, resultado) y crear tag anotado `v<versionName>`.
