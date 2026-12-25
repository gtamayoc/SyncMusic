# Guía de publicación en Google Play Console — SyncMusic

Este documento reúne los textos, respuestas de **Seguridad de los datos (Data Safety)**, especificaciones gráficas y verificaciones técnicas pendientes antes de subir el Android App Bundle (`.aab`) de **SyncMusic** a Google Play Console.

> **URLs públicas recomendadas (GitHub Pages):**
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
  • Resumen final detallado con el número de canciones encontradas y la lista de pistas no encontradas.
  • Interfaz limpia y directa con Kotlin y Jetpack Compose (Material 3).

  PRIVACIDAD PRIMERO (100 % LOCAL)
  • Sin servidores propios: tu teléfono se conecta directamente con Spotify y YouTube Music.
  • Sin analítica, sin rastreadores y sin anuncios.
  • Credenciales cifradas en el dispositivo con Android Keystore (AES-256-GCM) y excluidas de copias de seguridad en la nube.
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
  • Clear summary showing matched tracks and any unmatched songs.
  • Clean Material 3 interface built with Kotlin and Jetpack Compose.

  PRIVACY FIRST (100% ON-DEVICE)
  • No custom servers: your device talks directly to Spotify and YouTube Music.
  • No analytics, no tracking, and no ads.
  • Local credentials encrypted with Android Keystore (AES-256-GCM) and excluded from cloud backups.
  • Instant local cleanup via the "Desconectar" button for each account.

  Note: SyncMusic is an independent tool and is not affiliated with Spotify or Google / YouTube Music.
  ```

---

## 2. Formulario «Seguridad de los datos» (Data Safety)

| Pregunta de Play Console | Respuesta |
| :--- | :--- |
| ¿La app recopila o comparte alguno de los tipos de datos de usuario requeridos? | **No** (el procesamiento es 100 % local en el dispositivo; no existen servidores propios ni SDKs de terceros que recopilen datos). |
| ¿Se cifran los datos en tránsito? | **Sí** (todo tráfico externo usa HTTPS/TLS; `cleartextTrafficPermitted="false"` excepto loopback local `127.0.0.1`). |
| ¿Ofreces una forma de solicitar la eliminación de datos? | **Sí** (no hay cuenta propia; el usuario puede pulsar **Desconectar**, borrar almacenamiento o desinstalar; URL: `https://gtamayoc.github.io/SyncMusic/data-deletion.html`). |
| ¿La app contiene anuncios? | **No**. |
| Público objetivo | **13+ / Mayores de 18 años** (requiere cuentas personales de Spotify y/o YouTube Music). |

---

## 3. Instrucciones para el equipo de revisión (App Access)

Plantilla para **Play Console → Contenido de la app → Acceso a la app**:

```text
SyncMusic does not have its own user accounts or login backend.
To test playlist transfers:
1. Open the app and connect a Spotify account (Personal tier requires the account to be listed under User Management in Spotify Developer Dashboard) and/or a YouTube Music account.
2. Select transfer direction (Spotify -> YT Music or YT Music -> Spotify).
3. Select one or more playlists (or Liked Songs) and tap Transfer.
4. To verify local data deletion, tap the Disconnect (logout) button next to each service.
```

> **Importante antes de enviar a revisión:** recuerda verificar las políticas vigentes de [Spotify](https://developer.spotify.com/policy) (acceso Business si es para público general) y de [YouTube / Google OAuth](https://developers.google.com/youtube/terms/developer-policies).

---

## 4. Checklist de recursos gráficos requeridos

- [ ] **Icono de alta resolución:** PNG `512 × 512 px` (máx. 1 MB, sin transparencias raras).
- [ ] **Gráfico de funciones (Feature Graphic):** PNG/JPEG `1024 × 500 px`.
- [ ] **Capturas de pantalla de teléfono:** mínimo **2** (recomendado 4–6), relación `9:16` o `16:9` (lado entre `320 px` y `3840 px`), tomadas de la build real de Android sin placeholders:
  1. Pantalla principal con servicios conectados.
  2. Selector de dirección y listas (incluyendo *Canciones que me gustan*).
  3. Progreso de transferencia.
  4. Resumen final con canciones encontradas / no encontradas.
  5. Diálogo de Política de privacidad integrada.
- *(Opcional)* Guarda las capturas en `docs/assets/` para mostrarlas también en el `README.md`.

---

## 5. Pendientes técnicos antes de generar el `.aab` de producción

1. **Revisar `applicationId` único en `app/build.gradle.kts`:** actualmente es `com.syncmusic`. En Google Play el `applicationId` es globalmente único y permanente; confirma si sigue disponible o cámbialo a un identificador propio (por ejemplo, `com.gtamayoc.syncmusic`) **antes** de crear la app en Play Console.
2. **Configurar firma de release (`signingConfigs`):** crea una clave de subida (`.jks`) guardada fuera del repositorio y lee las rutas/contraseñas desde `local.properties` o variables de entorno. Activa **Play App Signing** al subir el primer `.aab`.
3. **Generar bundle de producción:**
   ```powershell
   .\gradlew.bat bundleRelease
   ```
4. **Completar `.app-review-readiness.json`:** cambiar cada `"todo"` a `"pass"` y actualizar `"checked_on"`.
