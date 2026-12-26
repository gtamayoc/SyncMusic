# Soporte — SyncMusic

¿Necesitas ayuda con **SyncMusic**? Usa el canal adecuado según tu caso:

## Canales recomendados

- **Errores o fallos de la app:** abre un [Bug Report](https://github.com/gtamayoc/SyncMusic/issues/new?template=01-bug-report.yml).
- **Sugerencias dentro del alcance minimalista:** abre una [Feature Request](https://github.com/gtamayoc/SyncMusic/issues/new?template=02-feature-request.yml).
- **Vulnerabilidades de seguridad:** **no uses issues públicos**. Sigue las instrucciones de [SECURITY.md](SECURITY.md).
- **Consultas de privacidad o soporte general (Google Play):** escribe a [gtamayoc@ufpso.edu.co](mailto:gtamayoc@ufpso.edu.co).

## Preguntas frecuentes rápidas

### Spotify devuelve «Invalid redirect URI»
Verifica que `http://127.0.0.1:43219/callback` esté guardado exactamente igual en el [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) y en tu archivo local `local.properties`, y vuelve a compilar la app.

### Spotify devuelve HTTP 403 al consultar el perfil
En el nivel Personal (Development Mode) de la Spotify Web API, el titular de la app necesita Spotify Premium y solo pueden iniciar sesión el titular + hasta 5 cuentas añadidas en **User Management** del panel de Spotify. Para usuarios públicos se requiere aprobación **Extended Quota / Business**.

### YouTube Music no entrega token OAuth al pulsar Conectar
Verifica en Google Cloud Console que la **YouTube Data API v3** esté habilitada, que tu correo esté en **Audience / Test users** (si la pantalla de consentimiento sigue en *Testing*) y que exista un **OAuth Client ID de tipo Android** con `packageName = com.giutaca123.syncmusic` y la huella **SHA-1** del build instalado (`.\gradlew.bat signingReport`).
- Si Google muestra *«no completó el proceso de verificación»*, agrega la cuenta en **Audience → Test users** y pulsa **Continuar** en el aviso *«Google no verificó esta app»* (normal mientras está en *Testing*).
- No incluyas archivos `client_secret_*.json` descargados en el proyecto Android (no son necesarios para `AuthorizationClient` y están ignorados por `.gitignore`).

### ¿Cómo elimino mis sesiones o datos locales?
Pulsa **Desconectar** junto a Spotify o YouTube Music dentro de la app, o consulta la guía de [Eliminación de datos](https://gtamayoc.github.io/SyncMusic/data-deletion.html).

> **Recordatorio:** nunca publiques en un issue archivos `local.properties`, tokens OAuth ni claves de firma.
