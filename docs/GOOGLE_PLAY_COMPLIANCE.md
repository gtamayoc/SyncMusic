# Cumplimiento para Google Play — SyncMusic (`1.1.0 (3)`)

> [!NOTE]
> La versión `1.1.0 (versionCode = 3)` está orientada a **distribución directa por APK** (GitHub Releases) mediante WebView local + InnerTube en YouTube Music para evitar el límite de cuota diaria de YouTube Data API v3 y soportar cuentas de marca (*Brand Accounts*). Este documento se conserva como referencia archivada para una eventual variante exclusiva de Google Play.

Este documento resume la auditoría de **SyncMusic** (`com.giutaca123.syncmusic`) alineada con `RECURSOS Y APRENDIZAJES` y qué pasos manuales deben completarse en **Google Cloud Console**, **Spotify Developer Dashboard** y **Google Play Console** antes de publicar.

La checklist operativa completa (incluyendo la configuración paso a paso de Google Cloud y Spotify) está en [`../CHECKLIST-LANZAMIENTO.md`](../CHECKLIST-LANZAMIENTO.md).

## 1. Controles resueltos en código

| Área / Gate | Estado | Implementación en SyncMusic |
|---|---|---|
| `applicationId` / `namespace` | Resuelto | `com.giutaca123.syncmusic` (`versionCode = 3`, `versionName = "1.1.0"`) en `app/build.gradle.kts` y paquetes Kotlin unificados. |
| `targetSdk` / `compileSdk` | Cumple | `targetSdk = 36` y `compileSdk = 36` (Android 16). |
| Autenticación oficial (sin WebView) | Resuelto | Se eliminaron todos los WebViews, `androidx.webkit`, `CookieManager`, InnerTube (`youtubei`) y Pathfinder. Spotify usa únicamente **OAuth 2.0 PKCE**; YouTube usa **Google Play Services `AuthorizationClient`** + **YouTube Data API v3**. |
| Páginas de 16 KB y 64 bits | Verificado | Revisado sobre el APK release con `zipalign -c -P 16 -v 4` y alineación ELF `PT_LOAD = 0x4000` (también automatizado en `.github/workflows/release.yml`). |
| R8 / Optimización release | Cumple | `isMinifyEnabled = true`, `isShrinkResources = true` y `app/proguard-rules.pro` actualizado a `com.giutaca123.syncmusic.**`. |
| Almacenamiento seguro | Cumple | `AndroidKeyStoreSessionCipher` (AES-256-GCM) cifra `SpotifyTokens`, `PendingPkceAuth` y `YouTubeAuthSession`. |
| Red y backups | Cumple | `network_security_config.xml` (`cleartextTrafficPermitted="false"`, excepción exclusiva para loopback `127.0.0.1`/`localhost`), `allowBackup="false"`, reglas de extracción excluyendo `syncmusic_sessions.xml`. |
| Edge-to-edge Android 16 | Resuelto | `enableEdgeToEdge()` en `MainActivity.kt` y `Modifier.navigationBarsPadding()` en el `bottomBar` de `MainScreen.kt`; sin `onBackPressed()` deprecado ni restricciones de orientación. |
| Privacidad | Resuelto | `PRIVACY_POLICY.md`, `docs/privacy-policy.html`, `docs/data-deletion.html` y diálogo in-app con enlace web alineados con el modelo OAuth oficial y `play-services-auth`. |
| Permisos y SDKs | Cumple | Solo `android.permission.INTERNET` y `com.google.android.gms:play-services-auth` (para OAuth oficial); sin analítica, publicidad ni Billing. |
| Pruebas y limpieza | Agregado | Botón **Eliminar** con confirmación para borrar playlists seleccionadas (excluyendo siempre «Canciones que me gustan»). |

### Nota sobre `syncmusic://spotify-callback`

- El callback OAuth PKCE de Spotify se recibe en un socket loopback IPv4 local (`http://127.0.0.1:43219/callback`) con validación estricta de `Host` y `state` (`SpotifyLoopbackReceiver.kt`).
- `syncmusic://spotify-callback` **no transporta códigos, tokens ni parámetros OAuth**: solo se utiliza para traer la app de vuelta al primer plano después de recibir la respuesta en loopback, y `MainActivity.handleSpotifyCallbackIntent` descarta cualquier intent sin query.

---

## 2. Pendientes manuales fuera de código

1. **Google Cloud Console (YouTube Data API v3)**: crear proyecto, habilitar YouTube Data API v3, configurar pantalla de consentimiento OAuth, añadir *Test users* y registrar credenciales Android con `com.giutaca123.syncmusic` + SHA-1 (debug, upload keystore y Play App Signing). Ver [`../CHECKLIST-LANZAMIENTO.md`](../CHECKLIST-LANZAMIENTO.md).
2. **Spotify Developer Dashboard**: usar el Client ID con redirect `http://127.0.0.1:43219/callback`. Para pruebas solo el titular (con Premium) + 5 usuarios en *User Management*; para público general se requiere aprobación *Extended Quota / Business*.
3. **Google Play Console**:
   - Configurar política de privacidad (`https://gtamayoc.github.io/SyncMusic/privacy-policy.html`) y eliminación de datos (`https://gtamayoc.github.io/SyncMusic/data-deletion.html`).
   - Completar **Data safety** coherente con `com.google.android.gms:play-services-auth`.
   - Completar `App access` con instrucciones/cuentas de prueba.
   - Si la cuenta personal es nueva (post 13-nov-2023): **closed test con ≥ 12 testers durante 14 días continuos**.
4. **Rediseño visual y assets gráficos (fase final)**: icono 512×512 PNG, feature graphic 1024×500 y capturas reales de la build final.
5. **Actualizar `.app-review-readiness.json`** cambiando cada `"todo"` a `"pass"` antes de enviar a producción.

---

## 3. Verificación local antes de cada release

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
.\gradlew.bat assembleRelease
```
