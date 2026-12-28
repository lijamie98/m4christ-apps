# M4Christ Android App — Implementation Roadmap

| | |
|---|---|
| **Status** | Draft v0.3 (Phase 1.0 POC implemented in `android/` — unit tests + debug & 3.8 MB R8 release APK verified) |
| **Date** | 2026-12-25 |
| **Source PRD** | [docs/PRD.md](./PRD.md) (Draft v0.6) |
| **Target Release** | Phase 1.0 Android MVP (Simplified & Traditional Chinese UI switching, budget-device optimized) |

---

## 1. Proposed Defaults & Engineering Decisions

Confirm or adjust these before starting Milestone 1:

| Decision | Proposed Default | Notes |
|---|---|---|
| **Repository layout** | `android/` subdirectory | Keeps repo root clean for future `ios/` or Kotlin Multiplatform shared modules (Phase 2.0). |
| **Application ID / Namespace** | `net.m4christ.app` | Published on Google Play Console under `lijamie@gmail.com`. |
| **SDK Targets** | `minSdk = 26` (Android 8.0), `compileSdk` / `targetSdk` = latest Play Store requirement (API 35+) | Matches PRD §6. |
| **Performance & Hardware Baseline** | **Confirmed:** Budget Android smartphones (~$200 USD class, 3–4 GB RAM, entry-level SoC, modest storage) | Design and benchmark for low-end devices first: Baseline Profiles, R8 minification, streaming JSON parsing, indexed Room queries, `thumbnailLow` downsampling, minimal Compose recomposition, no heavy blur/overdraw effects, lean APK. |
| **UI Language** | **Confirmed:** GeoIP-initialized default (`TW`/`HK`/`MO` → 繁體中文, elsewhere → 简体中文) with switching across UI labels and displayed catalog content, plus cross-script search | Implemented via `GeoIpLanguageResolver` (Cloudflare trace + `country.is` fallback), Android string resources, per-app locale switching, and built-in ICU `Transliterator` (0 KB APK overhead). |
| **Storage Limit Defaults** | **Confirmed:** 2 GB download limit on app initialization; 100 MB thumbnail/API cache cap | Configurable in Settings (`FR-S1`, `FR-S6`). |
| **Auto-Clean Consent UX** | Block & alert every time by default; optional opt-in Settings toggle requiring explicit consent confirmation | Never deletes user downloads silently (`FR-S4`, `FR-S5`). |
| **Visual Theme** | Material 3 (Light + Dark) inspired by `www.m4christ.net` | Easy to swap in final brand colors, typography, and app icon once confirmed. |
| **Dependency Injection & Networking** | Hilt + Retrofit/OkHttp (or Ktor) + `kotlinx.serialization` | OkHttp makes HTTP 307 redirect following, `HEAD` `Content-Length` checks, and `Range` headers straightforward. |

---

## 2. Target Architecture (Extensible for Phase 1.2)

Organize `android/` into clean core and feature layers so **聚會時間 (Schedule)** and **文章 (Articles)** can be plugged in later without refactoring navigation or shared infrastructure:

```text
android/
├── app/                      # MainActivity, NavHost (3 tabs now, 2 slots reserved), Hilt app, theme
├── core/
│   ├── model/                # Domain models (Video, Playlist, ChannelSection, DownloadItem, StorageUsage)
│   ├── network/              # M4Christ API client (from openapi.json), thumbnail URL resolver, HEAD size prober
│   ├── database/             # Room DB: cached catalog, download records, playback positions (with lastPlayedAt)
│   ├── datastore/            # User preferences (storage limit, auto-clean consent, Wi-Fi-only, default format)
│   ├── storage/              # Disk usage scanner, quota enforcement, LRU eviction preview & consent engine
│   ├── player/               # Media3 ExoPlayer, MediaSessionService, local-first playback resolver
│   └── ui/                   # Material 3 theme, shared cards, loading/offline states, accessibility helpers
└── feature/
    ├── home/                 # 首頁 — modular feed (header, quick-entry cards, latest, featured sections)
    ├── media/                # 影音 — channel sections, playlists, playlist detail, local search, video detail
    ├── downloads/            # 下載 — Video/Audio tabs, active progress, swipe & multi-select delete
    └── settings/             # 設定 — storage limit & usage bar, auto-clean consent, Wi-Fi-only, cache, About
    # Future Phase 1.2:
    # ├── schedule/           # 聚會時間
    # └── articles/           # 文章
```

*(Note: Core and feature boundaries can start as clean Gradle modules or strongly separated packages inside `app/`—multi-module is preferred if build times stay fast.)*

---

## 3. Phase 1.0 MVP Milestones

### Milestone 0 — Finalize Decisions (Review Gate)
- [x] Review and confirm the proposed defaults in Section 1.
- [x] Inspect live OpenAPI schema (`https://api.m4christ.net/openapi.json`) and sample brand colors from `https://www.m4christ.net` (`#4c42db`, `#9486ba`, `#68baa6`, `#f7ebff`, `#fffcfa`).
- [x] Approve this roadmap to begin implementation.

### Milestone 1 — Project Scaffolding & Navigation Shell
**Goal:** A building, runnable Compose Material 3 app with the extensible navigation skeleton and Traditional/Simplified Chinese string resources.
- [x] Scaffold `android/` Gradle project (Kotlin, Jetpack Compose, Material 3, Version Catalog `libs.versions.toml`, Hilt) with lean dependency footprint and R8/Baseline Profile readiness for budget phones.
- [x] Set up localized string resources (`values` / `values-zh-rCN` as Simplified Chinese default, `values-zh-rTW` for Traditional Chinese) and Android per-app locale switching (`AppCompatDelegate.setApplicationLocales`).
- [x] Set up lightweight Material 3 theme with light/dark color schemes and accessible typography (respecting system font scale for older members; avoid heavy blurs, translucent overlays, and unnecessary overdraw).
- [x] Implement top-level navigation:
  - Bottom navigation bar with 3 Phase 1 tabs: **首頁 (Home)** · **影音 (Media)** · **下載 (Downloads)** (reserving 2 slots for Phase 1.2).
  - Top app bar actions for **搜尋 (Search)** and **設定 (Settings)**.
- [x] Add screens and verify clean build.

**Exit criteria:** App installs and launches cleanly with 3-tab navigation, dark mode support, and zero build warnings/errors.

---

### Milestone 2 — API Client, Room Cache & Offline-First Data Layer
**Goal:** Reliable offline-first catalog fetching, caching, and fast on-device search.
- [x] Implement API DTOs & endpoints from `https://api.m4christ.net/openapi.json`:
  - `GET /api/channelSections`
  - `GET /api/playlists`
  - `GET /api/playlists/{id}`
  - `GET /api/videos`
- [x] Resolve relative thumbnail URLs (`thumbnail`, `thumbnailLow`) against `https://video.m4christ.net` and configure Coil with exact-size downsampling, bounded memory cache (safe for 3–4 GB RAM devices), and bounded disk cache (default 100 MB, `FR-S6`).
- [x] Define Room database entities & DAOs:
  - Cached videos, playlists, and channel sections (preserving sort order; filter out `available = false` completely so unavailable videos are never surfaced in the UI per `FR-V4`).
  - Indexed columns for fast, low-memory local search across title and description.
  - Download records (`videoId`, format `SD/HD/MP3`, local file path, `sizeBytes`, status, progress, `downloadedAt`, `lastPlayedAt`).
  - Playback progress (`videoId`, `positionMs`, `durationMs`, `lastPlayedAt`).
- [x] Implement DataStore preferences initialized with default storage limit of **2 GB** on first app launch, plus auto-clean consent toggle (off by default), Wi-Fi-only downloads, and default download format/quality.
- [x] Implement offline-first repositories with streaming JSON parsing (avoiding large in-memory allocations on budget devices), batched Room transactions, pull-to-refresh, ETag/conditional request support (if served), and fast local title/description search (`FR-V5`, `FR-V6`).
- [x] Write unit tests for JSON deserialization, `available = false` filtering, HTTP 307 size probing, and ETag conditional requests.

**Exit criteria:** Catalog loads from cache on cold start without network; local search returns matches across all cached videos; unit tests pass.

---

### Milestone 3 — Media3 Streaming & Offline Playback Engine
**Goal:** Seamless video and background audio playback with local-first resolution.
- [x] Set up Media3 `ExoPlayer` and `MediaSessionService` for background audio with lock-screen, notification, and Bluetooth/headset controls (`FR-O2`), tuned with conservative memory buffers and prompt surface/decoder release for low-RAM budget devices.
- [x] Implement local-first playback resolver: automatically play from disk when the requested video or audio is downloaded locally (`FR-P3`).
- [x] Support SD (`videoUrl`) / HD (`videoUrlHd`) streaming selection (`FR-P1`).
- [x] Persist and restore playback position per item and update `lastPlayedAt` (`FR-O3`).
- [x] Implement player controls: play/pause, seek bar, `0.75×`–`2×` playback speed, `±15 s` skip, inline video player, and docked mini-player bar (`FR-O4`).

**Exit criteria:** Video streams smoothly in SD/HD, downloaded files play in airplane mode, background audio continues with screen locked, and resume position persists across restarts.

---

### Milestone 4 — Downloads & Consent-Based Storage Limit Engine
**Goal:** Resumable background downloads governed by a strict, transparent, consent-based storage limit.
- [x] Implement HTTP `HEAD` size probe following HTTP `307` redirects on `downloadSdUrl`, `downloadHdUrl`, and `downloadMp3Url` to resolve exact `Content-Length` (`FR-S3`).
- [x] Implement `StorageManager`:
  - Recalculate real disk usage on startup across downloaded videos, downloaded audio, and app cache (`FR-S7`).
  - Verify both `currentUsage + fileSize <= userLimit` and sufficient device free space before starting any download (`FR-S3`).
  - Compute least-recently-played (LRU) eviction candidate list using `lastPlayedAt` (`FR-S4`).
- [x] Implement **Block-First & Consent Flow** (`FR-S4`, `FR-S5`):
  - Block over-limit downloads and present an alert showing file size, current usage, and needed space, offering:
    1. Preview LRU files to delete and proceed only after explicit user consent.
    2. Open Downloads screen to manage manually.
    3. Open Storage Settings to raise the limit.
  - Support optional opt-in Settings toggle (off by default, with explicit consent dialog when enabled) that cleans LRU items with a brief notification.
  - When the user lowers the storage limit below current usage, prompt for manual deletion or consented LRU cleanup (never silent deletion).
- [x] Implement background download execution (`WorkManager` + resumable OkHttp downloader with `Accept-Ranges: bytes`):
  - Store files in app-private storage (no storage permissions needed, `FR-D4`).
  - Show progress notification; support pause, resume, cancel, auto-resume on reconnect, and Wi-Fi-only constraint (`FR-D2`, `FR-D3`).
- [x] Write unit tests covering quota checks, device-space checks, LRU selection order, consent state transitions, and limit-lowering flows.

**Exit criteria:** Downloads handle 307 redirects, pause/resume reliably, respect Wi-Fi-only, and strictly enforce the consent-based storage limit with full unit test coverage.

---

### Milestone 5 — Localized UI Screens (繁體中文 / 简体中文, Phase 1.0 MVP)
**Goal:** Complete, accessible, phone-first UI for all Phase 1 flows supporting Traditional and Simplified Chinese UI switching.
- [x] **首頁 (Home)** (`FR-H1`, `FR-H2`):
  - Modular composable feed: ministry brand header ("認識基督") & mission card, quick-entry cards (影音, 下載 — ready for future 聚會時間 & 文章 cards), **最新影音 (Latest)** horizontal row, and featured channel sections.
- [x] **影音 (Media)** (`FR-V1`–`FR-V7`):
  - Channel section horizontal rows (`thumbnailLow`, title, publish date) using stable Compose keys and lightweight item layouts for smooth scrolling on budget phones.
  - Playlist browser & playlist detail screen.
  - Completely hide items where `available = false` (never render disabled UI or placeholders per `FR-V4`).
  - Pull-to-refresh and clear offline banner when showing cached data.
  - Local search screen (by title & description).
  - Video detail screen (`thumbnail`, full title/description, publish date, Play button, Download button with SD / HD / MP3 format picker and size display).
- [x] **下載 (Downloads)** (`FR-D5`):
  - Grouped by **影片 (Video)** and **音訊 (Audio)**, showing file size, download date, and active download progress/pause/cancel controls.
  - Swipe-to-delete and multi-select delete with confirmation.
- [x] **設定 (Settings)** (`FR-S1`, `FR-S2`, `FR-S6`, §5.9):
  - UI Language selector (**界面语言 / 介面語言**: 简体中文 default, 繁體中文 — updates UI strings immediately; API content stays as-is).
  - Storage usage bar (*used / limit*) split into **影片**, **音訊**, and **快取**.
  - Storage limit selector (500 MB, 1 GB, 2 GB, 5 GB, 10 GB, 無限制, custom).
  - Consent-based auto-clean toggle (off by default, consent confirmation dialog).
  - Wi-Fi-only downloads toggle, default download format/quality, **清除快取 (Clear cache)** action, and **關於 (About)** section with version and `www.m4christ.net` link.

**Exit criteria:** All PRD §5 functional requirements for Phase 1.0 are implemented with full Traditional (`zh-TW`) and Simplified (`zh-CN`) UI string resources and no hardcoded UI text.

---

### Milestone 6 — Verification, Budget-Device Performance & Accessibility
**Goal:** Validate real-world reliability, fast performance on ~$200 USD budget smartphones, and usability for all target personas.
- [ ] **Budget-device performance pass (§6):**
  - Benchmark on a low-end hardware profile (emulator constrained to 3–4 GB RAM / low CPU cores and/or a ~$200 USD class physical Android phone) using release/R8 builds.
  - Generate and verify **Baseline Profiles** to optimize cold start and Compose scrolling.
  - Verify cold start < 2 s, cached content list visible in < 1.5 s, smooth scrolling with minimal jank across 416+ videos, low peak RAM usage (no OOM during video playback/scrolling), and lean APK size.
- [ ] Accessibility & localization pass: test switching between 繁體中文 and 简体中文 across all screens/dialogs/notifications (verifying API content remains untouched), test with 130%–200% system font scale (older member persona), verify TalkBack content descriptions in both UI languages, and confirm ≥ 48 dp touch targets.
- [ ] End-to-end emulator/device testing:
  - Cold start online & offline (airplane mode).
  - Stream SD & HD video; switch to local playback once downloaded.
  - Download SD MP4, HD MP4, and MP3 across 307 redirects; test pause, resume, network drop/recovery, and Wi-Fi-only mode.
  - Background audio playback with screen locked and notification/headset controls.
  - Trigger storage limit block dialog, test LRU consent preview, manual delete, raising limit, and lowering limit below usage.
- [ ] Review Compose Previews and screenshots across light/dark modes and font sizes.

**Exit criteria:** All E2E journeys pass on emulator/device with no crashes or UI clipping.

---

### Milestone 7 — Play Store Release Prep (v1.0)
- [ ] Finalize app icon, adaptive icon layers, and splash screen.
- [x] Configure R8/ProGuard shrinking & serialization/Media3 keep rules.
- [x] Configure release & debug ECDSA P-256 (`secp256r1`, `SHA256withECDSA`, APK Signature Scheme v2/v3) signing (keystore kept outside git in `~/Keys/m4christ-upload-ecdsa.p12`).
- [x] Configure Google Play Developer API (`androidpublisher.googleapis.com` in GCP project `m4christ-app`), invite `play-publisher@m4christ-app.iam.gserviceaccount.com` to Google Play Console (`lijamie@gmail.com`), and configure Gradle Play Publisher (`com.github.triplet.play` v4.1.2, defaulting to `internal` track and `~/Keys/m4christ-play-service-account.json`).
- [x] Implement `direct` (website / GitHub Releases / Mainland China, zero GMS footprint) and `play` (Google Play In-App Updates API) distribution product flavors, automated `generateDirectReleaseVersionManifest` (`version.json` + SHA-256) Gradle task, Home update banner with 7-day snooze, required-update offline downloads escape hatch, and Settings → About manual "检查更新 / 檢查更新" (`v1.0.2`).
- [ ] Prepare Play Store assets (`zh-TW`, `zh-CN`, `en-US` text listings added under `android/app/src/main/play/`; screenshots & Privacy Policy URL remaining).
- [ ] Build signed AAB (`./gradlew bundlePlayRelease`) and publish initial release to Google Play Internal Testing track (`./gradlew publishPlayReleaseBundle` after first manual Play App Signing upload).

---

## 4. Post-MVP Roadmap (from PRD §9)

| Phase | Planned Scope |
|---|---|
| **1.1** | Playlist batch download (`FR-D6`), sleep timer (`FR-O5`), streaming audio-only mode (`FR-P2`) |
| **1.2 (Extension)** | Plug in `feature/schedule` (**聚會時間**) and `feature/articles` (**文章**) as tabs 4 & 5 and Home feed cards once backend endpoints are ready |
| **2.0** | iOS app (potentially sharing data/network/storage logic via Kotlin Multiplatform) and optional additional UI languages |
