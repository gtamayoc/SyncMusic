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
En el nivel Personal de la Spotify Web API, el titular de la app necesita Spotify Premium. Si usas otra cuenta para probar, el titular debe añadirla en **User Management** del panel de Spotify.

### ¿Cómo elimino mis sesiones o datos locales?
Pulsa **Desconectar** junto a Spotify o YouTube Music dentro de la app, o consulta la guía de [Eliminación de datos](https://gtamayoc.github.io/SyncMusic/data-deletion.html).

> **Recordatorio:** nunca publiques en un issue archivos `local.properties`, tokens OAuth, cookies (`SAPISID`, etc.) ni claves de firma.
