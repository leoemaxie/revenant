# AGENTS.md

Instructions for coding agents and human contributors. Read this before changing code.

## What this project is

Revenant watches a folder of notes, keeps local revision history, and flags when a sync tool
silently replaced newer text with older text, emptied a note, or deleted it. The user can restore
the lost text or three way merge it. It is a Kotlin Multiplatform project with Compose
Multiplatform UI.

## Layout

| Path | Role | Platform APIs allowed |
| --- | --- | --- |
| `core/` | Detection engine, diff, merge, SHA-256, store codec, simulator | No. Common Kotlin only, no dependencies |
| `ui/` | Compose screens, controllers, `PlatformServices` interface | Compose and coroutines only |
| `apps/desktop/` | JVM entry point, file system vault, snapshot files | Yes |
| `apps/android/` | Activity, Storage Access Framework vault | Yes |
| `apps/web/` | wasmJs entry point, Playground only | Yes |
| `scripts/` | Repository tooling | n/a |
| `docs/` | Architecture, detection rules, ADRs | n/a |

## Commands

```
./gradlew :core:jvmTest           # engine tests
./gradlew :ui:desktopTest         # controller tests
./gradlew :apps:desktop:test      # file system adapter tests
./gradlew ktlintCheck             # style, must pass
./gradlew ktlintFormat            # fix style
./gradlew :apps:desktop:run       # launch the desktop app
./gradlew :apps:android:assembleDebug
./gradlew sharedCodeReport        # share of code that is common
```

The web target (`wasmJs`, `:apps:web`) is switched off for now. Restore the targets in
`core/build.gradle.kts` and `ui/build.gradle.kts` and the include in `settings.gradle.kts` to use it.
The wrapper is committed and uses Gradle 9.6.0. Builds need JDK 21.

## Rules

1. Dependency direction is `apps` to `ui` to `core`. Never the reverse.
2. `core` has no dependencies beyond the Kotlin standard library. Do not add one without an ADR.
3. The engine never reads or writes files, the clock, or the network. Platform code passes in
   `ObservedFile` values and the current time, and applies restores itself.
4. Every behaviour change in `core` needs a test in `core/src/commonTest`. Detection changes also
   update `docs/detection.md`.
5. Detection is deterministic code. Do not add model calls to the detection or merge path.
6. Never write to a vault without first registering the expected write with the controller, or
   Revenant will flag its own restore. See `VaultController.apply`.
7. Style is enforced by ktlint with the official Kotlin conventions. Public declarations in
   `core` and `ui` carry KDoc.
8. Versions live in `gradle/libs.versions.toml` only.
9. Prose in docs and UI copy is plain and short. No em dashes.

## Definition of done

Tests pass, `ktlintCheck` passes, docs match behaviour, and the change keeps platform code thin.
If you could not run a build for a platform, say so in the pull request instead of claiming it works.

## Status of verification

The engine, presentation layer and desktop adapters were tested on the JVM. The Compose UI, the
Android module, the web module and the Gradle build were written without being compiled in the
authoring environment. Treat build failures there as expected first run issues, not design problems.
