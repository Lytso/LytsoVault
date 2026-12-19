# LytsoVault

Android password vault forked from **KeePassDX** (`Kunzisoft/KeePassDX`, GPL-3.0) and **KeePassDroid** (`bpellin/keepassdroid`), adding automatic, conflict-safe cloud synchronization directly inside protected app storage.

- **Package ID:** `com.lytso.vault` (`.libre` / `.free`)
- **License:** GPL-3.0 (see `LICENSE` and `LICENSES/`)
- **Author of fork changes:** Lytso

## Supported v1 Cloud Providers

1. **S3-Compatible** (built-in preset for **Cloudflare R2**, plus AWS S3, MinIO, and custom endpoints) — pure-Kotlin AWS SigV4 signing, zero bulky AWS SDK.
2. **WebDAV** (Nextcloud, ownCloud, Synology/NAS) — strict HTTPS by default with explicit opt-in for LAN HTTP.
3. **Google Drive (`drive.file` scope)** — stores vaults in a **visible user-selected folder** (never hidden `appDataFolder`), so desktop KeePassXC opens the exact same `.kdbx`.

## 5 Mandatory Sync Safety Locks

1. **Never blind upload (`If-Match` / `If-None-Match: *`)**
   - S3/R2 and WebDAV send `If-Match: "<etag>"` on every `PUT` (and `If-None-Match: *` on initial create).
   - Google Drive REST v3 tracks `headRevisionId` with a strict pre-flight metadata check right before `PATCH` (plus `If-Match` defense-in-depth), because Drive does not enforce atomic server-side `If-Match`.
2. **Silent merge loop (max 3 attempts)**
   - On HTTP `412 Precondition Failed` (or Drive revision drift), downloads remote into `.tmp`, merges via KeePassDX's `DatabaseKDBXMerger` inside isolated `Database` instances using the unlocked key in memory (preserving parallel entries, keeping older edits in `History`, respecting `DeletedObjects`), and retries `PUT` with the new ETag.
   - If 3 attempts fail (or the vault is locked in background), saves the remote file as `cofre_conflito_<timestamp>.kdbx` in internal conflicts storage and alerts the user.
3. **Atomic disk write**
   - Never overwrites the active vault in place: writes `<target>.tmp`, calls `flush()` + `fsync`, verifies SHA-256 on disk, verifies KeePass magic bytes (`03 D9 A2 9A`), and performs an atomic `rename()`.
4. **Invisible ring buffer of 5 local snapshots**
   - Before every managed save, pull, merge commit, or snapshot restore, archives the active vault into `snap_1.kdbx .. snap_5.kdbx` with SHA-256 metadata. Restorable in one tap from **Settings → Cloud Sync → Snapshots**.
5. **Ghost-deletion lock (`404 Not Found` / trashed)**
   - Never deletes the local vault if the cloud object vanishes. Pauses auto-sync (`REMOTE_MISSING`), alerts the user, and waits for explicit confirmation before re-uploading with `If-None-Match: *`.

## Recommended Cloudflare R2 Setup

1. Create a private R2 bucket.
2. Enable **Object Versioning** (or bucket lifecycle backup policy) with a **30-day expiration lifecycle rule** for noncurrent/old versions.
3. Generate an R2 API Token with **Object Read & Write** scoped to that bucket.
4. In **LytsoVault → Settings → Cloud Sync**:
   - Preset: `Cloudflare R2`
   - Endpoint: `https://<ACCOUNT_ID>.r2.cloudflarestorage.com`
   - Region: `auto`
   - Force path-style URLs: enabled
   - Tap **Check Bucket Versioning** after saving credentials.

## Google Drive Setup (`drive.file`)

Create an OAuth 2.0 Client ID configured with redirect URI:

```
com.lytso.vault:/oauth2redirect
```

Enter the Client ID in **Cloud Sync → Google Drive** and tap **Connect Google Drive**.

## Build & CI

Build and unit tests run automatically via `.github/workflows/lytsovault-ci.yml`:

```bash
./gradlew :app:testLibreDebugUnitTest --tests "com.lytso.vault.cloudsync.*"
./gradlew :app:assembleLibreDebug :app:assembleFreeDebug
```

## Upstream Attribution & GPL-3.0 Compliance

LytsoVault is derived from **KeePassDX** © Jeremy Jamet / Kunzisoft (GPL-3.0) and **KeePassDroid** © Brian Pellin. All original copyright notices and third-party licenses in `LICENSES/` are preserved.
