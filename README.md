# Revenant

[![CI](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml/badge.svg)](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)

Revenant watches a folder of notes and warns you when a sync tool silently replaces newer text with
older text, empties a note, deletes it, or leaves a conflict copy behind. You can then restore the
lost text, merge it back in, or bring back only the blocks you want.

> **Status: early development.** The features in [`docs/roadmap.md`](docs/roadmap.md) are written
> but not yet built or tested. See [Project status](#project-status).

## Contents

- [Why Revenant](#why-revenant)
- [Features](#features)
- [How it works](#how-it-works)
- [Getting started](#getting-started)
- [Usage](#usage)
- [Command line](#command-line)
- [Project layout](#project-layout)
- [Project status](#project-status)
- [Limitations](#limitations)
- [Contributing](#contributing)
- [Security](#security)
- [License](#license)

## Why Revenant

If you keep notes as plain files and sync them across a phone, a laptop and a tablet, you have
probably lost text without seeing an error. A device that was offline comes back and its older copy
wins. Two devices save at once and one edit disappears, or ends up in a copy nobody opens. Nothing
warns you, and you notice weeks later when you look for a paragraph that is gone.

Revenant keeps a short local history of every file in the folder and flags the moment a file changes
in a way that looks like lost work. It shows exactly which lines were lost.

## Features

- Detects stale versions coming back, newer edits overwritten by older ones, notes emptied, large
  deletions, notes that vanished, and near copies of older versions.
- Finds sync conflict copies from Syncthing, Dropbox, Nextcloud, ownCloud and Obsidian Sync, and
  copies from OneDrive, iCloud Drive and Google Drive that resemble their original. Merge the copy
  into the original, keep one of the two, and the copy is removed.
- An optional canary file per device reveals when the sync tool served older data, before it costs
  a real note.
- Recognises renames and text moved to another note, so refactoring your notes is not reported as
  loss. Markdown tasks reopened, headings lost and front matter dates going backwards count as
  evidence.
- Explains each finding with plain evidence, such as "the new content is identical to a version from
  3 saves ago".
- Restores the overwritten version, three way merges it with the incoming one, or brings back only
  the blocks you choose. Conflicts are marked inside the file so nothing is silently dropped.
- A timeline of every stored version of a note, and a health page that says how often sync lost
  text and when.
- Never flags its own restores, even across a restart.
- Keeps watching with the window closed: in the tray on desktop, in the background on Android, with
  notifications.
- History can be encrypted: always on Android with a Keystore key, with a passphrase on desktop.
- A command line tool with JSON output for scripts and hooks.
- Runs on desktop (JVM) and Android from one shared Kotlin codebase.

## How it works

The engine in `core/` is common Kotlin with no dependencies. It hashes each file with SHA-256,
compares new content with stored revisions using a Myers line diff, gathers plain signals, and
classifies them with a fixed rule table. See [`docs/detection.md`](docs/detection.md).

There is no model in the detection path. Every finding can be explained line by line.

Platform code only lists, writes and deletes files. The engine never touches the file system, the
clock or the network. See [`docs/architecture.md`](docs/architecture.md) and the
[architecture decision records](docs/adr).

## Getting started

### Requirements

| Tool | Version | Needed for |
| --- | --- | --- |
| JDK | 21 | All builds |
| Android SDK | Platform 37 | Android app only |
| Docker, curl, jq | Any recent | Integration tests only |

The Gradle wrapper is included and downloads Gradle 9.6.0 on first use. For the Android app, set
`sdk.dir` in `local.properties` or set `ANDROID_HOME`.

### Build and test

```bash
./gradlew ktlintCheck
./gradlew :core:jvmTest :ui:desktopTest :adapters:jvm-files:test :apps:desktop:test :apps:cli:test
```

On Windows, use `gradlew.bat` in place of `./gradlew`.

### Run

```bash
./gradlew :apps:desktop:run              # desktop app
./gradlew :apps:android:installDebug     # Android device or emulator
./gradlew :apps:cli:installDist          # command line tool in apps/cli/build/install/revenant
```

## Usage

1. Start the app. The first time, a short walkthrough shows a real overwrite on simulated devices.
2. Choose the folder your notes live in. Optionally turn on the canary when Revenant asks.
3. Keep working. Revenant scans the folder every four seconds while the app runs, and keeps
   watching from the tray or in the background when you close it.
4. When a file changes in a suspicious way, a finding appears with the evidence, and a notification
   if you allowed them.
5. Open the finding, compare the lines, then restore, merge, choose blocks, or dismiss it with a
   reason. Press `?` for keyboard shortcuts.

## Command line

```bash
revenant scan ~/Notes --json         # exit code 1 when open findings exist
revenant findings ~/Notes
revenant restore ~/Notes <finding-id> --yes
```

See [`apps/cli/README.md`](apps/cli/README.md) for every command, the exit codes and the JSON fields.

## Project layout

| Path | Role |
| --- | --- |
| `core/` | Detection engine, diff, merge, SHA-256, store codec, canary, stats, simulator. Common Kotlin, no dependencies. |
| `ui/` | Compose Multiplatform screens, the vault session and controllers. |
| `adapters/jvm-files/` | JVM file access shared by the desktop app and the CLI. |
| `apps/desktop/` | Desktop entry point, tray, start at login, history encryption. |
| `apps/android/` | Android entry point, background worker, Storage Access Framework vault. |
| `apps/cli/` | The `revenant` command line tool. |
| `apps/web/` | Browser Playground. Currently disabled in the build. |
| `integration/` | Tests against real Syncthing devices in Docker. |
| `docs/` | Architecture, detection rules, decision records, roadmap and release guide. See [`docs/README.md`](docs/README.md). |

Dependencies point one way: `apps` to `ui` to `core`, and `apps` to `adapters` to `core`.

## Project status

| Area | State |
| --- | --- |
| Engine (`core`) | Tested on the JVM up to commit `7f524cb`. Roadmap features and their tests are written, not yet run. |
| Session and controllers (`ui`) | Rewritten for the roadmap; tests written, not yet run. |
| Compose screens | New screens and Compose UI tests written, not yet compiled. |
| File adapters, desktop app, CLI | Written with tests, not yet compiled. |
| Android app | Background worker, notifications and encryption written, not yet built or run on a device. |
| Integration tests | Syncthing harness written, not yet run. See [`docs/integration.md`](docs/integration.md). |
| Web Playground | Disabled. Restore the `wasmJs` targets in `core` and `ui` and include `:apps:web` in `settings.gradle.kts` to use it. |

Continuous integration runs style checks, the JVM tests, the Android debug build and a coverage
report on every push and pull request. Tags build installers into a draft release.

## Limitations

- Revenant is not a backup and does not replace your sync tool.
- It sees changes only when it scans. A loss repaired between scans is invisible.
- A change that keeps both a file's size and its modified time is seen at the next full read, at
  most 15 scans later.
- It does not read binary files or files over 1 MiB by default.
- On Android, writing through the Storage Access Framework is verified but not atomic.
- On Android, background scans run about every 15 minutes, and Doze can delay them further when
  the phone is idle.
- Conflict copy names follow each tool's published naming and have not yet been checked against
  real conflicts from every tool.
- Desktop installers are unsigned.
- iOS is not supported yet.

## Contributing

Contributions are welcome. Read [`CONTRIBUTING.md`](CONTRIBUTING.md) first. Contributors and coding
agents should also read [`AGENTS.md`](AGENTS.md) for the architecture rules.

## Security

Report vulnerabilities privately. See [`SECURITY.md`](SECURITY.md).

## License

Released under the [MIT License](LICENSE).
