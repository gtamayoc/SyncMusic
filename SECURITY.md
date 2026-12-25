# Política de Seguridad — SyncMusic

## Versiones con soporte

Solo la rama principal (`main`) y la versión estable más reciente reciben correcciones de seguridad.

| Versión | Soporte de seguridad |
| :--- | :---: |
| `1.0.x` | Sí |
| `< 1.0.0` | No |

## Arquitectura de seguridad

SyncMusic está diseñada bajo un principio **100 % local (client-first)**:

- **Cifrado en reposo:** los tokens OAuth PKCE de Spotify y las cookies de sesión de YouTube Music se cifran con **Android Keystore (AES-256-GCM)** antes de almacenarse en el espacio privado de la aplicación.
- **Sin copias de seguridad en la nube:** `allowBackup="false"`, `data_extraction_rules.xml` y `backup_rules.xml` excluyen las preferencias de sesión y los datos del WebView.
- **Red segura:** todo el tráfico externo usa **HTTPS/TLS** (`cleartextTrafficPermitted="false"`). Solo se permite HTTP local sin cifrar en `127.0.0.1` / `localhost` para el receptor loopback de OAuth 2.0 PKCE de Spotify.
- **Sin servidor propio:** no recopilamos, transmitimos ni almacenamos credenciales en infraestructura propia.

## Cómo reportar una vulnerabilidad

**No uses el rastreador público de issues para reportar vulnerabilidades de seguridad.**

Usa uno de estos canales privados:

1. **GitHub Private Vulnerability Reporting (preferido):** abre la pestaña **Security → Report a vulnerability** en [gtamayoc/SyncMusic](https://github.com/gtamayoc/SyncMusic/security).
2. **Correo electrónico privado:** envía los detalles a [gtamayoc@ufpso.edu.co](mailto:gtamayoc@ufpso.edu.co) con el asunto `[Security] SyncMusic — <breve resumen>`.

Incluye, en lo posible:

- Descripción del fallo e impacto potencial.
- Pasos para reproducirlo (versión de la app, versión de Android, modo de autenticación).
- Pruebas de concepto mínimas **sin compartir tokens, cookies ni credenciales reales**.

## Tiempos de respuesta

- **Acuse de recibo:** en un máximo de **48 horas**.
- **Evaluación inicial (triage):** en un máximo de **7 días**.
- **Corrección y divulgación coordinada:** se acordará contigo antes de publicar detalles técnicos o una nueva versión.
