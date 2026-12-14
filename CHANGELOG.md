# Changelog

All notable changes to this project are documented in this file.

## 1.2.1.0+26.4 - 14/12/2026

### Added

- Updated support for Minecraft 26.4.
- Added optional 5-field `cron` expressions and IANA `timezone` support per backup type in `automaticSchedule` (with config load/reload validation, DST handling, skipped missed runs, config UI fields, and wall-clock display in `/jeb next`).

### Fixed

- Fixed large remote S3 backups failing with `Read timed out` on Backblaze B2. S3 archives are now uploaded straight to their final name instead of being copied from a temporary one.
- S3 copies over 100 MB (e.g. renaming a remote backup) now use multipart copy in 100 MB parts.

## 1.2.0.11+26.3 - 24/11/2026

### Added

- Added Anvil region integrity validation (`McaIntegrityValidator`) that verifies sector allocation bounds, payload lengths, and cross-references chunk table indices against internal NBT coordinates (`xPos`/`zPos` for terrain chunks and `Position` for entity chunks).

### Fixed

- Fixed misplaced chunk records and structure corruption caused by concurrent chunk saving during live backups: world chunk storage (`chunkMap`) and point-of-interest storage (`poiManager`) are now fully synchronized and flushed before freezing and reading world files.
- Backups containing mismatched chunk coordinates or corrupted MCA sectors are now detected and rejected during backup creation and restore staging under `STRICT` integrity mode, preventing corrupted archives from overwriting world structures after a restore.
- Allowed unpadded trailing sectors in live `.mca` region files during integrity validation.
- Root backup metadata entries (`justenoughbackups.data`, `manifest.json`, `justenoughbackups-status.json`, and `summary.txt`) are now excluded during world snapshotting, preventing manually unzipped archives in world directories from polluting subsequent backups.
- In-game restore verification now ignores mod metadata files and current `excludedPaths` when validating restored snapshots, allowing existing backups to be restored cleanly even after config exclusion changes.
- Restore integrity mode now prioritizes the active server configuration (`BackupConfig.integrityMode`), allowing `VERY_PERMISSIVE` mode to be applied during recovery of backups created under `STRICT` mode.
- Offloaded blocking backup listing, UI actions, `/jeb list`, `/jeb restore` tab completion, and startup backup checks off the main server thread to prevent server tick freezes and watchdog crashes.
- Moved remote backup MCA integrity validation before upload/publication so corrupted worlds are rejected before uploading, and ensured `PERMISSIVE` MCA warnings are broadcast consistently.
- Fixed cycle detection for `baseBackupId` in retention and local restore chains to prevent infinite loops and `OutOfMemoryError`.
- Fixed `retention.maxTotalSizeMb` eviction in both local and remote retention so oldest unneeded backups are actually evicted when the size cap is exceeded while preserving required dependency chains.
- Released the `BACKUP_RUNNING` lock only after world saving is restored on the server thread, preventing concurrent backup overlap and permanently disabled world saving.
- Routed parallel `DEFLATED` per-file I/O errors through `handleBrokenFile` so `PERMISSIVE` and `VERY_PERMISSIVE` modes work consistently with parallel compression.
- Prevented local backup ID collisions within the same second by appending a short unique suffix, prevented `.jeb-zstd-*.tmp` leaks on worker interruption, and cleaned up local restore staging directories on failure.
- Hardened remote storage: blocked cross-host WebDAV redirect credential leakage, retried transient WebDAV HTTP `408`/`429`/`5xx` errors, fixed `WebDavObjectStore` `HttpClient` leak on invalid URL and avoided buffering arbitrary streams into heap, accurately classified S3 `SdkClientException` retryability, and guarded `Instant.EPOCH` and prefix/segment validation in `RemoteBackupCatalog`.
- Fixed `BackupWatchdog` thread safety, post-stop heartbeat races, and missing activity reporting during MCA validation; fixed `BackupScheduler` thread safety, cascading back-to-back scheduled backups, and shutdown interaction with pending restores.
- Hardened networking, commands, and config persistence: bounded `BackupUiResponsePayload` list size on decode, preserved original failure causes in UI responses, fixed `RestoreProgressTracker` concurrency, fixed `ServerTranslations` placeholder scanning, wrote `justenoughbackups.json` atomically, and rejected non-hex signs in `ConfigColor.parse`.
- Fixed client UI bugs: `UnsupportedOperationException` after "Reset All" when adding excluded paths, 6 integer config fields silently discarding typed values on save, modal input box mouse clicks, phantom inline-rename hitbox and footer click interception, dedicated-server config validation scoping, `BackupProgressHud` thread safety and disconnect cleanup, color slider drag width, `threadCount` reset, lineage jump under active filters, and horizontal cursor scrolling for long config fields.

### Performance

- Skipped the redundant full-world SHA-256 read pass on `FULL` backups and combined directory scanning into a single pass.
- Eliminated triple redundant SHA-256 hashing during restore verification.
- Reused a `ThreadLocal` 64 KB buffer in `WorldSnapshotter.sha256` and switched hex formatting to `HexFormat`.
- Parallelized `.mca` region integrity validation across `BackupThreadPool` and avoided tiny per-chunk channel syscalls for standard region files.
- Parallelized remote catalog sidecar `.json` reads in `RemoteBackupCatalog.list()` and removed redundant ZIP manifest scans in `deleteBackup`.
- Cached HUD layout/text/color snapshots in `BackupPopupRenderer` / `BackupProgressHud`, eliminated per-frame allocations and redundant rebuilds in config and backup management screens, and reduced guide-line draw calls in `PopupPreviewScreen`.

## 1.2.0.10+26.3 - 18/10/2026

### Added

- Configurable backup watchdog timeout (`watchdogTimeoutSeconds`, default: 300 seconds; valid range: 30–86400 seconds).

### Fixed

- Backup watchdog now tracks explicit activity during parallel ZIP writing and backup publication copying, reducing false timeouts during active work.
- Parallel ZIP progress now transitions explicitly into the writing phase instead of relying solely on expected input-byte totals.
- Cross-filesystem backup publication now stages and validates the copied archive before moving it into the final backup path.

## 1.2.0.9+26.3 - 16/10/2026

### Added

- S3-compatible and WebDAV backup storage with bounded streaming uploads, published catalogs, checksums, and remote retention.
- Dedicated "Remote" tab in the in-game configuration screen with provider selection (S3 / WebDAV), connection settings, retry options, and masked credential fields.
- Support for large S3 backups via multipart copy and 5GB partition handling.
- Zstandard compression (`ZSTANDARD`) for ZIP entries with configurable level (`zstdCompressionLevel`, 1–22) and parallel multi-threaded compression support; existing DEFLATED backups remain readable.
- Parallel multi-threaded compression for both DEFLATED and ZSTANDARD modes, with scratch file spilling for large Zstandard entries to bound memory usage.
- Configurable Deflate compression level (`deflateCompressionLevel`, 1–9) for standard DEFLATED backups.
- Configurable per-type minimum age for startup backups (`startupBackupThreshold` for FULL, DIFFERENTIAL, and PARTIAL). A value of `0` preserves the previous behavior.
- Support for setting remote credentials via environment variables (`JEB_S3_ACCESS_KEY_ID`, `JEB_S3_SECRET_ACCESS_KEY`, `JEB_WEBDAV_USERNAME`, `JEB_WEBDAV_PASSWORD`) or server config file.

### Fixed

- Reduced distributed mod JAR size from ~18MB to ~10MB by pruning unused architecture native binaries in `zstd-jni` (retaining standard 64-bit platforms: Windows x64, Linux x64, macOS ARM64/x64) and aligning Netty/Commons dependencies with Minecraft runtime.
- Input fields in configuration and backup management screens now properly lose focus when clicking outside.
- Pressing ESC in the backup management screen now properly closes modal confirmation dialogs (restore and delete modals).
- Prevented integer overflow in progress percentage calculation for backups larger than 2GB.
- Fixed WebDAV remote storage streaming, collection paths, and redirect handling.

## 1.2.0.7+26.3 - 15/09/2026

### Fixed

- Replaced all GLFW key and mouse constants with their `InputConstants` equivalents.

## 1.2.0.6+26.2 - 10/09/2026

### Added

- New backup management screen with improved UI.

### Fixed

- Differential backup base selection now always depend on the latest full backup.


## 1.2.0.5+26.1 - 10/09/2026

### Added

- Updated support for 26.1.x

## 1.2.0.4+26.2 - 02/09/2026

### Added

- New config option `excludeSafetyBackupsFromIncremental` (default: false) to exclude "Old_World restore" safety backups from being used as base for incremental/differential backups.

### Fixed

- Safety backup flag (`isSafetyBackup`) is now properly written and persisted into the backup manifest on disk during restores.
- Requesting an incremental or differential backup when no base backup exists now directly generates the base FULL backup instead of also creating an empty 0-byte backup.
- Partial backups now correctly calculate file changes after a restore: removed `modifiedTime` from content comparison.
- Partial and differential backups now calculate SHA-256 hashes for all files (not just FULL backups), ensuring consistent content comparison across the entire backup chain. This fixes a bug where creating a partial/differential backup after restoring could include or exclude files incorrectly due to inconsistent hash detection between backup types.

## 1.2.0.3+26.2 - 11/08/2026

### Added

- Restore progress popup: the HUD popup now shows real-time progress while extracting the backup chain, staging the world, and creating the safety "Old_World restore" backup.
- Parallel (multi-threaded) world scanning, ZIP compression, and restore extraction, with a new configurable `threadCount` option (1 to max CPU threads).
- New `tempBackupDirectory` config to compress the backup ZIP to a temporary folder and then move it to the backup destination, so only the finished ZIP is transferred when backups are stored on a slow or network drive.
- New progress phases (`COMPRESSING`, `WRITING`) and accurate bytes/percent progress reporting.
- Config screen notice for dedicated servers: only the HUD and Preview settings are editable from the client; server settings are edited on the server's config file.

### Fixed

- Restore now completes reliably: the safety "Old_World restore" backup is created while the server is still running, so it no longer fails with C2ME's `saveAll async` guard, and the world swap is applied when the server stops.
- Fixed restore verification failing on backups created by older builds, whose manifest recorded a stale file size: restore now compares content by SHA-256 only (size differences are ignored) while keeping the structural check (missing/extra files) and the rejection of backups with a damaged status.
- Backup manifests now record the actual bytes written to the ZIP, so a file that changes between the scan and the compression (e.g. player data) no longer invalidates the manifest or blocks a later restore.
- Orphaned restore staging and temporary directories (`.justenoughbackups-staging-*` and `.restore-*`) left behind by interrupted restores are now cleaned up automatically on server start.
- Popup progress now shows the real bytes/percent while running and on completion; fixed the related tooltip error.
- Retention is now applied with the full fresh manifest list after creating a backup, avoiding a stale read.
- `/jeb next` is properly localized and lists each enabled automatic backup type with its remaining time.
- The backup management search box keeps focus and caret position while typing.
- Removed the misleading "Starting backup..." message when a backup creation already failed.
- `/jeb config reload` now reports the per-type automatic schedules instead of the legacy interval setting.

## 1.2.0.2+26.2 - 01/08/2026

### Added

- Independent automatic backup schedules for FULL, DIFFERENTIAL, and PARTIAL backups.

### Changed

- Refactored the `/jeb next` command to show remaining times and execution details for all active backup schedules sorted by proximity.

### Fixed

- Deleting a backup from the UI now refreshes the backup list automatically.

## 1.2.0.1+26.2 - 24/06/2026

### Added

- Support for excluding specific files and folders from backups, including config UI support for managing excluded paths.

## 1.2.0+26.2 - 17/06/2026

## 1.1.2.2+26.1.2 - 02/06/2026

### Fixed

- Backups failing when Minecraft creates temporary `<level<digits>>.dat` files during world saves.
- Server-side-only message translations showing raw translation keys on clients without the mod installed.

## 1.0.11+1.21.11 - 21/05/2026

## 1.0.10+1.21.10 - 21/05/2026

## 1.0.9+1.21.9 - 21/05/2026

## 1.0.8+1.21.8 - 21/05/2026

## 1.0.7+1.21.7 - 21/05/2026

## 1.0.6+1.21.6 - 21/05/2026

## 1.1.2.1+26.1.2 - 20/05/2026

### Added

- Optional `summary.txt` generation inside backup ZIPs with world and backup details.
- Pre-backup disk space validation to prevent creating backups when there is not enough free space.
- Configurable minimum free disk reserve in MB for safer backup creation.
