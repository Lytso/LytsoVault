# LytsoVault

**Pure native, zero-bloat Android KDBX password vault (`com.lytso.vault`) with built-in conflict-safe cloud sync.**

LytsoVault is an independent open-source fork derived from **[KeePassDX](https://github.com/Kunzisoft/KeePassDX)** (GPL-3.0) and **[KeePassDroid](https://github.com/bpellin/keepassdroid)**, rewritten into a lightweight pure Android SDK + minimal C/JNI Argon2id architecture (~321 KB release APK) with zero AndroidX, Material, Kotlin stdlib, OkHttp, Room, or BouncyCastle runtime dependencies.

> **Português (Resumo):** O **LytsoVault** é um cofre de senhas Android open source (licença **GPL-3.0-or-later**), nascido com enorme gratidão a partir da arquitetura e compatibilidade KDBX do **KeePassDX** (`Kunzisoft/KeePassDX`), do **KeePassDroid** (`bpellin/keepassdroid`), da especificação **KeePass** e da referência C do **Argon2**. Todo o código-fonte, incluindo as modificações, permanece público sob a GPL-3.0 — sem garantias e sem vínculo oficial com os projetos originais.

---

## Upstream Attribution & Acknowledgements

First and foremost, genuine thanks go to the authors and maintainers whose open-source engineering made LytsoVault possible:

- **[KeePassDX](https://github.com/Kunzisoft/KeePassDX)** — © Jeremy Jamet / **Kunzisoft** (`GPL-3.0`). Our vault architecture, KDBX compatibility expectations, UX flows, preference model, OTP conventions, and database lifecycle draw directly from KeePassDX's generous open-source work. The preserved direct fork state remains accessible on branch [`legacy-v1.1`](https://github.com/Lytso/LytsoVault/tree/legacy-v1.1) and tag [`v1.1.0`](https://github.com/Lytso/LytsoVault/releases/tag/v1.1.0).
- **[KeePassDroid](https://github.com/bpellin/keepassdroid)** — © Brian Pellin (`GPL-3.0`), the pioneering Android KeePass engine beneath KeePassDX.
- **[KeePass](https://keepass.info/)** — © Dominik Reichl, creator of the `.kdbx` format and reference specification.
- **[Argon2 Reference Implementation](https://github.com/P-H-C/phc-winner-argon2)** — © Daniel Dinu, Dmitry Khovratovich, Jean-Philippe Aumasson, and Samuel Neves (CC0 / Apache-2.0), compiled via NDK C/JNI for fast native Argon2id/Argon2d key derivation.
- Third-party license notices preserved from upstream reside in [`LICENSES/`](LICENSES/).

---

## License, GPL-3.0 Compliance & Legal Notice

This project is licensed under the **GNU General Public License v3.0 or later (`GPL-3.0-or-later`)** — see [`LICENSE`](LICENSE).

To honor the spirit of free software and comply strictly with GPL-3.0:

1. **Full Source Code Availability:** The complete corresponding source code of every LytsoVault release (including native C/JNI Argon2 sources and CI build scripts) is published transparently in this repository.
2. **Same License (Copyleft):** All modifications and additions are distributed strictly under `GPL-3.0-or-later`, preserving all upstream copyright notices in source headers and [`LICENSES/`](LICENSES/).
3. **Clear Fork Identification & Non-Affiliation:** LytsoVault is an **independent community fork** maintained by **Lytso**. It is **not** affiliated with, sponsored by, or officially endorsed by Kunzisoft, KeePassDX, KeePassDroid, or KeePass (Dominik Reichl). All third-party product names and trademarks belong to their respective owners and are referenced solely for attribution and compatibility disclosure.
4. **No Warranty / Limitation of Liability (GPL-3.0 Sections 15 & 16):**  
   *THIS SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE, AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS, COPYRIGHT HOLDERS, OR CONTRIBUTORS BE LIABLE FOR ANY CLAIM, DAMAGES, DATA LOSS, OR OTHER LIABILITY ARISING FROM THE USE OF THIS SOFTWARE. Always keep encrypted offline backups of your `.kdbx` vaults.*

---

## Highlights

- **Single-Variant Zero-Bloat Build:** `com.lytso.vault`, pure Android SDK + minimal C/JNI Argon2id (`~321 KB` release APK, `~523 KB` uncompressed).
- **Lossless Cross-App KDBX Engine:** Full read/write support for **KDBX 3.1 / 4.0 / 4.1** (`AES-256-CBC`, `ChaCha20`, `Twofish-256`, `Argon2id` / `Argon2d` C/JNI, `AES-KDF`, `Salsa20`/`ChaCha20` inner streams, XML v1/v2 keyfiles, attachments, custom icons). Every CI build validates round-trips against **real `libargon2.so`**, **`keepassxc-cli`**, and **`pykeepass`**.
- **Conflict-Safe Cloud Sync (5 Mandatory Safety Locks):**
  1. Never blind upload (`If-Match` / `If-None-Match: *` on S3/R2 & WebDAV; pre-flight `headRevisionId` check on Google Drive `drive.file`).
  2. Silent merge loop (max 3 attempts) on `412` conflicts using UUID + `LastModificationTime` + `DeletedObjects` while preserving superseded versions in `History`; saves a conflict copy on persistent failure.
  3. Atomic disk write (`.tmp` → `flush` → `fsync` → SHA-256 & KeePass magic verification → atomic `rename`).
  4. Rolling ring buffer of **5 local snapshots** (`snap_1.kdbx` .. `snap_5.kdbx`) restorable in one tap.
  5. Ghost-deletion lock (`404 Not Found`): pauses auto-sync and never wipes your local vault.
- **Refined Native UI & Accessibility:**
  - Floating rounded edge sidebar (`☰` + left-edge drag) with safe thumb-zone Lock, Merge, Save Copy, Settings & About; compact anchored `⋮` dropdown popup.
  - Background-on-Back at root (`moveTaskToBack`), never silently auto-saves on Back.
  - **OLED Pure Black** + 5 paired dark / calm matte-light themes, uniform `36dp` Settings icon badges & Inset Grouped section cards.
  - **100% EN / PT-BR** localization with `<plurals>`, localized icon/category arrays, dynamic System language restore, and localized Recycle Bin / Templates display names.
  - Bounded-height multiline inputs with internal scroll + live `▲` / `▼` position indicator.
  - Header long-press (`220ms`) drag-and-drop field reordering clamped strictly inside the fields list rail (cross-app safe via `Entry/CustomData` `lytsovault.field_order`).
  - Recycle Bin safety: *Delete permanently* restricted exclusively inside the Recycle Bin with separated Restore / Delete sheet, confirmation prompts, and live item/entry/group totals.
  - Category & Entry info inspection, didactic numbered History preview with field-level diff, streamlined Templates flow.
  - User Verification (Biometrics / PIN / partial master password: first or last 4–6 characters), `AutofillService`, built-in `Magikeyboard` IME, TOTP / HOTP / Steam Guard, isolated Crash Reporter screen.

---

## Cloud Sync Setup

### Cloudflare R2 (Recommended S3-Compatible)
1. Create a private R2 bucket and enable **Object Versioning** with a **30-day expiration lifecycle rule** for old versions.
2. Create an API Token with **Object Read & Write** scoped to that bucket.
3. Open **Settings → Cloud Sync**, choose preset **Cloudflare R2**, set `https://<ACCOUNT_ID>.r2.cloudflarestorage.com`, region `auto`, force path-style URLs enabled, enter keys (stored in Android Keystore `AES-256-GCM`), and tap **Check Bucket Versioning**.

### WebDAV (Nextcloud / ownCloud / NAS)
Use strict HTTPS (`allow HTTP` exists solely as an explicit opt-in for isolated LAN setups) and an app-specific password/token.

### Google Drive (`drive.file` scope)
Create an OAuth 2.0 Client ID configured with redirect URI:

```text
com.lytso.vault:/oauth2redirect
```

Enter the Client ID in **Settings → Cloud Sync → Google Drive** and connect. Vaults stay in a visible user-chosen folder (never hidden `appDataFolder`), so KeePassXC opens the exact same file.

---

## Building From Source

Requires JDK 17, Android SDK (compileSdk 36), and NDK `25.2.9519653`.

```bash
# Unit tests (crypto, KDBX round-trip, CustomData field order, merge, 5-lock Cloud Sync)
./gradlew :app:testDebugUnitTest

# Build single-variant APKs (com.lytso.vault)
./gradlew :app:assembleDebug :app:assembleRelease
```

Full cross-app interoperability verification (`gcc` `libargon2.so` + `keepassxc-cli` + `pykeepass`), size audit (`SIZE_REPORT.txt`), SHA-256 checksums, and GitHub Releases run automatically in [`.github/workflows/lytsovault-ci.yml`](.github/workflows/lytsovault-ci.yml).

---

## Security Reporting

Do not open public issues containing real passwords, keyfiles, or `.kdbx` dumps. For vulnerabilities, open an issue with minimal redacted reproduction steps (the built-in crash reporter strips vault names, entries, and passwords automatically).

---

*Signed by **Lytso** — distributed under `GPL-3.0-or-later`.*
