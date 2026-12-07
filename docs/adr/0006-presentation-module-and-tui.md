# 0006. A Compose free presentation module and a terminal UI

Status: accepted

## Context

The command line tool prints text and exits. It cannot browse findings, compare lines or pick the
blocks to bring back. That work is done by `VaultSession` and the controllers, which lived in `ui`.
`ui` is a Compose Multiplatform module, and the command line tool must not depend on Compose.

Writing the apply and restore logic a second time for a terminal would break rule 6: every write must
register its expected change first, or Revenant flags its own change.

## Decision

1. **New module `presentation/`.** It holds `VaultSession`, `VaultController`, `PlaygroundController`,
   the formatting helpers, the storage codecs and the `PlatformServices` interface. It depends on
   `core` and coroutines only, and targets the JVM and Android. Packages are
   `io.github.leoemaxie.revenant.presentation` and `io.github.leoemaxie.revenant.platform`.
2. **`ui` depends on `presentation`.** `ui` keeps the screens, components and theme. `Appearance`
   moved to `ui/theme` because it holds Compose state. `PlatformServices.systemColorScheme` is
   replaced by `supportsSystemColors` plus a `SystemColors` interface in `ui/theme`, so the Material
   `ColorScheme` type stays out of `presentation`.
3. **Terminal UI in `apps/cli`.** A new `revenant tui <folder>` command renders the same state the
   desktop app shows. Existing commands keep their output and exit codes, so scripts do not change.
4. **One terminal library, in the CLI only.** Mordant, for color, key input and terminal detection.
   It is added to `gradle/libs.versions.toml` and used by `apps/cli` alone. `core` and `presentation`
   gain no new dependency.
5. **Color is opt in by terminal.** Output is colored only when attached to a terminal and `NO_COLOR`
   is unset. `--json` is never colored.
6. **Test fakes.** `FakeVault`, `FakeServices` and `MemoryStorage` live in `presentation/src/jvmMain`
   under the `testing` package so `ui`, `presentation` and CLI tests can share them. They are not
   part of the Android build.

## Consequences

The terminal UI cannot drift from the desktop behavior, because both call `VaultSession`. Rule 1 and
the layout table in `AGENTS.md` gain one module: `apps` to `ui` to `presentation` to `core`, and
`apps/cli` to `presentation`. The test commands gain `:presentation:jvmTest`. The packages named
`ui.presentation` and `ui.platform` were renamed, which touches imports in the app modules.

Rendering and raw key input are hard to test, so the TUI keeps its state and key handling in plain
classes that tests drive with fake input, and keeps the drawing code thin.

The CLI takes the `InstanceLock` and implements `PlatformServices` and `VaultAccess` over the file
adapter (`apps/cli/.../Platform.kt`), as the desktop app does (rule 12). That is about 80 lines that
resemble the desktop's `FileVault`. They stay separate because `adapters` may not depend on
`presentation`.

The scripted commands now save through `StorePersistence` too, so `scan` and `tui` share one store in
the state folder. History saved by an older version as a single snapshot is migrated on first load,
and the old snapshot is kept under the `v1-backup` key. After that, an older `revenant` binary cannot
read the state folder, so do not switch back and forth between versions.

Terminal input is the least certain part. Mordant's key names, raw mode on Windows consoles and key
repeat were written from its documentation and have not been run. Check them by hand before a
release.
