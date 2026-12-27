# M3 IPTV

A Material 3 Expressive Android app for watching live TV from an [Xtream Codes](https://xtream-ui.com/) IPTV playlist. Movies and series are intentionally left out — the app is focused on getting you to a live channel and playing it as quickly as possible.

## Features

- **Live TV only** — the home screen lists your bouquet categories (live categories) in the exact order returned by the Xtream Codes API
- **Recently viewed** — always pinned at the top of the home screen; the channels you played last are kept for quick re-tuning
- **Bouquet channels with EPG** — each channel shows its logo, the current programme from the EPG and a live progress bar; EPG data is loaded lazily for visible rows
- **Header search** — search every channel in the whole playlist right from the header, with diacritic- and punctuation-insensitive matching
- **Adaptive player** built on Media3/ExoPlayer:
  - In **portrait**, tapping a channel plays it on top of the channel list (16:9 preview without swipe gestures); the list stays underneath
  - Rotating to **landscape** turns it into a fullscreen player (or opens fullscreen directly if the phone is already in landscape); rotating back returns to the preview over the list
  - In landscape the channel list never shows a player on top
  - HLS streams (`.m3u8`) with automatic fallback to MPEG-TS (`.ts`), including streams that redirect to a CDN
  - MP2/AC3/EAC3/DTS audio decoded by the bundled Media3 FFmpeg extension when the device has no platform decoder
  - Swipe **left/right** to jump to the next/previous channel of the current bouquet
  - Swipe **up/down** on the left half to adjust brightness, on the right half to adjust volume, with an on-screen indicator
  - Tap to toggle controls, play/pause, channel name, current EPG programme with wavy progress and auto-hide
- **Playlists** — add multiple Xtream Codes playlists (server URL, username, password), validate the credentials on connect, switch, edit, delete and pull-to-refresh; the channel list is cached locally so the app opens instantly and refreshes in the background when stale
- **Android Auto Backup** — playlists, the active playlist and the recently viewed list are backed up via Auto Backup (`backup_rules.xml` / `data_extraction_rules.xml`)
- **Material 3 Expressive** design: expressive theme and motion scheme, bold tonal bouquet cards, `LoadingIndicator`, wavy progress, `MaterialShapes` accents and dynamic colour

## Tech stack

- Kotlin, Jetpack Compose, Material 3 Expressive (`androidx.compose.material3` 1.5)
- Media3 1.9 (ExoPlayer, HLS, PlayerView) + Jellyfin FFmpeg audio decoder extension (MP2/AC3/EAC3/DTS)
- OkHttp + kotlinx.serialization
- DataStore Preferences
- Coil 3 for channel logos

## Building

```bash
./gradlew assembleDebug
```

`local.properties` (or `ANDROID_HOME`) must point to an Android SDK with platform `android-37.1` and build-tools `37.0.0`.

Release builds are signed when the following environment variables are present:

| Variable | Description |
| --- | --- |
| `RELEASE_STORE_FILE` | Path to the keystore file |
| `RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Signing key alias |
| `RELEASE_KEY_PASSWORD` | Signing key password |

```bash
./gradlew assembleRelease
```

## CI

[`.github/workflows/android.yml`](.github/workflows/android.yml) runs unit tests, lint and builds the APK on GitHub Actions. Configure these repository secrets to produce a signed release APK (otherwise a debug APK is built):

- `RELEASE_KEYSTORE_BASE64` — base64-encoded keystore (`base64 -w0 release.jks`)
- `RELEASE_KEYSTORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

Pushing a tag like `v1.0.0` additionally publishes the APK to a GitHub Release.

## API notes

- Auth/account: `GET /player_api.php?username=…&password=…`
- Live bouquets (categories): `GET /player_api.php?…&action=get_live_categories`
- Live channels: `GET /player_api.php?…&action=get_live_streams`
- EPG for a channel: `GET /player_api.php?…&action=get_short_epg&stream_id=…&limit=4` (titles/descriptions are base64-decoded; `start_timestamp`/`stop_timestamp` are used for progress)
- Stream: `{server}/live/{username}/{password}/{stream_id}.m3u8`
- Both HTTP and HTTPS servers are supported (including redirects between them).
- Clear-text HTTP is enabled because many IPTV providers serve streams over plain HTTP.
- On Android 17+ the app requests the `ACCESS_LOCAL_NETWORK` permission so playlists and streams hosted on your LAN (e.g. a local IPTV proxy) are reachable.
