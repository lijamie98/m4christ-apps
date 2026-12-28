# M4Christ Mobile App — Product Description Document

| | |
|---|---|
| **Status** | Draft v0.9 (Dual-channel `direct` & `play` update system, GeoIP YouTube IFrame embed default outside China + website SD fallback, fullscreen video playback, HD reserved for offline downloads, v1.0.2) |
| **Date** | 2026-12-27 |
| **Platform (Phase 1)** | Android (iOS planned later) |
| **UI Language** | GeoIP-initialized Chinese script (`TW`/`HK`/`MO` → Traditional Chinese 繁體中文; elsewhere → Simplified Chinese 简体中文), with full UI + content switching & cross-script search |
| **Data source** | API docs: `https://api.m4christ.net/docs/` (Swagger UI, spec at `/docs/doc.json` and `/openapi.json`) |
| **Reference experience** | `https://www.m4christ.net` (認識基督) |

---

## 1. Overview

M4Christ (認識基督) is a ministry website whose mission is "透過分享福音，引導更多人認識耶穌基督並在信仰中成長" ("to share the gospel and help more people know Jesus Christ and grow in faith").

Phase 1 of the mobile app focuses on the ministry's **影音 (Media)** experience—sermons, series playlists, testimonies, and event recaps—in a native, phone-first Android app. It also lets members **download sermons as video (SD/HD MP4) or MP3 audio** so they can watch or listen offline while commuting, travelling, or on limited data.

> **Future extensibility:** The website also features **聚會時間 (Meeting Schedule)** and **文章 (Articles)**. Both are **excluded from Phase 1**, but the app's navigation and modular architecture are explicitly designed so they can be added cleanly in a future release.

## 2. Goals and Non-Goals

### Goals
1. Deliver a native Android experience mirroring the media browsing and playback experience of `www.m4christ.net`.
2. Let users download sermons as video (SD/HD MP4) or audio only (MP3), store them on the phone, and play them back offline.
3. Let users configure a **maximum disk space** limit for the app's downloads, blocking over-limit downloads with a clear alert and only auto-cleaning with explicit user consent.
4. Initialize the default language configuration (**Traditional Chinese 繁體中文** in `TW`/`HK`/`MO`, **Simplified Chinese 简体中文** elsewhere) based on GeoIP on first launch, and allow switching in Settings across both UI strings and displayed sermon/playlist content with cross-script search.
5. Structure navigation and feature modules so **聚會時間 (Schedule)** and **文章 (Articles)** can be added in a future phase without major refactoring.
6. Deliver fast, lightweight, reliable performance on **budget Android smartphones (~$200 USD class)** with modest CPU, RAM, and storage—not just flagship phones.

### Non-Goals
**Explicitly out of scope (by design for the user-facing app):**
- **User accounts, login, comments, or donations** — the ministry does not maintain user accounts or registration; excluding these avoids unnecessary backend/data-tracking complexity and protects user privacy.
- **Uploading or editing content** — the user-facing mobile app is strictly read-only for safety; content management belongs in YouTube Studio or a separate admin tool.
- **Live streaming** — excluded to avoid expensive live-streaming infrastructure.

**Deferred beyond Phase 1:**
- **聚會時間 (Schedule)** and **文章 (Articles)** sections (excluded for now; reserved for future extension)
- Supporting additional languages beyond Simplified and Traditional Chinese (e.g., English) in Phase 1
- iOS (planned for Phase 2, so the architecture should allow code sharing)

## 3. Target Users

| Persona | Need |
|---|---|
| Church member | Re-watch or re-listen to the weekly sermon during the week |
| Commuter | Listen to sermons as audio with the screen off, often without network |
| Older member | Large text, simple navigation, clear Traditional/Simplified Chinese UI |
| Seeker or newcomer | Browse sermons, testimonies, and ministry introductions |

## 4. Content Source: API Analysis

Reference: **Swagger UI at https://api.m4christ.net/docs/** (spec: `/docs/doc.json` and `/openapi.json`, OpenAPI 3.0.3). The API is the **"M4Christ YouTube API"** (v1.0.0), a read-only gateway in front of a Kotlin YouTube sync server. It needs no authentication. All endpoints are `GET` and use the base URL `https://api.m4christ.net`.

| Endpoint | Returns | Used for |
|---|---|---|
| `GET /api/channelSections` | `ChannelSection[]` (type, id, playlist → `PlaylistDetail`) | Home or Videos page layout (rows of playlists) |
| `GET /api/playlists` | `{ playlists: Playlist[] }` (playlists with ≥ 1 available video) | Playlist browser |
| `GET /api/playlists/{id}` | `PlaylistDetail` (with `videos[]`) | Playlist detail screen |
| `GET /api/videos` | `Video[]` | All videos, search, and latest videos |

**`Video` fields:**
- **Metadata:** `id` (YouTube video ID), `title` (sanitized title, also the on-disk filename stem), `description`, `publishedAt` (`{value: epoch ms, dateOnly, tzShift}`), `available` (whether both SD and HD MP4 files are processed and ready to serve), `playlistName`, `playlistId`.
- **Thumbnails:** `thumbnail` (`/thumbnail/{playlistId}/{videoId}.jpg`), `thumbnailLow` (`/thumbnail_low/{playlistId}/{videoId}.jpg`) — served from `https://video.m4christ.net`.
- **Streaming URLs:** `videoUrl` (SD `mp4_low` direct file on `video.m4christ.net`), `videoUrlHd` (HD `mp4` direct file on `video.m4christ.net`).
- **Download URLs:** `downloadSdUrl` (`/download/sd/{id}`), `downloadHdUrl` (`/download/hd/{id}`), `downloadMp3Url` (`/download/mp3/{id}`) on `m4christ.net` (each responds with HTTP 307 redirecting to the file on `video.m4christ.net` with `Content-Disposition: attachment`).

### Live data snapshot (sampled 2026-12-25)
| Item | Observed |
|---|---|
| `/api/videos` | **416 videos**, with all 5 media URLs populated. 0 have `available = false`. Sorted newest first by `publishedAt`. |
| `/api/playlists` | **35 playlists** (sermon series such as 聖言與祈禱, plus 見證, 短片, 聚會介紹, and more). |
| `/api/channelSections` | **8 sections**, about 147 KB. `type` is `singleplaylist` or `multipleplaylists`. |
| Media delivery | `video.m4christ.net` serves MP4 and MP3 with `Content-Length` and `Accept-Ranges: bytes`, enabling exact pre-download size checks (`HEAD`) and resumable downloads. Sample sizes: ~19.8 MB (MP3), ~73.5 MB (SD MP4). |
| Thumbnails | Relative paths served from **`https://video.m4christ.net`** (HTTP 200 `image/jpeg`). |
| Language | Raw API titles and descriptions are in **Traditional Chinese**; the app dynamically converts displayed catalog, download, and player text to match the active **Simplified (`zh-CN`)** or **Traditional (`zh-TW`)** UI setting (without altering media URLs), and formats search results to match the Chinese script of the user's search query. |
| OpenAPI spec | OpenAPI 3.0.3 with full descriptions and response schemas linked under `content.application/json.schema`. |

### Remaining gaps & notes
| # | Item | Impact |
|---|---|---|
| G1 | ~~No media file URL~~ **Resolved** | `videoUrl`, `videoUrlHd`, `downloadSdUrl`, `downloadHdUrl`, and `downloadMp3Url` are live in the API. |
| G2 | No endpoint for **聚會時間 (Schedule)** | **Deferred** — excluded from Phase 1; an endpoint can be added when extending the app later. |
| G3 | No endpoint for **文章 (Articles)** | **Deferred** — excluded from Phase 1; an endpoint can be added when extending the app later. |
| G4 | No pagination or search parameters on `/api/videos` (~1 MB payload) | The app downloads the full list, caches it in Room, refreshes with ETag/If-Modified-Since if supported, and searches on the phone. |
| G5 | No `duration` or `sizeBytes` fields in JSON | The app fetches exact file size via an HTTP `HEAD` request (following 307 redirect) before starting a download; duration is read from the media file once loaded. |
| G6 | No API content localisation (`cn`/`tw`) | **Resolved on-device:** Uses Android's built-in ICU `Transliterator` (0 KB APK overhead) to display sermon/playlist titles and descriptions in Simplified or Traditional Chinese matching the active UI language (or matching the typed query's script in Search), plus canonical cross-script search indexing. |

## 5. Functional Requirements

### 5.1 Navigation (extensible design)
- Phase 1 bottom navigation bar (3 tabs): **首頁 (Home) · 影音 (Media) · 下載 (Downloads)**.
- **搜尋 (Search)** and **設定 (Settings)** are accessible from the top app bar.
- Using 3 primary tabs in Phase 1 leaves 2 natural slots in Material 3's 3–5 tab navigation bar for adding **聚會時間 (Schedule)** and **文章 (Articles)** in a future release without redesigning navigation.

### 5.2 Home (首頁)
- **FR-H1:** Show the transparent M4Christ Tree-of-Life Cross logo, mission badge ("福音使命"), and mission statement in the Home hero card—without duplicating the "認識基督" / "认识基督" title already shown in the top app bar—followed by quick-entry cards for Media (影音) and Downloads (下載). The card layout should be modular so **聚會時間** and **文章** cards can be inserted later.
- **FR-H2:** Show a **最新影音 (Latest)** row with the newest videos sorted by `publishedAt`, plus featured channel sections.

### 5.3 Media / Videos (影音)
- **FR-V1:** Show channel sections from `/api/channelSections` as horizontal rows of video cards.
- **FR-V2:** A playlist list (`/api/playlists`) and a playlist detail screen (`/api/playlists/{id}`).
- **FR-V3:** Each video card in browsing lists and carousels shows the downsampled thumbnail (`thumbnailLow`), title, and publish date.
- **FR-V4:** Completely hide videos where `available = false` (do not display disabled cards or unavailable placeholders in the UI).
- **FR-V5:** Search by title, playlist, and description on the phone across Simplified Chinese, Traditional Chinese, and regional character variants (`裏`/`裡`/`里`), matching regardless of which script the user types, and rendering search results and result-count/empty-state messages in the **same Chinese script as the user's search text** (falling back to the active UI language when the query is script-neutral).
- **FR-V6:** Pull to refresh. Cached data is shown when offline.
- **FR-V7:** The video detail / playback screen displays the video stage (`thumbnail` / inline & landscape fullscreen player), sermon title, playlist/series name, **Play** (streaming or local), **YouTube Play**, **Audio-only**, and **Download** (Video SD/HD or MP3) actions, and description—**omitting the standalone publish date** to keep the playback view uncluttered.

### 5.4 Streaming playback
- **FR-P1:** Route online video playback by GeoIP: outside Mainland China (`countryCode != "CN"`), default to embedded **YouTube IFrame Player** (`WebView` with `https://www.m4christ.net` origin, automatic pause on backgrounding, and automatic fallback to website streaming on load error); inside Mainland China (`"CN"` or unresolved GeoIP), default to website streaming via **Media3 / ExoPlayer** in **SD (`videoUrl`)** (HD is reserved for offline downloads). Both inline and landscape fullscreen video playback are supported, and users can manually choose **YouTube 播放** or **在线播放 / 線上播放** at any time.
- **FR-P2:** Allow streaming audio-only (`downloadMp3Url`) with background playback and lock-screen controls.
- **FR-P3:** If the video or audio is already downloaded locally, play from disk automatically instead of using network data.

### 5.5 Downloads
- **FR-D1:** The user picks a format: **Video SD** (`downloadSdUrl`), **Video HD** (`downloadHdUrl`), or **Audio MP3** (`downloadMp3Url`). The download client must follow HTTP 307 redirects.
- **FR-D2:** Downloads run in the background (Android WorkManager or foreground service). They show progress in a notification and can be paused, resumed (using HTTP `Range` requests, supported via `Accept-Ranges: bytes`), and cancelled.
- **FR-D3:** Interrupted downloads resume automatically when network returns. There is an option for **Wi-Fi only** downloads.
- **FR-D4:** Files are stored in **app-private storage**, so no storage permission is needed and files are removed when the app is uninstalled.
- **FR-D5:** The Downloads screen lists items grouped by Video and Audio. It shows size and date, and supports swipe to delete and multi-select delete.
- **FR-D6:** Download an entire playlist (optional, P2).

### 5.6 Offline playback
- **FR-O1:** Play downloaded video and audio with **Media3 / ExoPlayer**, with no network needed.
- **FR-O2:** Audio keeps playing in the background with the screen locked. Lock-screen and notification media controls are available, plus Bluetooth and headset controls.
- **FR-O3:** The app remembers where you stopped in each item and resumes from there.
- **FR-O4:** Playback speed from 0.75× to 2×, and ±15 s skip.
- **FR-O5:** A sleep timer (P2).

### 5.7 Storage limit (configurable)
- **FR-S1:** Settings → **儲存空間上限 (Storage limit)**, chosen from presets (500 MB, 1 GB, 2 GB, 5 GB, 10 GB, 無限制 / Unlimited) or a custom value. Initialized to a default of **2 GB** on first launch.
- **FR-S2:** The settings screen shows a usage bar: *used / limit*, split into Video (影片), Audio (音訊), and Cache (快取).
- **FR-S3:** Before a download starts, the app resolves the exact file size via an HTTP `HEAD` request (`Content-Length` after following the 307 redirect) and checks *current usage + file size ≤ limit*, as well as verifying the phone has enough free space.
- **FR-S4 (Block first, alert user, consent-based auto-clean):**
  - If a requested download would exceed the storage limit, the app **first blocks the download** and **alerts the user** with a clear dialog showing the file size, current usage, and how much space needs to be freed.
  - From the alert dialog, the user is offered clear choices:
    1. **Auto-clean with consent:** preview the **least recently played** downloaded file(s) to be removed so the new file fits, and only delete them and proceed once the user explicitly consents.
    2. **Manage downloads manually:** open the Downloads screen to pick items to delete.
    3. **Adjust storage limit:** open Storage Settings to raise the limit.
  - Optionally, the user may enable a **consent-based auto-clean** toggle in Settings (off by default, requiring explicit consent confirmation when turned on) so future over-limit downloads can automatically remove the least recently played items and show a brief notification of what was cleaned. The app **never** deletes user downloads silently without prior consent.
- **FR-S5:** If the user lowers the storage limit below current usage, the app alerts the user and offers to either manually select items to delete or consent to cleaning the least recently played items. It never deletes items silently.
- **FR-S6:** The thumbnail and API cache counts toward the limit or has its own cap (default 100 MB), with a "清除快取 (Clear cache)" action.
- **FR-S7:** The usage total is based on the actual size of files on disk, recalculated when the app starts.

### 5.8 Future Extensibility: Schedule (聚會時間) & Articles (文章)
While **聚會時間 (Schedule)** and **文章 (Articles)** are out of scope for Phase 1, the app should be designed to add them with minimal rework:
- **Navigation slots:** Keep the Phase 1 bottom navigation to 3 destinations (`首頁`, `影音`, `下載`) so `聚會時間` and `文章` can be added as top-level tabs later.
- **Feature-modular architecture:** Organize the codebase into independent feature modules/packages (`home`, `media`, `downloads`, `settings`) sharing common core networking, database, and UI theme layers, allowing future `schedule` and `articles` modules to plug in cleanly.
- **Composable Home feed:** Build the Home screen from pluggable section/card blocks so Schedule and Articles cards can be added once their data sources (API endpoints or web content) are ready.

### 5.9 Settings (設定) & App Updates
UI language (界面语言 / 介面語言: 简体中文 default or 繁體中文), storage limit (儲存空間上限), consent-based auto-clean preference (自動清理設定, off by default), Wi-Fi-only downloads (僅限 Wi-Fi 下載), default download format and quality (預設下載格式與畫質: SD MP4, HD MP4, or MP3), clear cache (清除快取), and an About section (關於) showing the current app version, a manual **檢查更新 / 检查更新 (Check for Updates)** button, and a link to `www.m4christ.net`.

### 5.10 App Distribution & Update Strategy
To serve both global **Google Play** users and **Mainland China / direct-APK** users while complying strictly with Google Play policies:
- **Two Gradle distribution flavors (`direct` and `play`):**
  - **`play` flavor** (`.aab` uploaded to Google Play Console): uses Google's official **Play In-App Updates API** (`AppUpdateType.FLEXIBLE` for soft updates, `AppUpdateType.IMMEDIATE` for required updates) and contains zero external APK download URLs.
  - **`direct` flavor** (`m4christ-app-<versionName>.apk` with zero GMS dependencies): checks `https://www.m4christ.net/app/version.json` first (reachable in Mainland China) with automatic fallback to GitHub Releases (`version.json` asset and `/releases/latest` API), launching signed HTTPS APK upgrades via the system browser without requiring `REQUEST_INSTALL_PACKAGES`.
- **Two-tier urgency & non-intrusive UX:**
  - **Soft (`OPTIONAL`) updates** (`versionCode < latestVersionCode`): render a non-blocking banner card on Home with localized release notes and a 7-day snooze (`稍后提醒 / 稍後提醒`), never interrupting active video or audio playback.
  - **Hard (`REQUIRED`) updates** (`versionCode < minSupportedVersionCode`): display a mandatory update dialog when not actively playing media, while preserving a **前往離線下載 / 前往离线下载** escape hatch so offline users can always play their already-downloaded sermons.

## 6. Non-Functional Requirements

| Area | Requirement |
|---|---|
| Language | All UI text, navigation labels, dialogs, notifications, and displayed sermon/playlist/download metadata support **Simplified Chinese (简体中文, default)** and **Traditional Chinese (繁體中文)** switching; Search results and search status headers dynamically match the Chinese script of the user's search query. |
| Compatibility & Target Hardware | Android 8.0 (API 26) or later; target the latest SDK required by the Play Store. **Primary hardware baseline: budget smartphones (~$200 USD class, e.g., 3–4 GB RAM, entry-level SoC, modest storage).** |
| Performance & Memory | **Budget-device first:** Cold start under 2 s and first cached content list visible in under 1.5 s on ~$200 USD hardware. Smooth list scrolling without frame drops (use `thumbnailLow` downsampled to view size, lightweight UI with no heavy blurs/overdraw, stable list keys, and indexed/FTS Room queries). Keep RAM usage low (bounded image memory cache, timely ExoPlayer resource release) and keep APK size lean. |
| Offline | Everything the user has already viewed or downloaded works with no network. |
| Accessibility | Supports dynamic font size, TalkBack labels (in the selected UI language), and minimum 48 dp touch targets. |
| Privacy | No login. Only anonymous analytics, if any, matching the website's `/stats`. No personal data collected. |
| Battery and data | Downloads respect the Wi-Fi-only setting and Android's Doze mode. |
| Visual design | Follows the website's brand colours and typography, integrates the transparent M4Christ Tree-of-Life Cross logo in the Home hero and adaptive launcher icon, and supports dark mode without white corner halos. |

## 7. Proposed Technical Approach (Android)

- **Language and UI:** Kotlin + Jetpack Compose with Material 3 (lightweight layouts, stable immutable UI state, Baseline Profiles, and R8 optimization for smooth performance on budget devices)
- **Architecture:** MVVM, Repository pattern, Hilt for dependency injection, organized into independent feature packages/modules (`home`, `media`, `downloads`, `settings`) so future `schedule` and `articles` features can be added cleanly
- **Networking:** Retrofit/Ktor + kotlinx.serialization (streaming JSON parsing to avoid memory spikes on low-RAM phones), with the client generated from `openapi.json`
- **Cache and database:** Room, for API cache, indexed/FTS local search, download records, and playback positions (including `lastPlayedAt` to support least-recently-played cleanup)
- **Images:** Coil configured with exact-size downsampling (`thumbnailLow` in lists), bounded memory cache, and bounded disk cache (100 MB default)
- **Downloads:** WorkManager + Media3 `DownloadManager`
- **Playback:** Media3 ExoPlayer + `MediaSessionService` for background audio (tuned buffer sizes and prompt lifecycle cleanup for low-RAM devices)
- **Settings:** DataStore
- **Future iOS:** Consider Kotlin Multiplatform for the data, network, and storage layers

## 8. Media Delivery & Policy Notes

All video (SD/HD MP4) and audio (MP3) files are self-hosted by the ministry on `https://video.m4christ.net` and exposed directly through the API.
- **Google Play & YouTube compliance:** Because the app streams and downloads the ministry's own hosted files directly from `video.m4christ.net` rather than extracting from YouTube, there is no YouTube ToS or Google Play policy conflict.
- **Redirects & Range requests:** Download URLs on `m4christ.net/download/...` return HTTP 307 redirects to `video.m4christ.net` with `Content-Length` and `Accept-Ranges: bytes`. The HTTP client should follow redirects and support byte-range resumption.
- **Bandwidth & caching:** Confirm that `video.m4christ.net` is sized for mobile download traffic and sends appropriate `Cache-Control` headers for thumbnails.

## 9. Release Plan

| Phase | Scope |
|---|---|
| **1.0 MVP** | Simplified & Traditional Chinese switching (UI + catalog content + query-script-matched cross-script search); Home (with M4Christ logo and non-duplicated title), Media (channel sections, playlists, video detail without publish date, local search), GeoIP YouTube embed outside China + ExoPlayer SD website streaming & fullscreen video playback, downloads (SD/HD MP4 & MP3), offline playback with background audio, configurable storage limit (block + alert + consent-based auto-clean), Settings |
| **1.1** | Playlist batch download, sleep timer, streaming audio-only mode |
| **1.2 (Extension)** | Add **聚會時間 (Schedule)** and **文章 (Articles)** (native screens once API endpoints are available) |
| **2.0** | iOS app (and optional additional UI languages such as English if needed) |

## 10. Success Metrics
- Weekly active users, and the share of members who install the app
- Number of sermons played (streamed or offline) per user per week
- Download success rate of at least 98%. Crash-free sessions of at least 99.5% and ANR rate under 0.3% (including on budget ~$200 USD Android devices).
- Play Store rating of at least 4.5

## 11. Open Questions
1. ~~Confirm the default storage limit (currently proposed as **2 GB**).~~ **Confirmed:** defaults to **2 GB** when the app is initialized.
2. For consent-based auto-clean, should the app ask for consent each time the limit is reached, or also offer an opt-in "remember my consent" toggle in Settings?
3. ~~Is there a brand guide (logo, colours, fonts) for the app?~~ **Resolved for MVP:** Official M4Christ Tree-of-Life Cross logo integrated as transparent Home hero asset & adaptive launcher icon alongside website brand palette (`#4c42db`, `#9486ba`, `#68baa6`, `#f7ebff`, `#fffcfa`).
4. ~~Who publishes the app (Play Console organisation account) and maintains it?~~ **Confirmed:** Published and maintained on Google Play Console under `lijamie@gmail.com`.
5. Can `/api/videos` support ETag or pagination as the catalogue grows (G4), and should `video.m4christ.net` add `Cache-Control` headers for thumbnails?
