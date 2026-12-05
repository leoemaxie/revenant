# Architecture

Revenant has three layers with one direction of dependency.

```
apps/*  ->  ui  ->  core
```

## core

Pure Kotlin with no dependencies. It contains:

- `model`: `VaultPath`, `Revision`, `ObservedFile`, `Finding`, `Signal`.
- `hash`: SHA-256 written in common Kotlin and checked against the FIPS 180-4 test vectors.
- `text`: Myers line diff with an edit budget and a coarse fallback, plus a diff3 style merge.
- `detect`: `OverwriteDetector` and `DetectionPolicy`.
- `store`: `RevisionStore` and `StoreCodec`, a length prefixed text format with hash verification.
- `engine`: `RevenantEngine`, which turns scans into findings and findings into restore plans.
- `simulation`: a last writer wins sync simulator and three narrated scenarios.

## ui

Compose Multiplatform screens and the controllers that drive them. Controllers hold state in
`StateFlow` and talk to the platform only through `PlatformServices`, `VaultAccess` and
`SnapshotStorage`. `VaultController` polls the vault, serialises engine work on a single thread,
and applies restores.

## apps

Each app supplies a `PlatformServices` implementation and a launcher. Desktop reads files and
writes atomically through a temporary file. Android uses the Storage Access Framework and cannot
rename atomically.

## Build targets

| Target | Modules | State |
| --- | --- | --- |
| JVM (desktop) | `core`, `ui`, `apps/desktop` | Enabled |
| Android | `core`, `ui`, `apps/android` | Enabled |
| wasmJs (web) | `apps/web` | Disabled |

The web app has no vault and would show the Playground only. It is switched off because the product
needs a real folder to watch. The `wasmJs` targets are commented out in `core/build.gradle.kts` and
`ui/build.gradle.kts`, and `:apps:web` is not included in `settings.gradle.kts`. Restore all three
to bring it back. The engine stays common Kotlin, so no engine change is needed.

## Data flow

1. The controller asks the vault for all watched files.
2. The engine hashes them, compares each against stored history, and records new revisions.
3. The detector returns a finding or nothing. Findings pin the revisions they refer to.
4. The user picks restore or merge. The controller registers the expected write, writes the file,
   and marks the finding resolved.
5. The store snapshot is saved through `SnapshotStorage`.

## Limits

Revenant sees a file only when it polls. A loss that is repaired between two polls is not seen.
Binary files and files over 1 MiB are skipped.
