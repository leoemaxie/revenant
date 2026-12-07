# AGENTS.md

Instructions for coding agents and human contributors. Read this before changing code.

## What this project is

Revenant watches a folder of notes, keeps local revision history, and flags when a sync tool
silently replaced newer text with older text, emptied a note, deleted it, or left a conflict copy.
The user can restore the lost text, three way merge it, or bring back only some blocks. It is a
Kotlin Multiplatform project with Compose Multiplatform UI and a command line tool.

## Layout

| Path | Role | Platform APIs allowed |
| --- | --- | --- |
| `core/` | Detection engine, diff, merge, hunks, SHA-256, store codec, canary ledger, stats, simulator | No. Common Kotlin only, no dependencies |
| `presentation/` | `VaultSession`, controllers, formatting, `PlatformServices` interface, test fakes | No Compose. Common Kotlin, coroutines only |
| `ui/` | Compose screens, components and theme | Compose, Material 3 and coroutines only |
| `adapters/jvm-files/` | Plain JVM file reading, atomic writes, state files, instance lock | JVM only, depends on `core` only |
| `apps/desktop/` | JVM entry point, tray, start at login, history encryption | Yes |
| `apps/android/` | Activity, background worker, Storage Access Framework vault, Keystore | Yes |
| `apps/cli/` | `revenant` command line tool and `revenant tui` terminal interface (Mordant, in `MordantTerminal` only) | JVM only, no Compose |
| `apps/web/` | wasmJs entry point, Playground only | Yes |
| `integration/` | Tests against real sync tools in Docker | n/a |
| `scripts/` | Repository tooling | n/a |
| `docs/` | Architecture, detection rules, ADRs, roadmap, releasing | n/a |

## Commands

```
./gradlew :core:jvmTest               # engine tests
./gradlew :presentation:jvmTest       # session and controller tests
./gradlew :ui:desktopTest             # Compose UI tests
./gradlew :adapters:jvm-files:test    # file adapter tests
./gradlew :apps:desktop:test          # desktop adapter, start at login and encryption tests
./gradlew :apps:cli:test              # command line tool, end to end on temporary folders
./gradlew ktlintCheck                 # style, must pass
./gradlew ktlintFormat                # fix style
./gradlew koverXmlReport koverHtmlReport   # coverage, reported in CI, not enforced yet
./gradlew :apps:desktop:run           # launch the desktop app
./gradlew :apps:android:assembleDebug
./gradlew :apps:cli:installDist       # build the CLI into apps/cli/build/install/revenant
./gradlew sharedCodeReport            # share of code that is common
bash integration/syncthing/run.sh     # real Syncthing scenarios, needs Docker
```

The web target (`wasmJs`, `:apps:web`) is switched off for now. Restore the targets in
`core/build.gradle.kts`, `presentation/build.gradle.kts` and `ui/build.gradle.kts` and the include in `settings.gradle.kts` to use it.
The wrapper is committed and uses Gradle 9.6.0. Builds need JDK 21.

## Rules

1. Dependency direction is `apps` to `ui` to `presentation` to `core`, `apps/cli` to `presentation`,
   and `apps` to `adapters` to `core`. Never the reverse. `adapters` never depends on `ui` or
   `presentation`. `presentation` never depends on Compose. See `docs/adr/0006-presentation-module-and-tui.md`.
2. `core` has no dependencies beyond the Kotlin standard library. Do not add one without an ADR.
3. The engine never reads or writes files, the clock, or the network. Platform code passes in
   `ObservedFile` values and the current time, and performs the `FixAction`s the engine prepares.
4. Every behaviour change in `core` needs a test in `core/src/commonTest`. Detection changes also
   update `docs/detection.md`.
5. Detection is deterministic code. Do not add model calls to the detection or merge path.
6. Never write to or delete from a vault without first registering the expected change with the
   engine, or Revenant will flag its own change. Use `RevenantEngine.commit` before writing, as
   `VaultSession.apply` does. Expectations are saved with the store, so they survive a restart.
7. Style is enforced by ktlint with the official Kotlin conventions. Public declarations in
   `core`, `presentation` and `ui` carry KDoc.
8. Versions live in `gradle/libs.versions.toml` only.
9. Prose in docs and UI copy is plain and short. No em dashes.
10. Cryptography lives in platform code only and uses AES-256-GCM. Never wrap keys with RSA or
    elliptic curve keys. See `docs/adr/0004-encryption-at-rest.md`.
11. UI uses Material 3 components and reads colors from `Palette`, never a hard coded color. Layout
    follows the window width, and desktop density comes from `Metrics`. See
    `docs/adr/0005-material-3-with-platform-adaptation.md`.
12. One process writes one store. The desktop app and the CLI take an `InstanceLock`; Android shares
    one `VaultSession` per vault through `Sessions`.

## Definition of done

Tests pass, `ktlintCheck` passes, docs match behaviour, and the change keeps platform code thin.
If you could not run a build for a platform, say so in the pull request instead of claiming it works.

## Status of verification

Up to commit `7f524cb`, the engine, presentation layer and desktop adapters were tested on the
JVM, and the desktop and Android apps built and launched.

Everything in `docs/roadmap.md` after that point, including the Material 3 interface rework
(ADR 0005), was written without running Gradle. The project has since been built and it compiles.

Compiling is not the same as passing. The full test suites (Compose UI tests, CLI end to end tests),
the Android worker on a device, the release workflow and the Syncthing harness have not been
confirmed here. Record what you ran in the pull request.

The split of `presentation/` out of `ui/` (ADR 0006) and `revenant tui` were written without running
Gradle or any test. Expect first build errors there, and check the terminal interface by hand on a
real terminal, including a Windows console.
