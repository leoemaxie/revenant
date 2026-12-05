# Revenant

[![CI](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml/badge.svg)](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)

Revenant watches a folder of notes and warns you when a sync tool silently replaces newer text with
older text, empties a note, or deletes it. You can then restore the lost text or merge it back in.

> **Status: early development.** The detection engine and desktop adapters are tested. The Android
> app builds but has not been run on a device yet. See [Project status](#project-status).

## Contents

- [Why Revenant](#why-revenant)
- [Features](#features)
- [How it works](#how-it-works)
- [Getting started](#getting-started)
- [Usage](#usage)
- [Project layout](#project-layout)
- [Project status](#project-status)
- [Limitations](#limitations)
- [Contributing](#contributing)
- [Security](#security)
- [License](#license)

## Why Revenant

If you keep notes as plain files and sync them across a phone, a laptop and a tablet, you have
probably lost text without seeing an error. A device that was offline comes back and its older copy
wins. Two devices save at once and one edit disappears. Nothing warns you, and you notice weeks later
when you look for a paragraph that is gone.

Revenant keeps a short local history of every file in the folder and flags the moment a file changes
in a way that looks like lost work. It shows exactly which lines were lost.

## Features

- Detects stale versions coming back, newer edits overwritten by older ones, notes emptied, large
  deletions, and notes that vanished.
- Explains each finding with plain evidence, such as "the new content is identical to a version from
  3 saves ago".
- Restores the overwritten version, or three way merges it with the incoming one. Conflicts are
  marked inside the file so nothing is silently dropped.
- Never flags its own restores.
- Runs on desktop (JVM) and Android from one shared Kotlin codebase.

## How it works

The engine in `core/` is common Kotlin with no dependencies. It hashes each file with SHA-256,
compares new content with stored revisions using a Myers line diff, gathers plain signals, and
classifies them with a fixed rule table. See [`docs/detection.md`](docs/detection.md).

There is no model in the detection path. Every finding can be explained line by line.

Platform code only lists and writes files. The engine never touches the file system, the clock or
the network. See [`docs/architecture.md`](docs/architecture.md) and the
[architecture decision records](docs/adr).

## Getting started

### Requirements

| Tool | Version | Needed for |
| --- | --- | --- |
| JDK | 21 | All builds |
| Android SDK | Platform 37 | Android app only |

The Gradle wrapper is included and downloads Gradle 9.6.0 on first use. For the Android app, set
`sdk.dir` in `local.properties` or set `ANDROID_HOME`.

### Build and test

```bash
./gradlew ktlintCheck                                       # style
./gradlew :core:jvmTest :ui:desktopTest :apps:desktop:test  # tests
```

On Windows, use `gradlew.bat` in place of `./gradlew`.

### Run

```bash
./gradlew :apps:desktop:run              # desktop app
./gradlew :apps:android:installDebug     # Android device or emulator
```

## Usage

1. Start the app and choose the folder your notes live in.
2. Keep working. Revenant scans the folder every four seconds by default.
3. When a file changes in a suspicious way, a finding appears with the evidence.
4. Open the finding, compare the lines, then restore the old version or merge it with the new one.

## Project layout

| Path | Role |
| --- | --- |
| `core/` | Detection engine, diff, merge, SHA-256, store codec, simulator. Common Kotlin, no dependencies. |
| `ui/` | Compose Multiplatform screens and controllers. |
| `apps/desktop/` | Desktop entry point and file system vault. |
| `apps/android/` | Android entry point and Storage Access Framework vault. |
| `apps/web/` | Browser Playground. Currently disabled in the build. |
| `docs/` | Architecture, detection rules and decision records. |

Dependencies point one way: `apps` to `ui` to `core`.

## Project status

| Area | State |
| --- | --- |
| Engine (`core`) | Tested on the JVM. |
| Controllers (`ui`) | Tested on the JVM. |
| Desktop file adapters | Tested on the JVM, including a restore on a real temporary folder. |
| Compose screens | Compile for desktop and Android. Not yet exercised by hand. |
| Android app | Debug build compiles. Not yet run on a device or emulator. |
| Web Playground | Disabled. Restore the `wasmJs` targets in `core` and `ui` and include `:apps:web` in `settings.gradle.kts` to use it. |

Continuous integration runs style checks and the JVM tests on every push and pull request.

## Limitations

- Revenant is not a backup and does not replace your sync tool.
- It sees changes only when it scans. A loss repaired between scans is invisible.
- It does not read binary files or files over 1 MiB.
- On Android, writing through the Storage Access Framework is not atomic.
- It has not been tested against real sync tools. The scenarios simulate a last writer wins sync.
- iOS is not supported yet.

## Contributing

Contributions are welcome. Read [`CONTRIBUTING.md`](CONTRIBUTING.md) first. Contributors and coding
agents should also read [`AGENTS.md`](AGENTS.md) for the architecture rules.

## Security

Report vulnerabilities privately. See [`SECURITY.md`](SECURITY.md).

## License

Released under the [MIT License](LICENSE).
