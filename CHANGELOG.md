# Changelog

## 0.32.0

- **Searching what's said and written in the JRWI archive** (archiver contract v0.44, feature `JrwiFeature.SEARCH_TEXT`): `JrwiApi.searchLines(query)` gives the episodes whose transcript has every word, each with its best three lines, and `searchLinesOf(itemId, query)` all of one episode. `searchComments(query)` gives comments with the post they're on. A `JrwiFoundLine` has its `line` and `part` in the transcript, which are the same in every version's timeline, and `start` in the main post's. Both kinds are a `TextPiece`: the `text` around the match, and where in it the match is as `ranges`.
- **The same matching in the app itself** (`dev.jdtech.jellyfin.search`), for offline: `TextQuery(typed)` with `find(text)` and `search(items) { text }`. `TextFound.piece()` is the text around the first match.
- **Members only apart from what's unavailable** (coordinator contract v0.28, feature `CoordinatorFeature.REMOVED_KINDS`): `CoordinatorApi.getRemoved(kind = …)` keeps the list to one of the two, and `CoordinatorRemoved.unavailable` and `membersOnly` are how many, how large and how long, whichever was asked for. `CoordinatorRemovedVideo.was` is `members_only` for a video that was that before and is gone now.

## 0.31.0

- **Segments marked by hand** (feature `CoordinatorFeature.SEGMENTS`), parts of a TubeArchivist video to skip beside SponsorBlock's own: `CoordinatorApi.getSegments(youtubeId)`, or for many videos at once, `saveSegment(youtubeId, segment)` and `deleteSegment(youtubeId, segmentId)`. A `CoordinatorSegment` has an ID the app makes, its `start` and `end` in seconds, and one of `CoordinatorSegment.CATEGORIES`. `CoordinatorEvent.segmentsChange` reads the `segments_changed` event.

## 0.30.0 (2026-12-28)

- **Why a video can't be watched on YouTube any more** (coordinator contract v0.24, feature `CoordinatorFeature.REMOVED_CHECKED`): `TaVideo.unavailable` on the videos of `CoordinatorApi.getRemoved()`, with `why` as a `TaUnavailableReason`: removed, private, members only, or the channel's account terminated. `CoordinatorRemoved.checking` is how many more YouTube hasn't been asked about yet. `CoordinatorRemovedVideo` (`video_removed`) has the same `reason`, `words` and `why`. Nothing changes with an older coordinator.

## 0.29.0 (2026-12-28)

- **Videos taken off Continue watching** (coordinator contract v0.25, feature `CoordinatorFeature.CONTINUE_REMOVE`): `CoordinatorApi.removeFromContinue(youtubeIds)` and `restoreToContinue(youtubeIds)`. Their places and watched marks stay, and playing one again puts it back. `CoordinatorEvent.continueChange` reads the `continue_changed` event as `CoordinatorContinueChange` (`youtubeIds`, `removed`, `device`).
- With the same contract, a save with `finished` and without `player` is a mark by hand, which the watch history leaves out. So a player always gives `player` to `saveProgress`, and a watched button leaves it out.

## 0.28.0 (2026-12-28)

- **Search that forgives typos, from the coordinator** (contract v0.23, feature `CoordinatorFeature.SEARCH`): `CoordinatorApi.search(query)` gives channels, playlists and videos, each with its own limit, as `CoordinatorFound` with `near` for what was only found by forgiving a typo. `videosPage` gives more videos.
- **The same matching in the app itself** (`dev.jdtech.jellyfin.search`), for offline and without a coordinator: `SearchQuery(text)` with `name(name)`, `title(title, channel)` and `search(items) { name }`, each a `SearchMatch` that sorts the best first. `searchText` is a name as it's compared.
- **An app's configuration kept on the coordinator** (contract v0.23, `CLIENT_CONFIGS`): `saveClientConfig(app, appVersion, format, config)`, `getClientConfigs()` and `getClientConfig(id)`. No token or password may be in it.

## 0.27.0 (2026-12-27)

- **Times within a long transcript turn** (archiver contract v0.42, feature `JrwiFeature.TRANSCRIPT_PARTS`): `JrwiTranscriptLine.parts`, each a `JrwiTranscriptPart` with its `start`, `end` and `from`, where in the line's text it begins. `JrwiTranscriptTimes.partAt(line, seconds)` is the one being said, and `JrwiTranscriptTimes.parts(line)` a line's parts, or none when they don't fit its text. An older archiver sends none, and the lines stay as they were.
- **Topics from the coordinator** (contract v0.22), which videos of channels that aren't followed are sorted under: `CoordinatorApi.getTopics()`, `getTopic(id)`, `getTopicVideos(id, page)`, `getTopicVideoIds(id)` and `getTopicsOf(videos, channels)`; `makeTopic`, `renameTopic`, `moveTopic`, `deleteTopic`, `place`, `pinChannel` and `setTopicRule` change them (`CoordinatorFeature.TOPICS`). Videos in Unsorted, `CoordinatorTopic.UNSORTED`, may have a `suggested` topic (`TOPIC_SUGGESTIONS`). `CoordinatorEvent.topicsChange` reads the `topics_changed` event.
- `CoordinatorChannelSize` has the channel's `topicId`, `pinned` and `listed`, whether it's on the Channels tab.
- `CoordinatorApi.channelsChanged()` (`CHANNELS_CHANGED`) has the coordinator read TubeArchivist's channels now, after an app subscribed or unsubscribed.

## 0.26.0 (2026-12-25)

- **Deleting a TubeArchivist video so it isn't downloaded again**: `TaApi.deleteVideo(videoId, ignore = true)` and `ignoreVideo(videoId)` ask for it in the way of TubeArchivist 0.6.1 and of newer ones, which no longer take `ignore-force`. TubeArchivist does it in the background with the video's details from YouTube and doesn't say when that fails, so `waitUntilIgnored(videoIds)` waits for them to be on the ignore list and gives those that aren't. `TaApi.getDownload(videoId)` is what the queue or the ignore list has of a video.

## 0.25.0 (2026-12-23)

- **TubeArchivist's playlists from the coordinator** (contract v0.19): `CoordinatorApi.getPlaylist(id)` gives a playlist with all its videos in one request and `getPlaylists(type)` every playlist (feature `CoordinatorFeature.PLAYLISTS`); `makePlaylist`, `addToPlaylist`, `removeFromPlaylist`, `moveInPlaylist`, `renamePlaylist` and `deletePlaylist` change TubeArchivist's own (`PLAYLIST_EDITS`), each answering a `CoordinatorPlaylistChanged`, which is `pending` for a change that takes longer than the coordinator lets a request wait. `playlistChanged(id)` tells it of a change made in TubeArchivist itself, and `CoordinatorEvent.playlistChange` reads the `playlist_changed` event.
- `CoordinatorApi.deviceName()`: this device's name in the coordinator's events.
- `TaPlaylist.videoCount`: how many videos a playlist has, also where its entries are left out.

## 0.24.0 (2026-12-23)

- **A play queue** (`dev.jdtech.jellyfin.playqueue`): `PlayQueue`, the videos waiting to be played, kept by each device for itself (`playNext`, `addLast`, `remove`, `reordered`, `shuffled`, `encode` and `decode`), of `PlayQueueEntry` (a TubeArchivist video or a Jellyfin item). `PlayOrder` is the order a playlist is played in and where it is in it, with shuffling that keeps the one playing.
- **Editing TubeArchivist's own playlists**: `TaApi.moveInCustomPlaylist(playlistId, videoId, after)` moves a video to anywhere in the playlist in the fewest requests, `createCustomPlaylistWith(name, videoIds)`, `renameCustomPlaylist(playlistId, name)` (through a new playlist, as TubeArchivist can't rename one: the ID changes) and `deletePlaylist(playlistId, deleteVideos = false)`.
- **A playlist in another order**: `TaPlaylistOrder` (newest, oldest, most viewed, longest, shortest, title, reversed), worked out on the device.

## 0.23.0 (2026-12-22)

- **Each playlist's video to carry on with** (coordinator contract v0.18, feature `playlist_session_videos`): `CoordinatorApi.getPlaylistSessionVideos()` (`GET /api/playlist-sessions?video=1`) as `CoordinatorSessionVideo` (`session`, `resolved`, `video` as TubeArchivist's `TaVideo`, `number`, `count`, `playlist` as `CoordinatorSessionPlaylist` with `name` and `channelName`, and `gone` for a playlist TubeArchivist no longer has). An unresolved session (finished, or TubeArchivist not reached) is for the app to look up itself.
- **Thumbnails in the link table** (v0.18): `CoordinatorTaLink.thumbUrl`, TubeArchivist's own path to the video's thumbnail.

## 0.22.0 (2026-12-22)

- **Autoplay for JRWI on its own** (a shared setting, contract v0.8): `SharedSettings.AUTOPLAY_JRWI` (`autoplay_jrwi`, true or false), in `SharedSettings.KEYS`. `AUTOPLAY` stays for TubeArchivist's videos and Jellyfin's own; while the coordinator holds no `autoplay_jrwi`, an app takes `autoplay` for JRWI too.

## 0.21.0 (2026-12-22)

- **Every video of a channel** (coordinator contract v0.17, feature `channel_videos`): `CoordinatorApi.getChannelVideos(channelId, type)` (`GET /api/channels/<channel ID>/videos`) as `CoordinatorChannelVideos` (`channelId`, `youtubeIds` newest published first, `total`, and `indexed`, null before the coordinator's first whole read). `type` is `videos`, `shorts` or `streams`, or left out for every type.

## 0.20.0 (2026-12-22)

- **A new VPN server for TubeArchivist** (coordinator contract v0.16, feature `vpn_switch`): `CoordinatorApi.getVpn()` (`GET /api/vpn`) as `CoordinatorVpn` (`status`, `address` as `CoordinatorVpnAddress`, `switching`, `error`, `attempts`, and `last` as `CoordinatorVpnSwitch` with `at`, `why`, `by`, `from`, `to`, `tries`, `seconds`, `sameAddress`), and `switchVpn()` (`POST /api/vpn/switch`), false when one is already under way (409 `busy`). The `vpn_server_changed` event is read with `CoordinatorEvent.vpnChange`; `CoordinatorVpnWhy` names its reasons.

## 0.19.0 (2026-12-22)

- **The coordinator's own watched rule for TubeArchivist videos** (contract v0.15, feature `watched_rule`): `CoordinatorWatchedRule` (`leftSeconds`, `shortPercent`, `source`, `updated`, `device`, and `isWatched(positionMs, durationMs)` by the same rule as the coordinator). `CoordinatorPing.watchedRule`; `CoordinatorApi.watchedRule(fresh)` from the kept ping, null without the feature; `getWatchedRule()` (`GET /api/watched-rule`) and `setWatchedRule(leftSeconds, shortPercent)` (`PUT`, either or both), whose answer goes into the kept ping. The `watched_rule_changed` event is read with `CoordinatorEvent.watchedRuleChange` and changes the kept ping at once while `follow` runs.

## 0.18.0 (2026-12-20)

- **TubeArchivist's videos from the coordinator** (contract v0.14, feature `video_objects`): `getContinue(limit, video = true)` and `getHistory(date, video = true)` ask with `video=1`, and `CoordinatorProgress.video` and `CoordinatorHistoryItem.video` carry TubeArchivist's own `TaVideo` (null without it).
- **Each channel's newest download** (v0.14): `CoordinatorChannelSize.newestDownload` (seconds since 1970), and `sort = "newest"` is passed as it is. Also `subscribersKept` and `subscribersAsOf` (coordinator 0.18.0): a last count above 0 kept while TubeArchivist says 0.

## 0.17.0 (2026-12-20)

- **Unseen again** (coordinator contract v0.13, feature `seen_unmark`): `CoordinatorApi.markUnseen(youtubeIds)` (`POST /api/seen/unseen`, in parts of 500), giving how many were seen before (`CoordinatorUnseenMarked.changed`).

## 0.16.0 (2026-12-20)

- **Seen videos across devices** (coordinator contract v0.12, feature `seen_videos`): `CoordinatorApi.markSeen(youtubeIds)` (`POST /api/seen`, giving how many weren't seen yet), `getSeenChannels()` (`GET /api/seen/channels`) as `CoordinatorSeenChannels` (`since`, `indexed`, `unseen`, and `channels`, each a `CoordinatorSeenChannel` with `channelId` and `unseen`), and `getSeen(youtubeIds)` (`GET /api/seen`) as `CoordinatorSeenVideos` (`seen`, `unseen`). Both video calls go in parts of 500. The `seen_changed` event is read with `CoordinatorEvent.seenChange` as `CoordinatorSeenChange` (`youtubeIds`, `device`, `channels`).

## 0.15.0 (2026-12-20)

- **What was watched each day** (coordinator contract v0.11, feature `history`): `CoordinatorApi.getHistory(date)` (`GET /api/history`) as `CoordinatorHistory` (`date`, `items`, `days`), each `CoordinatorHistoryItem` with `kind`, `youtubeId`, `jellyfinId` or `jrwiItem`, `firstPlayed`, `lastPlayed` and `device`.

## 0.14.0 (2026-12-19)

- **The site's look** (archiver contract v0.39, feature `site_look`): `JrwiApi.getSite()` (`GET /api/site`) as `JrwiSite` (`logo`, `backgroundOn`, and `background` as `JrwiSiteBackground` with `url`, `width`, `height`, `repeat`, `position`, `size` and `source`).
- **Channels by subscribers** (coordinator 0.14.0): `CoordinatorChannelSize` gains `subscribers` (TubeArchivist's `channel_subs`, or null), and `getChannelSizes` takes `sort = "subscribers"`.

## 0.13.0 (2026-12-18)

- **Offline mode**: `TaConfig`, `JrwiConfig` and `CoordinatorConfig` gain `online` (true unless overridden). While it's false, every request of `TaApi`, `JrwiApi` and `CoordinatorApi`, the live streams included, fails before it's sent with `OfflineModeException`, an `IOException`, so no server is asked whichever part of an app calls. Each API has `isOnline`.

## 0.12.0 (2026-12-18)

- **Every channel's downloaded size** (contract v0.10, coordinator 0.13.0): `getChannelSizes(sort, order)` (`GET /api/channels/sizes`) as `CoordinatorChannelSizes` (`channels`, each a `CoordinatorChannelSize` with `channelId`, `name`, `mediaSize` in bytes, `videos`, `duration` and TubeArchivist's `channel` or null; `total`; `indexed`). Feature `CHANNEL_SIZES`.

## 0.11.0 (2026-12-17)

- **Downloads across devices** (contract v0.9, coordinator 0.11.0, phase 6):
  - `putHoldings(holdings)` and `getHoldings()` (`PUT`/`GET /api/holdings`) with `CoordinatorHoldings` (`jrwi` as `CoordinatorJrwiHolding` with `itemId`, `postId` and `kind`; `youtubeIds`; `jellyfinIds`; `updated`). Feature `HOLDINGS`.
  - `getHeldElsewhere(youtubeIds, jellyfinIds, jrwiItems)` (`POST /api/holdings/others`): one `CoordinatorHeldElsewhere` per thing asked, in order, with `target` and the other `devices` holding it (`device`, `kinds`, `updated`).
  - The events `held_video_handed_over` (`CoordinatorEvent.heldHandOver`: `itemId`, `postId`, `youtubeId`, `title`, `archiverEvent`) and `held_transcript_changed` (`CoordinatorEvent.heldTranscripts`: `itemIds` and `items` with `why` and `aligned`), made only for the devices holding a copy.

## 0.10.0 (2026-12-15)

- **The account** (contract v0.8, coordinator 0.10.0, phase 5):
  - `getSettings()` and `changeSettings(settings, updated, updatedAt)` (`PATCH /api/settings`; JSON null takes a key away) as `CoordinatorSettings` (`settings`, `updated`, `applied`, `kept`). Feature `SETTINGS`.
  - `SharedSettings`: the keys both apps share and their values (`ACCENT_COLOR`, `SEEK_BACK_MS`, `SEEK_FORWARD_MS`, `AUTOPLAY`, `ACCENT_CONTROLS`, `CHAPTER_MARKERS`, `OFFER_DELETE_DOWNLOADS`, `AUDIO_LANGUAGE`, `SUBTITLE_LANGUAGE`, `SPONSORBLOCK`, `JELLYFIN_SEGMENTS`, and `jrwiShowColorKey(showId)` with `JrwiShowColor`), with helpers to read and write them.
  - `getPlaylistSessions()` and `savePlaylistSession(session)` (`PUT /api/playlist-sessions/{id}`) with the existing `TaPlaylistSession`. Feature `PLAYLIST_SESSIONS`.
  - `getServers()` as `CoordinatorServers` (`tubearchivist`, `archiver`, `jellyfin`, each a `url` or null; never a token). Feature `SERVER_ADDRESSES`.
  - The events `settings_changed` (`CoordinatorEvent.settingsChange`) and `playlist_session_changed` (`CoordinatorEvent.playlistSessionChange`).

## 0.9.0 (2026-12-15)

- **The coordinator's lists** (contract v0.7, coordinator 0.9.0, phase 4):
  - `getRemoved(page, size)`: `GET /api/removed` as `CoordinatorRemoved` (`videos` as `TaVideo`, `total`, `page`, `pageSize`, `more`, `indexed`), the videos TubeArchivist marks removed from YouTube, newest published first. Feature `REMOVED_LIST`.
  - `getWatchLater()` and `watchLaterChanged()` (`POST /api/watch-later/changed`, after an app adds to Watch Later, takes a video out or makes the playlist) as `CoordinatorWatchLater` (`playlistId`, `name`, `total`, `unwatched`, `checked`). Feature `WATCH_LATER`.
  - `getFeaturedChannels(count, videos, seed)` as `CoordinatorFeatured` (`channels`, each a `TaChannel` with its newest `TaVideo`s, and `seed`). Feature `FEATURED_CHANNELS`.
  - The events `video_removed` (read with `CoordinatorEvent.removed`) and `watch_later_changed` (`CoordinatorEvent.watchLater`). `CoordinatorEvent.video` no longer reads `video_removed`, which isn't a download.
  - The error code `CoordinatorApi.TA_ERROR`.

## 0.8.0 (2026-12-13)

- **Up next** (archiver contract v0.38): `JrwiApi.getUpNext`, `hideUpNext` and `unhideUpNext`, feature `JrwiFeature.UP_NEXT`.

## 0.7.0 (2026-12-12)

- **A picture for audio players** (archiver contract v0.37, feature `JrwiFeature.AUDIO_IMAGE`): `JrwiAudio.image`, the show's picture for audio players or else the audio post's own, for audio players, lock screens and media notifications in place of the thumbnail; `JrwiShow.audioImage`.

## 0.6.0 (2026-12-12)

- **Just Rolled With It** (archiver contract v0.36, feature `JrwiFeature.ROLLED`; use archiver 0.18.1 or newer):
  - `JrwiItem.rolled` (the Rolled items about an episode, oldest first) and `JrwiItem.covers` (the episodes a Rolled is about, in episode order), `[]` when none.
  - `JrwiApi.getAfter(postId, kind, includeLocked)`: `GET /api/items/{postId}/after` as `JrwiAfter` (`itemId`, `rolled` with `JrwiItem.afterThis`, `next`), with `rolledNow`, the Rolled meant to be watched after this episode.
  - `JrwiApi.getRolled(show)`: `GET /api/rolled` as `JrwiRolledLinks` (`rolled`, `episodes`), for keeping matches offline.
  - The `rolled_changed` event (`JrwiEventType.ROLLED_CHANGED`), read with `JrwiEvent.rolledChange` (`itemId`, `covers`, `before`).

## 0.5.0 (2026-12-04)

- **The coordinator's progress** (contract v0.4 to v0.6, coordinator 0.8.2, feature `PROGRESS`):
  - `saveProgress(youtubeId or jellyfinId, position, duration, player, updatedAt, finished)`, sent as `PUT /api/progress`, answering with what the coordinator keeps as `CoordinatorProgress` (`youtubeId`, `jellyfinId`, `position`, `duration`, `finished`, `updatedAt`, `device`, `player`, `source`). `finished` null leaves the watched mark to the coordinator's rule.
  - `getProgress(youtubeIds, jellyfinIds)`, one per ID asked, in order; `getProgressSince(since, limit)` as `CoordinatorProgressPage` (`items`, `more`, `nextSince`); `getContinue(limit)`.
  - `progressWrites(fresh)` (a `CoordinatorProgressWrites` name: `off`, `log` or `on`, or null without the feature) and `writesProgress(fresh)`. Apps go on writing progress themselves unless it's `on`. Read with the ping and kept as the features are, so ask with `fresh = true` as each player opens.
  - `follow` now also emits `CoordinatorUpdate.Progress` for the stream's `progress` messages: every save by any device or player, for "another device saved newer". These have no ID and aren't sent again after a reconnection.
  - The `progress_writes_changed` event (v0.5, `CoordinatorEvent.progressWritesChange` with `from` and `to`) changes what `progressWrites()` answers at once, from the stream or from polling, so an app switches its own writes off or on within seconds.
- **Comparing the apps' own writes** (v0.6, feature `PROGRESS_COMPARE`): `reportWrites(List<CoordinatorProgressWrite>)` (`target` as a `CoordinatorWriteTarget` name, `id`, `at`, `position`, `watched`, `player`, `played`, `ok`, `error`), sent 200 at a time with nulls written out and `error` cut to 300 characters, answering how many were kept.
- `CoordinatorPing.progressWrites`.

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
