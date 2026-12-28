# RFC / Design Doc: Automated GitHub Actions Release Trigger & `m4christ-v2` APK Pull Pipeline

- **Status:** Proposed
- **Date:** 2026-12-27
- **Producer Repo (Mobile Client):** `lijamie98/m4christ-apps` (`.github/workflows/dispatch-release-to-server.yml`)
- **Consumer Repo (Server / CDN):** `lijamie98/m4christ-v2` (`.github/workflows/sync-android-release.yml`, `api/`, `kube/api/api.yaml`)
- **Prerequisite Design:** `m4christ-v2#26` — *Server-Side App Distribution & In-App Update Support (`/app/version.json`, APK CDN hosting & `/app` page)*

---

## 1. Goal & Architectural Constraints

Whenever a new Android release (e.g., `v1.0.2`, `v1.0.3`, `v1.1.0`) is published on **`lijamie98/m4christ-apps`**, a GitHub Action must automatically trigger **`lijamie98/m4christ-v2`** to **pull** the signed `.apk` and `version.json` release assets and serve them on `video.m4christ.net` / `www.m4christ.net`.

### Production Constraints Discovered in `m4christ-v2` (`RFC 0001` & `RFC 0002`)
1. **No Public Inbound SSH (`10.66.66.0/24` VPN Boundary):** The 24/7 serving node (`ip-172-31-11-85`, `t4g.medium` in `ap-east-1`) is accessed administratively over a private VPN (`i-0c8e210f74ecfe305`). Public GitHub-hosted `ubuntu-latest` runners **cannot** (and should not) `scp`/`ssh` into port 22 on the node.
2. **Private Client Repository:** `lijamie98/m4christ-apps` is a private GitHub repository, so pulling release assets requires an authenticated GitHub REST API request (`Accept: application/octet-stream` with a read-only fine-grained token).
3. **Tight Pod Memory Budget (`32Mi` on `api`):** Under `RFC 0001`, `kube/api/api.yaml` caps the Go `api` container at `32Mi` RAM so the entire Kubernetes control plane + workloads fit comfortably on a 4 GiB `t4g.medium`. Any server-side download/hash verification must **stream in 32 KB chunks** rather than buffering a 4.3+ MB `.apk` in memory.
4. **Zero-Downtime & Strict Ordering:** `m4christ-app-<version>.apk` must be written, synced, and verified HTTP `200` on `nginx-video` **before** `version.json` is atomically swapped—preventing clients from ever seeing a `version.json` update whose `.apk` returns `404`.

---

## 2. End-to-End Automated Pipeline

```mermaid
sequenceDiagram
  autonumber
  actor Maintainer as Maintainer
  participant AppsGH as GitHub Releases & Actions (lijamie98/m4christ-apps)
  participant V2GH as GitHub Actions (lijamie98/m4christ-v2)
  participant GoAPI as Go API Pod (api.m4christ.net, 32Mi)
  participant Disk as Host Volume (/mnt/data/m4christ-video/app)
  participant Nginx as nginx-video & Next.js (video. & www.m4christ.net)

  Maintainer->>AppsGH: Publish GitHub Release vX.Y.Z (attaching m4christ-app-X.Y.Z.apk + version.json)
  AppsGH->>AppsGH: Pre-flight check: non-draft, tag == latestVersionName, APK SHA-256 == version.json
  AppsGH->>V2GH: POST /repos/lijamie98/m4christ-v2/dispatches (event_type: android-app-release)
  V2GH->>GoAPI: POST /api/internal/app-release/sync (Bearer APP_RELEASE_SYNC_SECRET, {tag, expectedSha256})
  GoAPI->>AppsGH: Outbound pull: GET release by tag & stream APK + version.json (read-only PAT)
  GoAPI->>Disk: 1. Stream to .apk.tmp -> verify SHA-256 -> atomic rename to m4christ-app-X.Y.Z.apk
  GoAPI->>Nginx: 2. Internal HEAD http://nginx-video-service/app/m4christ-app-X.Y.Z.apk (assert 200 OK)
  GoAPI->>Disk: 3. Rewrite fallbackApkUrl -> atomic rename .version.json.tmp to version.json & prune >3 old APKs
  GoAPI-->>V2GH: 200 OK {versionName, versionCode, sha256, sizeBytes}
  V2GH->>Nginx: Post-deploy smoke check: GET /app/version.json & HEAD /app/m4christ-app-X.Y.Z.apk
```

### Why Use Two Workflows (`m4christ-apps` -> `repository_dispatch` -> `m4christ-v2` -> Cluster Pull)?
- **Clean Secret Isolation:** `m4christ-apps` never holds production server secrets (`APP_RELEASE_SYNC_SECRET`) or AWS credentials; it only holds a minimal token allowed to notify `m4christ-v2`.
- **Deployment Audit Trail & 1-Click Rollback in `m4christ-v2`:** Every production APK promotion appears in `m4christ-v2` -> **Actions**, and operators can roll back to an older version (e.g., `v1.0.1`) at any time via `workflow_dispatch` in `m4christ-v2`.
- **Seamless `RFC 0002` (S3 + CloudFront) Migration:** When `video.m4christ.net` moves from `nginx-video` to Amazon S3 + CloudFront, only `m4christ-v2`'s `.github/workflows/sync-android-release.yml` changes (to `aws s3 cp` + CloudFront invalidation)—`m4christ-apps` requires **zero** changes.

---

## 3. Alternatives Considered for the `m4christ-v2` Pull Leg

| Approach | How It Pulls | Pros | Cons / Verdict |
| :--- | :--- | :--- | :--- |
| **Option A (Selected): Authenticated Webhook on `api` -> Outbound GitHub Pull** | `m4christ-v2` Action calls `POST https://api.m4christ.net/api/internal/app-release/sync`; Go `api` pod pulls assets outbound from GitHub API onto `/mnt/data/m4christ-video/app/`. | Instant (~5s end-to-end); 0 inbound SSH ports; 0 extra pods/daemons; < 100 KB streaming RAM overhead; gives immediate CI pass/fail feedback to GitHub Actions. | **Selected.** |
| **Option B: Polling Loop in `kube/auto-deployer`** | Extend `check-and-restart.sh` in `auto-deployer` to poll GitHub Releases API every 5 min. | Mirrors Docker Hub digest polling. | 0–5 min lag; 288 GitHub API polls/day for releases that happen ~1–2×/month; no synchronous failure reporting back to GitHub Actions. |
| **Option C: AWS SSM `SendCommand` from `m4christ-v2` Action** | `m4christ-v2` Action assumes AWS OIDC role and runs a shell script on `i-08b717e9167336641` via SSM. | No HTTP webhook endpoint needed. | `amazon-ssm-agent` consumes ~40–80 MiB resident RAM 24/7 on a constrained 4 GiB `t4g.medium`. |
| **Option D (Future `RFC 0002`): S3 + CloudFront Direct Sync** | `m4christ-v2` Action downloads release assets from `m4christ-apps` and uploads to `s3://m4christ-media/app/` via AWS OIDC. | Zero EC2 involvement once `nginx-video` is retired. | **Future target** when `RFC 0002` S3 migration executes. |

---

## 4. Producer Specification: `lijamie98/m4christ-apps`

### File: `.github/workflows/dispatch-release-to-server.yml`

Triggered automatically on `release: types: [published]` (and manually via `workflow_dispatch` with a `tag` input). Performs strict asset integrity validation **before** notifying `m4christ-v2`:

```yaml
name: Dispatch Android Release to m4christ-v2

on:
  release:
    types: [published]
  workflow_dispatch:
    inputs:
      tag:
        description: 'Release tag to sync to m4christ-v2 (e.g. v1.0.2)'
        required: true
        type: string

permissions:
  contents: read

jobs:
  validate-and-dispatch:
    if: >-
      github.event_name == 'workflow_dispatch' ||
      (github.event.release.draft == false && github.event.release.prerelease == false)
    runs-on: ubuntu-latest
    steps:
      - name: Verify release assets & SHA-256 integrity
        id: verify
        env:
          GH_TOKEN: ${{ secrets.GITHUB_TOKEN }}
          INPUT_TAG: ${{ github.event_name == 'workflow_dispatch' && inputs.tag || github.event.release.tag_name }}
        run: |
          set -euo pipefail
          tmpdir="$(mktemp -d)"

          gh release download "$INPUT_TAG" \
            --repo "${{ github.repository }}" \
            --pattern "m4christ-app-*.apk" \
            --pattern "version.json" \
            --dir "$tmpdir"

          # Exclude any -play- flavor APK if ever attached
          apk_file="$(find "$tmpdir" -maxdepth 1 -name 'm4christ-app-*.apk' ! -name '*-play-*' | head -n 1)"
          if [[ -z "$apk_file" || ! -f "$tmpdir/version.json" ]]; then
            echo "::error::Release $INPUT_TAG must attach both m4christ-app-<version>.apk and version.json"
            exit 1
          fi

          version_name="$(jq -er '.android.latestVersionName' "$tmpdir/version.json")"
          version_code="$(jq -er '.android.latestVersionCode' "$tmpdir/version.json")"
          expected_sha="$(jq -er '.android.sha256' "$tmpdir/version.json")"
          actual_sha="$(sha256sum "$apk_file" | awk '{print $1}')"

          if [[ "v$version_name" != "$INPUT_TAG" && "$version_name" != "$INPUT_TAG" ]]; then
            echo "::error::Tag ($INPUT_TAG) does not match version.json latestVersionName ($version_name)"
            exit 1
          fi

          if [[ "$expected_sha" != "$actual_sha" ]]; then
            echo "::error::SHA-256 mismatch: version.json=$expected_sha vs apk=$actual_sha"
            exit 1
          fi

          {
            echo "tag=$INPUT_TAG"
            echo "version_name=$version_name"
            echo "version_code=$version_code"
            echo "apk_name=$(basename "$apk_file")"
            echo "sha256=$actual_sha"
          } >> "$GITHUB_OUTPUT"

      - name: Trigger m4christ-v2 repository_dispatch
        env:
          DISPATCH_TOKEN: ${{ secrets.M4CHRIST_V2_DISPATCH_TOKEN }}
        run: |
          set -euo pipefail
          payload="$(jq -n \
            --arg tag "${{ steps.verify.outputs.tag }}" \
            --arg version_name "${{ steps.verify.outputs.version_name }}" \
            --argjson version_code "${{ steps.verify.outputs.version_code }}" \
            --arg apk_name "${{ steps.verify.outputs.apk_name }}" \
            --arg sha256 "${{ steps.verify.outputs.sha256 }}" \
            --arg actor "${{ github.actor }}" \
            '{
              event_type: "android-app-release",
              client_payload: {
                tag: $tag,
                version_name: $version_name,
                version_code: $version_code,
                apk_name: $apk_name,
                sha256: $sha256,
                triggered_by: $actor
              }
            }')"

          curl -fsSL \
            -X POST \
            -H "Accept: application/vnd.github+json" \
            -H "Authorization: Bearer $DISPATCH_TOKEN" \
            -H "X-GitHub-Api-Version: 2022-11-28" \
            https://api.github.com/repos/lijamie98/m4christ-v2/dispatches \
            -d "$payload"
```

---

## 5. Consumer Specification: `lijamie98/m4christ-v2`

### 5.1 GitHub Workflow: `.github/workflows/sync-android-release.yml`

```yaml
name: Sync Android App Release to Production

on:
  repository_dispatch:
    types: [android-app-release]
  workflow_dispatch:
    inputs:
      tag:
        description: 'Release tag in lijamie98/m4christ-apps to pull (e.g. v1.0.2)'
        required: true
        type: string

concurrency:
  group: sync-android-release-prod
  cancel-in-progress: false

jobs:
  trigger-cluster-pull-and-verify:
    runs-on: ubuntu-latest
    steps:
      - name: Instruct m4christ-v2 API to pull release from GitHub
        id: sync
        env:
          SYNC_SECRET: ${{ secrets.APP_RELEASE_SYNC_SECRET }}
          RELEASE_TAG: ${{ github.event_name == 'workflow_dispatch' && inputs.tag || github.event.client_payload.tag }}
          EXPECTED_SHA: ${{ github.event.client_payload.sha256 || '' }}
        run: |
          set -euo pipefail
          req_body="$(jq -n \
            --arg tag "$RELEASE_TAG" \
            --arg sha "$EXPECTED_SHA" \
            '{tag: $tag, expectedSha256: $sha}')"

          resp="$(curl -fsSL \
            --max-time 120 \
            --retry 2 \
            --retry-connrefused \
            -X POST \
            -H "Authorization: Bearer $SYNC_SECRET" \
            -H "Content-Type: application/json" \
            https://api.m4christ.net/api/internal/app-release/sync \
            -d "$req_body")"

          echo "Sync response: $resp"
          version_name="$(echo "$resp" | jq -er '.versionName')"
          apk_name="$(echo "$resp" | jq -er '.apkName')"
          {
            echo "version_name=$version_name"
            echo "apk_name=$apk_name"
          } >> "$GITHUB_OUTPUT"

      - name: Verify live CDN & website endpoints
        run: |
          set -euo pipefail
          apk_name="${{ steps.sync.outputs.apk_name }}"
          expected_ver="${{ steps.sync.outputs.version_name }}"

          # 1. Verify direct CDN origin serves the new version.json & APK immediately
          cdn_ver="$(curl -fsSL "https://video.m4christ.net/app/version.json?t=$(date +%s)" | jq -er '.android.latestVersionName')"
          if [[ "$cdn_ver" != "$expected_ver" ]]; then
            echo "::error::video.m4christ.net version mismatch: expected $expected_ver, got $cdn_ver"
            exit 1
          fi

          # 2. Verify www.m4christ.net 307 redirect -> 200 binary APK response
          curl -fsSLI "https://www.m4christ.net/app/$apk_name" | grep -i "application/vnd.android.package-archive"
```

---

### 5.2 Outbound Pull Handler in Go `api/` (`api/app_release_sync.go` & `kube/api/api.yaml`)

#### Kubernetes Manifest Additions (`kube/api/api.yaml`)
Mount `/mnt/data/m4christ-video/app` (shared with `nginx-video`'s `/var/www/videos/app`) and inject the two secrets:

```yaml
          env:
            - name: PORT
              value: "8081"
            - name: YOUTUBE_HOST
              value: "http://m4christ-youtube:8080"
            - name: APP_RELEASE_DIR
              value: "/data/app"
            - name: NGINX_VIDEO_INTERNAL_URL
              value: "http://nginx-video-service"
            - name: APP_RELEASE_SYNC_SECRET
              valueFrom:
                secretKeyRef:
                  name: app-release-sync-secret
                  key: sync-secret
            - name: GITHUB_APPS_RELEASE_READ_TOKEN
              valueFrom:
                secretKeyRef:
                  name: app-release-sync-secret
                  key: github-read-token
          volumeMounts:
            - name: app-releases
              mountPath: /data/app
      volumes:
        - name: app-releases
          hostPath:
            path: /mnt/data/m4christ-video/app
            type: DirectoryOrCreate
```

#### Handler Contract & Security Guardrails (`POST /api/internal/app-release/sync`)
1. **Constant-Time Auth Check:** Verify `Authorization: Bearer <token>` against `APP_RELEASE_SYNC_SECRET` using `crypto/subtle.ConstantTimeCompare` (reject with `401` if unset or mismatched; omit from public Swagger UI).
2. **SSRF-Proof Input Validation:** Accept only `{ "tag": "v1.0.2", "expectedSha256": "..." }` where `tag` matches `^v[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?$`. Hardcode the upstream GitHub repo (`https://api.github.com/repos/lijamie98/m4christ-apps/releases/tags/<tag>`) so arbitrary URLs can never be passed.
3. **Concurrency Lock:** Guard with an in-process `sync.Mutex` (`TryLock` -> `409 Conflict` if another sync is running).
4. **32 KB Streaming Download (< 100 KB Heap Overhead):**
   - Fetch release JSON from GitHub API using `GITHUB_APPS_RELEASE_READ_TOKEN`.
   - Locate `version.json` asset ID and `m4christ-app-<versionName>.apk` asset ID (excluding `-play-`).
   - Download `version.json` (< 4 KB), parse `.android.sha256`, `.android.latestVersionName`, `.android.latestVersionCode`, and verify against `expectedSha256` (if provided).
   - Stream `.apk` asset (`Accept: application/octet-stream`, following GitHub's `302` to `objects.githubusercontent.com`) into `/data/app/.m4christ-app-<ver>.apk.tmp` via `io.CopyBuffer` (32 KB buffer) feeding `sha256.New()`.
   - If computed SHA-256 != `version.json`'s `.android.sha256`, remove `.tmp` and abort with `422 Unprocessable Entity`.
5. **Atomic Promotion Order (APK First, Manifest Last):**
   - `apkTmpFile.Sync()` -> `os.Rename(apkTmpPath, "/data/app/m4christ-app-<ver>.apk")`.
   - Verify internal `HEAD http://nginx-video-service/app/m4christ-app-<ver>.apk` returns `200 OK`.
   - Rewrite `.android.fallbackApkUrl = "https://video.m4christ.net/app/m4christ-app-<ver>.apk"` and `.android.releasePageUrl = "https://www.m4christ.net/app"`, write `/data/app/.version.json.tmp`, `Sync()`, and `os.Rename` to `/data/app/version.json`.
   - Clear in-memory TTL cache for `GET /api/app/version`.
6. **Retention Hygiene:** List `m4christ-app-*.apk` in `/data/app/`, sort by modification time (always protecting the active `m4christ-app-<ver>.apk`), and delete files beyond the **newest 3 versions** (~13 MB disk cap).

---

## 6. Secrets & Least-Privilege Permissions Matrix

| Secret Name | Stored Where | Value / Scope | Purpose |
| :--- | :--- | :--- | :--- |
| `M4CHRIST_V2_DISPATCH_TOKEN` | GitHub Actions Secret in `lijamie98/m4christ-apps` | Fine-grained GitHub PAT scoped **only** to `lijamie98/m4christ-v2` with **`Contents: Read & Write`** | Allows `m4christ-apps` release workflow to call `POST /repos/lijamie98/m4christ-v2/dispatches`. |
| `APP_RELEASE_SYNC_SECRET` | GitHub Actions Secret in `lijamie98/m4christ-v2` **AND** K8s Secret `app-release-sync-secret` (`prod`) | `openssl rand -hex 32` (256-bit random token) | Authenticates `m4christ-v2` workflow calls to `POST https://api.m4christ.net/api/internal/app-release/sync`. |
| `GITHUB_APPS_RELEASE_READ_TOKEN` | K8s Secret `app-release-sync-secret` (`prod`) | Fine-grained GitHub PAT scoped **only** to `lijamie98/m4christ-apps` with **`Contents: Read-only`** | Allows `m4christ-v2` Go `api` pod to pull `.apk` + `version.json` assets outbound from private `m4christ-apps` releases. |

---

## 7. Failure Modes, Retries & Rollback Procedure

- **Incomplete or Corrupt Release Published:** Caught in `m4christ-apps` Step 1 (`verify`) before `m4christ-v2` is even triggered; production `version.json` remains untouched.
- **Transient Network Drop During Server Pull:** `.apk.tmp` is deleted on error/mismatch; `os.Rename` never runs; existing `version.json` and `.apk` continue serving uninterrupted. Clicking **Re-run failed jobs** in `m4christ-v2` Actions (or running `workflow_dispatch` with `tag: vX.Y.Z`) cleanly retries idempotently.
- **1-Click Rollback:** Run **Sync Android App Release to Production** (`workflow_dispatch`) in `m4christ-v2` with an earlier tag (e.g., `v1.0.1`). Note: Android devices already upgraded to `versionCode = 3` will simply treat `versionCode = 2` as `UpToDate` without crashing, while devices still on `versionCode <= 1` will receive `v1.0.1`.

---

## 8. Implementation Checklist

### In `lijamie98/m4christ-apps`
- [ ] Configure `M4CHRIST_V2_DISPATCH_TOKEN` repository secret in `lijamie98/m4christ-apps`.
- [ ] Add `.github/workflows/dispatch-release-to-server.yml` (`on: release: [published]` + `workflow_dispatch`).
- [ ] Test via `workflow_dispatch` with `tag: v1.0.2` once `m4christ-v2` pull endpoint is deployed.

### In `lijamie98/m4christ-v2`
- [ ] Create Kubernetes secret `app-release-sync-secret` in `namespace: prod` (`sync-secret` + `github-read-token`) and add `just kube update-app-release-secret` helper in `kube/justfile`.
- [ ] Mount `/mnt/data/m4christ-video/app` (`DirectoryOrCreate`) on `api` in `kube/api/api.yaml` and configure `/app/*` locations on `kube/nginx-video/nginx.conf` (per `m4christ-v2#26`).
- [ ] Implement `POST /api/internal/app-release/sync` (streaming download, SHA-256 verification, atomic `.apk` -> `version.json` swap, N=3 retention) + Go unit tests (`api/app_release_sync_test.go`).
- [ ] Configure `APP_RELEASE_SYNC_SECRET` in `lijamie98/m4christ-v2` Actions Secrets and add `.github/workflows/sync-android-release.yml`.
- [ ] Trigger end-to-end test using `v1.0.2` and verify `https://www.m4christ.net/app/version.json` and `https://www.m4christ.net/app/m4christ-app-1.0.2.apk`.
