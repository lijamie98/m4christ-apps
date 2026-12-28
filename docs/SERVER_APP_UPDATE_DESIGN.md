# RFC / Design Doc: Server-Side App Distribution & In-App Update Support (`m4christ-v2`)

- **Status:** Revised (Incorporating Review Feedback on `m4christ-v2#26`)
- **Date:** 2026-12-27
- **Target Repo:** `lijamie98/m4christ-v2` (`kube/nginx-video/`, `kube/api/`, `m4christ-youtube`, `web/`, `kube/justfile`)
- **Client Repo:** `lijamie98/m4christ-apps` (Android `v1.0.2+` implemented; iOS planned for Phase 2.0)
- **Related Docs & Issues:** `m4christ-v2#26`, `m4christ-v2#27`, `m4christ-apps#2`, `docs/rfcs/0001-offload-transcoding-ephemeral-worker.md`, `docs/rfcs/0002-s3-cloudfront-media-storage.md`

---

## 1. Context & Motivation

Starting in Android **`v1.0.2` (`versionCode = 3`)**, the M4Christ mobile app (`net.m4christ.app`) ships two isolated distribution flavors:

1. **`play` flavor (`.aab` on Google Play Store):** Uses Google Play's official In-App Updates API (`AppUpdateManager` `FLEXIBLE` / `IMMEDIATE`), while optionally reading release notes and `minSupportedVersionCode` from `https://www.m4christ.net/app/version.json`.
2. **`direct` flavor (`m4christ-app-<version>.apk` with zero GMS dependencies):** Serves Mainland China users (where Google Play is unavailable) and church members installing directly via website / QR code / LINE / WeChat. It checks **`https://www.m4christ.net/app/version.json`** as its primary manifest endpoint and downloads signed APKs from **`https://www.m4christ.net/app/m4christ-app-<version>.apk`**.

### Why Server-Side Support in `m4christ-v2` Is Required
1. **Mainland China Reachability:** `www.m4christ.net` and `video.m4christ.net` are reachable by Mainland China users without Google Play Services, whereas `github.com` / `objects.githubusercontent.com` are throttled or blocked behind the GFW.
2. **Private Client Repo (`lijamie98/m4christ-apps`):** Because `lijamie98/m4christ-apps` is a **private** GitHub repository, unauthenticated end-user devices cannot read its GitHub Release assets directly (`HTTP 404` without a GitHub token). `m4christ-v2` must therefore act as the authoritative public origin for `version.json` and signed `.apk` binaries.
3. **Stable QR Code / Permalink & LINE/WeChat UX:** Church bulletins, slides, and ministry chat groups need permanent URLs (`https://www.m4christ.net/app` and `https://www.m4christ.net/download/app`) that always point to the latest release without regenerating QR codes, and guide users out of restricted LINE/WeChat in-app WebViews when downloading `.apk` files.
4. **Zero-Rebuild App Releases:** Publishing a new mobile version (`v1.0.3`, `v1.1.0`, etc.) must **not** require rebuilding Docker images or restarting `m4christ-web` / `api` pods.

---

## 2. End-to-End Architecture

- **`nginx-video` (`video.m4christ.net`, or S3 + CloudFront under RFC 0002)** stores and serves the static files (`version.json` and `m4christ-app-<version>.apk`) with byte-range (`Accept-Ranges: bytes`), `Content-Length`, and `ETag` support—keeping binary egress completely off the `512Mi` Next.js pod.
- **`m4christ-youtube` (`EXECUTION_MODE=api` on `t4g.medium`)** already mounts `/mnt/data/m4christ-video` read-write and hosts the authenticated `POST /api/internal/app-release/sync` pull webhook (exposed via an `Exact`-path Ingress rule on `api.m4christ.net` and authenticated via **GitHub Actions OIDC JWT**), keeping Go `api/` strictly stateless and read-only.
- **`m4christ-web` (`www.m4christ.net` / `m4christ.net`)** exposes `/app/version.json`, `/app/m4christ-app-<version>.apk` (`307`), `/download/app` (`302`), and the `/app` download landing page.

```mermaid
flowchart LR
  subgraph ReleasePipeline["Zero-Secret GitHub Actions OIDC Pull Pipeline (#27)"]
    GH["GitHub Release & Action (lijamie98/m4christ-apps vX.Y.Z)"] -->|"1. POST /api/internal/app-release/sync (GitHub OIDC JWT)"| YT["m4christ-youtube (EXECUTION_MODE=api)"]
    YT -->|"2. Outbound pull APK + version.json & verify SHA-256"| HostDir["/mnt/data/m4christ-video/app/ (or s3://m4christ-media/app/)"]
  end

  subgraph Cluster["m4christ-v2 Production (AWS ap-east-1)"]
    HostDir --> NginxVideo["nginx-video (video.m4christ.net/app/*)"]
    Web["m4christ-web Next.js (www.m4christ.net)"] -->|"VIDEO_INTERNAL_HOST /app/version.json (60s Data Cache)"| NginxVideo
    Web -->|"GET/HEAD /app/m4christ-app-X.Y.Z.apk (HTTP 307)"| NginxVideo
    Web -->|"GET /download/app (HTTP 302 validated latest)"| NginxVideo
    GoAPI["api Go Gateway (stateless read-only)"]
  end

  AndroidDirect["Android Direct APK Client"] -->|"1. GET /app/version.json"| Web
  AndroidDirect -->|"2. HEAD & Browser GET /app/m4christ-app-X.Y.Z.apk"| Web
  AndroidDirect -->|"3. Follows 307 binary download"| NginxVideo
  AndroidPlay["Android Google Play Client"] -->|"GET /app/version.json (notes & minSupportedVersionCode)"| Web
  MemberBrowser["Church Member (QR / LINE / WeChat)"] -->|"https://www.m4christ.net/app"| Web
```

---

## 3. Version Manifest Contract (`version.json`)

The Android Gradle task `./gradlew generateDirectReleaseVersionManifest` in `m4christ-apps` produces this JSON schema (including `apkSizeBytes` for the `/app` landing page, and extensible with an `"ios"` block in Phase 2.0):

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
    "apkSizeBytes": 4466024,
    "sha256": "81c32383d07ef344aa1ada11ffe8e0dc0de8e52669b2dc22aee830a6eab425cc",
    "releaseNotes": {
      "zh-CN": "认识基督 (M4Christ) v1.0.2：\n• 新增应用版本更新提醒与“设置 → 关于 → 检查更新”功能\n• 浏览最新讲道、精选专区与系列播放列表",
      "zh-TW": "認識基督 (M4Christ) v1.0.2：\n• 新增應用程式版本更新提醒與「設定 → 關於 → 檢查更新」功能\n• 瀏覽最新講道、精選專區與系列播放清單"
    }
  }
}
```

### Schema Forward-Compatibility Invariant
- Both the Android client (`Json { ignoreUnknownKeys = true }`) and the `m4christ-youtube` sync handler **must preserve unknown top-level and nested JSON keys** (e.g. parse/mutate as `JsonObject` when updating `android.apkSizeBytes` / `fallbackApkUrl` / `releasePageUrl`) so future `ios` or Phase 2.0 fields are never stripped.

---

## 4. Component-by-Component Design in `m4christ-v2`

### 4.1 Static Storage & `kube/nginx-video/nginx.conf` (`video.m4christ.net`)

Store app artifacts under `/mnt/data/m4christ-video/app/` (mounted at `/var/www/videos` in `kube/nginx-video/nginx-video.yaml`):

```text
/mnt/data/m4christ-video/app/
├── version.json                  # Atomically replaced AFTER new APK is verified on disk
├── m4christ-app-1.0.1.apk        # Retained (last N=3 versions for rollback)
└── m4christ-app-1.0.2.apk        # Immutable versioned filename (~4.3 MB each)
```

Update `kube/nginx-video/nginx.conf` (before `location / { return 404; }`):

> **Important Nginx MIME Note:** Do **not** place a `types { ... }` block at the `server {}` level—in Nginx, `types {}` overrides rather than merges with `http {}` `include mime.types;`, which would break `.mp4`, `.mp3`, and `.jpg` `Content-Type` headers across the entire server. Scope MIME overrides strictly inside the two `/app/*` `location` blocks:

```nginx
        # --- LOCATION FOR /app/version.json (SHORT-TTL MANIFEST) ---
        location = /app/version.json {
            alias /var/www/videos/app/version.json;
            types { }
            default_type application/json;
            charset utf-8;
            etag on;
            add_header Cache-Control "public, max-age=60, stale-while-revalidate=300" always;
            add_header Access-Control-Allow-Origin "*" always;
        }

        # --- LOCATION FOR /app/*.apk (IMMUTABLE SIGNED APK BINARIES) ---
        location ~ ^/app/(m4christ-app-[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?\.apk)$ {
            alias /var/www/videos/app/$1;
            types {
                application/vnd.android.package-archive apk;
            }
            default_type application/vnd.android.package-archive;
            gzip off; # Preserve exact Content-Length for HEAD probes & resumable downloads
            aio threads=default;
            add_header Content-Disposition 'attachment; filename="$1"' always;
            add_header Cache-Control "public, max-age=31536000, immutable" always;
        }
```

Also update `deploy-nginx-video` in `kube/justfile` to run `kubectl rollout restart deployment nginx-video -n prod`, because `kube/nginx-video/nginx-video.yaml` mounts `nginx.conf` via `subPath` (which Kubernetes does not auto-refresh in-place).

---

### 4.2 Next.js 15 Routes & Landing Page in `web/` (`www.m4christ.net`)

Support an optional internal cluster origin `VIDEO_INTERNAL_HOST` (e.g., `http://nginx-video-service` in `kube/m4christ-web/web.yaml`, falling back to `VIDEO_HOST`) so server-side `fetch()` calls do not hairpin through public DNS/Ingress before `RFC 0002`, while browser-facing `307`/`302` redirects continue targeting public `VIDEO_HOST` (`https://video.m4christ.net`).

#### A. `GET /app/version.json` (`web/src/app/app/version.json/route.ts`)
Because `web/` runs Next.js `15.1.5`, export `dynamic = 'force-dynamic'` (rather than route-level `revalidate = 60`, which triggers build-time static prerendering during `next build` when `/app/version.json` may not exist yet) and use `fetch(..., { next: { revalidate: 60 } })` for runtime Data Caching:

```ts
import { NextResponse } from 'next/server'

export const dynamic = 'force-dynamic'

export async function GET() {
  const internalVideoHost = (
    process.env.VIDEO_INTERNAL_HOST ||
    process.env.VIDEO_HOST ||
    'https://video.m4christ.net'
  ).replace(/\/$/, '')

  try {
    const upstream = await fetch(`${internalVideoHost}/app/version.json`, {
      next: { revalidate: 60 },
    })
    if (!upstream.ok) {
      return NextResponse.json(
        { error: 'Version manifest unavailable' },
        { status: upstream.status, headers: { 'Cache-Control': 'no-store' } }
      )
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
    return NextResponse.json(
      { error: 'Upstream unreachable' },
      { status: 502, headers: { 'Cache-Control': 'no-store' } }
    )
  }
}
```

#### B. `GET` & `HEAD /app/[filename]` (`web/src/app/app/[filename]/route.ts`)
Matches `web/src/app/download/sd/[videoId]/route.ts` (`307` redirect to public `VIDEO_HOST`), strictly validating the filename against `APK_FILENAME_RE`:

```ts
import { NextRequest, NextResponse } from 'next/server'

export const APK_FILENAME_RE = /^m4christ-app-[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?\.apk$/

function handleApkRedirect(filename: string) {
  if (!APK_FILENAME_RE.test(filename)) {
    return new NextResponse('Not Found', { status: 404 })
  }
  const publicVideoHost = (process.env.VIDEO_HOST || 'https://video.m4christ.net').replace(/\/$/, '')
  return NextResponse.redirect(`${publicVideoHost}/app/${encodeURIComponent(filename)}`, 307)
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
- Uses `export const dynamic = 'force-dynamic'` and fetches `${VIDEO_INTERNAL_HOST || VIDEO_HOST}/app/version.json` with `{ next: { revalidate: 60 } }`.
- Builds `const filename = "m4christ-app-" + latestVersionName + ".apk"` and **validates `APK_FILENAME_RE.test(filename)`** before returning **`302 Found`** (`Cache-Control: no-store`) to `${VIDEO_HOST}/app/${encodeURIComponent(filename)}`.

#### D. User-Facing App Download Page: `GET /app` (`web/src/app/(frontend)/(main)/app/page.tsx`)
A localized Simplified / Traditional Chinese page (using `web/src/components/Chinese.tsx` parity) displaying:
1. **Direct Android APK Download CTA (`/download/app`):** Prominent button showing current version (`v1.0.2`), formatted file size from `android.apkSizeBytes` (falling back to a cached `HEAD` `Content-Length` check if `0`/omitted), release notes from `version.json`, and `SHA-256` checksum.
2. **Google Play Store CTA:** Link/badge to `https://play.google.com/store/apps/details?id=net.m4christ.app`.
3. **Client-Side LINE / WeChat In-App Browser Banner:**
   - Implement `Line/` | `MicroMessenger/` detection inside a lightweight `"use client"` component reading `navigator.userAgent` on mount (avoiding `headers()` on the Server Component so `/app` remains cacheable without per-request dynamic SSR).
   - When inside LINE or WeChat, show a clear banner instructing the user to tap **`⋮` / `⋯` -> 在默认浏览器中打开 / 以預設瀏覽器開啟**.

---

## 5. Automated Release Sync Pipeline (`m4christ-youtube` + GitHub Actions OIDC)

To keep Go `api/` strictly stateless and read-only, the automated pull webhook is hosted on **`m4christ-youtube`** (`EXECUTION_MODE=api`, which already mounts `/mnt/data/m4christ-video` read-write), exposed via an `Exact`-path Ingress rule (`POST https://api.m4christ.net/api/internal/app-release/sync`) and authenticated via **GitHub Actions OIDC JWT** (full specification in [GITHUB_ACTIONS_RELEASE_SYNC_DESIGN.md](./GITHUB_ACTIONS_RELEASE_SYNC_DESIGN.md) / `m4christ-v2#27`):

1. **`lijamie98/m4christ-apps` (`.github/workflows/dispatch-release-to-server.yml`):** Triggered automatically on `release: types: [published]` (plus manual `workflow_dispatch`). Validates `m4christ-app-<version>.apk` against `.android.sha256`, `.android.apkSizeBytes`, and `.android.latestVersionName` in `version.json`, mints a short-lived GitHub OIDC JWT (`aud = https://api.m4christ.net` — **zero GitHub Actions secrets required**), and calls `POST https://api.m4christ.net/api/internal/app-release/sync`.
2. **Outbound Pull & Atomic Promotion in `m4christ-youtube`:** Verifies the RS256 OIDC JWT against GitHub's JWKS (`https://token.actions.githubusercontent.com/.well-known/jwks`), pulls the release assets outbound from private `lijamie98/m4christ-apps` using `GITHUB_APPS_RELEASE_READ_TOKEN`, streams `.apk` to `.tmp` while computing SHA-256 + byte count, atomically renames `.apk` first, confirms internal `http://nginx-video-service/app/m4christ-app-<ver>.apk` returns `200 OK`, updates `apkSizeBytes` / `fallbackApkUrl` / `releasePageUrl` (preserving unknown JSON keys), atomically swaps `version.json` last, and prunes older APKs beyond the newest 3 releases.

---

## 6. Forward Compatibility with RFC 0002 (S3 + CloudFront Migration)

When `m4christ-v2` executes `RFC 0002` (migrating `/mnt/data/m4christ-video` to `s3://m4christ-media` in `ap-east-1` behind CloudFront OAC), `/app/*` migrates with **zero client or Next.js route changes**:

| Object Key | `Content-Type` | `Content-Disposition` | `Cache-Control` |
| :--- | :--- | :--- | :--- |
| `app/m4christ-app-<ver>.apk` | `application/vnd.android.package-archive` | `attachment; filename="m4christ-app-<ver>.apk"` | `public, max-age=31536000, immutable` |
| `app/version.json` | `application/json; charset=utf-8` | *(inline)* | `public, max-age=60, stale-while-revalidate=300` |

Under `STORAGE_BACKEND=s3`, `m4christ-youtube`'s sync handler uploads the verified `.apk` via `PutObject` first, then uploads `version.json` second (with optional CloudFront invalidation on `/app/version.json`).

---

## 7. Security, Privacy & Budget-Device Considerations

- **APK Integrity & Signing Continuity:** Android enforces APK Signature Scheme v2/v3 ECDSA P-256 certificate matching on upgrade; publishing `sha256` and `apkSizeBytes` in `version.json` and on `/app` provides defense-in-depth verification without requiring `REQUEST_INSTALL_PACKAGES` inside the app.
- **Zero Static CI Secrets (OIDC):** Authenticating the sync webhook with GitHub Actions OIDC JWTs eliminates long-lived webhook secrets in both `m4christ-apps` and `m4christ-v2`.
- **Strict Path Allowlisting:** `nginx.conf`, Next.js `/app/[filename]`, `/download/app`, and `m4christ-youtube` all enforce `^m4christ-app-[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?\.apk$`.
- **Privacy Preservation:** Update checks are anonymous `GET /app/version.json` requests with no device IDs, user accounts, or tracking parameters.

---

## 8. Implementation Checklist

- [ ] **`kube/nginx-video` & `kube/justfile`:** Create `/mnt/data/m4christ-video/app/` on prod host; add location-scoped `/app/version.json` and `/app/*.apk` blocks to `kube/nginx-video/nginx.conf`; add `kubectl rollout restart deployment nginx-video -n prod` to `deploy-nginx-video` in `kube/justfile`.
- [ ] **`web/` API routes:** Add `VIDEO_INTERNAL_HOST: "http://nginx-video-service"` to `kube/m4christ-web/web.yaml`; implement `web/src/app/app/version.json/route.ts` (`force-dynamic` + 60s `fetch` revalidate), `web/src/app/app/[filename]/route.ts` (`GET` + `HEAD` 307 redirect), and `web/src/app/download/app/route.ts` (`APK_FILENAME_RE`-validated `302` permalink).
- [ ] **`web/` `/app` landing page:** Add Simplified/Traditional Chinese download page at `web/src/app/(frontend)/(main)/app/page.tsx` with client-component LINE/WeChat external-browser guidance, `apkSizeBytes` display, release notes, and SHA-256 checksum.
- [ ] **Automated OIDC Release Sync (`m4christ-youtube` + `kube/api/api.yaml`):** Route `Exact` `/api/internal/app-release/sync` on `api.m4christ.net` Ingress to `m4christ-youtube`, implement GitHub Actions OIDC JWT verification + outbound GitHub asset pull (`m4christ-v2#27`), and run end-to-end sync for `v1.0.2`.
- [ ] **`docs/rfcs/0002-s3-cloudfront-media-storage.md`:** Add `app/` prefix row to §3.1 S3/CloudFront path table.
