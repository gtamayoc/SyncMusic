# Política de Privacidad — SyncMusic

**Última actualización:** 29 de diciembre de 2026

SyncMusic (`com.giutaca123.syncmusic`) es una aplicación Android **100 % local (client-first)** diseñada únicamente para transferir y gestionar tus listas de reproducción (incluyendo «Canciones que me gustan») entre tu cuenta de Spotify y tu cuenta de YouTube Music.

## 1. Datos que trata la aplicación

SyncMusic **no recopila, almacena ni transmite datos a servidores propios**. Toda la información se procesa exclusivamente en tu dispositivo:

- **Credenciales de sesión de Spotify:** tokens de acceso y actualización obtenidos mediante **OAuth 2.0 PKCE** oficial (`accounts.spotify.com`), además del nombre visible e identificador de perfil para mostrar la cuenta conectada.
- **Credenciales de sesión de YouTube Music:** cookies de sesión locales obtenidas al iniciar sesión en un WebView integrado (`music.youtube.com`), junto con el índice de cuenta, identificador de cuenta de marca (*pageId*, si aplica), versión de cliente y nombre del canal activo para mostrar la cuenta conectada.
- **Metadatos musicales temporales:** nombres de listas, títulos de canciones, artistas, álbumes, duración e ISRC procesados en memoria para emparejar pistas, crear nuevas listas en el destino o eliminar las listas que selecciones expresamente.

## 2. Almacenamiento y seguridad

- Los tokens y sesiones (`SpotifyTokens`, estado PKCE y `YouTubeMusicSession`) se cifran en reposo mediante **Android Keystore (AES-256-GCM)** antes de guardarse en el almacenamiento privado de la app.
- Las copias de seguridad en la nube y transferencias entre dispositivos están deshabilitadas y excluidas explícitamente para las preferencias de sesión y `app_webview` (`allowBackup="false"`, `data_extraction_rules.xml`, `backup_rules.xml`).
- Todo el tráfico externo utiliza **HTTPS/TLS** (`cleartextTrafficPermitted="false"`), permitiendo tráfico local sin cifrar únicamente en `127.0.0.1` / `localhost` para el receptor loopback de OAuth PKCE de Spotify.

## 3. Terceros, analítica y publicidad

- SyncMusic **no incluye** SDKs de analítica, seguimiento, publicidad ni reporte de fallos de terceros.
- Tu dispositivo se comunica directamente con la **Spotify Web API oficial** (`accounts.spotify.com`, `api.spotify.com`) y con **YouTube Music** (`music.youtube.com`).
- El uso de los servicios de API de YouTube está sujeto a los [Términos de Servicio de YouTube](https://www.youtube.com/t/terms) y a la [Política de Privacidad de Google](https://policies.google.com/privacy).
- SyncMusic no vende ni comparte datos personales con terceros.

## 4. Conservación y eliminación de datos

SyncMusic no crea cuentas propias. Puedes eliminar todos tus datos locales en cualquier momento:

1. Dentro de la app, pulsa **Desconectar** junto a Spotify y/o YouTube Music para borrar de inmediato las credenciales cifradas y las cookies locales del WebView.
2. También puedes borrar los datos desde **Ajustes de Android → Aplicaciones → SyncMusic → Almacenamiento** o desinstalar la aplicación.
3. Para revocar permisos directamente en tus cuentas externas, visita [Aplicaciones conectadas de Spotify](https://www.spotify.com/account/apps/) y [Permisos de tu cuenta de Google](https://myaccount.google.com/permissions).

## 5. Derechos del usuario

Como el tratamiento ocurre en tu dispositivo, tienes control directo para acceder, revocar y eliminar tus tokens y metadatos en cualquier momento desde la propia app o desde la configuración de tus cuentas de Spotify y Google. Para consultas o solicitudes adicionales, puedes escribir al correo de contacto indicado abajo.

## 6. Menores

SyncMusic no está dirigida a menores de 13 años y no recopila conscientemente información personal de menores. El uso de la app requiere contar con cuentas personales en Spotify y/o YouTube Music, sujetas a las políticas de edad de cada proveedor.

## 7. Cambios en la política

Cualquier actualización a esta política se publicará en esta misma URL y en el repositorio oficial indicando la nueva fecha de actualización en la parte superior.

## 8. Contacto

- **Correo electrónico:** [gtamayoc@ufpso.edu.co](mailto:gtamayoc@ufpso.edu.co)
- **Repositorio oficial:** [https://github.com/gtamayoc/SyncMusic](https://github.com/gtamayoc/SyncMusic)
- **Versión web pública (Google Play):** [https://gtamayoc.github.io/SyncMusic/privacy-policy.html](https://gtamayoc.github.io/SyncMusic/privacy-policy.html)
- **Guía de eliminación de datos:** [https://gtamayoc.github.io/SyncMusic/data-deletion.html](https://gtamayoc.github.io/SyncMusic/data-deletion.html)
