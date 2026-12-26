# Guía de publicación en Google Play Console — SyncMusic

Paquete definitivo: **`com.giutaca123.syncmusic`** · Versión objetivo: **`1.1.0 (versionCode 3)`**

> **URLs públicas (GitHub Pages):**
> - Página principal: `https://gtamayoc.github.io/SyncMusic/`
> - Política de privacidad: `https://gtamayoc.github.io/SyncMusic/privacy-policy.html`
> - Eliminación de datos: `https://gtamayoc.github.io/SyncMusic/data-deletion.html`
> - Correo de soporte/contacto: `gtamayoc@ufpso.edu.co`

---

## 1. Textos de la ficha de tienda (Store Listing)

### Español (es-419 / es-ES)

- **Nombre de la app** (≤ 30 caracteres):
  `SyncMusic: Transferir listas`
- **Descripción corta** (≤ 80 caracteres):
  `Copia tus playlists y Me gusta entre Spotify y YouTube Music, 100 % local.`
- **Descripción completa** (≤ 4000 caracteres):
  ```text
  SyncMusic es una aplicación minimalista para Android diseñada para copiar tus listas de reproducción —incluyendo "Canciones que me gustan"— entre Spotify y YouTube Music directamente desde tu dispositivo.

  CARACTERÍSTICAS PRINCIPALES
  • Transferencia bidireccional: Spotify ↔ YouTube Music.
  • Selección múltiple de listas, incluida tu colección "Canciones que me gustan".
  • Crea playlists nuevas en el servicio destino sin modificar ni borrar tus listas originales.
  • Permite eliminar listas seleccionadas con confirmación (nunca elimina "Canciones que me gustan").
  • Resumen final detallado con el número de canciones encontradas y la lista de pistas no encontradas.
  • Interfaz limpia con Kotlin y Jetpack Compose (Material 3).

  PRIVACIDAD Y APIS OFICIALES (100 % LOCAL)
  • Sin servidores propios: tu teléfono se conecta directamente con la Spotify Web API (OAuth 2.0 PKCE) y la YouTube Data API v3 (Google Play Services).
  • Sin analítica, sin rastreadores y sin anuncios.
  • Tokens OAuth cifrados en el dispositivo con Android Keystore (AES-256-GCM) y excluidos de copias de seguridad en la nube.
  • Borrado inmediato con el botón "Desconectar" en cada servicio.

  Nota: SyncMusic es una herramienta independiente y no está afiliada a Spotify ni a Google / YouTube Music.
  ```

### English (en-US)

- **App name** (≤ 30 chars):
  `SyncMusic: Playlist Transfer`
- **Short description** (≤ 80 chars):
  `Transfer playlists & Liked Songs between Spotify and YouTube Music on-device.`
- **Full description** (≤ 4000 chars):
  ```text
  SyncMusic is a minimalist Android app built to copy your playlists — including Liked Songs — between Spotify and YouTube Music directly from your device.

  KEY FEATURES
  • Two-way transfer: Spotify ↔ YouTube Music.
  • Multi-select playlists, including your Liked Songs library.
  • Creates new playlists on the destination service without altering your originals.
  • Supports deleting selected playlists with confirmation (Liked Songs is never deleted).
  • Clear summary showing matched tracks and any unmatched songs.
  • Clean Material 3 interface built with Kotlin and Jetpack Compose.

  PRIVACY & OFFICIAL APIS (100% ON-DEVICE)
  • No custom servers: your device talks directly to the official Spotify Web API (OAuth 2.0 PKCE) and YouTube Data API v3 (Google Play Services).
  • No analytics, no tracking, and no ads.
  • OAuth tokens encrypted with Android Keystore (AES-256-GCM) and excluded from cloud backups.
  • Instant local cleanup via the "Desconectar" button for each account.

  Note: SyncMusic is an independent tool and is not affiliated with Spotify or Google / YouTube Music.
  ```

---

## 2. Formulario «Seguridad de los datos» (Data Safety)

| Pregunta de Play Console | Respuesta |
| :--- | :--- |
| ¿La app recopila o comparte alguno de los tipos de datos de usuario requeridos? | **No** (el procesamiento es 100 % local en el dispositivo; no existen servidores propios ni SDKs de analítica/publicidad. `com.google.android.gms:play-services-auth` se usa exclusivamente para completar la autorización OAuth oficial de Google). |
| ¿Se cifran los datos en tránsito? | **Sí** (todo tráfico externo usa HTTPS/TLS; `cleartextTrafficPermitted="false"` excepto loopback local `127.0.0.1`). |
| ¿Ofreces una forma de solicitar la eliminación de datos? | **Sí** (no hay cuenta propia; el usuario puede pulsar **Desconectar**, borrar almacenamiento o desinstalar; URL: `https://gtamayoc.github.io/SyncMusic/data-deletion.html`). |
| ¿La app contiene anuncios? | **No**. |
| Público objetivo | **13+ / Mayores de 18 años** (requiere cuentas personales de Spotify y/o YouTube Music). |

---

## 3. Instrucciones para el equipo de revisión (App Access)

```text
SyncMusic does not have its own user accounts or login backend.
It uses official Spotify OAuth 2.0 PKCE and official Google Play Services AuthorizationClient + YouTube Data API v3.
To test playlist transfers:
1. Open the app and connect a Spotify account (in Personal/Development mode, the account must be listed under User Management in Spotify Developer Dashboard) and/or a Google/YouTube account (listed under Test users while OAuth verification is pending).
2. Select transfer direction (Spotify -> YT Music or YT Music -> Spotify).
3. Select one or more playlists (or Liked Songs) and tap Transfer.
4. Optionally select a non-Liked playlist and tap the Delete icon to test playlist deletion with confirmation.
5. To verify local data deletion, tap Desconectar next to each service.
```

---

## 4. Recursos gráficos (fase final, después de cerrar pruebas funcionales)

- [ ] **Icono de alta resolución:** PNG `512 × 512 px` (máx. 1 MB).
- [ ] **Gráfico de funciones (Feature Graphic):** PNG/JPEG `1024 × 500 px`.
- [ ] **Capturas de pantalla de teléfono:** mínimo **2** (recomendado 4–6), tomadas de la build real final `com.giutaca123.syncmusic`:
  1. Pantalla principal con servicios conectados.
  2. Selector de dirección y listas (incluyendo *Canciones que me gustan*).
  3. Diálogo de confirmación de eliminación de lista de prueba.
  4. Progreso de transferencia y resumen final.
  5. Diálogo de Política de privacidad integrada.

---

## 5. Checklist de firma y build `.aab`

1. Configura `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` y `RELEASE_KEY_PASSWORD` en `local.properties` o variables de entorno (nunca en git).
2. Activa **Play App Signing** al crear la app `com.giutaca123.syncmusic` en Play Console.
3. Registra las huellas **SHA-1** (debug, upload keystore y Play App Signing) en Google Cloud Console.
4. Genera el bundle de producción:
   ```powershell
   .\gradlew.bat bundleRelease
   ```
5. Sigue el resto de pasos operativos en [`../CHECKLIST-LANZAMIENTO.md`](../CHECKLIST-LANZAMIENTO.md).
