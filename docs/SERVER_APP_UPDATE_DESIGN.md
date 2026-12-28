# RFC / Design Doc: Server-Side App Distribution & In-App Update Support (`m4christ-v2`)

- **Status:** Proposed
- **Date:** 2026-12-27
- **Target Repo:** `lijamie98/m4christ-v2` (`kube/nginx-video/`, `web/`, `api/`, `kube/justfile`)
- **Client Repo:** `lijamie98/m4christ-apps` (Android `v1.0.2+` implemented; iOS planned for Phase 2.0)
- **Related RFCs:** `docs/rfcs/0001-offload-transcoding-ephemeral-worker.md`, `docs/rfcs/0002-s3-cloudfront-media-storage.md`

---

## 1. Context & Motivation

Starting in Android **`v1.0.2` (`versionCode = 3`)**, the M4Christ mobile app (`net.m4christ.app`) ships two isolated distribution flavors:

1. **`play` flavor (`.aab` on Google Play Store):** Uses Google Play's official In-App Updates API (`AppUpdateManager` `FLEXIBLE` / `IMMEDIATE`), while optionally reading release notes and `minSupportedVersionCode` from `https://www.m4christ.net/app/version.json`.
2. **`direct` flavor (`m4christ-app-<version>.apk` with zero GMS dependencies):** Serves Mainland China users (where Google Play is unavailable) and church members installing directly via website / QR code / LINE / WeChat. It checks **`https://www.m4christ.net/app/version.json`** as its primary manifest endpoint and downloads signed APKs from **`https://www.m4christ.net/app/m4christ-app-<version>.apk`**.

### Why Server-Side Support in `m4christ-v2` Is Required
1. **Mainland China Reachability:** `www.m4christ.net` and `video.m4christ.net` are reachable by Mainland China users without Google Play Services, whereas `github.com` / `objects.githubusercontent.com` are throttled or blocked behind the GFW.
2. **Private Client Repo (`lijamie98/m4christ-apps`):** Because `lijamie98/m4christ-apps` is a **private** GitHub repository, unauthenticated end-user devices cannot read its GitHub Release assets directly (`HTTP 404` without a GitHub token). `m4christ-v2` must therefore act as the authoritative public origin for `version.json` and signed `.apk` binaries.
3. **Stable QR Code / Permalink & LINE/WeChat UX:** Church bulletins, slides, and ministry chat groups need a permanent URL (`https://www.m4christ.net/app` and `https://www.m4christ.net/download/app`) that always points to the latest release without re-generating QR codes, and guides users out of restricted LINE/WeChat in-app WebViews when downloading `.apk` files.
4. **Zero-Rebuild App Releases:** Publishing a new mobile version (`v1.0.3`, `v1.1.0`, etc.) must **not** require rebuilding Docker images or restarting `m4christ-web` / `api` pods.

---

## 2. End-to-End Architecture

Follow the exact same separation of concerns already used for sermon downloads (`web/src/app/download/download-utils.ts` -> `307` redirect to `video.m4christ.net`):
- **`nginx-video` (`video.m4christ.net`, or S3 + CloudFront under RFC 0002)** stores and serves the static files (`version.json` and `m4christ-app-<version>.apk`) with byte-range (`Accept-Ranges: bytes`), `Content-Length`, and `ETag` support—keeping binary egress completely off the `512Mi` Next.js pod.
- **`m4christ-web` (`www.m4christ.net` / `m4christ.net`)** exposes the canonical `/app/*` endpoints expected by the mobile client, plus a human-friendly `/app` download landing page and `/download/app` permalink redirect.
- **`api` (`api.m4christ.net`)** optionally exposes `GET /api/app/version` in OpenAPI/Swagger for API parity and future iOS support.

```mermaid
flowchart LR
  subgraph ReleasePipeline["Automated GitHub Actions Pull Pipeline"]
    GH["Private GitHub Release (lijamie98/m4christ-apps vX.Y.Z)"] -->|"1. release:published -> repository_dispatch"| V2Action["m4christ-v2 GitHub Action (sync-android-release.yml)"]
    V2Action -->|"2. POST /api/internal/app-release/sync (Bearer secret)"| GoAPI
    GoAPI -->|"3. Outbound stream APK + version.json & verify SHA-256"| HostDir["/mnt/data/m4christ-video/app/ (or s3://m4christ-media/app/)"]
  end

  subgraph Cluster["m4christ-v2 Production (AWS ap-east-1)"]
    HostDir --> NginxVideo["nginx-video (video.m4christ.net/app/*)"]
    Web["m4christ-web Next.js (www.m4christ.net)"] -->|"GET /app/version.json (60s revalidate proxy)"| NginxVideo
    Web -->|"GET/HEAD /app/m4christ-app-X.Y.Z.apk (HTTP 307)"| NginxVideo
    Web -->|"GET /download/app (HTTP 302 latest)"| NginxVideo
    GoAPI["api Go Gateway (api.m4christ.net)"] -->|"60s TTL cache"| NginxVideo
  end

  AndroidDirect["Android Direct APK Client"] -->|"1. GET /app/version.json"| Web
  AndroidDirect -->|"2. HEAD & Browser GET /app/m4christ-app-X.Y.Z.apk"| Web
  AndroidDirect -->|"3. Follows 307 binary download"| NginxVideo
  AndroidPlay["Android Google Play Client"] -->|"GET /app/version.json (notes & minSupportedVersionCode)"| Web
  MemberBrowser["Church Member (QR / LINE / WeChat)"] -->|"https://www.m4christ.net/app"| Web
```

---

## 3. Version Manifest Contract (`version.json`)

The Android Gradle task `./gradlew generateDirectReleaseVersionManifest` in `m4christ-apps` already produces this exact JSON schema (extensible with an `"ios"` block in Phase 2.0):

```json
{
  "schemaVersion": 1,
  "android": {
    "latestVersionCode": 3,
    "latestVersionName": "1.0.2",
    "minSupportedVersionCode": 2,
    "apkUrl": "https://www.m4christ.net/app/m4christ-app-1.0.2.apk",
    "fallbackApkUrl": "https://video.m4christ.net/app/m4christ-app-1.0.2.apk",
    "releasePageUrl": "https://www.m4christ.net/app",
    "sha256": "dc2a3f5e6cb08ce1117285fc10c265a14f883c0bcb35f915acf8d0176ef2f979",
    "releaseNotes": {
      "zh-CN": "认识基督 (M4Christ) v1.0.2：\n• 新增应用版本更新提醒与“设置 → 关于 → 检查更新”功能\n• 浏览最新讲道、精选专区与系列播放列表",
      "zh-TW": "認識基督 (M4Christ) v1.0.2：\n• 新增應用程式版本更新提醒與「設定 → 關於 → 檢查更新」功能\n• 瀏覽最新講道、精選專區與系列播放清單"
    }
  }
}
```

### Client Evaluation Rules (Already Implemented in Android `v1.0.2`)
- **Up to date:** `currentVersionCode >= latestVersionCode` and `currentVersionCode >= minSupportedVersionCode`.
- **Soft / Optional update (`OPTIONAL`):** `currentVersionCode < latestVersionCode` and `currentVersionCode >= minSupportedVersionCode` -> renders a non-blocking Home card with localized (`zh-CN` / `zh-TW`) release notes and a 7-day snooze; never interrupts active video/audio playback.
- **Hard / Required update (`REQUIRED`):** `currentVersionCode < minSupportedVersionCode` -> shows a mandatory update dialog when idle, while preserving an offline escape hatch (**前往离线下载 / 前往離線下載**) so commuters can still play downloaded sermons without network.
- **Direct URL verification:** `DirectAppUpdateChannel` issues a fast `HEAD` check (with `405` -> `Range: bytes=0-0` fallback) on `apkUrl` and falls back to `fallbackApkUrl` (`https://video.m4christ.net/app/...`) if needed.

> **Note on `fallbackApkUrl`:** Because `lijamie98/m4christ-apps` is private, pointing `fallbackApkUrl` to `https://video.m4christ.net/app/m4christ-app-<version>.apk` gives the client a direct CDN origin fallback even if `www.m4christ.net` (`m4christ-web`) is undergoing maintenance!

---

## 4. Component-by-Component Design in `m4christ-v2`

### 4.1 Static Storage & `kube/nginx-video/nginx.conf` (`video.m4christ.net`)

Create `/mnt/data/m4christ-video/app/` on the host volume (already mounted at `/var/www/videos` in `kube/nginx-video/nginx-video.yaml`):

```text
/mnt/data/m4christ-video/app/
├── version.json                  # Atomically replaced AFTER new APK is verified on disk
├── m4christ-app-1.0.1.apk        # Retained (last N=3 versions for rollback)
└── m4christ-app-1.0.2.apk        # Immutable versioned filename (~4.3 MB each)
```

Update `kube/nginx-video/nginx.conf` (before the catch-all `location / { return 404; }`):

```nginx
        # Ensure .apk MIME type is registered even on minimal nginx mime.types
        types {
            application/vnd.android.package-archive apk;
            application/json json;
        }

        # --- LOCATION FOR /app/version.json (SHORT-TTL MANIFEST) ---
        location = /app/version.json {
            alias /var/www/videos/app/version.json;
            default_type application/json;
            charset utf-8;
            etag on;
            add_header Cache-Control "public, max-age=60, stale-while-revalidate=300" always;
            add_header Access-Control-Allow-Origin "*" always;
        }

        # --- LOCATION FOR /app/*.apk (IMMUTABLE SIGNED APK BINARIES) ---
        location ~ ^/app/(m4christ-app-[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?\.apk)$ {
            alias /var/www/videos/app/$1;
            gzip off; # Preserve exact Content-Length for HEAD probes & resumable downloads
            aio threads=default;
            default_type application/vnd.android.package-archive;
            add_header Content-Disposition 'attachment; filename="$1"' always;
            add_header Cache-Control "public, max-age=31536000, immutable" always;
        }
```

**Why `gzip off` on `.apk` is critical:**
- `.apk` files are already ZIP-compressed, and dynamic gzip strips `Content-Length` (`Transfer-Encoding: chunked`), which breaks progress bars and byte-range resumption on slow mobile networks.

---

### 4.2 Next.js Routes & Landing Page in `web/` (`www.m4christ.net`)

#### A. `GET /app/version.json` (`web/src/app/app/version.json/route.ts`)
Proxies `${process.env.VIDEO_HOST}/app/version.json` with a 60-second Next.js revalidation cache so mobile startup checks complete in a single TLS request without an extra cross-domain redirect:

```ts
import { NextResponse } from 'next/server'

export const revalidate = 60

export async function GET() {
  const videoHost = (process.env.VIDEO_HOST || 'https://video.m4christ.net').replace(/\/$/, '')
  try {
    const upstream = await fetch(`${videoHost}/app/version.json`, {
      next: { revalidate: 60 },
    })
    if (!upstream.ok) {
      return NextResponse.json({ error: 'Version manifest unavailable' }, { status: upstream.status })
    }
    const body = await upstream.text()
    return new NextResponse(body, {
      status: 200,
      headers: {
        'Content-Type': 'application/json; charset=utf-8',
        'Cache-Control': 'public, max-age=60, stale-while-revalidate=300',
      },
    })
  } catch {
    return NextResponse.json({ error: 'Upstream unreachable' }, { status: 502 })
  }
}
```

#### B. `GET` & `HEAD /app/[filename]` (`web/src/app/app/[filename]/route.ts`)
Matches the existing `web/src/app/download/sd/[videoId]/route.ts` HTTP `307` redirect pattern, strictly allowlisting the filename regex to prevent open redirects or path traversal:

```ts
import { NextRequest, NextResponse } from 'next/server'

const APK_FILENAME_RE = /^m4christ-app-[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?\.apk$/

function handleApkRedirect(filename: string) {
  if (!APK_FILENAME_RE.test(filename)) {
    return new NextResponse('Not Found', { status: 404 })
  }
  const videoHost = (process.env.VIDEO_HOST || 'https://video.m4christ.net').replace(/\/$/, '')
  return NextResponse.redirect(`${videoHost}/app/${encodeURIComponent(filename)}`, 307)
}

export async function GET(_req: NextRequest, ctx: { params: Promise<{ filename: string }> }) {
  const { filename } = await ctx.params
  return handleApkRedirect(filename)
}

export async function HEAD(_req: NextRequest, ctx: { params: Promise<{ filename: string }> }) {
  const { filename } = await ctx.params
  return handleApkRedirect(filename)
}
```

#### C. Stable QR / Share Permalink: `GET /download/app` (`web/src/app/download/app/route.ts`)
- Fetches `version.json` (60s cached), extracts `android.latestVersionName`, and responds with **`302 Found`** (`Cache-Control: no-store` or `max-age=60`) to `${VIDEO_HOST}/app/m4christ-app-${latestVersionName}.apk`.
- Suitable for printed church bulletins, slides, and permanent download buttons.

#### D. User-Facing App Download Page: `GET /app` (`web/src/app/(frontend)/(main)/app/page.tsx`)
A localized Simplified / Traditional Chinese page (using `web/src/components/Chinese.tsx` parity) displaying:
1. **Direct Android APK Download CTA (`/download/app`):** Prominent button showing current version (`v1.0.2`), file size, release notes from `version.json`, and `SHA-256` verification hash.
2. **Google Play Store CTA:** Link/badge to `https://play.google.com/store/apps/details?id=net.m4christ.app` (once Play Store production track goes live).
3. **LINE / WeChat In-App Browser Detection & Guide:**
   - Detect `User-Agent` matching `Line/` or `MicroMessenger/` (which block direct `.apk` installation inside their embedded WebViews) and display a clear top banner instructing the user to tap **`⋮` / `⋯` -> 在默认浏览器中打开 / 以預設瀏覽器開啟**, plus optional embed of the ministry's install guide video (`m4christ-line-save-and-install`).
4. **Navigation entry:** Optional header/footer link ("下载应用 / 下載應用程式") on `www.m4christ.net`.

---

### 4.3 Optional OpenAPI Endpoint in `api/` (`api.m4christ.net`)

Add `GET /api/app/version` in `api/handlers.go` (documented via `swaggo/swag` annotations in `api/docs/docs.go`):
- Fetches `${VIDEO_HOST}/app/version.json` with an in-memory 60-second TTL cache (`sync.RWMutex`) so `api` stays within its `32Mi` Kubernetes memory limit (`kube/api/api.yaml`).
- Gives future iOS clients (`Phase 2.0`) and external tooling a documented OpenAPI endpoint under `https://api.m4christ.net/docs/`.

---

## 5. Release Promotion Workflow & Rollout Safety Invariants

### Critical Ordering Invariant (Prevent Broken "Update Now" Clicks)
**Never update `version.json` before the binary is live and verified:**
1. Upload `m4christ-app-<version>.apk` to `/mnt/data/m4christ-video/app/` first.
2. Verify on the server that `sha256sum m4christ-app-<version>.apk` matches `.android.sha256` inside the new `version.json` **and** `curl -fsSI https://video.m4christ.net/app/m4christ-app-<version>.apk` returns `HTTP 200` with `Content-Type: application/vnd.android.package-archive`.
3. For Google Play releases, wait until Google Play review approves the `.aab` rollout before raising `minSupportedVersionCode`.
4. Atomically promote `version.json.tmp` -> `version.json` (`mv -f`) so readers never observe a truncated JSON file.
5. Prune old APKs while keeping the **last 3 versions** on disk (~13 MB total) for instant rollback.

### Automated GitHub Actions Release Trigger -> Outbound Cluster Pull

Because `ip-172-31-11-85` (`t4g.medium`) sits behind the `10.66.66.0/24` VPN without public SSH access from GitHub-hosted runners, releases are promoted automatically via an outbound pull pipeline (detailed in [GITHUB_ACTIONS_RELEASE_SYNC_DESIGN.md](./GITHUB_ACTIONS_RELEASE_SYNC_DESIGN.md)):

1. **`lijamie98/m4christ-apps` (`.github/workflows/dispatch-release-to-server.yml`):** Triggered automatically on `release: types: [published]` (or manual `workflow_dispatch`). Verifies that `m4christ-app-<version>.apk` matches `.android.sha256` and `.android.latestVersionName` in `version.json`, then fires a `repository_dispatch` (`event_type: android-app-release`) to `lijamie98/m4christ-v2`.
2. **`lijamie98/m4christ-v2` (`.github/workflows/sync-android-release.yml`):** Receives `repository_dispatch` (or manual `workflow_dispatch` for rollbacks) and calls `POST https://api.m4christ.net/api/internal/app-release/sync` authenticated via `Bearer $APP_RELEASE_SYNC_SECRET`.
3. **Outbound Pull in Go `api/` (`api/app_release_sync.go`):** Using a read-only fine-grained PAT (`GITHUB_APPS_RELEASE_READ_TOKEN`, `Contents: Read-only` on `lijamie98/m4christ-apps`), `api` streams the `.apk` in 32 KB buffers (< 100 KB RAM overhead inside its `32Mi` pod limit) to `/mnt/data/m4christ-video/app/.m4christ-app-<ver>.apk.tmp`, verifies SHA-256, atomically renames the `.apk` first, confirms internal `http://nginx-video-service/app/m4christ-app-<ver>.apk` returns `200 OK`, rewrites `fallbackApkUrl` -> `https://video.m4christ.net/app/m4christ-app-<ver>.apk`, atomically swaps `version.json` last, and prunes older APKs beyond the newest 3 releases.
4. **Public Smoke Check:** The `m4christ-v2` GitHub Action verifies `https://video.m4christ.net/app/version.json` and `https://www.m4christ.net/app/m4christ-app-<ver>.apk` (`307` -> `200 OK`).

---

## 6. Forward Compatibility with RFC 0002 (S3 + CloudFront Migration)

When `m4christ-v2` executes `RFC 0002` (migrating `/mnt/data/m4christ-video` to `s3://m4christ-media` in `ap-east-1` behind CloudFront OAC), `/app/*` migrates with **zero client or Next.js code changes**:

| Object Key | `Content-Type` | `Content-Disposition` | `Cache-Control` |
| :--- | :--- | :--- | :--- |
| `app/m4christ-app-<ver>.apk` | `application/vnd.android.package-archive` | `attachment; filename="m4christ-app-<ver>.apk"` | `public, max-age=31536000, immutable` |
| `app/version.json` | `application/json; charset=utf-8` | *(inline)* | `public, max-age=60, stale-while-revalidate=300` |

In `just kube publish-android-release`, `scp` simply becomes two `aws s3 cp` commands (`apk` first, `version.json` second, plus optional CloudFront invalidation on `/app/version.json`).

---

## 7. Security, Privacy & Budget-Device Considerations

- **APK Integrity & Signing Continuity:** Android enforces APK Signature Scheme v2/v3 ECDSA P-256 certificate matching on upgrade; publishing `sha256` in `version.json` and on `/app` provides defense-in-depth verification without requiring invasive `REQUEST_INSTALL_PACKAGES` permissions inside the app.
- **Strict Path Allowlisting:** Both `nginx.conf` and Next.js `/app/[filename]` validate `^m4christ-app-[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?\.apk$`, eliminating path traversal and open-redirect vectors.
- **Privacy Preservation:** Consistent with the mobile PRD, update checks are pure anonymous `GET /app/version.json` requests with no device IDs, user accounts, or tracking parameters. If anonymous download counts are desired, count `/app/*.apk` hits via existing Umami (`kube/analytics/umami.yaml`) or Nginx/CloudFront access logs.
- **Negligible Server Resource Cost:** Each APK is ~4.3 MB (smaller than a single 20 MB sermon MP3), adding < 15 MB of disk for 3 retained releases and zero memory pressure on `m4christ-web` (`512Mi`) or `api` (`32Mi`).

---

## 8. Implementation Checklist

- [ ] **`kube/nginx-video`:** Create `/mnt/data/m4christ-video/app/` on prod host; add `/app/version.json` and `/app/*.apk` locations (`gzip off`, `Cache-Control`, `.apk` MIME type) to `kube/nginx-video/nginx.conf` and reload ConfigMap/pod.
- [ ] **`web/` API routes:** Implement `web/src/app/app/version.json/route.ts`, `web/src/app/app/[filename]/route.ts` (`GET` + `HEAD` 307 redirect), and `web/src/app/download/app/route.ts` (`302` latest APK permalink).
- [ ] **`web/` `/app` landing page:** Add Simplified/Traditional Chinese download page at `web/src/app/(frontend)/(main)/app/page.tsx` with LINE/WeChat external-browser guidance, release notes, and SHA-256 display.
- [ ] **Automated Release Sync (`api/` + GitHub Actions):** Mount `/mnt/data/m4christ-video/app` on `api`, implement `POST /api/internal/app-release/sync` outbound GitHub pull handler, and add `.github/workflows/sync-android-release.yml` (triggered by `m4christ-apps` `release: [published]` via `repository_dispatch`); sync `v1.0.2` as initial live manifest.
- [ ] **`api/` (Optional Phase 1.1 / iOS prep):** Expose `GET /api/app/version` in `api/handlers.go` + OpenAPI spec (`api/docs/docs.go`).
- [ ] **`docs/rfcs/0002-s3-cloudfront-media-storage.md`:** Add `app/` prefix row to §3.1 S3/CloudFront path table.
