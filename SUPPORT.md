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

### Spotify devuelve `403 Insufficient client scope` al eliminar una playlist
Los tokens antiguos no incluían el scope `user-library-modify`. Pulsa **Desconectar** junto a Spotify y vuelve a iniciar sesión para otorgar los permisos actualizados.

### YouTube Music no muestra mis playlists o la sesión expiró
1. Al iniciar sesión en **YouTube Music** desde el diálogo integrado, verifica que esté seleccionado tu canal personal o **Cuenta de Marca (*Brand Account*)** antes de pulsar **«Usar esta cuenta»**.
2. Si tus playlists dejaron de cargar o aparece un error de sesión expirada, pulsa **Desconectar** junto a YouTube Music (esto limpia las cookies locales del WebView y la sesión cifrada) y vuelve a iniciar sesión.

### ¿Cómo elimino mis sesiones o datos locales?
Pulsa **Desconectar** junto a Spotify o YouTube Music dentro de la app, o consulta la guía de [Eliminación de datos](https://gtamayoc.github.io/SyncMusic/data-deletion.html).

> **Recordatorio:** nunca publiques en un issue archivos `local.properties`, tokens OAuth ni claves de firma.
