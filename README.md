# Revenant

[![CI](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml/badge.svg)](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)

Revenant watches a folder of notes and warns you when a sync tool silently replaces newer text with
older text, empties a note, deletes it, or leaves a conflict copy behind. You can then restore the
lost text, merge it back in, or bring back only the blocks you want.

> **Status: early development.** The engine, the desktop and Android apps and the command line
> tool build and run. Some tests and the integration harness have not been run yet. See [Project status](#project-status).

## Contents

- [Why Revenant](#why-revenant)
- [Features](#features)
- [How it works](#how-it-works)
- [Getting started](#getting-started)
- [Trying it out](#trying-it-out)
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

Commands are given for Windows (PowerShell) and for macOS or Linux (bash). On Windows, run
`.\gradlew.bat` where this page says `./gradlew`.

### 1. Install the tools

| Tool | Version | Needed for |
| --- | --- | --- |
| Git | Any recent | Cloning |
| JDK | 21 (Temurin or similar) | Every build |
| Android Studio or the Android command line tools | Current | Android app only |
| Android SDK Platform | 37.2 | Android app only |
| Docker, curl, jq | Any recent | Syncthing integration tests only |

Check the JDK with `java -version`. It must print 21. If another version is the default, set
`JAVA_HOME` to a JDK 21 before running Gradle:

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21"   # Windows
```

```bash
export JAVA_HOME=/path/to/jdk-21                              # macOS or Linux
```

The Gradle wrapper is committed. It downloads Gradle 9.6.0 and the dependencies on first use, so the
first build needs internet access and takes several minutes.

### 2. Get the code

```bash
git clone https://github.com/leoemaxie/revenant.git
cd revenant
```

### 3. Check that it builds

```bash
./gradlew ktlintCheck
./gradlew :core:jvmTest :presentation:jvmTest :ui:desktopTest :adapters:jvm-files:test :apps:desktop:test :apps:cli:test
```

### 4. Run on each target

**Desktop (Windows, macOS, Linux).** Needs only the JDK.

```bash
./gradlew :apps:desktop:run
```

A window titled Revenant opens. It has only been used on Windows so far. macOS and Linux build from
the same code but are untested.

To build an installer for the system you are on (MSI on Windows, DMG on macOS, DEB on Linux):

```bash
./gradlew :apps:desktop:packageDistributionForCurrentOS
```

The installer is written under `apps/desktop/build/compose/binaries/main/`. Installers are unsigned,
so Windows SmartScreen or macOS Gatekeeper will warn before the first start.

**Android.** Needs Android Studio (or the SDK command line tools) with Platform 37.2.

1. Open the project folder in Android Studio and let Gradle sync. Android Studio writes `sdk.dir`
   to `local.properties`. Without Android Studio, create `local.properties` with
   `sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk` (adjust the path) or set `ANDROID_HOME`.
2. Start an emulator (Android 8.0, API 26, or newer; Android 12 or newer shows the system colors),
   or connect a phone with USB debugging on.
3. Install and start the app:

   ```bash
   ./gradlew :apps:android:installDebug
   ```

   Or run the Android app configuration from Android Studio.
4. To only build the APK, run `./gradlew :apps:android:assembleDebug`. It is written to
   `apps/android/build/outputs/apk/debug/`. Copy it to a phone and open it, allowing installs from
   your file manager when asked.

**Command line tool (any system with JDK 21).**

```bash
./gradlew :apps:cli:installDist
apps/cli/build/install/revenant/bin/revenant --version
```

On Windows the launcher is `apps\cli\build\install\revenant\bin\revenant.bat`. See
[`apps/cli/README.md`](apps/cli/README.md) for every command.

**Not supported.** iOS is not supported. The web Playground is switched off, see
[Project status](#project-status).

## Trying it out

To see Revenant react without risking real notes, point it at a scratch folder and cause the
losses by hand.

### A. The built in demo (no folder needed)

1. Start the desktop app. On first run the walkthrough plays a real overwrite on simulated devices:
   press **Next**, then the play button for each step. If you skipped it, open **Playground** in
   the sidebar instead.
2. Play the steps in order, or press **Replay**, and read the evidence Revenant shows for each.

### B. A real stale version coming back (desktop app)

Create a folder with one note and keep it open in your file manager.

```powershell
mkdir $HOME\revenant-demo; cd $HOME\revenant-demo      # Windows
"first draft" | Set-Content plan.md
```

```bash
mkdir ~/revenant-demo && cd ~/revenant-demo            # macOS or Linux
echo "first draft" > plan.md
```

1. In the app, choose the `revenant-demo` folder (**Choose your notes folder** in the walkthrough,
   **Choose folder** on My notes, or Settings, **Choose another folder**). The scan runs every four seconds.
2. Add lines and wait one scan so Revenant stores the new version.

   ```powershell
   "first draft`nsecond idea`nthird idea" | Set-Content plan.md      # Windows
   ```

   ```bash
   printf 'first draft\nsecond idea\nthird idea\n' > plan.md          # macOS or Linux
   ```
3. Put the old text back, as a sync tool would when an older copy wins.

   ```powershell
   "first draft" | Set-Content plan.md      # Windows
   ```

   ```bash
   echo "first draft" > plan.md             # macOS or Linux
   ```
4. Within a few seconds **My notes** shows **A stale version came back** with a badge count. Open
   it to see the two lost lines marked in red, then press **Restore**. The file is written back and
   the finding is marked Restored. **Merge both** and **Choose blocks** are the other fixes.
5. Try the other kinds in the same folder:
   - Empty a note (`"" | Set-Content plan.md`, or `: > plan.md`) for **The note was emptied**.
   - Delete a note for **The note vanished**.
   - Copy a note to `plan.sync-conflict-20260101-101500-ABCDEF1.md` with extra text for **A sync
     conflict left a copy**, then use **Merge into original**.
6. Other screens: **All notes** (timeline of every version), **Health** (how often and when), and
   **Settings** (scan interval, notification level, file types, encryption). Press `F1` or `?` for
   keyboard shortcuts. Resize the window to see the layout change between sidebar, rail and bottom
   navigation.

### C. The same thing from the command line

```bash
cd ~/revenant-demo                                   # or $HOME\revenant-demo
REVENANT=/path/to/revenant/apps/cli/build/install/revenant/bin/revenant
$REVENANT scan .                                     # records the first version
printf 'first draft\nsecond idea\n' > plan.md; $REVENANT scan .
echo "first draft" > plan.md; $REVENANT scan . --json   # reports the stale version, exit code 1
$REVENANT findings .                                 # lists it with its id
$REVENANT restore . <finding-id> --yes               # writes the lost text back
$REVENANT tui .                                      # or browse and fix it in a full screen interface
```

On Windows use `revenant.bat` and PowerShell syntax for the file writes. The CLI keeps its own
history, separate from the desktop app.

### D. On Android

1. Open the app and choose a folder with **Choose folder**. In an emulator use a folder under
   Documents; copy files in with Android Studio's Device Explorer or Device File Explorer.
2. Allow notifications when asked.
3. Change a note in that folder (edit it in a text editor app, or replace it from Device Explorer),
   then put the old text back. The app scans when it is open and about every 15 minutes in the
   background. To see a result at once, keep the app open: it scans every few seconds.
4. Open the finding and restore it. If you turn on dynamic colors, Settings has **Use system
   colors** to switch between the wallpaper colors and Revenant's own.

### E. Real sync tools (optional)

`bash integration/syncthing/run.sh` runs scenarios against real Syncthing devices in Docker. See
[`docs/integration.md`](docs/integration.md).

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
revenant tui ~/Notes                  # full screen interface: browse, compare and fix findings
```

See [`apps/cli/README.md`](apps/cli/README.md) for every command, the exit codes and the JSON fields.

## Project layout

| Path | Role |
| --- | --- |
| `core/` | Detection engine, diff, merge, SHA-256, store codec, canary, stats, simulator. Common Kotlin, no dependencies. |
| `presentation/` | The vault session, controllers and `PlatformServices`. No Compose, so the app and the terminal interface share it. |
| `ui/` | Compose Multiplatform screens, components and theme. |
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
| Engine (`core`) | Tested on the JVM. Newer roadmap features have tests that have not all been run. |
| Session and controllers (`ui`) | Compile. Some controller tests fail on the first run and are being looked into. |
| Compose screens | Rebuilt on Material 3. They compile for desktop and Android and the desktop app starts. Compose UI tests are being fixed. |
| File adapters, desktop app | Compile and run. Their tests have not been run in full. |
| Command line tool | Builds and runs. |
| Android app | Builds and runs on a device. The background worker has not been checked over a long period. |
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
