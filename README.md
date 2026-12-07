# Revenant

**Catches the moment a sync tool overwrites your notes, and gets the lost text back.**

[![CI](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml/badge.svg)](https://github.com/leoemaxie/revenant/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org/docs/multiplatform.html)

You keep notes as plain files and sync them between a phone, a laptop and a tablet. One day a device
that was offline comes back, and its older copy of a note replaces the one you edited this morning.
There is no error. You find out weeks later, when you look for a paragraph and it is gone.

Revenant watches the folder, keeps a short local history of every file, and warns you when a file
changes in a way that looks like lost work. It shows exactly which lines were lost. You can restore
them, merge them back in, or bring back only the blocks you want.

- **Finds the loss.** Stale versions coming back, notes emptied or deleted, and conflict copies left
  by Syncthing, Dropbox, Nextcloud, ownCloud, Obsidian Sync, OneDrive, iCloud Drive and Google Drive.
- **Explains it.** Every warning comes with plain evidence, such as "the new content is identical to
  a version from 3 saves ago". There is no model in the detection path.
- **Fixes it safely.** Restore, merge, or pick blocks. Revenant never flags its own changes.
- **Stays private.** Everything stays on your device, and history can be encrypted.

## What it looks like

An older copy of a meeting note replaced the newer one. Revenant flags it, shows the evidence and
the 12 lines that were lost, and offers to put them back.

![Desktop app showing a stale version warning with its evidence and the lost lines](docs/images/desktop-finding.png)

Bring back only some of the lost text by ticking blocks:

![Desktop app listing three lost blocks with a checkbox on each](docs/images/desktop-choose-blocks.png)

The same warning on Android, with the evidence, the lost lines and the fix buttons:

<p>
  <img src="docs/images/android-finding-list.png" alt="Android My notes screen with one high severity warning" width="240">
  <img src="docs/images/android-finding-detail.png" alt="Android warning detail with evidence and lost lines" width="240">
  <img src="docs/images/android-fix-options.png" alt="Android fix buttons: Restore, Merge both, Dismiss and Open timeline" width="240">
</p>

## Run it

| Target | Status | Launch |
| --- | --- | --- |
| Desktop (Windows, macOS, Linux) | Used on Windows. macOS and Linux build from the same code but are untested. | `./gradlew :apps:desktop:run` |
| Android 8.0 or newer | Builds and runs. | `./gradlew :apps:android:installDebug` |
| Command line and terminal interface | Builds and runs on any system with JDK 21. | `./gradlew :apps:cli:installDist` |
| Web Playground | Switched off. See [Project status](#project-status). | |
| iOS | Not supported. | |

The next section has the full steps, including the tools to install first. To see Revenant work in a
minute without a notes folder, start the desktop app and play the built in demo. See
[Try the key features](#try-the-key-features).

## Contents

- [What it looks like](#what-it-looks-like)
- [Install and launch](#install-and-launch)
- [Try the key features](#try-the-key-features)
- [How it works](#how-it-works)
- [Features](#features)
- [Limitations](#limitations)
- [Project layout](#project-layout)
- [Project status](#project-status)
- [Contributing, security and license](#contributing-security-and-license)

## Install and launch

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

The Gradle wrapper is committed. It downloads Gradle and the dependencies on first use, so the first
build needs internet access and takes several minutes.

### 2. Get the code

```bash
git clone https://github.com/leoemaxie/revenant.git
cd revenant
```

### 3. Run on each target

**Desktop (Windows, macOS, Linux).** Needs only the JDK.

```bash
./gradlew :apps:desktop:run
```

A window titled Revenant opens. To build an installer for the system you are on (MSI on Windows, DMG
on macOS, DEB on Linux):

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

**Command line tool and terminal interface (any system with JDK 21).**

```bash
./gradlew :apps:cli:installDist
apps/cli/build/install/revenant/bin/revenant --version
```

On Windows the launcher is `apps\cli\build\install\revenant\bin\revenant.bat`. See
[`apps/cli/README.md`](apps/cli/README.md) for every command, the exit codes and the JSON fields.

### 4. Check the build (optional)

```bash
./gradlew ktlintCheck
./gradlew :core:jvmTest :presentation:jvmTest :ui:desktopTest :adapters:jvm-files:test :apps:desktop:test :apps:cli:test
```

## Try the key features

To see Revenant react without risking real notes, use the built in demo, or point it at a scratch
folder and cause the losses by hand.

### A. The built in demo (no folder needed)

1. Start the desktop app. On first run the walkthrough plays a real overwrite on simulated devices:
   press **Next**, then the play button for each step. If you skipped it, open **Playground** in
   the sidebar instead.
2. Play the steps in order, or press **Replay**, and read the evidence Revenant shows for each.

### B. A real stale version coming back (desktop app)

Create a folder with one note.

```powershell
mkdir $HOME\revenant-demo; cd $HOME\revenant-demo      # Windows
"first draft" | Set-Content plan.md
```

```bash
mkdir ~/revenant-demo && cd ~/revenant-demo            # macOS or Linux
echo "first draft" > plan.md
```

1. In the app, choose the `revenant-demo` folder (**Choose your notes folder** in the walkthrough,
   **Choose folder** on My notes, or Settings, **Choose another folder**). The scan runs every four
   seconds.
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
6. Other screens: **All notes** (every stored version of a note), **Health** (how often sync lost
   text, and when), and **Settings** (scan interval, notifications, file types, encryption). Press
   `F1` or `?` for keyboard shortcuts. Resize the window to see the layout change between sidebar,
   rail and bottom navigation.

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

On Windows use `revenant.bat` and PowerShell syntax for the file writes. The command line tool keeps
its own history, separate from the desktop app.

### D. On Android

1. Open the app and choose a folder with **Choose folder**. In an emulator use a folder under
   Documents; copy files in with Android Studio's Device Explorer or Device File Explorer.
2. Allow notifications when asked.
3. Change a note in that folder (edit it in a text editor app, or replace it from Device Explorer),
   then put the old text back. The app scans every few seconds while it is open, and about every 15
   minutes in the background.
4. Open the finding and restore it. On Android 12 or newer, Settings has **Use system colors** to
   switch between the wallpaper colors and Revenant's own.

### E. Real sync tools (optional)

`bash integration/syncthing/run.sh` runs scenarios against real Syncthing devices in Docker. See
[`docs/integration.md`](docs/integration.md).

## How it works

The engine in `core/` is common Kotlin with no dependencies. It hashes each file with SHA-256,
compares new content with stored revisions using a Myers line diff, gathers plain signals, and
classifies them with a fixed rule table. See [`docs/detection.md`](docs/detection.md).

There is no model in the detection path, so every finding can be explained line by line. The engine
never touches the file system, the clock or the network. Platform code lists, writes and deletes
files for it. See [`docs/architecture.md`](docs/architecture.md) and the
[architecture decision records](docs/adr).

## Features

- Detects stale versions, newer edits overwritten by older ones, emptied notes, large deletions,
  vanished notes, and near copies of older versions.
- Finds sync conflict copies and merges them back into the original.
- Recognises renames and text moved to another note, so reorganising notes is not reported as loss.
  Reopened Markdown tasks, lost headings and front matter dates that go backwards count as evidence.
- An optional canary file, one per device, shows when the sync tool served older data before it
  costs a real note. Each device updates its own counter, and a counter that goes backwards is the
  signal.
- A timeline of every stored version of a note, and a health page.
- Keeps watching with the window closed: in the tray on desktop, in the background on Android, with
  notifications.
- History can be encrypted: always on Android with a Keystore key, with a passphrase on desktop.
- A command line tool with JSON output for scripts and hooks, and a full screen terminal interface.

## Limitations

- Revenant is not a backup and does not replace your sync tool.
- It sees changes only when it scans. A loss repaired between scans is invisible.
- A change that keeps both a file's size and its modified time is seen at the next full read, at
  most 15 scans later.
- It does not read binary files or files over 1 MiB by default.
- On Android, background scans run about every 15 minutes, and Doze can delay them further when
  the phone is idle. Writing through the Storage Access Framework is verified but not atomic.
- Conflict copy names follow each tool's published naming and have not yet been checked against
  real conflicts from every tool.
- Desktop installers are unsigned.
- iOS is not supported.

## Project layout

| Path | Role |
| --- | --- |
| `core/` | Detection engine, diff, merge, SHA-256, store codec, canary, stats, simulator. Common Kotlin, no dependencies. |
| `presentation/` | The vault session, controllers and `PlatformServices`. No Compose, so the app and the terminal interface share it. |
| `ui/` | Compose Multiplatform screens, components and theme. |
| `adapters/jvm-files/` | JVM file access shared by the desktop app and the command line tool. |
| `apps/desktop/` | Desktop entry point, tray, start at login, history encryption. |
| `apps/android/` | Android entry point, background worker, Storage Access Framework vault. |
| `apps/cli/` | The `revenant` command line tool and terminal interface. |
| `apps/web/` | Browser Playground. Currently disabled in the build. |
| `integration/` | Tests against real Syncthing devices in Docker. |
| `docs/` | Architecture, detection rules, decision records, roadmap and release guide. See [`docs/README.md`](docs/README.md). |

Dependencies point one way: `apps` to `ui` to `presentation` to `core`, and `apps` to `adapters` to
`core`.

## Project status

Early development. Continuous integration runs style checks, the JVM tests, the Android debug build
and a coverage report on every push and pull request. The badge at the top shows the current result.
Tags build installers into a draft release.

Two parts are outside that:

| Area | State |
| --- | --- |
| Integration tests | The Syncthing harness runs by hand and needs Docker. See [`docs/integration.md`](docs/integration.md). |
| Web Playground | Disabled. Restore the `wasmJs` targets in `core`, `presentation` and `ui` and include `:apps:web` in `settings.gradle.kts` to use it. |

## Contributing, security and license

Contributions are welcome. Read [`CONTRIBUTING.md`](CONTRIBUTING.md) first. Contributors and coding
agents should also read [`AGENTS.md`](AGENTS.md) for the architecture rules. Report vulnerabilities
privately, see [`SECURITY.md`](SECURITY.md). Released under the [MIT License](LICENSE).
