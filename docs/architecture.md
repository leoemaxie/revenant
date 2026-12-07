# Architecture

Revenant has three layers with one direction of dependency, plus a JVM file adapter shared by the
desktop app and the command line tool.

```
apps/*  ->  ui        ->  presentation  ->  core
apps/cli ->  presentation  ->  core
apps/*  ->  adapters  ->  core
```

## core

Pure Kotlin with no dependencies. It contains:

- `model`: `VaultPath`, `Revision`, `ObservedFile`, `UnchangedFile`, `Finding`, `Signal`,
  `Resolution`.
- `hash`: SHA-256 written in common Kotlin and checked against the FIPS 180-4 test vectors.
- `text`: Myers line diff with an edit budget and a coarse fallback, a diff3 style merge,
  similarity, hunks for partial restore, and just enough Markdown for evidence.
- `detect`: `OverwriteDetector`, `DetectionPolicy`, `PolicyCodec` and conflict copy patterns.
- `canary`: the canary file format and `CanaryLedger`.
- `store`: `RevisionStore`, expected changes, `StoreCodec` and `SnapshotNames`.
- `engine`: `RevenantEngine`, which turns scans into findings, findings into `RestorePlan`s and
  chosen fixes into `FixAction`s.
- `stats`: `VaultStats` and the health sentences.
- `simulation`: a last writer wins sync simulator and three narrated scenarios.

## presentation

The view logic every front end shares, with no Compose and no platform API. The platform comes in
through `PlatformServices`, `VaultAccess` and `SnapshotStorage`. See
`docs/adr/0006-presentation-module-and-tui.md`.

- `VaultSession` is one open vault: engine, store, policy, settings and persistence behind a mutex,
  so two scans, or a scan and a fix, never run at once. `Sessions` keeps one per vault and platform
  for the whole process, which the Android worker and activity share.
- `VaultController` polls through the session and turns results into screen state and messages.
- `StorePersistence` saves the store as an index and one blob per file.
- `Notifier` decides when to show a notice; `BackgroundScan` runs one scan with no window.
- `SealedSnapshotStorage` frames encryption that the platform supplies.
- `presentation/src/jvmMain/.../testing` holds `FakeVault`, `FakeServices` and `MemoryStorage`, shared
  by the tests of `presentation`, `ui` and the command line tool.

## ui

Compose Multiplatform screens, components and theme, on top of `presentation`. `Appearance` and
`SystemColors` live here because they hold Compose state and Material color schemes.

- Screens: My notes, All notes with the timeline, Health, Playground, Settings, and the first run
  walkthrough.
- Look and layout: Material 3 components in `components/Components.kt`, colors from `Brand` or the
  system's own scheme through `Palette`, and a shell in `App.kt` that picks a bottom bar, a rail or
  a sidebar from the window width. `Metrics` holds the desktop and phone density. On a phone the
  shell draws the only top bar. It names the section, holds scan and pause, and shows a back arrow
  when a screen registers one with `RegisterPhoneBack`. Screens read `LocalPhoneChrome` to drop
  their own title. See `docs/adr/0005-material-3-with-platform-adaptation.md`.

## adapters

`adapters/jvm-files` is plain Kotlin JVM code with no Compose: `FileTreeReader` walks a folder and
skips unchanged files on quick reads, `AtomicFileWriter` writes through a temporary file and an
atomic move and never leaves the root, `FileStateStore` keeps key value state in files,
`InstanceLock` keeps a second process off the same state, and `DeviceIdFile` keeps the random
device id.

## apps

Each app supplies a `PlatformServices` implementation and a launcher. The command line tool does too,
for its terminal interface.

- **Desktop** wraps the adapters, adds a tray, single instance handling, start at login and
  optional passphrase protection of the history.
- **Android** uses the Storage Access Framework, which cannot rename atomically; writes are read
  back and verified instead. A WorkManager worker scans about every 15 minutes. History is sealed
  with an Android Keystore key.
- **CLI** uses the engine and the adapters for its scripted commands, and `presentation` for `revenant tui`, a full screen terminal interface with its own state folder. Terminal input goes through Mordant, in `MordantTerminal` only.

## Build targets

| Target | Modules | State |
| --- | --- | --- |
| JVM (desktop) | `core`, `presentation`, `ui`, `adapters/jvm-files`, `apps/desktop` | Enabled |
| JVM (command line) | `core`, `presentation`, `adapters/jvm-files`, `apps/cli` | Enabled |
| Android | `core`, `presentation`, `ui`, `apps/android` | Enabled |
| wasmJs (web) | `apps/web` | Disabled |

The web app has no vault and would show the Playground only. It is switched off because the product
needs a real folder to watch. The `wasmJs` targets are commented out in `core/build.gradle.kts` and
`ui/build.gradle.kts`, and `:apps:web` is not included in `settings.gradle.kts`. Restore all three
to bring it back. The engine stays common Kotlin, so no engine change is needed.

## Data flow

1. The session asks the vault for its files. A quick read lists files whose size and modified time
   did not change as unchanged without opening them; every 15 scans, or when the engine asks, the
   read is full.
2. The engine hashes them, compares each against stored history, recognises renames and conflict
   copies, records new revisions, and drops losses whose lines moved to other notes.
3. The detector returns a finding or nothing. Findings pin the revisions they refer to.
4. With the canary on, the session reads every device's canary and writes this device's own.
5. The user picks a fix. The engine prepares a `FixAction`; the session registers the expected
   writes and deletes, saves, writes the file, then deletes the copy if the fix removes one. A
   failed write reopens the finding.
6. The store is saved through `SnapshotStorage`, only the parts that changed.
7. New findings at or above the chosen severity produce one notice per scan.

## Store format

`StoreCodec` writes format version 2 and still reads version 1. The header is `revenant-store 2`.
Every record is one line of fields written as `<length>:<value>` and separated by spaces, so values
may contain spaces, newlines, colons and any Unicode text without escaping. An empty field means
absent. An unknown record type fails decoding with the line number.

| Record | Fields | Notes |
| --- | --- | --- |
| `REV` | path, id, hash, observedAt, modifiedAt, text | The hash is checked on load |
| `MISSING` | path | A tracked file that is currently missing |
| `FINDING` | id, path, kind, severity, status, detectedAt, overwrittenId, incomingId, baseId, relatedPath, resolutionReason, resolutionNote, resolvedAt, signalCount, signals..., lostCount, lostLines... | Version 1 has no fields from `relatedPath` to `resolvedAt` |
| `EXPECT` | path, kind, hash, scansWaited | `kind` is `WRITE` or `DELETE`; `hash` is empty for deletes |
| `CANARY` | deviceId, label, highestCounter, lastCounterSeen, lastSeenAt, lastWrittenAt, reportedBelow | One per device |
| `STATS` | count, then key and value pairs | Totals kept from pruned findings |
| `FILE` | path, latestHash, revisionCount | Only in a split index |

Signals are written as `NAME|number|number...`. Signals that carry text, such as moved text
destinations, headings, front matter values, the sync tool name and the canary label, put it after
the numbers as `<length>:<value>` pieces, so it may contain `|`.

### Split storage

`StorePersistence` saves `store:<vaultId>:index` (everything except revisions, plus one `FILE`
record per note) and `store:<vaultId>:file:<first 16 hex of sha256(path)>` (the revisions of one
note). Changed blobs are written first, then the index, then blobs of forgotten notes are deleted.
The index decides which notes exist; a blob it does not list is ignored, and a listed note with no
readable blob loses its history and is reported instead of failing the whole load. A single
snapshot from an older version, `store:<vaultId>`, is migrated on first load and kept as
`store:<vaultId>:v1-backup`.

On disk, `SnapshotNames` maps `store:<vaultId>:<name>` to `store-<vaultId>/<name>.rvn` and other
keys to `<key>.rvn`, with unsafe characters written as `%XX`, so keys can be listed again.

### Other keys

| Key | Holds |
| --- | --- |
| `policy:<vaultId>` | `DetectionPolicy` as `key=value` lines under `revenant-policy 1` |
| `settings:<vaultId>` | `AppSettings` as `key=value` lines under `revenant-settings 1` |
| `notified:<vaultId>` | The last 500 finding ids already notified |
| `last-vault` | The folder to reopen at start |
| `app:walkthrough` | `done` once the first run walkthrough was finished or skipped |

## Encryption at rest

See `docs/adr/0004-encryption-at-rest.md`. Sealed values start with `revenant-sealed 1` and hold
Base64 of `nonce || ciphertext || tag` from AES-256-GCM, with the storage key as associated data.

## Limits

Revenant sees a file only when it scans. A loss that is repaired between two scans is not seen.
Binary files and files over the size cap, 1 MiB by default, are skipped.
