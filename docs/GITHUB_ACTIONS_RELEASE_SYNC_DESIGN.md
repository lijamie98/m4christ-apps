# RFC / Design Doc: Automated GitHub Actions Release Trigger & `m4christ-v2` OIDC APK Pull Pipeline

- **Status:** Revised & Producer Workflow Implemented in `m4christ-apps` (Incorporating `m4christ-v2#26` Review Feedback)
- **Date:** 2026-12-27
- **Producer Repo (Mobile Client — Implemented):** `lijamie98/m4christ-apps` (`.github/workflows/dispatch-release-to-server.yml`, `GenerateVersionManifestTask`)
- **Consumer Repo (Server / CDN):** `lijamie98/m4christ-v2` (`youtube/`, `kube/api/api.yaml`, `.github/workflows/sync-android-release.yml`)
- **Related Issues:** `m4christ-v2#26`, `m4christ-v2#27`, `m4christ-apps#2`

---

## 1. Goal & Key Architectural Decisions (Aligned with Review Feedback)

Whenever a new Android release (e.g., `v1.0.2`, `v1.0.3`, `v1.1.0`) is published on **`lijamie98/m4christ-apps`**, GitHub Actions automatically triggers **`lijamie98/m4christ-v2`** to **pull** the signed `.apk` and `version.json` release assets onto `/mnt/data/m4christ-video/app/` (serving `video.m4christ.net` and `www.m4christ.net`).

### Architectural Alignment from `m4christ-v2#26` Review
1. **Webhook Hosted on `m4christ-youtube` (Keeping Go `api/` Stateless & Read-Only):**
   - `m4christ-youtube` (`EXECUTION_MODE=api`, `-Xmx256m`) **already** mounts `/mnt/data/m4christ-video` read-write and owns artifact hygiene/storage (`STORAGE_BACKEND=local|s3` under `RFC 0002`), whereas Go `api/` (`32Mi`) remains 100% stateless and read-only.
   - An **`Exact`-path Kubernetes Ingress rule** on `api.m4christ.net` routes `/api/internal/app-release/sync` directly to `m4christ-youtube:8080`, while all other `/api/*` `Prefix` traffic continues routing to stateless Go `api`.
2. **Two-Hop `repository_dispatch` -> `m4christ-v2` GitHub Actions OIDC JWT:**
   - Because `release: [published]` runs in `m4christ-apps` carry `ref = refs/tags/vX.Y.Z`, `m4christ-apps` validates the release assets and dispatches `POST /repos/lijamie98/m4christ-v2/dispatches` (`event_type: android-app-release` via fine-grained PAT `M4CHRIST_V2_DISPATCH_TOKEN`).
   - `m4christ-v2`'s `.github/workflows/sync-android-release.yml` runs on `refs/heads/main`, mints a short-lived **RS256 OIDC JWT** (`permissions: id-token: write`, `audience: https://api.m4christ.net`), and calls `POST https://api.m4christ.net/api/internal/app-release/sync`.
   - `m4christ-youtube` (`GitHubOidcVerifier.kt`) validates the RS256 JWT against GitHub's JWKS and strictly pins `repository == "lijamie98/m4christ-v2"`, `ref == "refs/heads/main"`, and `job_workflow_ref == "lijamie98/m4christ-v2/.github/workflows/sync-android-release.yml@refs/heads/main"`—requiring **zero static webhook secrets (`APP_RELEASE_SYNC_SECRET` eliminated)**!
3. **`android.apkSizeBytes` & Unknown-Field Preservation:**
   - `GenerateVersionManifestTask` in `m4christ-apps` now emits `android.apkSizeBytes` directly into `version.json` (and `.github/workflows/dispatch-release-to-server.yml` validates it alongside `sha256`).
   - `m4christ-youtube` writes/verifies `android.apkSizeBytes` while mutating `version.json` as a generic `JsonObject` so unknown future keys (e.g. `"ios"` in Phase 2.0) are preserved untouched.

---

## 2. End-to-End Automated Sequence

```mermaid
sequenceDiagram
  autonumber
  actor Maintainer as Maintainer
  participant AppsGH as GitHub Releases & Actions (lijamie98/m4christ-apps)
  participant GHOIDC as GitHub OIDC Provider (token.actions.githubusercontent.com)
  participant Ingress as api.m4christ.net Ingress (Exact path -> m4christ-youtube)
  participant YT as m4christ-youtube Pod (EXECUTION_MODE=api)
  participant Disk as /mnt/data/m4christ-video/app (shared with nginx-video)

  Maintainer->>AppsGH: Publish GitHub Release vX.Y.Z (m4christ-app-X.Y.Z.apk + version.json)
  AppsGH->>AppsGH: Validate tag == latestVersionName, SHA-256 & apkSizeBytes match APK
  AppsGH->>GHOIDC: Request OIDC JWT (aud=https://api.m4christ.net)
  GHOIDC-->>AppsGH: Short-lived RS256 JWT (sub=repo:lijamie98/m4christ-apps:...)
  AppsGH->>Ingress: POST /api/internal/app-release/sync (Bearer <OIDC_JWT>, {tag, expectedSha256})
  Ingress->>YT: Forward Exact /api/internal/app-release/sync
  YT->>GHOIDC: Verify JWT signature (cached JWKS), iss, aud, exp & allowlisted repository
  YT->>AppsGH: Outbound pull: GET release by tag & stream APK + version.json (read-only PAT)
  YT->>Disk: 1. Stream to .apk.tmp -> verify SHA-256 -> atomic rename to m4christ-app-X.Y.Z.apk
  YT->>Disk: 2. Confirm nginx-video-service HTTP 200 -> update apkSizeBytes/URLs (preserve unknown keys) -> atomic rename version.json & prune >3 old APKs
  YT-->>AppsGH: 200 OK {versionName, versionCode, apkName, apkSizeBytes, sha256}
  AppsGH->>Disk: Smoke check https://video.m4christ.net/app/version.json & https://www.m4christ.net/app/<apk>
```

---

## 3. Producer Implementation in `lijamie98/m4christ-apps` (Implemented)

### File: `.github/workflows/dispatch-release-to-server.yml`
- **Triggers:**
  - `release: types: [published]` (skips `draft` and `prerelease` automatically)
  - `workflow_dispatch` with `tag` (e.g. `v1.0.2`) and `verify_public_endpoints` (`true` by default) for manual re-syncs or rollbacks.
- **Permissions:** `contents: read` + `id-token: write` (**zero repository secrets needed**).
- **Pre-flight Validation (`verify` step):**
  1. Enforces tag format `^v[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.]+)?$`.
  2. Downloads `m4christ-app-*.apk` (excluding `*-play-*`) and `version.json` using built-in `GITHUB_TOKEN`.
  3. Asserts `v${latestVersionName} == $INPUT_TAG`, `versionCode > 0`, `sha256sum` matches `.android.sha256`, and `stat -c%s` matches `.android.apkSizeBytes`.
- **OIDC Sync Call (`sync` step):**
  1. Mints OIDC JWT for `OIDC_AUDIENCE` (`vars.M4CHRIST_SYNC_OIDC_AUDIENCE || 'https://api.m4christ.net'`).
  2. Masks token (`::add-mask::`) and `POST`s `{tag, versionName, versionCode, apkName, apkSizeBytes, expectedSha256, sourceRepository, triggeredBy}` to `SYNC_WEBHOOK_URL` (`vars.M4CHRIST_SYNC_WEBHOOK_URL || 'https://api.m4christ.net/api/internal/app-release/sync'`).
- **Live Public Smoke Test:**
  1. Verifies `https://video.m4christ.net/app/version.json` serves the exact `latestVersionName` and `sha256`.
  2. Verifies `https://www.m4christ.net/app/<apkName>` (`307` -> `video.m4christ.net`) returns `200` with `Content-Type: application/vnd.android.package-archive`.

---

## 4. Consumer Specification in `lijamie98/m4christ-v2`

### 4.1 `Exact`-Path Ingress Routing (`kube/api/api.yaml`)

Keep Go `api` owning `/api/*` (`Prefix`), and add a single `Exact` path rule forwarding `/api/internal/app-release/sync` to `m4christ-youtube`:

```yaml
          - path: /api/internal/app-release/sync
            pathType: Exact
            backend:
              service:
                name: m4christ-youtube
                port:
                  number: 8080
          - path: /
            pathType: Prefix
            backend:
              service:
                name: api
                port:
                  number: 8080
```

### 4.2 OIDC JWT Verification & Outbound Pull in `m4christ-youtube` (`youtube/`)

1. **GitHub OIDC JWT Verifier:**
   - Fetch and cache RS256 public keys from `https://token.actions.githubusercontent.com/.well-known/jwks` (e.g., 1-hour TTL with single-refresh on unknown `kid`).
   - Verify signature, `exp`/`nbf` (with 30s clock skew leeway), and exact claims:
     - `iss == "https://token.actions.githubusercontent.com"`
     - `aud == "https://api.m4christ.net"` (configurable via `OIDC_EXPECTED_AUDIENCE`)
     - `repository_owner == "lijamie98"`
     - `repository in setOf("lijamie98/m4christ-apps", "lijamie98/m4christ-v2")`
     - Optional workflow pin: `job_workflow_ref` starts with `"lijamie98/m4christ-apps/.github/workflows/dispatch-release-to-server.yml@"` or `"lijamie98/m4christ-v2/.github/workflows/sync-android-release.yml@"`.
   - Reject unauthenticated/invalid tokens with `401 Unauthorized` / `403 Forbidden`.
2. **SSRF-Proof Input & Concurrency Lock:**
   - Validate `request.tag` against `^v[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?$`.
   - Construct GitHub URL strictly from hardcoded repo `https://api.github.com/repos/lijamie98/m4christ-apps/releases/tags/${tag}`.
   - Guard with a `Mutex.tryLock()` (returning `409 Conflict` if a release sync is already running).
3. **Streaming Pull & SHA-256 / Size Verification:**
   - Authenticate outbound GitHub API calls with `GITHUB_APPS_RELEASE_READ_TOKEN` (K8s `Secret`, `Contents: Read-only` on `lijamie98/m4christ-apps`).
   - Download `version.json` asset, parse as `kotlinx.serialization.json.JsonObject` (preserving unknown fields!), validate `.android.sha256` and `.android.latestVersionName` (`^m4christ-app-...\.apk$` check).
   - Stream `.apk` asset (`Accept: application/octet-stream`) to `/app/data/app/.m4christ-app-${ver}.apk.tmp` while computing SHA-256 and byte count.
   - If computed SHA-256 != `.android.sha256` (or `expectedSha256`), delete `.tmp` and return `422 Unprocessable Entity`.
4. **Atomic Promotion (APK First, `version.json` Last) & Retention:**
   - Atomically move (`Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`) `.apk.tmp` -> `/app/data/app/m4christ-app-${ver}.apk`.
   - Confirm internal `HEAD http://nginx-video-service/app/m4christ-app-${ver}.apk` returns `200 OK`.
   - Update only `android.apkSizeBytes = actualBytes`, `android.fallbackApkUrl = "https://video.m4christ.net/app/m4christ-app-${ver}.apk"`, and `android.releasePageUrl = "https://www.m4christ.net/app"` inside the parsed `JsonObject` (leaving all other root/nested keys intact), write `/app/data/app/.version.json.tmp`, and atomically move to `/app/data/app/version.json`.
   - Retain the newest **3** `m4christ-app-*.apk` files in `/app/data/app/` and delete older ones.

### 4.3 Manual Server-Side Sync / Rollback Workflow in `m4christ-v2` (`.github/workflows/sync-android-release.yml`)

Optional `workflow_dispatch`-only workflow in `lijamie98/m4christ-v2` (also using `permissions: id-token: write` with **zero secrets**) so server maintainers can trigger a manual pull or rollback directly from the `m4christ-v2` Actions tab:

```yaml
name: Sync or Rollback Android App Release

on:
  workflow_dispatch:
    inputs:
      tag:
        description: 'Release tag in lijamie98/m4christ-apps to pull (e.g. v1.0.2)'
        required: true
        type: string

permissions:
  contents: read
  id-token: write

concurrency:
  group: sync-android-release-prod
  cancel-in-progress: false

jobs:
  sync:
    runs-on: ubuntu-latest
    steps:
      - name: Mint GitHub OIDC JWT & trigger m4christ-youtube pull
        run: |
          set -euo pipefail
          oidc_jwt="$(curl -fsSL \
            -H "Authorization: Bearer $ACTIONS_ID_TOKEN_REQUEST_TOKEN" \
            "${ACTIONS_ID_TOKEN_REQUEST_URL}&audience=https%3A%2F%2Fapi.m4christ.net" \
            | jq -er '.value')"
          echo "::add-mask::$oidc_jwt"

          curl -fsSL --max-time 120 -X POST \
            -H "Authorization: Bearer $oidc_jwt" \
            -H "Content-Type: application/json" \
            https://api.m4christ.net/api/internal/app-release/sync \
            -d "$(jq -n --arg tag "${{ inputs.tag }}" '{tag: $tag}')"
```

---

## 5. Secrets & Permissions Summary

| Credential | Stored Where | Scope / Mechanism | Purpose |
| :--- | :--- | :--- | :--- |
| `M4CHRIST_V2_DISPATCH_TOKEN` | GitHub Actions Secret in `lijamie98/m4christ-apps` | Fine-grained GitHub PAT scoped **only** to `lijamie98/m4christ-v2` (`Contents: Read & Write`) | Allows `m4christ-apps` release workflow to trigger `repository_dispatch` (`android-app-release`) on `m4christ-v2`. |
| **GitHub Actions OIDC JWT** | Ephemeral (built into `m4christ-v2` Actions via `id-token: write`) | RS256 JWT signed by GitHub (`aud = https://api.m4christ.net`, pinned to `m4christ-v2` `main`) | Authenticates `m4christ-v2` `sync-android-release.yml` to `POST /api/internal/app-release/sync` with **0 stored webhook secrets**. |
| `GITHUB_APPS_RELEASE_READ_TOKEN` | Kubernetes `Secret` `app-release-sync-secret` (`prod`, mounted on `m4christ-youtube`) | Fine-grained GitHub PAT scoped **only** to `lijamie98/m4christ-apps` (`Contents: Read-only`) | Allows `m4christ-youtube` to download `.apk` and `version.json` assets from private `m4christ-apps` releases. |

---

## 6. Implementation Checklist

### In `lijamie98/m4christ-apps` (Completed)
- [x] Emit `android.apkSizeBytes` + public `video.m4christ.net` / `/app` URLs in `GenerateVersionManifestTask` (`android/app/build.gradle.kts`) and `AndroidVersionInfoDto` (`AppUpdateModels.kt`).
- [x] Add `.github/workflows/dispatch-release-to-server.yml` (`on: release: [published]` + `workflow_dispatch`, SHA-256 & `apkSizeBytes` validation, OIDC JWT webhook call, and live CDN verification).
- [x] Refresh `v1.0.2` GitHub Release assets (`m4christ-app-1.0.2.apk` + `version.json` with `apkSizeBytes`) so `v1.0.2` is ready for the first automated server pull.

### In `lijamie98/m4christ-v2`
- [ ] Create K8s `Secret` with `GITHUB_APPS_RELEASE_READ_TOKEN` (`Contents: Read-only` on `lijamie98/m4christ-apps`) and wire into `kube/m4christ-youtube/m4christ-youtube.yaml`.
- [ ] Add `Exact` `/api/internal/app-release/sync` Ingress rule -> `m4christ-youtube:8080` in `kube/api/api.yaml`.
- [ ] Implement `POST /api/internal/app-release/sync` in `youtube/` (GitHub OIDC JWKS verifier, streaming pull, SHA-256 verification, unknown-key-preserving `version.json` update, atomic `.apk` -> `version.json` promotion, N=3 retention) + JUnit 5 tests.
- [ ] Add `.github/workflows/sync-android-release.yml` (`workflow_dispatch` manual sync/rollback).
- [ ] Run `workflow_dispatch` with `tag: v1.0.2` to verify end-to-end sync.
