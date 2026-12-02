# Changelog

## 0.2.0 (2026-12-02)

- **The media coordinator's client** (`dev.jdtech.jellyfin.coordinator`), for contract v0.1: `CoordinatorApi.check` (an address and token in one request, naming the token's device), `getPing`, `features`/`has`, `getEvents(after, limit)`, and `follow(after)`, the live stream as a flow, picked up again with `Last-Event-ID` when it ends or drops, asking every half minute while the stream can't be held, and ending with a `CoordinatorApiException` when the token is refused. The token goes in `Authorization: Bearer`, never in the address. Adds `okhttp-sse` 5.5.1.
- **The archiver's v0.33:** feature names `watched`, `event_ids`, `save_device`, `youtube_progress`, `next`, `show_counts` and `coordinator_token`; `setProgress` takes a null `finished` (left for the archive to decide) and `device` and `player`; `JrwiProgress.device` and `player`; `getNext`; `getEvents(after = …)` and `JrwiEvent.id`; the ping's `watched_left`.
- **Source change:** `setProgress`'s `finished` is now `Boolean?`. Calls passing true or false are unchanged.

## 0.1.0 (2026-12-02)

- The JRWI archiver's and TubeArchivist's clients and models, moved from findroid's `jrwi` and `tubearchivist` modules at 1.2.0-custom.137, unchanged and in the same packages (`dev.jdtech.jellyfin.jrwi`, `dev.jdtech.jellyfin.tubearchivist`).
- Java 17 bytecode; OkHttp 5.5.1, kotlinx-serialization 1.13.0, kotlinx-coroutines 1.11.0, Kotlin 2.4.21.
- Tests for the archiver's models (timelines, played fraction, transcript lines), `TaPlaylistSessionSync`, and both clients' requests against a mock server.
