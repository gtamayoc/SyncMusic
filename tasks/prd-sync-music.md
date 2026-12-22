# PRD: SyncMusic — Transferencia Minimalista de Playlists (Spotify ↔ YouTube Music)

## Overview

SyncMusic es una aplicación Android nativa minimalista (Kotlin + Jetpack Compose) diseñada para un único objetivo: iniciar sesión en las cuentas de **Spotify** y **YouTube Music** directamente desde el dispositivo, elegir la dirección de transferencia (`Spotify → YouTube Music` o `YouTube Music → Spotify`), seleccionar las listas deseadas (incluyendo **"Canciones que me gustan"**) y copiarlas creando nuevas playlists en el servicio destino, mostrando al final un resumen claro de canciones transferidas y canciones no encontradas.

## Goals

- Permitir iniciar sesión en Spotify (OAuth 2.0 PKCE) y YouTube Music (WebView + cookies InnerTube) sin ningún servidor backend intermedio.
- Listar todas las playlists del servicio origen junto con la colección **"Canciones que me gustan"** como una lista seleccionable más.
- Transferir múltiples playlists seleccionadas en ambas direcciones creando playlists nuevas (privadas) en el servicio destino.
- Entregar un reporte final transparente por playlist indicando cuántas canciones se encontraron y cuáles no pudieron emparejarse.
- Mantener la interfaz en una única pantalla limpia, sin funciones secundarias ni configuraciones innecesarias.

## Quality Gates

These commands must pass for every user story:
- `./gradlew testDebugUnitTest` - Unit tests (JVM + MockWebServer)
- `./gradlew lintDebug` - Android Lint static analysis
- `./gradlew assembleDebug` - Debug APK compilation

## User Stories

### US-001: Configuración base del proyecto Android y credenciales en `local.properties`
**Description:** As a developer, I want a minimal Kotlin + Jetpack Compose Android project that reads `SPOTIFY_CLIENT_ID` and `SPOTIFY_REDIRECT_URI` from `local.properties` so that the app compiles out of the box without extra configuration screens.

**Acceptance Criteria:**
- [ ] Proyecto Android Gradle configurado con Kotlin 2.0, Jetpack Compose Material 3, `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`.
- [ ] `app/build.gradle.kts` lee `SPOTIFY_CLIENT_ID` y `SPOTIFY_REDIRECT_URI` (valor por defecto `syncmusic://spotify-callback`) desde `local.properties` y los expone vía `BuildConfig`.
- [ ] `local.properties.example` y `.gitignore` incluidos para documentar la configuración sin exponer credenciales en Git.
- [ ] `AndroidManifest.xml` declara permiso `INTERNET` y deep link `syncmusic://spotify-callback` en `MainActivity`.

### US-002: Modelos de dominio y almacenamiento local de sesiones
**Description:** As a user, I want my Spotify and YouTube Music sessions persisted locally so that I do not have to sign in every time I reopen the app.

**Acceptance Criteria:**
- [ ] Modelos inmutables definidos para `MusicProvider`, `TransferDirection`, `SpotifyTokens`, `YouTubeMusicSession`, `PlaylistSummary`, `TrackInfo`, `PlaylistTransferOutcome`, `TransferProgress` y `TransferReport`.
- [ ] Constante dedicada para `"Canciones que me gustan"` (`LIKED_SONGS_PLAYLIST_ID`).
- [ ] `SessionStore` implementado sobre `SharedPreferences` (y versión `InMemorySessionStore` para pruebas) capaz de guardar, leer y limpiar tokens de Spotify, estado PKCE pendiente y sesión de YouTube Music.

### US-003: Autenticación OAuth 2.0 con PKCE para Spotify
**Description:** As a user, I want to sign in to Spotify securely on-device using OAuth 2.0 PKCE so that the app can read and create playlists without a backend server.

**Acceptance Criteria:**
- [ ] `PkceGenerator` genera `code_verifier`, `code_challenge` (SHA-256 Base64URL sin padding conforme a RFC 7636) y `state` aleatorio.
- [ ] `SpotifyAuthManager` construye la URI de autorización con scopes necesarios (`playlist-read-private`, `playlist-read-collaborative`, `playlist-modify-private`, `playlist-modify-public`, `user-library-read`, `user-read-private`) y guarda el estado PKCE pendiente.
- [ ] Al recibir el redirect URI, valida `state`, intercambia el `code` por tokens en `/api/token`, consulta `/v1/me` para obtener `userId` y `display_name`, y guarda la sesión.
- [ ] Refresca automáticamente tokens vencidos usando `refresh_token`, preservando el `refresh_token` anterior si Spotify no envía uno nuevo.
- [ ] Pruebas unitarias verifican PKCE (vector RFC 7636), intercambio de código, rechazo por `state` inválido y refresh de token con `MockWebServer`.

### US-004: Autenticación WebView y firma `SAPISIDHASH` para YouTube Music
**Description:** As a user, I want to sign in to YouTube Music via an embedded WebView so that I can access my library and create playlists without Google Cloud API quota limits.

**Acceptance Criteria:**
- [ ] Utilidad `sanitizeWebViewUserAgent` elimina el marcador `; wv` (y `Version/X.Y`) del User-Agent del WebView para permitir el login estándar de Google.
- [ ] `SapisidHashGenerator` extrae `SAPISID` (con respaldo a `__Secure-3PAPISID` / `__Secure-1PAPISID`) de las cookies de `music.youtube.com` y genera la cabecera `Authorization` con `SAPISIDHASH`, `SAPISID1PHASH` y `SAPISID3PHASH`.
- [ ] `YouTubeMusicLoginDialog` carga Google ServiceLogin redirigiendo a `https://music.youtube.com/`, detecta las cookies de autenticación y entrega la cookie capturada una sola vez.
- [ ] Pruebas unitarias verifican extracción de cookies, cálculo SHA-1 de `SAPISIDHASH` y sanitización de User-Agent.

### US-005: Cliente Spotify Web API (lectura, búsqueda y creación de playlists)
**Description:** As a user, I want the app to list my Spotify playlists and Liked Songs, fetch their tracks, search for tracks, and create new playlists on Spotify.

**Acceptance Criteria:**
- [ ] `SpotifyApiClient` implementa `MusicServiceClient`.
- [ ] `listPlaylists()` incluye primero `"Canciones que me gustan"` (con total obtenido de `GET /v1/me/tracks?limit=1`) seguido de todas las playlists paginadas de `GET /v1/me/playlists`.
- [ ] `getPlaylistTracks()` soporta `"Canciones que me gustan"` (`GET /v1/me/tracks`) y playlists normales (`GET /v1/playlists/{id}/tracks`) con paginación completa, filtrando entradas nulas, locales o no musicales.
- [ ] `searchCandidates()` busca primero por `isrc:` si está disponible, luego consulta estructurada `track:... artist:...` y finalmente búsqueda libre de respaldo.
- [ ] `createPlaylistWithTracks()` crea una playlist privada nueva en `POST /v1/users/{userId}/playlists` y añade canciones en lotes de hasta 100 URIs.
- [ ] Maneja `401` (reintento único tras refresh) y `429` respetando `Retry-After`.
- [ ] Pruebas unitarias con `MockWebServer` validan paginación, Liked Songs, búsqueda ISRC/respaldo, lotes de 100 y reintento `429`.

### US-006: Cliente InnerTube de YouTube Music (lectura, búsqueda y creación de playlists)
**Description:** As a user, I want the app to list my YouTube Music playlists and Liked Songs, read their tracks, search songs, and create new playlists via InnerTube.

**Acceptance Criteria:**
- [ ] `YouTubeMusicApiClient` implementa `MusicServiceClient` contra `music.youtube.com/youtubei/v1` usando cliente `WEB_REMIX` y cabecera `SAPISIDHASH`.
- [ ] `fetchAccountName()` valida la sesión consultando `/account/account_menu` y extrae el nombre de cuenta.
- [ ] `listPlaylists()` incluye primero `"Canciones que me gustan"` y consulta `/browse` (`FEmusic_liked_playlists`) deduplicando `VLLM`/`LM` y excluyendo listas especiales no transferibles.
- [ ] `getPlaylistTracks()` lee `VLLM` para `"Canciones que me gustan"` y `VL{playlistId}` para playlists normales siguiendo tokens de continuación sin ciclos infinitos.
- [ ] `searchCandidates()` busca canciones filtradas en `/search` con respaldo sin filtro si no hay resultados.
- [ ] `createPlaylistWithTracks()` crea la playlist privada vía `/playlist/create` y agrega los `videoId` en lotes de 50 vía `/browse/edit_playlist` (sin prefijo `VL`).
- [ ] Pruebas unitarias con `MockWebServer` validan cabeceras InnerTube, listado, continuaciones, búsqueda y lotes de 50.

### US-007: Motor de emparejamiento de canciones y servicio de transferencia
**Description:** As a user, I want tracks accurately matched across Spotify and YouTube Music and transferred playlist by playlist with progress and a clear report of missing songs.

**Acceptance Criteria:**
- [ ] `TrackMatcher` normaliza acentos, mayúsculas y ruido de títulos (`Official Video`, `Official Audio`, `Remastered`, `Lyrics`, `feat.`), prioriza coincidencia exacta de ISRC y puntúa por título (55%), artistas (35%) y duración (10%) con umbral mínimo verificable.
- [ ] `PlaylistTransferService` recorre las playlists seleccionadas en orden, reporta progreso por playlist y por canción, crea siempre una playlist nueva en el servicio destino y registra canciones no encontradas.
- [ ] Los errores de búsqueda en una canción individual se registran como no encontradas sin abortar el resto de la playlist; la cancelación de corrutina detiene limpiamente la transferencia.
- [ ] Pruebas unitarias cubren `TrackMatcher` (acentos, ruido, rechazo de artista distinto, ISRC, duración) y `PlaylistTransferService` (bidireccional, no encontradas, resiliencia parcial y cancelación).

### US-008: Interfaz minimalista en Jetpack Compose y flujo completo
**Description:** As a user, I want a single clean screen where I can connect both accounts, pick transfer direction, check the playlists to transfer, monitor progress, and inspect the final summary.

**Acceptance Criteria:**
- [ ] `MainScreen` muestra en una sola pantalla: estado y botones Conectar/Desconectar de Spotify y YouTube Music, selector de dirección (`Spotify → YT Music` / `YT Music → Spotify`), lista seleccionable de playlists (con `"Canciones que me gustan"` destacada arriba, botones `"Todas"`/`"Ninguna"` y recarga) y botón inferior `"Transferir X lista(s)"`.
- [ ] Si `SPOTIFY_CLIENT_ID` está vacío al tocar conectar Spotify, se muestra un mensaje claro indicando agregarlo en `local.properties`.
- [ ] Durante la transferencia se muestra un diálogo modal con progreso de playlist y canción actual y botón `"Cancelar"`.
- [ ] Al terminar se muestra un diálogo de resumen con el total transferido por playlist y el detalle de canciones no encontradas (`Título — Artista`).
- [ ] `MainActivity` lanza Custom Tabs para Spotify OAuth y procesa el redirect en `onCreate` y `onNewIntent`.
- [ ] Pruebas unitarias de `MainViewModel` cubren cambio de dirección, carga/selección de listas, ejecución de transferencia y validación de `SPOTIFY_CLIENT_ID` vacío.

## Functional Requirements

- FR-1: La aplicación debe funcionar únicamente en Android (`minSdk = 26`, `targetSdk = 35`) sin requerir backend propio.
- FR-2: El usuario debe poder conectar y desconectar independientemente sus cuentas de Spotify y YouTube Music.
- FR-3: Al elegir dirección (`Spotify → YouTube Music` o `YouTube Music → Spotify`), la app debe cargar automáticamente las playlists del servicio origen si está conectado.
- FR-4: La lista seleccionable del servicio origen debe incluir siempre `"Canciones que me gustan"` además de las playlists del usuario.
- FR-5: El botón de transferencia solo debe habilitarse cuando ambas cuentas estén conectadas, exista al menos una lista seleccionada y no haya una transferencia en curso.
- FR-6: Cada playlist seleccionada debe transferirse creando siempre una playlist nueva (privada) en el servicio destino con el mismo nombre.
- FR-7: La app debe mostrar progreso en tiempo real (playlist actual y canción actual) y permitir cancelar la operación.
- FR-8: Al finalizar, la app debe mostrar un resumen por playlist con el conteo de canciones transferidas y el listado exacto de canciones no encontradas.
- FR-9: Las credenciales de Spotify (`SPOTIFY_CLIENT_ID` y `SPOTIFY_REDIRECT_URI`) deben inyectarse en tiempo de compilación desde `local.properties`.
- FR-10: Al desconectar YouTube Music, deben limpiarse la sesión guardada y las cookies del WebView.
- FR-11: El cliente de Spotify debe respetar `429 Retry-After` y refrescar tokens expirados automáticamente.
- FR-12: El cliente de YouTube Music debe autenticar cada petición InnerTube mediante `SAPISIDHASH` derivado de las cookies de `music.youtube.com`.

## Non-Goals

- Sin sincronización automática en segundo plano (WorkManager / servicios periódicos).
- Sin fusión o detección de duplicados sobre playlists ya existentes en destino.
- Sin edición manual del emparejamiento canción por canción antes de transferir.
- Sin soporte para otros servicios de streaming (Apple Music, Deezer, Tidal, etc.).
- Sin servidor backend propio, analíticas, telemetría ni funciones sociales.
- Sin pantalla adicional de ajustes para ingresar Client IDs dentro de la app.

## Technical Considerations

- **Spotify OAuth PKCE**: Uso de `CustomTabsIntent` con redirect `syncmusic://spotify-callback` y `code_challenge_method=S256`.
- **YouTube Music InnerTube**: El WebView de inicio de sesión debe eliminar `; wv` de `userAgentString` para que Google permita el login. Las peticiones van a `https://music.youtube.com/youtubei/v1` con cliente `WEB_REMIX` (`X-Youtube-Client-Name: 67`) y cabecera `Authorization: SAPISIDHASH ... SAPISID1PHASH ... SAPISID3PHASH ...`.
- **Límites por lote**: Spotify acepta hasta 100 tracks por llamada a `POST /v1/playlists/{id}/tracks`; YouTube Music se envía en lotes de 50 acciones `ACTION_ADD_VIDEO` en `POST /browse/edit_playlist` (eliminando el prefijo `VL` del `playlistId`).
- **Arquitectura ligera**: Contenedor de dependencias manual (`AppContainer`) en `SyncMusicApplication` sin KSP/Hilt ni base de datos Room.

## Success Metrics

- El flujo completo `conectar cuentas → elegir dirección → seleccionar playlists → transferir → ver resumen` funciona desde una sola pantalla.
- Todos los Quality Gates (`testDebugUnitTest`, `lintDebug`, `assembleDebug`) pasan con código de salida 0 y 0 errores de lint.
- El APK debug se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Open Questions

- Si Google cambia en el futuro la estructura JSON del cliente `WEB_REMIX` de InnerTube, los parsers recursivos en `YouTubeMusicApiClient` pueden requerir ajustes puntuales en las claves de renderers.
- En futuras iteraciones, ¿conviene permitir exportar/copiar al portapapeles la lista de canciones no encontradas?
