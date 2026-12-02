# Changelog

## 0.1.0 (2026-12-02)

- The JRWI archiver's and TubeArchivist's clients and models, moved from findroid's `jrwi` and `tubearchivist` modules at 1.2.0-custom.137, unchanged and in the same packages (`dev.jdtech.jellyfin.jrwi`, `dev.jdtech.jellyfin.tubearchivist`).
- Java 17 bytecode; OkHttp 5.5.1, kotlinx-serialization 1.13.0, kotlinx-coroutines 1.11.0, Kotlin 2.4.21.
- Tests for the archiver's models (timelines, played fraction, transcript lines), `TaPlaylistSessionSync`, and both clients' requests against a mock server.
