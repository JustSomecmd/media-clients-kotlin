# Changelog

## 0.4.0 (2026-12-02)

- **The coordinator's links** (v0.3, feature `LINKS`): `CoordinatorApi.getLinks(youtubeIds, jellyfinIds, jrwiPosts)` or `getLinks(CoordinatorLinksQuery)`, sent as `POST /api/links` and asked 100 at a time, one `CoordinatorLink` per thing asked in the order asked. A link has `asked` (the contract's `for`), `youtubeId`, `tubearchivist`, `jellyfin` (with `jellyfinFromTa` and `jellyfinFromJrwi`), `jrwi` with its posts, `series` and `isEmpty`. `CoordinatorLinks.indexed` says when each server was last read whole; while one is null, keep your own lookup for it.
- **UnifiedPush registration** (v0.3, feature `UNIFIED_PUSH`): `registerPush(endpoint, p256dh, auth, types)`, `getPush()` (null `push` when none), `deletePush()` and `testPush()` (throws with `PUSH_FAILED`). `readPushMessage(bytes)` reads a decrypted message as `CoordinatorPushMessage.Event` or `Test`. `CoordinatorApi.DEFAULT_PUSH_TYPES` is the coordinator's default.
- `CoordinatorEvent.cut`, set on a pushed event too long for one message; event type `PUSH_TEST`.

## 0.3.0 (2026-12-02)

- **The archiver's stream** (v0.34): `JrwiApi.follow(after)`, a `Flow<JrwiUpdate>` of `Ready`, `Event` (each once, in order, picked up again with `Last-Event-ID`), `Progress` (`JrwiProgressSaved`, with the item and `device`/`player`) and `Status` (`JrwiStatus`). Without the stream (the ping doesn't list `stream`, a `404`, or `503` with 16 streams open) it emits `Polling` and asks `GET /api/events?after=` every half minute for five minutes, which needs `event_ids`, then tries the stream again. A refused token (`401`, `403`) ends it with `JrwiApiException`.
- **The archiver's events:** `JrwiEvent.data`, with `filesChanged`, `transcriptChange` and `job` reading it; `JrwiEventType`; feature names `STREAM`, `TA_SEEN`, `FILES_CHANGED`, `TRANSCRIPT_EVENTS` and `JOB_EVENTS`.
- **The coordinator's v0.2:** feature names `TA_BLOCKED`, `SUBSCRIPTION_EVENTS` and `JELLYFIN_EVENTS`; event types `ta_blocked`, `channel_subscribed`, `channel_unsubscribed` and `jellyfin_item_added`, read with `CoordinatorEvent.taBlocked`, `channel` and `jellyfinItem`. `features(fresh = true)` and `has(…, fresh = true)` ask the ping again, as the v0.2 features come and go with the coordinator's connections.
- Both streams share one internal helper; no change to `CoordinatorApi.follow`'s behaviour.

## 0.2.0 (2026-12-02)

- **The media coordinator's client** (`dev.jdtech.jellyfin.coordinator`), for contract v0.1: `CoordinatorApi.check` (an address and token in one request, naming the token's device), `getPing`, `features`/`has`, `getEvents(after, limit)`, and `follow(after)`, the live stream as a flow, picked up again with `Last-Event-ID` when it ends or drops, asking every half minute while the stream can't be held, and ending with a `CoordinatorApiException` when the token is refused. The token goes in `Authorization: Bearer`, never in the address. Adds `okhttp-sse` 5.5.1.
- **The archiver's v0.33:** feature names `watched`, `event_ids`, `save_device`, `youtube_progress`, `next`, `show_counts` and `coordinator_token`; `setProgress` takes a null `finished` (left for the archive to decide) and `device` and `player`; `JrwiProgress.device` and `player`; `getNext`; `getEvents(after = …)` and `JrwiEvent.id`; the ping's `watched_left`.
- **Source change:** `setProgress`'s `finished` is now `Boolean?`. Calls passing true or false are unchanged.

## 0.1.0 (2026-12-02)

- The JRWI archiver's and TubeArchivist's clients and models, moved from findroid's `jrwi` and `tubearchivist` modules at 1.2.0-custom.137, unchanged and in the same packages (`dev.jdtech.jellyfin.jrwi`, `dev.jdtech.jellyfin.tubearchivist`).
- Java 17 bytecode; OkHttp 5.5.1, kotlinx-serialization 1.13.0, kotlinx-coroutines 1.11.0, Kotlin 2.4.21.
- Tests for the archiver's models (timelines, played fraction, transcript lines), `TaPlaylistSessionSync`, and both clients' requests against a mock server.
