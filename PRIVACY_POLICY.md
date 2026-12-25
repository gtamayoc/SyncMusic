# Política de Privacidad — SyncMusic

**Última actualización:** 25 de diciembre de 2026

SyncMusic es una aplicación Android **100 % local (client-first)** diseñada únicamente para transferir tus listas de reproducción (incluyendo «Canciones que me gustan») entre tu cuenta de Spotify y tu cuenta de YouTube Music.

## 1. Datos que trata la aplicación

SyncMusic **no recopila, almacena ni transmite datos a servidores propios**. Toda la información se procesa exclusivamente en tu dispositivo:

- **Credenciales de sesión de Spotify:** tokens de acceso/actualización de OAuth 2.0 PKCE o sesión web iniciada por el usuario, más el nombre visible e identificador de perfil para mostrar la cuenta conectada.
- **Credenciales de sesión de YouTube Music:** cookies de autenticación capturadas al iniciar sesión en el WebView de YouTube Music, necesarias para firmar las solicitudes a YouTube Music desde tu dispositivo.
- **Metadatos musicales temporales:** nombres de listas, títulos de canciones, artistas, álbumes, duración e ISRC leídos en memoria durante la transferencia para emparejar pistas y crear nuevas listas en el servicio de destino.

## 2. Almacenamiento y seguridad

- Las credenciales locales (`SpotifyTokens`, estado PKCE y cookies de sesión de YouTube Music) se cifran en reposo mediante **Android Keystore (AES-256-GCM)** antes de guardarse en el almacenamiento privado de la app.
- Las copias de seguridad en la nube y transferencias entre dispositivos están deshabilitadas y excluidas explícitamente para las preferencias de sesión y datos de WebView (`allowBackup="false"`, `data_extraction_rules.xml`, `backup_rules.xml`).
- Todo el tráfico externo utiliza **HTTPS/TLS** (`cleartextTrafficPermitted="false"`), permitiendo tráfico local sin cifrar únicamente en `127.0.0.1` / `localhost` para el receptor loopback de OAuth PKCE de Spotify.

## 3. Terceros, analítica y publicidad

- SyncMusic **no incluye** SDKs de analítica, seguimiento, publicidad ni reporte de fallos de terceros.
- Tu dispositivo se comunica directamente con las APIs oficiales/web de **Spotify** (`accounts.spotify.com`, `api.spotify.com`, `open.spotify.com`, `api-partner.spotify.com`) y **YouTube Music / Google** (`accounts.google.com`, `music.youtube.com`), sujetas a sus respectivas políticas de privacidad.

## 4. Eliminación de datos y control del usuario

SyncMusic no crea cuentas propias. Puedes eliminar todos tus datos locales en cualquier momento:

1. Dentro de la app, pulsa **Desconectar** junto a Spotify y/o YouTube Music para borrar de inmediato los tokens cifrados y las cookies de sesión del dispositivo.
2. También puedes borrar los datos de la aplicación desde **Ajustes de Android → Aplicaciones → SyncMusic → Almacenamiento** o desinstalar la aplicación.

## 5. Contacto

Para consultas relacionadas con la privacidad o el cumplimiento de esta política:

- **Correo electrónico:** [gtamayoc@ufpso.edu.co](mailto:gtamayoc@ufpso.edu.co)
- **Repositorio oficial:** [https://github.com/gtamayoc/SyncMusic](https://github.com/gtamayoc/SyncMusic)
- **Versión web pública (Google Play):** [https://gtamayoc.github.io/SyncMusic/privacy-policy.html](https://gtamayoc.github.io/SyncMusic/privacy-policy.html)
- **Guía de eliminación de datos:** [https://gtamayoc.github.io/SyncMusic/data-deletion.html](https://gtamayoc.github.io/SyncMusic/data-deletion.html)
