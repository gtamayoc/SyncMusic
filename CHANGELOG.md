# Changelog

Todos los cambios notables de este proyecto se documentarán en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y este proyecto adhiere a [Versionado Semántico](https://semver.org/lang/es/).

## [Unreleased]

### Added
- Inicialización del repositorio Git con rama principal `main`.
- Reglas ampliadas en `.gitignore` para cachés de Kotlin (`.kotlin/`), variables de entorno (`.env*`), keystores y artefactos de compilación.
- Documentación base del proyecto: `CONTRIBUTING.md`, `CHANGELOG.md` y `.env.example`.
- Sección de requisitos y referencia a contribución en `README.md`.

## [1.0.1] - 2026-12-21

### Added
- Aplicación Android (`com.syncmusic`, `versionCode = 2`) en Kotlin + Jetpack Compose (`minSdk = 26`, `targetSdk = 36`).
- Autenticación con Spotify (OAuth PKCE con receptor loopback local y respaldo de sesión web) y YouTube Music (WebView e InnerTube `WEB_REMIX`).
- Selección de dirección de transferencia (`Spotify <-> YT Music`), selección de playlists (incluyendo *Canciones que me gustan*) y transferencia con resumen de canciones encontradas y no encontradas.
- Suite de pruebas unitarias para PKCE, clientes de Spotify y YouTube Music, emparejamiento de pistas, servicio de transferencia y `MainViewModel`.
