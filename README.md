# Revenant

Revenant catches the ghost that overwrote your note.

If you keep notes as plain files and sync them across a phone, a laptop and a tablet, you have
probably lost text without seeing an error. A device that was offline comes back and its older copy
wins. Two devices save at once and one edit disappears. Nothing warns you, and you notice weeks
later when you look for a paragraph that is gone.

Revenant watches the folder your notes live in, keeps a short local history of every file, and
tells you when a file changed in a way that looks like a sync tool destroying newer work. It shows
exactly which lines were lost, and lets you restore the note or merge the lost lines back in.

## What it does

- Detects stale versions coming back, newer edits overwritten by older ones, notes emptied, large
  deletions, and notes that vanished.
- Explains each finding with plain evidence, such as "the new content is identical to a version from
  3 saves ago" or "the file is older than the version it replaced".
- Restores the overwritten version, or three way merges it with the incoming one. Conflicts are
  marked inside the file so nothing is silently dropped.
- Never flags its own restores.
- Includes a Playground with three narrated sync failures, run by the same engine, so you can see
  the behaviour without touching your notes.

## How it works

The engine in `core/` is written once in common Kotlin with no dependencies, so Android, desktop and
the browser run identical code. It hashes each file with a SHA-256 written in Kotlin, compares new
content with stored revisions using a Myers line diff, gathers plain signals, and classifies them
with a fixed rule table (`docs/detection.md`). Platform code only lists and writes files.

There is no model in the detection path. Every finding can be explained line by line.

## What was measured

Run on the JVM in the authoring environment:

- 52 engine tests pass, including SHA-256 against the FIPS 180-4 vectors and three end to end sync
  scenarios.
- 9 controller tests pass.
- 5 desktop tests pass, including one that overwrites a note in a real temporary folder with a
  stale copy, catches it, and restores it without raising a second finding.
- `scripts/shared-code-report.sh` reports 84.7 percent of non comment Kotlin lines in common code
  (1,977 shared lines, 358 platform lines).

## What it does not do

- It is not a backup and does not replace your sync tool.
- It sees changes only when it scans, every four seconds by default. A loss repaired between scans
  is invisible.
- It does not read binary files or files over 1 MiB.
- On Android, writing through the Storage Access Framework is not atomic.
- The web build, currently disabled, cannot open a folder. It shows the Playground only.
- It has not been tested against real sync tools. The scenarios simulate a last writer wins sync.
- iOS is not supported yet.

## Honest status

The engine, controllers and desktop file adapters were compiled and tested. The Gradle build now
configures for all enabled modules and `ktlintCheck` passes. The Compose screens and the Android app
have not been compiled yet, and the web module is disabled. Expect small first run fixes there.
CI in `.github/workflows/ci.yml` is the first real check.

## Try it

You need JDK 21. The Gradle wrapper is committed and downloads Gradle 9.6.0 on first use. For the
Android app, also install the Android SDK (platform 36) and set `sdk.dir` in `local.properties`.

```
./gradlew :apps:desktop:run                       # desktop app
./gradlew :apps:android:installDebug              # Android device or emulator
./gradlew :core:jvmTest :ui:desktopTest :apps:desktop:test   # tests
./gradlew ktlintCheck                             # style
```

The web Playground is switched off for now. To bring it back, restore the `wasmJs` targets in
`core/build.gradle.kts` and `ui/build.gradle.kts` and include `:apps:web` in `settings.gradle.kts`.

A quick tour:

1. On desktop, choose a folder of notes.
2. Overwrite a note with an older copy and wait four seconds.
3. Open the finding, compare the lines, and merge or restore.

## Project layout

See `docs/architecture.md`. Contributors and coding agents start with `AGENTS.md`.

## Licence

MIT. See `LICENSE`.
