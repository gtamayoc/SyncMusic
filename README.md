# SyncMusic

Aplicación Android minimalista (**Kotlin + Jetpack Compose**) para iniciar sesión en **Spotify** y **YouTube Music**, elegir la dirección de transferencia, seleccionar playlists (incluyendo **"Canciones que me gustan"**) y copiarlas creando playlists nuevas en destino con un resumen final de canciones encontradas y no encontradas.

## Requisitos

- **JDK 17**
- **Android SDK 36** (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`)
- **Android Studio** o **Gradle Wrapper** incluido en el repositorio (`gradlew.bat` / `gradlew`)

## Configuración rápida

1. Para usar Spotify con OAuth PKCE, crea una app en el [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) y registra la siguiente URI de retorno.
   ```text
   http://127.0.0.1:43219/callback
   ```
2. Copia `local.properties.example` a `local.properties` si aún no existe. Completa `SPOTIFY_CLIENT_ID` para usar OAuth o déjalo vacío para usar la sesión web de Spotify.
   ```properties
   sdk.dir=C\:\\Users\\<tu-usuario>\\AppData\\Local\\Android\\Sdk
   SPOTIFY_CLIENT_ID=tu_client_id_de_spotify
   SPOTIFY_REDIRECT_URI=http://127.0.0.1:43219/callback
   ```
   > La versión de prueba abre la sesión de YouTube Music en el navegador integrado.

## Autorización oficial de Spotify

En el [panel de Spotify](https://developer.spotify.com/dashboard), registra **SyncMusic** y escribe una descripción como «Aplicación Android para copiar mis propias listas de reproducción entre servicios de música, sin descargar audio». Agrega `http://127.0.0.1:43219/callback` con **Add** y confirma que aparezca en la lista antes de pulsar **Save**. Si no tienes sitio web, deja ese campo vacío.

Para usar la Web API, guarda solo el **Client ID** en `SPOTIFY_CLIENT_ID` y vuelve a compilar. El flujo PKCE no necesita el Client Secret. Pulsa **Autorizar** si ya hay una sesión web o **Conectar** si es la primera vez. La autorización se completa en el navegador externo, que vuelve a SyncMusic al aceptar. El identificador de paquete de Android es `com.syncmusic`.

El [nivel Personal de Spotify](https://developer.spotify.com/personal/documentation/web-api/concepts/access-tiers) requiere que el titular tenga Premium y permite invitar hasta cinco cuentas más en **User Management**. Una app para el público requiere acceso Business aprobado por Spotify.

### Probar la autorización en un teléfono por ADB

El APK lleva el Client ID que estaba configurado al compilar. Si cambiaste `local.properties` y todavía ves **Verificar**, instala la compilación actual. Con un solo dispositivo autorizado por ADB, ejecuta estos comandos en PowerShell desde la raíz del proyecto.

```powershell
adb devices
.\gradlew.bat :app:installDebug
```

Si la instalación anterior está firmada con la misma clave de depuración, la actualización conserva los datos de la app.

1. Pulsa **Autorizar** o **Conectar** en Spotify. El navegador externo puede pedirte iniciar sesión aunque SyncMusic muestre **Sesión web iniciada**.
2. Revisa los permisos y, si los aceptas, permite que el navegador abra SyncMusic.
3. Elige **Spotify → YT Music** y comprueba que Spotify muestre **Conectado** y que aparezcan tus listas.

Mantén `http://127.0.0.1:43219/callback` exactamente igual tanto en el panel de Spotify como en `local.properties`. Al recibir la respuesta local, SyncMusic redirige el navegador a `syncmusic://spotify-callback` únicamente para volver al primer plano sin exponer parámetros OAuth.

Si Spotify muestra **Invalid redirect URI** en el navegador, comprueba que esa dirección esté guardada en la misma app del panel que corresponde al Client ID instalado. Si SyncMusic recibe un **403 al consultar el perfil**, comprueba primero que el titular de la app Personal tenga Premium. Si inicias sesión con otra cuenta, el titular debe añadirla en [User Management](https://developer.spotify.com/personal/documentation/web-api/concepts/user-management). El titular ya tiene acceso como propietario.

## Verificar la sesión web de Spotify

Pulsa **Conectar** e inicia sesión en Spotify. Cuando Spotify vuelva al reproductor, SyncMusic comprobará la cookie de sesión y cerrará la ventana de acceso.

- **Sesión web detectada** indica que el navegador conserva una cookie. Pulsa **Verificar** para comprobar el acceso.
- **Sesión web iniciada** indica que Spotify volvió al reproductor con la cookie. Si Spotify rechaza la consulta del perfil, la app muestra el aviso de permisos y mantiene las transferencias deshabilitadas.
- **Conectado** junto al nombre de la cuenta indica que Spotify confirmó el perfil. La app carga las listas cuando Spotify es el origen.

La cookie permanece en el navegador del dispositivo. No la copies a `local.properties` ni la compartas. El botón de salida de Spotify desvincula esa cuenta y conserva la de YouTube Music.

## Antes de distribuir por Google Play

- Prueba el retorno de Spotify y la transferencia de una lista propia en ambos sentidos con cuentas autorizadas. Revisa los [límites de transferencia de metadatos de Spotify](https://developer.spotify.com/policy).
- Sustituye los accesos web no documentados por integraciones autorizadas. Revisa las [políticas de YouTube](https://developers.google.com/youtube/terms/developer-policies) y las [reglas de OAuth de Google](https://developers.google.com/identity/protocols/oauth2/policies) antes de distribuir la app.
- Prepara una política de privacidad pública, la ficha de seguridad de los datos y las instrucciones de acceso para el equipo de revisión. Comprueba los [requisitos de revisión de Google Play](https://support.google.com/googleplay/android-developer/answer/9859455) y el [nivel de API de destino](https://developer.android.com/google/play/requirements/target-sdk).
- Genera un Android App Bundle de lanzamiento firmado con la clave de subida y configura [Play App Signing](https://developer.android.com/studio/publish/app-signing). Prueba la versión distribuida desde Play antes de solicitar la publicación.

## Compilación y verificación

En Windows (PowerShell):
```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

El APK debug se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Contribución

Consulta [CONTRIBUTING.md](CONTRIBUTING.md) para las convenciones de commits, flujo de trabajo y comandos de verificación, y [CHANGELOG.md](CHANGELOG.md) para el historial de cambios.
