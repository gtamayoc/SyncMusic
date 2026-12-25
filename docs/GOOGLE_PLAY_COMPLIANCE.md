# Cumplimiento para Google Play (`app-store-compliance`)

Este documento resume la auditoría de **SyncMusic** con [`mjmirza/app-store-compliance`](https://github.com/mjmirza/app-store-compliance), qué se corrigió en el código y qué pasos manuales deben completarse en **Google Play Console** antes de publicar.

## 1. Controles resueltos en código

| Regla / Área | Estado | Implementación en SyncMusic |
|---|---|---|
| `GOOGLE-TARGET-API` | Cumple | `targetSdk = 36` y `compileSdk = 36` en `app/build.gradle.kts` (mínimo API 36 exigido desde agosto de 2026). |
| `ANDROID-R8-OPTIMIZATION-MISSING` | Resuelto | `isMinifyEnabled = true`, `isShrinkResources = true` y `app/proguard-rules.pro` activos en `buildTypes.release` (obligatorio en Play desde febrero de 2027). |
| `BOTH-SECURE-STORAGE` | Resuelto | `AndroidKeyStoreSessionCipher` (AES-256-GCM con Android Keystore) integrado en `SharedPrefsSessionStore` y `AppContainer`, con migración transparente desde texto plano y pruebas en `SessionStoreTest`. |
| `GOOGLE-MISSING-PRIVACY-POLICY` | Resuelto | `PRIVACY_POLICY.md` en el repositorio + diálogo de política de privacidad accesible desde la barra superior de `MainScreen`. |
| Red y copias de seguridad (`monitor-security`) | Resuelto | `network_security_config.xml` (`cleartextTrafficPermitted="false"`, excepción exclusiva para loopback `127.0.0.1`/`localhost`), `allowBackup="false"`, `data_extraction_rules.xml` y `backup_rules.xml` excluyendo `syncmusic_sessions.xml` y `app_webview`. |
| Endurecimiento de WebView | Resuelto | `allowFileAccess = false`, `allowContentAccess = false` y liberación explícita (`onRelease` → `stopLoading()` + `destroy()`) en los WebViews de login. |
| Accesibilidad (`accessibility-audit`) | Revisado | `PlaylistRow` garantiza altura táctil mínima de `48.dp` (`heightIn(min = 48.dp)`) y los indicadores/iconos de acción tienen `contentDescription` / semántica. |
| Permisos y SDKs | Cumple | Solo `android.permission.INTERNET`; sin SDKs de analítica, anuncios, ubicación, contactos ni servicios en primer plano. |

### Nota sobre `BOTH-UNSAFE-DEEPLINK` (`syncmusic://spotify-callback`)

El escáner estático marca cualquier `android:scheme` personalizado sin `assetlinks.json`. En SyncMusic:
- El callback OAuth PKCE de Spotify se recibe en un socket loopback IPv4 local (`http://127.0.0.1:43219/callback`) con validación estricta de `Host` y `state` (`SpotifyLoopbackReceiver.kt`).
- `syncmusic://spotify-callback` **no transporta códigos, tokens ni parámetros OAuth**: solo se utiliza para traer la app de vuelta al primer plano después de recibir la respuesta en loopback, y `MainActivity.handleSpotifyCallbackIntent` descarta cualquier intent con esquema `syncmusic://spotify-callback` sin query.
- Al ser una app 100 % cliente sin dominio web propio, no aplica `assetlinks.json`.

---

## 2. Checklist manual en Google Play Console (no verificable por escaneo de código)

Actualiza `.app-review-readiness.json` cambiando cada `"todo"` a `"pass"` y actualiza `"checked_on"` antes de subir el AAB de producción:

1. **URL pública de Política de Privacidad**
   - Publicada vía GitHub Pages en [`https://gtamayoc.github.io/SyncMusic/privacy-policy.html`](https://gtamayoc.github.io/SyncMusic/privacy-policy.html) (fuente en `docs/privacy-policy.html` y `PRIVACY_POLICY.md`) y página dedicada de eliminación de datos en [`https://gtamayoc.github.io/SyncMusic/data-deletion.html`](https://gtamayoc.github.io/SyncMusic/data-deletion.html). Configura ambas en **Play Console → Contenido de la app → Política de privacidad / Seguridad de los datos**.
   - Los textos listos para copiar de la ficha de tienda y las respuestas de *Data Safety* están en [PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md).
2. **Formulario de Seguridad de los datos (Data Safety)**
   - Declara con exactitud que SyncMusic **no recopila ni comparte datos de usuario con terceros ni servidores propios** (procesamiento exclusivamente en el dispositivo; comunicación directa con Spotify y YouTube Music iniciada por el usuario).
   - Marca que los datos están cifrados en tránsito (HTTPS) y que no se crea cuenta propia de SyncMusic.
3. **Notas de revisión y cuenta de prueba (`demo_account` / `review_notes`)**
   - Como el login depende de cuentas externas (Spotify y YouTube Music), incluye instrucciones claras en **Play Console → Acceso a la app** explicando cómo probar la transferencia y proporciona cuentas de prueba activas si el flujo lo exige.
   - Verifica las políticas de terceros de Spotify y YouTube Music antes de distribuir públicamente en Play Store.
4. **Prueba de borrado local en dispositivo (`account_deletion_device_test`)**
   - Comprueba en la build `release` firmada que pulsar **Desconectar** en Spotify y YouTube Music elimina inmediatamente tokens y cookies locales.
5. **Capturas y ficha de tienda (`screenshots_match_build`)**
   - Genera capturas reales de la build `1.0.1 (2)` sin placeholders ni menciones a otras plataformas (p. ej. Apple/iOS).
6. **Requisitos de cuenta y pruebas cerradas (`GOOGLE-12-TESTER-RULE`)**
   - Si tu cuenta de Play Console es **personal nueva**, requiere prueba cerrada con **al menos 12 testers durante 14 días consecutivos** antes de solicitar acceso a producción.
   - Completa la verificación de identidad de desarrollador (Android developer verification) y la declaración de estado de comerciante (EEA/UK trader status) si distribuyes en esas regiones.

---

## 3. Plazos regulatorios y de Play relevantes (2026–2027)

- **1 enero 2027 (CRITICAL — Global Android):** Verificación obligatoria de desarrollador Android (despliegue global).
- **1 febrero 2027 (HIGH — Google Play):** Requisitos de calidad técnica de Play Console, incluyendo optimización R8/DEX (**ya cubierto** en `app/build.gradle.kts`).
- **1 febrero 2027 (CRITICAL — Google Play EEA/UK):** Declaración de estado de comerciante (trader status) en Play Console si distribuyes en el EEE o Reino Unido.

---

## 4. Cómo volver a ejecutar la auditoría antes de cada release

```bash
git clone https://github.com/mjmirza/app-store-compliance ~/repositories/app-store-compliance
bash ~/repositories/app-store-compliance/agent-os/hooks/app-store-compliance-guard.sh "/ruta/a/SyncMusic"
python3 ~/repositories/app-store-compliance/scripts/accessibility-audit.py "/ruta/a/SyncMusic"
python3 ~/repositories/app-store-compliance/scripts/deadline-checker.py --brief
```

En Windows PowerShell, ejecuta además el quality gate del proyecto:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```
