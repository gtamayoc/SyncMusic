# Contribuir a SyncMusic

Gracias por tu interés en contribuir a **SyncMusic**. Este proyecto mantiene un enfoque minimalista: una aplicación Android (**Kotlin + Jetpack Compose**) dedicada exclusivamente a transferir playlists (incluyendo *Canciones que me gustan*) entre Spotify y YouTube Music.

## Requisitos previos

- **JDK 17**
- **Android SDK 37.1** (`compileSdk = 37.1`, `minSdk = 26`, `targetSdk = 36`)
- **Gradle 9.9.4** / **AGP 9.5.3** con Kotlin integrado (**Kotlin 2.5.0**)
- Archivo `local.properties` configurado a partir de `local.properties.example` (nunca subas `local.properties` ni credenciales reales al repositorio).

## Flujo de trabajo con Git

1. La rama principal es `main`.
2. Crea una rama descriptiva para cada cambio (por ejemplo: `feat/nombre-cambio`, `fix/descripcion-error`, `docs/actualizacion`).
3. Usa mensajes de commit claros siguiendo [Conventional Commits](https://www.conventionalcommits.org/):
   - `feat:` nueva funcionalidad dentro del alcance del proyecto.
   - `fix:` corrección de errores.
   - `docs:` cambios en documentación.
   - `test:` incorporación o ajuste de pruebas.
   - `refactor:` cambios internos sin alterar comportamiento.
   - `chore:` tareas de mantenimiento o configuración.

## Estilo de código y alcance

- Sigue el estilo oficial de Kotlin (`kotlin.code.style=official` configurado en `gradle.properties`).
- Mantén el alcance minimalista: evita añadir dependencias innecesarias, backends propios o funcionalidades fuera del flujo principal sin acordarlo previamente.
- Nunca incluyas tokens, cookies, claves de firma (`*.jks`, `*.keystore`) ni archivos `.env` / `local.properties` en los commits.

## Verificación obligatoria antes de enviar cambios

Ejecuta la puerta de calidad completa desde la raíz del proyecto:

- **Windows (PowerShell):**
  ```powershell
  .\gradlew.bat testDebugUnitTest lintDebug assembleDebug
  ```
- **macOS / Linux:**
  ```bash
  ./gradlew testDebugUnitTest lintDebug assembleDebug
  ```

Asegúrate de que las pruebas unitarias, Android Lint y la compilación debug finalicen sin errores antes de abrir una solicitud de cambios.

## Pull Requests e Issues

- Usa las plantillas de issues en `.github/ISSUE_TEMPLATE/` para reportar errores o proponer mejoras (para seguridad, usa [`SECURITY.md`](SECURITY.md)).
- Al abrir un Pull Request, completa la lista de verificación de `.github/PULL_REQUEST_TEMPLATE.md` y vincula el issue relacionado (`Closes #...`).
- Al participar en este repositorio aceptas seguir nuestro [Código de Conducta](CODE_OF_CONDUCT.md).
