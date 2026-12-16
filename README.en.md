<p align="center">
  <img src="docs/brand/banner.png" alt="Super IPTV — Your TV, without the wait." width="100%">
</p>

<p align="center">
  <a href="https://github.com/antoniojveram/super-iptv/actions/workflows/ci.yml"><img src="https://github.com/antoniojveram/super-iptv/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI"></a>
  <a href="https://github.com/antoniojveram/super-iptv/releases/latest"><img src="https://img.shields.io/github/v/release/antoniojveram/super-iptv?style=flat-square&label=release&color=2DD4BF" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/antoniojveram/super-iptv?style=flat-square&color=blue" alt="MIT License"></a>
  <img src="https://img.shields.io/badge/Android-6.0%2B%20(API%2023%2B)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 6.0+">
  <img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.2">
  <img src="https://img.shields.io/badge/Media3-1.11.1-0EA5E9?style=flat-square" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/APK-2.71%20MiB-0F172A?style=flat-square" alt="APK 2.71 MiB">
  <a href="CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-welcome-2DD4BF?style=flat-square" alt="PRs welcome"></a>
</p>

<p align="center"><a href="README.md">Español</a> · <strong>English</strong></p>

> [!NOTE]
> **Native IPTV player for Android TV, Xiaomi TV Box and mobile.** M3U playlists and Xtream Codes accounts, EPG guide, movies and series with a Media3 (ExoPlayer) playback engine tuned for 1 GB RAM devices. **Real progressive loading:** 250k+ item panels and 372 MiB M3U playlists are streamed in batches without freezing the UI. No ads, no trackers, no Google Play Services.

<p align="center">
  <img src="docs/screenshots/hero-phone.png" alt="Super IPTV on mobile: Live TV, EPG guide, Catalog and Settings" width="100%">
</p>

## Quick start

| Download | Install | Try without a real account |
|---|---|---|
| **[SuperIPTV-1.1.0.apk](https://github.com/antoniojveram/super-iptv/releases/latest)** (2.71 MiB) | `adb install -r SuperIPTV-1.1.0.apk` | `python3 scripts/mock_iptv_server.py --public-base http://10.0.2.2:8765` |
| Android 6.0+ · TV, TV Box and mobile | Or copy the APK to your device and open it | Server `http://10.0.2.2:8765` · user `demo` · password `demo123` |

## Why Super IPTV?

- **Actually fast:** 100% native Kotlin + XML Views + Media3. No WebView, no React Native, no reflection-based DI, no ORM. The release APK is **2.71 MiB**.
- **Built for massive panels:** streaming Xtream JSON (no DOM) and streaming M3U parsing persisted in batches of 500 rows. Real MEGAOTT test account: **28,949 live + 164,424 movies + 66,133 series** imported in ~14 s; a **372 MiB / 1.48M-entry M3U** in ~21 s, with live channels available after 3.2 s (Xtream) or 0.45 s (M3U).
- **Paged UI:** Live loads 120 channels per page, Catalog loads 100 posters per page, the EPG grid caps at 300 rows, EPG queries are bounded to visible channels and automatic EPG is skipped for huge catalogues. The player queue is capped at 1,500 channels.
- **Built for the remote:** TV navigation rail, visible focus, channel zapping with ↑/↓, side channel panel, D-pad-navigable EPG grid.
- **Complete:** Xtream Codes + M3U URL/file, XMLTV EPG, favorites, recents, instant search, movies, series, episodes and resume.
- **Resilient player:** HLS, DASH, MP4/MKV and MPEG-TS; automatic `.m3u8` ↔ `.ts` fallback; reconnect with backoff; buffer profiles; picture-in-picture; audio/subtitle tracks.
- **Private by design:** no ads, no analytics, no accounts. Provider passwords are encrypted at rest with AES-256-GCM using Android Keystore.
- **Verified:** 29/29 JVM + Robolectric tests (+2 opt-in real-panel integration tests), 15/15 instrumented tests on Android 14 (API 34), GitHub Actions CI, zero lint errors.

## Project status

| | |
|---|---|
| **Stable version** | `1.1.0` (2026-12-16) · [Release notes](https://github.com/antoniojveram/super-iptv/releases/tag/v1.1.0) · [CHANGELOG](CHANGELOG.md) |
| **Release APK** | [`release/SuperIPTV-1.1.0.apk`](release/SuperIPTV-1.1.0.apk) — 2,836,347 bytes, signed (v1 + v2) |
| **Compatibility** | `minSdk 23` (Android 6.0) · `targetSdk 36` · Android TV, Google TV, TV Box and mobile |
| **Stack** | Kotlin 2.2.20 · AGP 8.13.2 · Gradle 8.13 · Media3 1.11.1 · OkHttp 4.12.0 · native SQLite |
| **License** | [MIT](LICENSE) |
| **Project health** | [Testing evidence](docs/testing-evidence.md) · [Roadmap](docs/ROADMAP.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) |

## Screenshots

<p align="center">
  <img src="docs/screenshots/hero-tv.png" alt="Super IPTV on Android TV" width="100%">
</p>
<p align="center"><em>Android TV · 960×540 dp with navigation rail</em></p>

<details>
<summary><strong>Animated demo and full gallery (15 screenshots)</strong></summary>

<br>

<p align="center">
  <img src="docs/screenshots/demo.gif" alt="Animated Super IPTV demo on mobile" width="270">
</p>

| Mobile | | |
|---|---|---|
| <img src="docs/screenshots/01_onboarding_phone.png" width="250" alt="Onboarding"> | <img src="docs/screenshots/02_provider_edit_m3u.png" width="250" alt="Add playlist"> | <img src="docs/screenshots/03_live_phone.png" width="250" alt="Live TV"> |
| <img src="docs/screenshots/04_guide_phone.png" width="250" alt="EPG guide"> | <img src="docs/screenshots/05_catalog_movies_phone.png" width="250" alt="Movies"> | <img src="docs/screenshots/06_catalog_series_phone.png" width="250" alt="Series"> |
| <img src="docs/screenshots/07_search_phone.png" width="250" alt="Search"> | <img src="docs/screenshots/09_movie_detail_phone.png" width="250" alt="Movie details"> | <img src="docs/screenshots/10_series_detail_phone.png" width="250" alt="Series details"> |

| Android TV | |
|---|---|
| <img src="docs/screenshots/11_live_tv.png" width="420" alt="Live TV on Android TV"> | <img src="docs/screenshots/12_guide_tv.png" width="420" alt="EPG guide on Android TV"> |
| <img src="docs/screenshots/13_catalog_tv.png" width="420" alt="Catalog on Android TV"> | <img src="docs/screenshots/14_settings_tv.png" width="420" alt="Settings on Android TV"> |

</details>

## Features

- **Providers:** Xtream Codes (live, VOD, series, XMLTV EPG, expiry/connections), M3U/M3U8 URL and local file, multiple profiles, progressive streaming refresh in 500-row batches preserving favorites and local IDs. Interrupted imports keep the previous playlist and already imported rows.
- **Live TV:** adaptive grid, categories with counts, All / ★ Favorites / Recents, cached logos, now-playing EPG, long-press to favorite.
- **EPG guide:** custom Canvas timeline (18 h), zoom, “Now”, selected programme panel, D-pad and touch gestures, timezone-aware XMLTV + gzip and name-based alias matching. Capped at 300 rows; EPG queries only touch visible channels; automatic EPG is skipped above 12,000 imported items.
- **Catalog:** movies and series with categories, paged loading (100 per page), lazy metadata (`get_vod_info`), seasons and episodes (`get_series_info`), resume progress.
- **Search:** instant search across live, movies and series with filters and escaped SQL wildcards.
- **Player:** Media3 ExoPlayer (HLS, DASH, MP4/MKV, MPEG-TS), `.m3u8` ↔ `.ts` fallback, retries, buffer profiles, aspect modes, audio/subtitle selection, channel side panel, PiP, VOD seek/resume, remote-friendly controls.
- **Settings:** buffer profile, auto EPG, auto refresh on open (playlists older than 24 h), resume last channel, PiP, channel numbers, global User-Agent, image cache stats/clear, full playlist management.
- **Security:** AES-256-GCM + Android Keystore for provider passwords; no ads, trackers or Google Play Services.
- **Massive-panel caveats:** M3U series episodes (`/series/` URLs) are skipped because they cannot be grouped reliably (use Xtream for full VOD/series); automatic EPG is skipped for catalogues above 12,000 items (e.g. the 81 MB XMLTV of the mega panel).

## Performance & architecture

| Decision | Why it matters on a 1 GB RAM TV |
|---|---|
| Native Views/XML instead of Compose/WebView | Lower memory footprint, tiny 2.71 MiB APK, fast inflation |
| Streaming `JsonArrayStream` + `M3uParser.parseStreaming` | One JSON object / M3U entry in memory at a time; 372 MiB playlist stays flat |
| `PlaylistWriter` batches (500 rows) + sync IDs | Progressive commits, favorites/IDs preserved, stale rows removed only on success |
| Paged SQLite queries (`LIMIT/OFFSET`) + bounded EPG | Only visible channels/posters are materialised; 28k channels stay responsive |
| Streaming XMLTV with `XmlPullParser` | No DOM in memory; 6,000 programmes parsed in ~232 ms (JVM) |
| Canvas-drawn EPG grid | Draws only visible rows/blocks; thousands of channels stay smooth |
| Custom `ImageLoader` | Byte-bounded LRU + SHA-1 disk cache, max 6 concurrent fetches, RGB_565 posters, cancel on recycle |
| Media3 with SurfaceView and custom overlays | Lower memory than TextureView and no PlayerControlView overhead; bounded image/network work |

**Measured:** release APK **2,836,347 bytes** (2.71 MiB); real MEGAOTT Xtream panel: **28,949 live + 164,424 movies + 66,133 series**, first live data in **3.21 s**, full import in **13.79 s**, 88.4 MB DB; real 372 MiB M3U (1,483,921 entries): first live data in **0.45 s**, full import in **20.54 s**, 1,290,531 series episodes skipped, 63.9 MB DB; paged queries 18–83 ms; M3U 8,000 channels in **186 ms**; XMLTV 6,000 programmes in **232 ms**; **29/29** JVM tests (+2 optional real-panel tests); **15/15** instrumented tests on Android 14 (API 34); lint 0 errors. Details in [docs/evidence/mega-panel-integration.txt](docs/evidence/mega-panel-integration.txt).

> **Honest note:** MEGAOTT figures were measured on JVM with native SQLite against the live panel over the real network and the full downloaded M3U. After repeated heavy downloads that panel started resetting connections from the test IP. Instrumentation ran on an x86_64 Android 14 emulator **without KVM (software TCG)**, so boot timings are not representative. Physical Haier H32K702FG / Xiaomi TV Box benchmarks are still pending. See [docs/testing-evidence.md](docs/testing-evidence.md).

## Install & build

```bash
# Install official signed APK
adb install -r release/SuperIPTV-1.1.0.apk

# Build from source (JDK 17, Android SDK Platform 36, Build-Tools 35+)
git clone https://github.com/antoniojveram/super-iptv.git
cd super-iptv
cp local.properties.example local.properties
./gradlew testDebugUnitTest lintDebug assembleDebug
# ./gradlew assembleRelease  (requires your local signing keystore)
```

The release keystore and `keystore.properties` are **not** committed. See `keystore.properties.example` and keep a secure backup of your keystore to sign future updates.

## Local demo backend

```bash
FFMPEG_BIN=/path/to/ffmpeg ./scripts/generate_demo_media.sh
python3 scripts/mock_iptv_server.py --port 8765 --media /tmp/iptv_media \
  --public-base http://10.0.2.2:8765
```

Emulator: server `http://10.0.2.2:8765`, user `demo`, password `demo123`, or M3U `http://10.0.2.2:8765/list.m3u`. On a physical device use your computer's LAN IP in `--public-base`.

## Contributing & security

`main` is **protected**: no direct pushes from contributors, changes land through Pull Requests, **one approval from `@antoniojveram` (CODEOWNER)** is required, CI must pass and conversations must be resolved. Please read [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

Report vulnerabilities privately via [GitHub Security Advisories](https://github.com/antoniojveram/super-iptv/security/advisories/new) — see [SECURITY.md](SECURITY.md). Never post real credentials or private playlists in issues.

## License & legal notice

MIT © 2026 antoniojveram. Super IPTV does **not** include, host or distribute any channels, playlists or credentials. Users are responsible for accessing only content they are legally entitled to. See [README.md](README.md) (Spanish) for full documentation, legal notice and roadmap.
