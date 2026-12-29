# Bitácora — SyncMusic

Paquete: `com.giutaca123.syncmusic` · Repo: `https://github.com/gtamayoc/SyncMusic`

Registro de cambios, mejoras, correcciones y subidas a Google Play. Formato basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/); las versiones siguen [SemVer](https://semver.org/lang/es/).

## Reglas

- Cada versión publicada lleva: `versionName`, `versionCode`, fecha, resumen de cambios, track(s) de Play y resultado.
- Los cambios no publicados se acumulan en `[Sin publicar]` hasta el release.
- Los cambios funcionales se registran en el mismo commit que el código (o en un `docs:` inmediato).

## [Sin publicar] — 1.1.0 (versionCode 3)

### Agregado
- Autenticación oficial de YouTube Music mediante Google Play Services `AuthorizationClient` (`com.google.android.gms:play-services-auth:21.3.0`) con scope `https://www.googleapis.com/auth/youtube` y cifrado local en Android Keystore (`YouTubeAuthSession`).
- Cliente oficial de **YouTube Data API v3** (`https://www.googleapis.com/youtube/v3`): perfil de canal, listado paginado de playlists, lectura de «Canciones que me gustan» filtrando categoría Música (`categoryId == "10"`), parseo ISO-8601 de duración, búsqueda optimizada, creación de playlists privadas y eliminación de playlists.
- Eliminación de playlists seleccionadas desde la interfaz principal con diálogo de confirmación (excluyendo siempre «Canciones que me gustan»), implementada en Spotify (`DELETE /playlists/{id}/followers`) y YouTube (`DELETE /playlists?id={id}`).
- Detección de playlists duplicadas por nombre normalizado en destino (ignorando la lista virtual «Canciones que me gustan») con diálogo de 4 opciones: **Actualizar existente** (permite elegir cuál cuando hay varias, agrega solo canciones faltantes sin duplicar y ahorrando cuota de YouTube Data API v3), **Borrar listas existentes** (lista todas con su cantidad de canciones, atajos *Solo las menores* / *Dejar solo 1* y *Todas*, y luego permite actualizar la que quedó o crear una nueva si se borraron todas), **Crear otra con el mismo nombre** y **Crear con otro nombre** (con sugerencia automática no colisionante).
- Estrategia de ahorro y resiliencia de cuota de YouTube Data API v3 (100% APIs oficiales): caché persistente local `TrackMatchCache` (`SharedPreferences`, LRU de 2,000 entradas) para no repetir búsquedas entre transferencias/reinicios, indexación perezosa del catálogo propio en YouTube (*Canciones que me gustan* + hasta 10 playlists existentes) para resolver coincidencias sin llamar a `search.list`, guardado de progreso parcial con `warningMessage` si se agota la cuota diaria de búsquedas y backoff breve ante `429` transitorios sin cuota.
- Plantillas de `RECURSOS Y APRENDIZAJES`: `BITACORA.md`, `CHECKLIST-LANZAMIENTO.md` (con pasos de Google Cloud Console, Spotify Personal vs Extended Quota/Business y assets gráficos diferidos al final) y `.gitignore` ampliado.
- Verificación automática de secretos y alineación de 16 KB (`zipalign -c -P 16 -v 4`) en `.github/workflows/release.yml`.

### Cambiado
- **YouTube Music migrado a InnerTube sin cuota diaria (distribución APK directo):** se omitió YouTube Data API v3 (`AuthorizationClient` / `play-services-auth`) para eliminar el límite de 10,000 unidades/día y resolver la visibilidad de playlists en Cuentas de Marca (*Brand Accounts*). Ahora el inicio de sesión usa `YouTubeMusicLoginDialog` (WebView local sin autocierre con botón explícito **«Usar esta cuenta»**), captura `DELEGATED_SESSION_ID` (`X-Goog-PageId` + `context.user.onBehalfOfUser`), `SESSION_INDEX` (`X-Goog-AuthUser`) e `INNERTUBE_CLIENT_VERSION`, cifra la sesión con Android Keystore y limpia las cookies al pulsar **Desconectar**.
- Búsqueda de InnerTube sin cuota con fallback automático sin filtro cuando el filtro de canciones no encuentra coincidencia, creación/actualización en lotes de 50 con `DEDUPE_OPTION_SKIP`, eliminación vía `POST /playlist/delete`, prevención de playlists vacías cuando no hay coincidencias y botón **«Abrir en YT Music»** en `TransferReportDialog`.
- `PlaylistTransferService` desactiva por defecto el indexado previo del catálogo de YouTube (`enableDestinationCatalogIndex = false`) porque ya no hay cuota diaria en búsquedas.
- Migración completa de `applicationId`, `namespace` y todos los paquetes Kotlin a `com.giutaca123.syncmusic` (`versionCode = 3`, `versionName = "1.1.0"`).
- `SpotifyAuthManager.SCOPES` ahora incluye `playlist-modify-public` para permitir dejar de seguir/eliminar playlists públicas en pruebas.
- Cumplimiento Android 16 edge-to-edge: `Modifier.navigationBarsPadding()` en el `bottomBar` de `MainScreen.kt` y diálogo de privacidad con enlace directo a GitHub Pages.
- Actualización de `PRIVACY_POLICY.md`, `docs/privacy-policy.html`, `docs/data-deletion.html`, `docs/GOOGLE_PLAY_COMPLIANCE.md`, `docs/PLAY_STORE_LISTING.md`, `README.md`, `SUPPORT.md`, `AGENTS.md` y `.app-review-readiness.json` al modelo OAuth oficial.

### Eliminado
- Fallback WebView y cliente privado Pathfinder de Spotify (`SpotifyLoginDialog.kt`, `SpotifyPathfinderClient.kt`, `SpotifyWebTokenExtractor.kt`, `SpotifyWebStatus` y campos web de `SpotifyTokens`).
- WebView y cliente privado InnerTube de YouTube Music (`YouTubeMusicLoginDialog.kt`, `SapisidHashGenerator.kt`, `androidx.webkit` y exclusiones obsoletas de `app_webview`).

### Corregido
- Riesgos bloqueantes de políticas de Google Play y terceros (login de Google en WebView con User-Agent alterado, captura de cookies `SAPISID` y endpoints no oficiales).
- Error `Unable to resolve host "accounts.spotify.com"` al volver de Custom Tabs en Android 15/16 (`APP_BACKGROUND` firewall): `MainViewModel` espera a que `MainActivity` vuelva al primer plano antes de intercambiar el código OAuth y `SpotifyAuthManager` reintenta errores transitorios de pre-conexión (`UnknownHostException` / `ConnectException`) sin reenviar códigos ya recibidos por HTTP.
- Reporte de errores de Google `AuthorizationClient`: `MainActivity.ytAuthLauncher` ahora extrae `ApiException` de `result.data` incluso cuando `resultCode != RESULT_OK` y muestra el motivo real (p. ej. códigos `8`/`10` por app/SHA-1 no registrados en Google Cloud Console) en lugar de informar siempre «Se canceló la autorización con Google.».
- Matching de canciones en `TrackMatcher` (diagnosticado con la ejecución real de `Salir 2.0`, 12/19): soporte para canales `VEVO` y espacios en nombres de artista (`TheWeekndVEVO`, `AaronSmithVEVO`, `Hades 66`), coincidencia simétrica artista-en-título para canales de sellos/letras (`STREET MOB`, `El CARTEL DE LOS ANGELES`, `Rancho Humilde`, `CantoYo`), limpieza de etiquetas en español (`Video Oficial`, `Letra`, `Audio Oficial`, `Sin Censura`), penalización por variantes no solicitadas (`Remix`, `8D`, `Live`) y tie-breaker a favor de `- Topic` / `Official Audio` / `Official Video`.
- Optimización de cuota y manejo de errores en transferencias: `YouTubeMusicApiClient.searchCandidates` aumenta `maxResults` de 5 a 10 (mismo costo de cuota) con caché LRU en memoria, `SpotifyApiClient.searchCandidates` limpia sufijos `- Topic`/`VEVO`, y `PlaylistTransferService` deduplica canciones entre playlists y detiene de inmediato las búsquedas si ocurre `QuotaExceededException` o `AuthExpiredException`.
- Errores de YouTube Data API v3 y resumen de fallos (diagnosticado en `SM_A217M` con `Sailor Song`): `YouTubeMusicApiClient` deduplica IDs al insertar en playlists y omite de forma idempotente `HTTP 409 alreadyExists` sin abortar la transferencia; además clasifica `HTTP 429 rateLimitExceeded` de cuota diaria (`Search Queries per day`) como `QuotaExceededException`. `PlaylistTransferService` deduplica IDs en playlists nuevas y `TransferReport`/`TransferReportDialog` ya no inflan el conteo de «no encontradas» cuando una lista falla por error de API.
- Spotify conteo en `0` y eliminación de playlists: `SpotifyApiClient` envía `Cache-Control: no-cache` en `GET`, toma el máximo entre `items.total` y `tracks.total`, y verifica `/playlists/{id}/items?limit=1` cuando `/me/playlists` devuelve un conteo obsoleto menor al recién transferido (TTL 10 min). Además migra `deletePlaylist` a `DELETE /me/library?uris=spotify:playlist:{id}` (con fallback automático a `DELETE /playlists/{id}/followers` ante `404`/`405`/`501`/`502`), agrega `user-library-modify` a `SpotifyAuthManager.SCOPES` y extrae/loguea `error.message` con aviso claro para reconectar Spotify en `403 Insufficient client scope`.

### Verificado en dispositivo (`2026-12-26`, `SM_A217M`)
- **Spotify OAuth 2.0 PKCE:** validado de extremo a extremo tras corregir la carrera `APP_BACKGROUND`/DNS al volver de Brave Custom Tabs (perfil conectado y listas cargadas).
- **YouTube Music (`AuthorizationClient` + YouTube Data API v3):** validado de extremo a extremo tras registrar el OAuth Client ID Android (`com.giutaca123.syncmusic` + SHA-1 de debug) en Google Cloud Console y añadir las cuentas en *Audience → Test users* (resolviendo `UNREGISTERED_ON_API_CONSOLE` y el bloqueo de app no verificada en modo *Testing*).
- **Seguridad:** confirmado que el archivo descargado `client_secret_*.json` no es necesario en el proyecto Android y queda excluido en `.gitignore` y en el chequeo de secretos de CI.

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
