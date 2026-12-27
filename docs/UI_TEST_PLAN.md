# M4Christ Android App — UI Test Plan

| | |
|---|---|
| **Status** | Draft v1.1 (updated with device bug-bash regression coverage) |
| **Date** | 2026-12-26 |
| **Source Docs** | [docs/PRD.md](./PRD.md) (v0.7) · [docs/ROADMAP.md](./ROADMAP.md) (v0.3, Milestone 6) |
| **Application ID** | `net.m4christ.app` (Jetpack Compose + Material 3, `minSdk = 26`, `targetSdk = 36`) |
| **Hardware & UX Baseline** | Budget Android phones (~$200 USD class, 3–4 GB RAM), Simplified (`zh-CN`) & Traditional (`zh-TW`) Chinese UI switching, 100%–200% font scaling |

---

## 1. Objectives & Testing Philosophy

This test plan defines how we verify the Phase 1.0 Android UI before the Milestone 6 exit gate and Google Play Internal Testing (Milestone 7).

### Guiding Principles
1. **Test stateless UI seams first:** Each screen exposes a stateless `*ScreenContent(state, callbacks...)` composable decoupled from Hilt, `ExoPlayer`, `WorkManager`, and live network I/O. This keeps automated Compose UI tests fast, deterministic, and non-flaky.
2. **Enforce consent & safety invariants:** Every destructive or storage-bound UI flow (`FR-S4`, `FR-S5`, `FR-D5`) must be tested to guarantee the app **never** silently deletes user downloads without explicit consent.
3. **Verify dual-script localization & query-script search consistency:** Switching between Simplified Chinese (`zh-CN`, default) and Traditional Chinese (`zh-TW`) must synchronously update both UI chrome (tabs, buttons, dialogs) and displayed catalog content (`ChineseScriptConverter` / `.localized(language)`). In local Search, queries match across both scripts and regional variants (`裏`/`裡`/`里`), while **search results and search count/empty headers render in the exact Chinese script of the user's search text** (`PRD §2`, `FR-V5`, `§5.9`).
4. **Design for older members & budget phones:** Layouts and alert dialogs must remain readable, unclipped, and scrollable at `130%–200%` system font scale (`PRD §3`, `§6`), with ≥ 48 dp touch targets and localized TalkBack labels.
5. **Keep OS/media boundaries in focused device smoke tests:** Lock-screen `MediaSessionService` controls, HTTP `307` byte-range `WorkManager` downloads, airplane-mode network transitions, and R8 budget-device frame timing belong in a concise emulator/device smoke checklist rather than brittle UI instrumentation mocks.

---

## 2. Three-Tier UI Testing Strategy

| Tier | Scope | Tooling & Location | Execution Trigger |
|---|---|---|---|
| **Tier 1: Automated Compose Screen & Dialog Tests** | Stateless screens, navigation bar/top bar behavior, mini-player states, search states, download format picker, multi-select deletion, storage quota & consent dialogs | `androidx.compose.ui:ui-test-junit4` (`createComposeRule`) under `android/app/src/androidTest/` | Every PR / pre-release check (`connectedDebugAndroidTest`) |
| **Tier 2: Localization, Accessibility & Theme Matrix** | `zh-CN` ↔ `zh-TW` UI & catalog script switching, cross-script search behavior, `1.3x` / `2.0x` font-scale non-clipping & dialog scrollability, TalkBack `contentDescription` & ≥ 48 dp touch targets, Light/Dark Material 3 themes | Automated Compose tests (`LocalDensity` / `Configuration` locale overrides) + `@Preview` visual inspection | Every UI/string change & Milestone 6 accessibility pass |
| **Tier 3: Emulator & Budget-Device E2E Smoke Suite** | Real Media3 streaming & offline fallback, lock-screen/headset background audio, `WorkManager` pause/resume across HTTP 307 redirects, Wi-Fi-only gating, cold start `< 2 s` & 416-item scroll smoothness on 3–4 GB RAM profile | Release R8 APK on constrained AVD (3 GB RAM) and/or ~$200 USD physical Android phone | Milestone 6 exit gate & before Play Store AAB upload |

---

## 3. Tier 1 — Automated Compose UI Test Matrix

All Tier 1 cases feed deterministic fake state models (`HomeUiState`, `MediaUiState`, `DownloadsUiState`, `SettingsUiState`, `VideoDetailUiState`, `PlayerUiState`, `DownloadAlertState`) into composables and assert both **rendered semantics** and **user-action callbacks**.

### 3.1 Navigation Shell & Mini-Player (`M4ChristAppShell`, `MiniPlayerBar`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-NAV-01` | §5.1, §5.8 | `M4ChristAppShell` | App shell at top-level destination | Bottom `NavigationBar` renders exactly 3 tabs (`首页`, `影音`, `下载`), leaving 2 slots reserved for Phase 1.2; top app bar exposes `搜索` and `设置` icon actions with TalkBack descriptions. |
| `UI-NAV-02` | `FR-O4`, `FR-P1`–`FR-P3` | `MiniPlayerBar` | `PlayerUiState` with `currentVideoId = null` vs. active media (`isLocalFile`, `isAudioOnly`, `StreamQuality.HD`, `StreamQuality.SD`) | Renders nothing when idle (`currentVideoId == null`). When active, shows sermon title, source badge (`本地文件` / `仅听音频` / `高清 HD` / `标清 SD`), play/pause toggle, `+15s` skip, and close button; tapping bar invokes `onOpenCurrentVideo(videoId)`. |

### 3.2 Home Feed (`HomeScreenContent`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-HOME-01` | `FR-H1`, `FR-H2` | `HomeScreenContent` | Populated `latestVideos`, `featuredSections`, and `downloadedVideoIds` | Renders ministry hero (transparent M4Christ logo with `认识基督` `contentDescription` + `福音使命` overline + mission text), `影音` & `离线下载` quick-entry cards (firing `onNavigateToMedia` / `onNavigateToDownloads`), `最新影音` carousel (with publish date on cards per `FR-V3`), and `已下载` pill only on downloaded video IDs. |
| `UI-HOME-02` | `FR-V6` | `HomeScreenContent` | `isOfflineOrError = true` with cached videos | Displays `OfflineCachedBanner` (`当前处于离线或网络异常状态，正在显示已缓存内容。`) while keeping cached sermon cards visible and clickable. |
| `UI-HOME-03` | `FR-H1` (Bug Regression) | `HomeScreenContent` + `M4ChristAppShell` | Home tab rendered inside app shell | `"认识基督"` / `"認識基督"` visible text heading renders **only once** (in the top app bar); `BrandHeroCard` does **not** render a second duplicate `"认识基督"` text heading alongside the logo. |

### 3.3 Media Catalog, Playlists & Local Search (`MediaScreenContent`, `PlaylistDetailScreenContent`, `SearchScreenContent`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-MEDIA-01` | `FR-V1`–`FR-V3` | `MediaScreenContent` | Sections tab vs. Playlists tab; populated vs. empty state | Switching between `精选专区` and `系列播放列表` invokes `onSelectTab`; playlist cards render video counts (`N 个影音`); empty non-refreshing catalog shows `暂无影音内容` and `重试` button. |
| `UI-MEDIA-02` | `FR-V4` | `CatalogRepository` + `MediaScreenContent` | Catalog containing only `available = true` items (filtered at data boundary) | Only available items render; no disabled cards or "unavailable" placeholders exist anywhere in carousels or playlist lists. |
| `UI-MEDIA-03` | `FR-V2` | `PlaylistDetailScreenContent` | `PlaylistDetailUiState` with summary + sermon list | Displays playlist title, total sermon count, description, and clickable `VerticalVideoRowCard` rows with `已下载` badges where applicable. |
| `UI-SEARCH-01` | `FR-V5` | `SearchScreenContent` | 1) Blank query, 2) Query with 0 matches, 3) Query with matches | 1) Shows `输入简繁关键字搜索已缓存的全部讲道与见证`. 2) Shows `未找到…相关的影音`. 3) Shows `找到 N 个结果`, matching cards, and clear (`关闭`) button that resets query to `""`. |
| `UI-SEARCH-02` | `FR-V5` (Bug Regression) | `SearchScreenContent` + `CatalogRepository` | Simplified query under Traditional UI & Traditional query under Simplified UI (plus neutral query) | Typing Traditional query (`屬靈的聽力` / `不存在的關鍵字`) while UI is Simplified renders result titles and status headers (`找到 1 個結果` / `未找到與…相關的影音`) in **Traditional Chinese**; typing Simplified query (`属灵的听力`) while UI is Traditional renders results and headers (`找到 1 个结果`) in **Simplified Chinese**; script-neutral queries (`李家欣`) fall back to the active UI language. |

### 3.4 Video Detail, Inline Player Controls & Format Picker (`VideoDetailScreenContent`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-DETAIL-01` | `FR-V7`, `FR-P3` | `VideoDetailScreenContent` | Sermon with `downloads = emptyList()` vs. completed local download | Primary button reads `在线播放` when remote-only and switches to `本地播放（已下载）` when a completed local copy exists; `仅听音频` invokes `onPlayVideo(true)`. |
| `UI-DETAIL-02` | `FR-D1`, `FR-S3` | `VideoDetailScreenContent` | Tap `下载离线文件` with `probedSizes` populated and `AUDIO_MP3` already `COMPLETED` | Opens `选择下载格式` bottom sheet; displays SD MP4, HD MP4, and MP3 cards with formatted sizes (`74.0 MB`, `20.0 MB`); completed MP3 card displays `已下载该格式` and is non-clickable, while SD/HD invoke `onStartDownload(format)`. |
| `UI-DETAIL-03` | `FR-O4`, `FR-P1` | `VideoDetailScreenContent` | Active `PlayerUiState` matching `video.id` (streaming vs. local file) | Renders inline seek slider, `快退 15 秒` / `播放` or `暂停` / `快进 15 秒`, speed chip (`1x`), and `标清 SD` / `高清 HD` chips when streaming video (quality chips hidden for local files or audio-only playback). |
| `UI-DETAIL-04` | `FR-V7` (Bug Regression) | `VideoDetailScreenContent` | Sermon with valid `publishedAtEpochMs` (`video.formattedDate = "2025-12-25"`) | Displays sermon title and playlist/series name, and **omits** the standalone publish date (`2025-12-25` does not exist anywhere on the video playback/detail screen). |

### 3.5 Downloads Management (`DownloadsScreenContent`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-DL-01` | `FR-D5` | `DownloadsScreenContent` | Video (`SD`/`HD`) and Audio (`MP3`) records; empty tabs | Tabs display accurate counts (`视频 (N)`, `音频 (M)`); empty tabs show `暂无已下载的视频` / `暂无已下载的音频` with guidance hint. |
| `UI-DL-02` | `FR-D2`, `FR-D5` | `DownloadsScreenContent` | Items in `DOWNLOADING`, `PAUSED`, `FAILED`, and `COMPLETED` states | `DOWNLOADING` shows percentage + progress bar + `暂停` button; `PAUSED`/`FAILED` shows status label + `继续` button; `COMPLETED` shows `播放` button and plays locally on tap. |
| `UI-DL-03` | `FR-D5` | `DownloadsScreenContent` | Single delete icon tap & multi-select (`多选管理` → select 2 items → `删除所选 (2)`) | Neither path deletes immediately: both open `确认删除离线文件？` confirmation dialog; `取消` aborts without callback, `删除` fires `onDeleteSingle` / `onDeleteSelected`. |

### 3.6 Storage Quota Block & Consent Dialogs (`DownloadQuotaAlertDialog`, `LowerStorageLimitDialog`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-QUOTA-01` | `FR-S3`, `FR-S4` | `DownloadQuotaAlertDialog` | `OverLimitBlocked` where `canFitAfterEviction = true` with LRU candidates | Displays requested size, `used / limit`, space needed, LRU candidate list (`• [SD] Title`), and all 3 required actions: `同意清理并开始下载`, `手动管理下载`, `调整存储空间上限`, plus `取消`. |
| `UI-QUOTA-02` | `FR-S4` | `DownloadQuotaAlertDialog` | `OverLimitBlocked` where `canFitAfterEviction = false` (e.g., 800 MB file vs. 500 MB limit) | Hides `同意清理并开始下载` button, displays `即使清理已有下载仍超出当前存储上限…`, and keeps `手动管理下载` & `调整存储空间上限` available. |
| `UI-QUOTA-03` | `FR-S3` | `DownloadQuotaAlertDialog` | `DeviceFull(requiredBytes, availableBytes)` | Displays `手机可用空间不足` with formatted required size and `手动管理下载` / `关闭` actions. |
| `UI-QUOTA-04` | `FR-S5` | `LowerStorageLimitDialog` | `LimitChangeDecision.ExceedsNewLimit` | Explains new limit < current usage and that downloads are never deleted without consent; previews LRU files and wires `同意清理最久未播放文件并应用新上限` vs. `应用新上限并前往手动清理`. |

### 3.7 Settings & Auto-Clean Consent Gate (`SettingsScreenContent`)

| ID | PRD Ref | Target Composable | Scenario / Input State | Expected UI & Callback Assertions |
|---|---|---|---|---|
| `UI-SET-01` | `FR-S1`, `FR-S2`, `FR-S6`, `FR-P1`, §5.9 | `SettingsScreenContent` | Default `UserPreferences()` (`2 GB` limit, `StreamQuality.SD` playback quality) with video/audio/cache usage populated | Displays language chips (`简体中文（默认）`, `繁體中文`), `已使用 X / 上限 2.00 GB` breakdown (`视频`, `音频`, `缓存`), limit presets (`500 MB`–`10 GB`, `无限制`, `自定义…`), `播放偏好` (`默认在线播放画质`), Wi-Fi-only switch, default download format chips, `清除图片与接口缓存`, and app version + `www.m4christ.net`. |
| `UI-SET-02` | `FR-S4` | `SettingsScreenContent` | Toggling `授权超出上限时自动清理` switch from `OFF` → `ON` | Does **not** call `onSetAutoCleanConsented(true)` immediately; opens `确认授权自动清理？` dialog first. Clicking `取消` leaves consent `false`; clicking `我同意并开启` invokes `onSetAutoCleanConsented(true)`. |
| `UI-SET-03` | `FR-P1`, §5.9 (Bug Regression) | `SettingsScreenContent` | Default `UserPreferences()` (`defaultPlaybackQuality = StreamQuality.SD`), then tap `高清 HD` | `标清 SD（默认）` chip is selected by default; tapping `高清 HD` invokes `onSetDefaultPlaybackQuality(StreamQuality.HD)`. |

---

## 4. Tier 2 — Localization, Accessibility & Theme Matrix

| ID | Area | Check Description | Pass Criteria |
|---|---|---|---|
| `L10N-01` | `zh-CN` ↔ `zh-TW` UI & Content Switching | Render key screens (`HomeScreenContent`, `DownloadsScreenContent`, `SettingsScreenContent`, `DownloadQuotaAlertDialog`) under `Locale.SIMPLIFIED_CHINESE` and `Locale.TRADITIONAL_CHINESE` with `.localized(language)` catalog items (e.g., `聖言與祈禱：認識耶穌基督`). | Both UI chrome (`下载` ↔ `下載`, `设置` ↔ `設定`, `已下载` ↔ `已下載`) and localized sermon/playlist titles (`圣言与祈祷：认识耶稣基督` ↔ `聖言與祈禱：認識耶穌基督`) switch synchronously without layout glitches. |
| `L10N-02` | String Resource Parity | Compare `res/values/strings.xml`, `res/values-zh-rCN/strings.xml`, and `res/values-zh-rTW/strings.xml`. | 100% key parity across all 3 files; identical format specifiers (`%1$s`, `%1$d`, `%%`); zero untranslated English UI strings. |
| `A11Y-01` | Older-Member Font Scaling (`1.3x` & `2.0x`) | Render `DownloadQuotaAlertDialog`, `LowerStorageLimitDialog`, `VideoDetailScreenContent`, and `SettingsScreenContent` with `Density(density, fontScale = 2.0f)`. | No overlapping text; vertical scroll containers allow reaching every primary/secondary CTA button (`同意清理并开始下载`, `调整存储空间上限`, `我同意并开启`) at 200% font size. |
| `A11Y-02` | TalkBack & Touch Targets | Assert semantics and bounds on interactive icon buttons (`搜索`, `设置`, `返回`, `播放`/`暂停`, `快退 15 秒`, `快进 15 秒`, `停止播放`, `删除`). | Every icon-only control has a non-empty localized `contentDescription` and rendered touch bounds ≥ `48.dp × 48.dp`. |
| `THEME-01` | Light, Dark & Transparent Logo | Render screens (`HomeScreenContent` hero logo, `VideoCards`, dialogs) under `M4ChristTheme(darkTheme = false)` and `M4ChristTheme(darkTheme = true)`. | Legible text contrast on `surface`, `secondaryContainer`, `tertiaryContainer` (`已下载` pill / `福音使命` badge), and error states; transparent `m4christ_logo` blends cleanly on dark `secondaryContainer` with no white square halo; no heavy blur/overdraw layers. |

---

## 5. Tier 3 — Emulator & Budget-Device E2E Smoke Checklist (Milestone 6 Gate)

Run these 7 end-to-end journeys on an **R8-minified release build** (`assembleRelease`) installed on a constrained budget hardware profile (**3–4 GB RAM, 4 CPU cores** AVD or ~$200 USD physical Android phone) before cutting the v1.0 Play Store AAB:

| ID | Journey | Steps | Expected Result |
|---|---|---|---|
| `E2E-01` | Cold Start & Offline Cache | 1. Launch app online; wait for catalog sync.<br>2. Force-stop app, enable **Airplane Mode**, relaunch cold. | Cold start `< 2.0 s`; cached Home & Media carousels visible `< 1.5 s` (`PRD §6`); offline banner displayed; local search (`搜索`) returns instant results across all 416 cached sermons. |
| `E2E-02` | SD-Default Streaming, Settings Quality & Local-First Switch | 1. On Wi-Fi with fresh install, open a sermon and tap `在线播放` (verify starts in **SD**, not HD).<br>2. Change Settings → `默认在线播放画质` to `高清 HD`, play another sermon, and test live SD ↔ HD & `1x` → `1.5x` toggles.<br>3. Download SD MP4 to completion, reopen sermon, tap play. | Online playback defaults to **SD** even on Wi-Fi (`FR-P1`), respects the Settings default quality override, and preserves timestamp on live quality switch; once downloaded, primary button reads `本地播放（已下载）` and plays from disk with zero network traffic (`FR-P3`); no publish date appears on the playback screen (`FR-V7`). |
| `E2E-03` | HTTP 307 Download, Pause/Resume & Wi-Fi-Only | 1. Tap `下载离线文件` → verify probed SD/HD/MP3 file sizes.<br>2. Start SD MP4 download, tap `暂停` at ~30%, then `继续`.<br>3. Enable `仅限 Wi-Fi 下载`, disable Wi-Fi on cellular. | Probed sizes match `Content-Length` after `307` redirect; resume continues from ~30% via `Range` header without restarting at 0%; cellular download queues (`等待下载`) until Wi-Fi reconnects (`FR-D1`–`FR-D3`). |
| `E2E-04` | Background Audio & Lock-Screen Controls | 1. Start MP3 or `仅听音频` playback.<br>2. Press Home (verify `MiniPlayerBar`), then lock phone screen.<br>3. Use lock-screen / notification pause, play, and seek controls. | Audio continues uninterrupted with screen off (`FR-O2`); notification metadata & artwork match sermon; play/pause state stays synchronized when unlocking the app. |
| `E2E-05` | Playback Position Persistence & LRU Timestamp | 1. Play a sermon to `05:30`, pause or kill app.<br>2. Relaunch app and play the same sermon. | Playback resumes automatically at `~05:30` (`FR-O3`), and `lastPlayedAt` updates so recently listened sermons are protected from LRU eviction. |
| `E2E-06` | Storage Limit Block & Consented Auto-Clean | 1. Set storage limit to `500 MB` (or custom MB just above 1 file).<br>2. Request another download that exceeds the limit.<br>3. Verify block dialog, then test consented cleanup and opt-in Settings toggle. | Over-limit download is blocked first (`FR-S4`); consenting deletes only the previewed LRU item(s) and starts the new download; lowering limit below current usage triggers `LowerStorageLimitDialog` (`FR-S5`). |
| `E2E-07` | Budget-Device Memory & Scroll Jank Pass | 1. Rapidly scroll Home, Media sections, All Playlists, and Search results (416 videos) while audio plays in background.<br>2. Switch language `简体中文` ↔ `繁體中文` and test cross-script search. | Smooth scrolling without visible frame freezes or OOM crashes on 3–4 GB RAM device; APK size remains lean (~4 MB R8 release); both UI chrome and sermon/playlist titles switch script immediately, and cross-script search matches both scripts. |

---

## 6. Test Organization & Commands

### Planned `androidTest` Layout
```text
android/app/src/androidTest/kotlin/net/m4christ/app/
├── ui/
│   ├── TestFixtures.kt                  # Reusable VideoItem, DownloadRecord, QuotaDecision builders
│   ├── StorageConsentDialogsTest.kt     # UI-QUOTA-01..04 + A11Y-01 (200% font scale scrollability)
│   ├── HomeAndNavigationUiTest.kt       # UI-NAV-02, UI-HOME-01..02
│   ├── MediaSearchAndDetailUiTest.kt    # UI-MEDIA-01, UI-MEDIA-03, UI-SEARCH-01, UI-DETAIL-01..03
│   ├── DownloadsScreenUiTest.kt         # UI-DL-01..03 (tabs, active states, delete confirmation gate)
│   └── SettingsAndLocalizationUiTest.kt # UI-SET-01..02, L10N-01 (zh-CN vs zh-TW + API preservation)
```

### Gradle Verification Commands
```bash
cd android

# 1. Run JVM unit tests (API client, 307 HEAD size probe, quota & LRU calculator)
./gradlew testDebugUnitTest

# 2. Compile app + Compose UI instrumentation APK (verifies zero compile/resource regressions)
./gradlew assembleDebug assembleDebugAndroidTest

# 3. Execute automated Tier 1 & Tier 2 Compose UI tests on a connected emulator or device
./gradlew connectedDebugAndroidTest
```

---

## 7. Milestone 6 Sign-Off Criteria

- [ ] All JVM unit tests (`testDebugUnitTest`) and Tier 1–2 Compose UI tests (`connectedDebugAndroidTest`) pass with 0 failures.
- [ ] `strings.xml` parity check (`L10N-02`) passes across `values`, `values-zh-rCN`, and `values-zh-rTW`.
- [ ] `200%` system font scale and Dark/Light themes verified with no clipped text or unreachable dialog buttons (`A11Y-01`, `THEME-01`).
- [ ] All 7 Tier 3 E2E device journeys (`E2E-01`–`E2E-07`) pass on a 3–4 GB RAM budget Android hardware profile using an R8-minified release build.
