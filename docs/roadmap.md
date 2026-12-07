# Roadmap

This is the build plan for Revenant's next features and polish. It is written for a coding agent
or contributor who will do the work. Read `AGENTS.md`, `docs/architecture.md` and
`docs/detection.md` first. Every rule in `AGENTS.md` still applies.

Each task has an ID, a goal, the reason it matters, a design, the files it touches, the tests it
needs, the docs it updates, acceptance criteria and risks. Do the tasks in dependency order. Keep
each task to one pull request unless the task says otherwise.

## Contents

- [How to work through this plan](#how-to-work-through-this-plan)
- [State of the code this plan starts from](#state-of-the-code-this-plan-starts-from)
- [Dependency graph and order](#dependency-graph-and-order)
- [Phase 0: Groundwork](#phase-0-groundwork)
- [Phase 1: Detection features](#phase-1-detection-features)
- [Phase 2: Always on](#phase-2-always-on)
- [Phase 3: User experience](#phase-3-user-experience)
- [Phase 4: Tooling and trust](#phase-4-tooling-and-trust)
- [Phase 5: Distribution and security](#phase-5-distribution-and-security)
- [Final detection rule table](#final-detection-rule-table)
- [Out of scope](#out-of-scope)

## How to work through this plan

1. Start every task by running the baseline commands and confirming they pass:

   ```
   ./gradlew ktlintCheck
   ./gradlew :core:jvmTest :ui:desktopTest :apps:desktop:test
   ./gradlew :apps:android:assembleDebug
   ```

   On Windows use `gradlew.bat`. Builds need JDK 21.
2. Work on a branch named `task/<id>-<short-name>`, for example `task/t14-conflict-copies`.
3. Write the tests first for anything in `core`. Every behaviour change in `core` needs a test in
   `core/src/commonTest`. Detection changes also update `docs/detection.md`.
4. Keep `core` free of dependencies, file access, clocks and network calls. Platform code passes
   the current time and file contents in.
5. Never write to or delete from a vault without registering the expected change with the engine
   first. This plan extends that rule to deletions in T02.
6. Public declarations in `core` and `ui` carry KDoc. Versions live only in
   `gradle/libs.versions.toml`.
7. UI copy and docs are plain and short. No em dashes.
8. Detection stays deterministic. No model calls anywhere in detection or merge.
9. At the end of each task, run the full command set again, update the docs the task names, and
   write in the pull request what you could not run, for example a manual Android check.

### Store format rule for this plan

T01 introduces store format version 2. Until the first public release that writes version 2,
tasks in this plan may add record types and signal encodings to version 2 without bumping the
version. Each such addition needs a round trip test in `StoreTest`. After a public release, any
further change bumps the version and keeps a decoder for the previous one.

### Size labels

- **S**: under a day of focused work.
- **M**: one to three days.
- **L**: more than three days, or touches several modules.

## State of the code this plan starts from

Facts the tasks rely on. Check them again before you start, because the code may have moved on.

- `RevenantEngine.scan(files, nowMillis)` takes a complete listing and returns a `ScanReport`.
  It stores findings inside its per file loop, then marks missing tracked files as vanished.
- `RevenantEngine.expectedWrites` is an in memory map. It is lost on restart, so a restore written
  just before the app closes can be reported as an overwrite on the next start.
- `OverwriteDetector.inspect(history, incoming)` gathers signals and classifies them with a fixed
  `when` block. The rule order is in `docs/detection.md`.
- `RevisionStore` keeps up to `revisionsPerFile` full text revisions per file and pins revisions
  referenced by open findings. Findings are never pruned.
- `StoreCodec` writes format version 1 (`revenant-store 1`): records `REV`, `MISSING`, `FINDING`.
  Signals are encoded as `NAME|field|field`. An unknown record type fails decoding, and the
  controller then backs up the snapshot and starts fresh.
- `VaultController` owns the engine, polls every 4 seconds while the app is open, and saves the
  whole store as one snapshot string whenever anything changed. Nothing runs when the app is
  closed.
- `VaultAccess` has `readAll(policy)` and `write(path, text)`. It has no delete.
- `FileVault` (desktop) writes atomically through a temporary file and `ATOMIC_MOVE`.
- `SafVault` (Android) writes in place with mode `"wt"`. It is not atomic.
- `DetectionPolicy.ignoredDirectories` already contains `.revenant`, so files in a `.revenant`
  folder inside the vault are never watched.
- The Android manifest already sets `android:allowBackup="false"`.
- `LineBlock` in `ui/components/Components.kt` marks lost lines by background colour only.
- CI already runs ktlint, the JVM tests, the Android debug build and the shared code report.
- `compose.desktop.nativeDistributions` is already configured for MSI, DMG and DEB, but no
  workflow builds or publishes them.

## Dependency graph and order

```
T00 baseline
 └─ T01 store format v2
     ├─ T02 expected deletes, VaultAccess.delete, persisted expectations
     │   ├─ T14 conflict copies
     │   └─ T15 canary ledger ─ T16 canary on platforms ─ T33 health page
     ├─ T10 renames ─ T11 moved text
     ├─ T12 near match
     ├─ T13 markdown signals
     ├─ T17 partial restore
     └─ T31 dismiss with reason
 T03 settings model ─ T30 settings screen
 T04 VaultSession ─ T20 notifier ─ T21 desktop tray
                               └─ T22 Android background
 T23 cheap scans, T24 incremental persistence (after T04)
 T40 jvm-files module ─ T41 CLI ─ T42 Syncthing harness
 T43 property tests, T44 coverage, T45 UI tests, T46 Android verified write (any time)
 T50 desktop releases, T51 Android release (after T45)
 T52 encryption at rest (ADR first)
 T53 repo housekeeping (any time)
```

Recommended order for one agent working alone:

1. T00, T01, T02, T03, T04 (groundwork)
2. T14 conflict copies, T15 and T16 canary (the two headline features)
3. T20, T21, T22 (users must hear about findings)
4. T10, T11, T12, T13, T17 (detection depth)
5. T30, T31, T32, T33, T34, T35 (UX)
6. T23, T24 (scale)
7. T40, T41, T42, T43, T44, T45, T46 (trust)
8. T50, T51, T52, T53 (ship)

---

## Terminal interface (ADR 0006)

Not a numbered task. `presentation/` was split out of `ui/`, and `revenant tui` was added to `apps/cli` with Mordant. Written without running Gradle or any test: compile and run it first, then check Windows consoles, resizing and a fast key repeat by hand. Open ideas: a timeline view per note, a stats view, a settings view, and mouse support.

## Phase 0: Groundwork

### T00. Confirm the baseline

**Status:** not done. The baseline commands were not run in the authoring session, by request; run them before the first build of this work.

**Size:** S. **Depends on:** nothing.

**Goal.** Know that the starting point is green before changing anything.

**Steps.**

1. Run the four commands in [How to work through this plan](#how-to-work-through-this-plan) and
   `./gradlew sharedCodeReport`.
2. Launch `./gradlew :apps:desktop:run`, choose a scratch folder with three `.md` files, edit one,
   then overwrite it with an older copy that has an older modified time. Confirm a finding appears
   and that Restore and Merge both work.
3. Check the latest CI run on `main` in the GitHub Actions tab.
4. Write down anything that fails in the pull request for T01 and fix it there or in a separate
   pull request first.

**Acceptance.** All commands pass, or every failure is written down with its output.

---

### T01. Store format version 2

**Status:** written in 0aacbab (model, store, codec) and the docs commit; not yet built or tested.

**Size:** M. **Depends on:** T00.

**Goal.** Give the store room for the data later tasks need, in one planned format change, with a
decoder that still reads version 1.

**Why.** Several tasks need new fields on findings (a second path, a resolution note) and new
record types (expected changes, canary state). Changing the format once, deliberately, is safer
than drifting it task by task.

**Design.**

Header becomes `revenant-store 2`. Field encoding stays the same (`<length>:<value>` separated by
spaces, one record per line).

Records:

| Record | Fields | Notes |
| --- | --- | --- |
| `REV` | path, id, hash, observedAt, modifiedAt, text | Unchanged from version 1 |
| `MISSING` | path | Unchanged |
| `FINDING` | id, path, kind, severity, status, detectedAt, overwrittenId, incomingId, baseId, relatedPath, resolutionReason, resolutionNote, resolvedAt, signalCount, signals..., lostCount, lostLines... | New fields after `baseId`. Empty string means absent |
| `EXPECT` | path, kind, hash | Added in T02. `kind` is `WRITE` or `DELETE`. `hash` is empty for deletes |
| `CANARY` | deviceId, label, highestCounter, lastCounterSeen, lastSeenAt, lastWrittenAt, reportedBelow | Added in T15 |

Model changes in `core/model/Finding.kt`:

- Add `relatedPath: VaultPath? = null` to `Finding`. Used by conflict copies (T14) and moved text
  (T11).
- Add `resolution: Resolution? = null` to `Finding`, where

  ```kotlin
  /** Why and when a finding stopped being open. */
  data class Resolution(
      val reason: ResolutionReason,
      val note: String?,
      val atMillis: Long,
  )

  enum class ResolutionReason {
      RESTORED, MERGED, PARTIAL_RESTORE, INTENTIONAL, FALSE_ALARM, ALREADY_FIXED,
      FOUND_ELSEWHERE, CONFLICT_MERGED, KEPT_ORIGINAL, KEPT_COPY,
  }
  ```

  Keep `FindingStatus` as is for now. T31 decides how status and reason relate in the UI.
  `RevenantEngine.resolve` gains an optional `resolution` parameter and stores it.

Codec changes in `core/store/StoreCodec.kt`:

- `encode` always writes version 2.
- `decode` reads version 1 and version 2. Version 1 findings get `relatedPath = null` and
  `resolution = null`.
- Split `Reader.expectHeader()` into reading the header and returning the version.
- Unknown record types in version 2 still fail decoding, with the line number.

**Files.** `core/model/Finding.kt`, `core/store/StoreCodec.kt`, `core/engine/RevenantEngine.kt`,
`core/src/commonTest/.../store/StoreTest.kt`, `docs/architecture.md` (record layout).

**Tests.**

- A version 1 snapshot written by the current code (commit a fixture string in the test) decodes
  into the same store as before.
- Round trip of a version 2 store with every new field set and with every new field empty.
- Values with spaces, newlines, colons and non Latin text survive the round trip in
  `relatedPath` and `resolutionNote`.
- A version 3 header fails with a clear message.

**Docs.** Add the record layout table to `docs/architecture.md` under a new "Store format"
heading.

**Acceptance.** Old snapshots load. New snapshots say `revenant-store 2`. All tests pass.

**Risks.** A user who downgrades the app gets the existing "history was unreadable" reset. That is
acceptable before a public release. Note it in the pull request.

---

### T02. Expected deletes, `VaultAccess.delete` and persisted expectations

**Status:** written in 0aacbab, cad386c, 8e5771f, 5954b64 and 95db1cf; not yet built or tested.

**Size:** M. **Depends on:** T01.

**Goal.** Let Revenant delete files safely, and stop it flagging its own changes after a restart.

**Why.** Conflict copy cleanup (T14) must delete files. Today a deletion by Revenant would be
reported as a vanished note. Separately, `expectedWrites` lives only in memory, so a restore
written just before the app closes is reported as an overwrite on the next start.

**Design.**

1. Move expected changes into `RevisionStore` so they are saved with the store:

   ```kotlin
   /** A change Revenant is about to make to the vault itself. */
   sealed interface ExpectedChange {
       val path: VaultPath
       data class Write(override val path: VaultPath, val hash: ContentHash) : ExpectedChange
       data class Delete(override val path: VaultPath) : ExpectedChange
   }
   ```

   `RevisionStore` gets `expect(change)`, `expectation(path)`, `clearExpectation(path)`.
   Encode as `EXPECT` records.
2. `RevenantEngine.scan`:
   - A changed file whose hash matches an expected `Write` is recorded without a finding, and the
     expectation is cleared. This keeps today's behaviour.
   - A tracked file that is missing and has an expected `Delete` is marked missing, no finding is
     made, and the expectation is cleared. Also stop tracking the path: add
     `RevisionStore.forget(path)` that drops its history unless an open finding pins it. A path
     that is pinned stays with `missing = true`.
3. Add `RevenantEngine.expectDelete(path)` and keep `resolve(..., writtenText)` for writes.
4. Add to `VaultAccess` in `ui/platform/PlatformServices.kt`:

   ```kotlin
   /** Deletes [path]. Does nothing if it is already gone. */
   suspend fun delete(path: VaultPath)
   ```

   - `FileVault.delete`: resolve inside the root with the same `startsWith(root)` guard as
     `write`, then `Files.deleteIfExists`.
   - `SafVault.delete`: walk to the file with `findFile` and call `DocumentFile.delete()`. Throw
     if it returns false and the file still exists.
5. Expectations should not live forever. If an expected write has not been seen after
   `policy.expectationTtlScans` scans (default 10), drop it and record nothing. Add the field to
   `DetectionPolicy` with KDoc.

**Files.** `core/store/RevisionStore.kt`, `core/store/StoreCodec.kt`,
`core/engine/RevenantEngine.kt`, `core/detect/DetectionPolicy.kt`, `ui/platform/PlatformServices.kt`,
`apps/desktop/.../FileVault.kt`, `apps/android/.../SafVault.kt`, test files for each.

**Tests.**

- Engine: write registered, file changes to that content, no finding.
- Engine: write registered, store encoded and decoded (simulating a restart), file changes to
  that content, no finding. This is the restart bug and must fail before the fix.
- Engine: delete registered, file disappears, no VANISHED finding, path no longer tracked.
- Engine: delete registered, file is still there after 10 scans, expectation dropped.
- `FileVaultTest`: delete removes the file, refuses `../outside.md`, is quiet for a missing file.
- `VaultControllerTest`: apply a restore, recreate the controller from saved storage, scan, no new
  finding.

**Docs.** `docs/architecture.md` data flow step 4 mentions deletions. `AGENTS.md` rule 6 becomes
"Never write to or delete from a vault without first registering the expected change".

**Acceptance.** Tests above pass. Restores never come back as findings after a restart.

---

### T03. Settings model

**Status:** written in fef3364, cad386c and 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T00.

**Goal.** One place for user settings that every later task can add to, saved per vault.

**Why.** Many tasks add user choices: canary on or off, notifications, ignored files, poll
interval, Markdown signals. Today `DetectionPolicy` is built with defaults in `VaultController`
and nothing is saved.

**Design.**

1. Core: add `PolicyCodec` in `core/detect/` that encodes a `DetectionPolicy` to a small text
   format and back. Use one `key=value` line per field, with sets written as comma separated
   values and commas inside values escaped as `\,`. Header `revenant-policy 1`. Unknown keys are
   ignored so older apps can read newer files. Invalid values fall back to the default and are
   listed in a returned `warnings` list.
2. Core: add to `DetectionPolicy` (with KDoc):
   - `ignoredPaths: Set<VaultPath> = emptySet()`, exact files to skip (T31 fills it).
   - `markdownSignals: Boolean = true` (used in T13).
   - `expectationTtlScans` if T02 has not added it yet.
   Update `watches(path)` to return false for `ignoredPaths`.
3. UI: add `ui/presentation/AppSettings.kt`:

   ```kotlin
   /** User choices that are not part of detection. */
   data class AppSettings(
       val pollIntervalMillis: Long = 4_000,
       val notifyMinimumSeverity: Severity? = Severity.MEDIUM, // null turns notifications off
       val keepWatchingWhenClosed: Boolean = true,
       val canaryEnabled: Boolean = false,
       val canaryDirectory: String = ".revenant/canary",
       val deviceLabel: String? = null,
   )
   ```

   with its own small codec (same `key=value` style) in `ui`.
4. `VaultController` loads `policy:<vaultId>` and `settings:<vaultId>` from `SnapshotStorage` on
   attach and uses them in place of the constructor defaults. Add
   `updatePolicy(transform)` and `updateSettings(transform)` that save and apply immediately.
   Changing `revisionsPerFile` takes effect on the next trim, without losing pinned revisions.
5. If the policy's watched extensions change, files that are no longer watched are not reported
   as vanished. Handle this in the engine: a tracked path that the current policy does not watch
   is skipped in the vanish loop and kept as history. Add a test.

**Files.** `core/detect/DetectionPolicy.kt`, new `core/detect/PolicyCodec.kt`, new
`ui/presentation/AppSettings.kt`, `ui/presentation/VaultController.kt`, tests.

**Tests.** Round trip with defaults and with every field changed, unknown keys ignored, bad
values produce warnings and defaults, an extension removed from the policy does not produce
VANISHED findings.

**Docs.** `docs/detection.md` thresholds section names `PolicyCodec` and the new fields.

**Acceptance.** Settings survive a restart of the desktop app.

---

### T04. Extract `VaultSession` from `VaultController`

**Status:** written in 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T00. Easier after T02 and T03.

**Goal.** Separate "scan, persist, apply fixes" from "screen state", so background workers and
the tray can scan without a Compose screen.

**Why.** Android background scans (T22) run in a `Worker` with no UI. The desktop tray (T21)
keeps scanning with the window closed. Both need the same logic and must never run two scans at
once on one store.

**Design.**

1. New class `ui/presentation/VaultSession.kt`:

   ```kotlin
   /** One open vault: its engine, store and persistence. Safe to call from any coroutine. */
   class VaultSession(
       val access: VaultAccess,
       private val services: PlatformServices,
       policy: DetectionPolicy,
   ) {
       val findings: StateFlow<List<Finding>>
       val lastScan: StateFlow<ScanSummary?>
       suspend fun scanOnce(): ScanReport?
       suspend fun plan(findingId: String): RestorePlan?
       suspend fun apply(findingId: String, fix: Fix): ApplyResult
       suspend fun dismiss(findingId: String, resolution: Resolution)
   }
   ```

   Inside, a `Mutex` guards every engine call. It replaces `engineDispatcher` serialisation, or
   wraps it. Keep `limitedParallelism(1)` if it makes tests simpler.
2. `VaultController` keeps the poll loop and `VaultUiState`, and delegates everything else to its
   current session.
3. Add a process wide holder so the Android worker and the activity share one session:

   ```kotlin
   /** Keeps one session per vault id for the life of the process. */
   object Sessions {
       suspend fun open(access: VaultAccess, services: PlatformServices): VaultSession
   }
   ```

   `open` loads the store once and returns the same instance for the same `access.id`.
4. `ApplyResult` is a sealed type: `Written(path, status)`, `Failed(message)`, `NothingToDo`.
   The controller turns it into the user message.

**Files.** new `ui/presentation/VaultSession.kt`, `ui/presentation/VaultController.kt`,
`ui/src/desktopTest/.../VaultControllerTest.kt`, new `VaultSessionTest.kt`.

**Tests.** All existing controller tests pass unchanged. New tests: two concurrent `scanOnce`
calls run one after the other, not together. `Sessions.open` twice returns the same instance.
Apply during a scan waits for the scan.

**Acceptance.** No behaviour change for the user. The scan logic can run with no Compose code.

---

## Phase 1: Detection features

All tasks in this phase change `core`, so each one updates `docs/detection.md` and adds tests in
`core/src/commonTest`. The final rule table after this phase is at the end of this document.

### T10. Recognise renames

**Status:** written in cad386c; not yet built or tested.

**Size:** M. **Depends on:** T01.

**Goal.** A note that was renamed or moved to another folder is not reported as vanished.

**Why.** Renames are the most common harmless reason a tracked file disappears. Each one today
creates a VANISHED finding, which teaches users to ignore findings.

**Design.**

1. In `RevenantEngine.scan`, collect the paths baselined in this scan with their hashes.
2. In the vanish loop, before creating a VANISHED finding for `path`, look for baselined paths
   whose first revision hash equals `store.latest(path).hash`.
   - Exactly one match: it is a rename. Call a new `RevisionStore.rename(from, to)` and do not
     create a finding.
   - Zero or several matches: keep today's behaviour.
3. `RevisionStore.rename(from, to)`:
   - Moves the history of `from` to `to`. The new baseline revision of `to` is dropped if its hash
     equals the last moved revision, so history has no duplicate.
   - Rewrites the path of every finding on `from` to `to` (finding ids stay the same, so links
     keep working).
   - Moves any expectation on `from` to `to`.
   - Revision ids stay the same. `Revision.path` changes, so rebuild the revisions with
     `copy(path = to)`.
4. A rename across scans: a file goes missing in one scan (VANISHED finding made) and the same
   content appears under a new path in a later scan. When a new path is baselined and its hash
   equals the last revision of a missing path with an open VANISHED finding, and only one such
   missing path matches, rename it and resolve the finding with
   `Resolution(FOUND_ELSEWHERE, note = "Now at <new path>", atMillis = now)`.
5. Add `renamed: Map<VaultPath, VaultPath>` to `ScanReport`.

**Files.** `core/engine/RevenantEngine.kt`, `core/store/RevisionStore.kt`, tests,
`docs/detection.md`.

**Tests.**

- Same scan rename: no finding, history moved, `renamed` has the pair.
- Rename into a subfolder.
- Two identical files appear and one disappears: no rename, VANISHED reported.
- Rename across two scans resolves the open VANISHED finding.
- A rename where the content also changed is not a rename (T11 covers it).
- Store round trip after a rename keeps findings and revisions.

**Docs.** New "Renames" section in `docs/detection.md`. Update "Known gaps".

**Acceptance.** Renaming a note in the desktop app's watched folder produces no finding.

---

### T11. Recognise text moved to another note

**Status:** written in cad386c; not yet built or tested.

**Size:** M. **Depends on:** T10.

**Goal.** When lines disappear from one note and the same lines appear in another note in the
same scan, say so instead of reporting a plain loss.

**Why.** Users split and merge notes. Reporting every refactor as lost text is noise. But a
partial move can still hide a real loss, so the finding should say what moved and what did not.

**Design.**

1. Restructure `scan` so findings are collected first and written to the store at the end. Keep
   the order deterministic (paths sorted).
2. Build a multiset of meaningful lines added in this scan to every other file: lines added in
   changed files (from the diff the detector already computes; expose `added` from the detector
   or recompute) plus all lines of baselined files.
3. For each candidate finding with `lostLines`:
   - `moved` = lost lines found in that multiset (use `multisetMinus` from `core/text/Lines.kt`
     to count).
   - If every lost line was moved, drop the finding. Record the move in a new
     `ScanReport.movedText: List<MovedText>` where
     `data class MovedText(val from: VaultPath, val to: List<VaultPath>, val lines: Int)`.
   - If at least `policy.movedTextRatio` (default 0.5) moved, keep the finding, add
     `Signal.TextMovedTo(paths, movedLines, lostLines)` and lower severity one step. Add
     `Severity.lowered()` next to `raised()`. Set `relatedPath` to the file that received the most
     lines.
   - Otherwise keep the finding as is.
4. Never drop EMPTIED or RESURRECTED findings that matched an older revision byte for byte. A
   stale copy that happens to share lines with another note is still a stale copy. Only lower
   their severity.
5. Lines shorter than 4 non blank characters (such as `-`, `}`, `---`) do not count as moved.
   They appear everywhere.
6. Signal encoding: `TEXT_MOVED|<moved>|<lost>|<count>|<path1>|<path2>...`. Paths may contain
   `|`, so encode the list with the length prefix scheme instead: put the paths after the counts
   as `<len>:<path>` pieces. Write a helper and test it with a path that contains `|`.

**Files.** `core/engine/RevenantEngine.kt`, `core/model/Finding.kt` (signal, `lowered`),
`core/detect/DetectionPolicy.kt`, `core/store/StoreCodec.kt`, tests, `docs/detection.md`.

**Tests.** Whole section moved to a new note: no finding. Half moved: finding with the signal and
lower severity. Moved lines all trivial (`---`): finding unchanged. Stale copy matching an older
revision: still RESURRECTED. Codec round trip of the new signal including a path with `|`.

**Acceptance.** Cutting a section from one note and pasting it into another between two scans
produces no finding.

---

### T12. Near matches with older revisions

**Status:** written in 4032ba7 and fef3364; not yet built or tested.

**Size:** M. **Depends on:** T01.

**Goal.** Catch a stale copy that is almost, but not exactly, an older version. This closes the
gap listed under "Known gaps" in `docs/detection.md`.

**Why.** A stale copy often differs from every stored revision by a line or two, for example a
sync tool that touched front matter, or a device that made a small edit while offline. Today it
is only caught if it erases most of the latest edit.

**Design.**

1. Similarity between two texts: over meaningful lines, `2 * kept / (sizeA + sizeB)` where `kept`
   is the number of `Edit.Keep` entries from `LineDiff.compute`. If the diff is not `exact`,
   similarity is unknown and the revision is skipped. Put this in `core/text/Similarity.kt` with
   KDoc, as `fun similarity(a: List<String>, b: List<String>): Double?`.
2. In `OverwriteDetector.inspect`, after `findOlderMatch` returns null, compare incoming with each
   revision before the latest, newest first, up to `policy.resemblanceLookback` revisions
   (default 10). Find the best.
3. Fire `Signal.ResemblesOlderRevision(revisionId, revisionsBack, percent)` when:
   - best similarity is at least `policy.resemblanceRatio` (default 0.9), and
   - best similarity exceeds similarity to the latest revision by at least
     `policy.resemblanceMargin` (default 0.05), and
   - at least `minLostLines` lines were lost (already checked earlier in `inspect`).
4. Classification: after `RecentEditErased` alone and before `ClockWentBackwards`:
   ResemblesOlderRevision gives RESURRECTED, Medium. The resembled revision becomes the merge
   base, as `olderMatch` does today.
5. Description: "The new content is 94% the same as a version from 3 saves ago."
6. Performance: at most `resemblanceLookback` diffs per suspicious change. Only runs when lines
   were lost, so ordinary appends cost nothing extra.

**Files.** new `core/text/Similarity.kt`, `core/detect/OverwriteDetector.kt`,
`core/detect/DetectionPolicy.kt`, `core/model/Finding.kt`, `core/store/StoreCodec.kt`,
`core/detect/PolicyCodec.kt`, tests, `docs/detection.md`.

**Tests.** Stale copy with one extra line is caught. Ordinary edit that deletes one line from a
long note is not caught (similarity to latest is higher). Two old revisions both similar: the
newer one wins. Diff over budget is skipped without crashing. Codec round trip.

**Acceptance.** The "Known gaps" paragraph in `docs/detection.md` is rewritten to describe what
is still missed.

---

### T13. Markdown signals

**Status:** written in 4032ba7 and fef3364; not yet built or tested.

**Size:** M. **Depends on:** T01, T03.

**Goal.** Use simple Markdown structure as extra evidence that a stale copy came back.

**Why.** Line diffs treat every line the same. In Markdown some changes almost never happen by
hand in bulk: several finished tasks turning back into open tasks, or the `updated:` date in
front matter going backwards.

**Design.** Applies only when `policy.markdownSignals` is true and the extension is `md` or
`markdown`. Put parsing in `core/text/Markdown.kt`. No dependency; plain string handling.

Signals:

| Signal | Fires when |
| --- | --- |
| `TasksReopened(count)` | Lines of the form `- [x] text` or `* [X] text` in the latest revision appear as `- [ ] text` with the same text in the incoming one. Count at least 1 |
| `HeadingsLost(headings)` | ATX headings (`#` to `######`) present in the latest revision are missing from the incoming one, and at least one was not renamed (no new heading at the same level in the same position) |
| `FrontMatterDateWentBack(key, from, to)` | The file starts with `---` front matter, a key in `updated`, `modified`, `date modified`, `last_modified` (case insensitive) holds an ISO 8601 date or date time, and the incoming value is earlier than the latest value |

Classification:

- `FrontMatterDateWentBack` on its own: RESURRECTED, Medium. Place it after
  `MatchesOlderRevision` and before `RecentEditErased`.
- `TasksReopened` with count at least 2 and no other rule matched: RESURRECTED, Low.
- When any other rule already produced a finding, `TasksReopened` or `HeadingsLost` raises its
  severity by one step with `Severity.raised()`.

Date parsing: accept `YYYY-MM-DD`, `YYYY-MM-DDTHH:MM`, `YYYY-MM-DDTHH:MM:SS`, with optional `Z` or
`+HH:MM`. Compare lexically only when both values share the same format and offset; otherwise
convert to minutes since epoch with a small hand written routine. If either value fails to
parse, the signal does not fire. Do not use the system clock.

**Files.** new `core/text/Markdown.kt`, `core/detect/OverwriteDetector.kt`,
`core/model/Finding.kt`, `core/store/StoreCodec.kt`, tests, `docs/detection.md`.

**Tests.** One task reopened alone: no finding. Two reopened: Low. Reopened tasks plus a
RecentEditErased finding: severity raised. Heading renamed in place: no signal. Front matter date
went back with an otherwise tiny change: Medium. Front matter not at the top of the file: ignored.
Disabled in policy: none of these fire. `.txt` files: none fire.

---

### T14. Sync conflict copies

**Status:** written in fef3364, cad386c, 8e5771f and 5954b64; not yet built or tested. Patterns not yet checked against real conflicts.

**Size:** L. **Depends on:** T01, T02, T04.

**Goal.** Find the extra files sync tools create when two devices edit at once, and let the user
merge each one back into its original and remove the copy.

**Why.** Several sync tools keep both versions by saving one as a renamed copy. Nobody notices
these files, so the edit inside them is effectively lost. Revenant already has a three way merge.

**Design.**

1. Core: `core/detect/ConflictCopies.kt`:

   ```kotlin
   /** A file name pattern a sync tool uses for conflict copies. */
   data class ConflictPattern(val tool: String, val regex: Regex, val ambiguous: Boolean)

   /** Finds the original a conflict copy belongs to. */
   object ConflictCopies {
       val patterns: List<ConflictPattern>
       fun match(path: VaultPath): Match?   // Match(originalPath, tool, ambiguous)
   }
   ```

   Starting patterns. **Verify each one against the tool's current documentation or a real
   conflict before shipping, and put a real sample name in the test with a comment naming the
   source.**

   | Tool | Example | Ambiguous |
   | --- | --- | --- |
   | Syncthing | `note.sync-conflict-20261205-101500-ABCDEF1.md` | No |
   | Dropbox | `note (Leo's conflicted copy 2026-12-05).md` | No |
   | Nextcloud, ownCloud | `note (conflicted copy 2026-12-05 101500).md` | No |
   | Obsidian Sync with conflict files on | `note (Conflicted copy <device> <timestamp>).md` | No |
   | OneDrive | `note-DEVICENAME.md` | Yes |
   | iCloud Drive | `note 2.md` | Yes |
   | Google Drive for desktop | `note (1).md` | Yes |

   Only the directory and extension of the original must match the copy. Matching is case
   insensitive for the marker words.
2. Engine: when a path is baselined (new to the store) and `ConflictCopies.match` finds an
   original that is tracked and not missing:
   - For an ambiguous pattern, also require `similarity(copy, original) >= 0.5` (from T12; if T12
     is not done yet, add `Similarity.kt` in this task).
   - Create a finding: kind `CONFLICT_COPY` (new `FindingKind` titled "A sync conflict left a
     copy"), `path` = original, `relatedPath` = copy, `overwrittenRevisionId` = the copy's
     baseline revision id, `incomingRevisionId` = the original's latest revision id,
     `signals = [Signal.ConflictCopy(tool)]`, `lostLines` = meaningful lines in the copy that are
     not in the original (multiset difference).
   - Severity: Medium. Low if `lostLines` is empty (the copy adds nothing). Low as well when found
     during the very first scan of a vault (an old leftover).
   - If the copy is identical to the original, still report it at Low, so the user can remove it.
3. `RestorePlan` changes:
   - Add `deletePath: VaultPath?` and `options: List<Fix>`.
   - `RevenantEngine.plan` for `CONFLICT_COPY`:
     - `restoreText` = copy text (the "keep copy" choice).
     - `currentText` = original text.
     - `mergedText` = three way merge with `ours` = copy, `theirs` = original, and `base` chosen
       as follows: the revision in the original's history with the highest similarity to the copy,
       excluding the latest; if there is no earlier revision, use the lines both files share in
       order (the `Edit.Keep` lines of `LineDiff.compute(original, copy)`). Never use an empty base:
       with an empty base every line looks inserted on both sides and the merge duplicates the
       whole note.
     - `deletePath` = copy path.
   - Lookups must handle two paths: the overwritten revision lives under `relatedPath`. Make
     `plan` branch on kind and read each revision from the right path.
4. Fixes. Extend `Fix` with `KEEP_ORIGINAL` and `KEEP_COPY`.
   - MERGE: register expected write of merged text on the original, write it, register expected
     delete of the copy, delete it. Resolution `CONFLICT_MERGED`.
   - KEEP_ORIGINAL: register delete, delete the copy. Resolution `KEPT_ORIGINAL`.
   - KEEP_COPY: register write of copy text on the original, write it, register delete, delete
     the copy. Resolution `KEPT_COPY`.
   - If the write succeeds and the delete fails, keep the finding resolved but show a message that
     the copy is still there.
   - If the write fails, do not delete. Reopen the finding as `apply` does today.
5. UI: the finding detail for `CONFLICT_COPY` shows both file names, the tool, lines only in the
   copy, lines only in the original, and three buttons: "Merge into original", "Keep original",
   "Keep copy". Merge shows the conflict count, as today. Wording example: "Syncthing saved a
   second copy when two devices edited this note at once."
6. A copy whose original is missing: no finding in this task. Note it as a known gap.

**Files.** new `core/detect/ConflictCopies.kt`, `core/model/Finding.kt`,
`core/engine/RevenantEngine.kt`, `core/store/StoreCodec.kt`, `ui/presentation/VaultSession.kt`,
`ui/presentation/VaultController.kt`, `ui/screens/FindingViews.kt`, `ui/presentation/Formatting.kt`,
tests in all three layers, `docs/detection.md`, `README.md` features list.

**Tests.**

- Each pattern: positive and negative samples, including a note legitimately named `Chapter 2.md`
  with no `Chapter.md` next to it (no match) and with a dissimilar `Chapter.md` (no finding).
- Copy present at first scan: Low finding.
- Copy appears later with new lines: Medium finding with those lines in `lostLines`.
- Plan for a copy with no shared history: merged text contains the original's lines once.
- `VaultControllerTest` with a fake vault: MERGE writes the original, deletes the copy, and the
  next scan makes no new finding (no VANISHED for the copy, no overwrite for the original).
- `RealFolderOverwriteTest` style test on a real temporary folder for MERGE and KEEP_ORIGINAL.

**Acceptance.** Creating `note.sync-conflict-20261205-101500-ABCDEF1.md` next to `note.md` in the
desktop vault shows a finding; Merge leaves one file with both edits.

**Risks.** False positives on ambiguous patterns. The similarity rule and Low severity limit the
harm. A user can dismiss with "False alarm" (T31).

---

### T15. Canary ledger (core)

**Status:** written in 0aacbab and cad386c; not yet built or tested.

**Size:** M. **Depends on:** T01, T02.

**Goal.** Detect that the sync tool served old data, before it costs a real note.

**Why.** Every finding today needs a note to be damaged first. A canary is a tiny file each
device rewrites with a counter that only goes up. If any device's counter is ever seen going
down, sync rolled back. It is cheap, deterministic, and works for any sync tool that syncs the
folder.

**Design.** All of this is pure core code. Platform code (T16) reads and writes the files.

1. File format, one file per device at `<canaryDirectory>/<deviceId>.txt`:

   ```
   revenant-canary 1
   device: 3f9a1c22b7e04d18
   label: Laptop
   counter: 1842
   written: 1796467200000
   ```

   - `deviceId`: 16 lower case hex characters, created once per install by the platform from a
     secure random source. Not derived from hardware or account data.
   - `label`: set by the user, default from `PlatformServices.platformName`. Never the host name
     unless the user types it. Strip newlines.
   - `written`: the writer's clock in epoch milliseconds. Informational only; clocks differ across
     devices, so detection never compares `written` across devices.
2. `core/canary/Canary.kt`:

   ```kotlin
   /** One device's canary as read from the vault. */
   data class CanaryRecord(val deviceId: String, val label: String, val counter: Long, val writtenAtMillis: Long)

   object CanaryFormat {
       fun format(record: CanaryRecord): String
       fun parse(text: String): CanaryRecord?   // null for anything malformed
   }

   /** What Revenant remembers about one device's canary. Persisted as CANARY records. */
   data class CanaryState(
       val deviceId: String, val label: String,
       val highestCounter: Long, val lastCounterSeen: Long,
       val lastSeenAtMillis: Long, val lastWrittenAtMillis: Long?,
       val reportedBelow: Long?,
   )

   class CanaryLedger(states: Collection<CanaryState>) {
       /** Compares freshly read canaries with what was seen before. */
       fun observe(files: List<ObservedFile>, ownDeviceId: String, nowMillis: Long): CanaryReport
       /** The text this device should write next, or null if it wrote recently. */
       fun nextOwnCanary(ownDeviceId: String, label: String, nowMillis: Long, intervalMillis: Long): String?
       fun states(): List<CanaryState>
   }

   data class CanaryReport(val findings: List<Finding>, val devices: List<CanaryState>, val malformed: List<VaultPath>)
   ```

3. Rules in `observe`:
   - For another device: if `counter < highestCounter` and `reportedBelow` is null or greater
     than `counter`, create a finding. Otherwise raise `highestCounter` when the counter is higher.
   - For this device: compare with the last value this device wrote (`highestCounter` is updated
     by `nextOwnCanary`). If the file shows a lower counter, the vault on this device received an
     older copy of our own file. That is the strongest signal: High severity.
   - A device's canary that vanishes: no finding, but keep its state. The UI shows "last heard".
   - Malformed files: listed in the report, no finding.
   - Finding: kind `SYNC_ROLLBACK` (new, titled "Sync served old data"), `path` = the canary file
     path, `overwrittenRevisionId` and `incomingRevisionId` set to synthetic ids
     `canary-<counter>`, `signals = [Signal.CanaryWentBackwards(deviceId, label, from, to)]`,
     `lostLines = emptyList()`. Severity High for this device's own canary, Medium for another's.
   - `RevenantEngine.plan` returns a plan with no restore or merge for this kind. Add
     `RestorePlan.options` (from T14) and return an empty list.
4. Engine API: add `RevenantEngine.observeCanaries(files, ownDeviceId, nowMillis)`, which runs the
   ledger, stores findings and canary states in the store, and returns the report. Also add
   `suspects(findingId)`: the paths that changed in the same scan as the rollback or in the two
   scans before it. Keep the last three `ScanReport.changed` lists in memory for this; they are
   not persisted.
5. Writing the own canary: `nextOwnCanary` returns text only if `intervalMillis` (default 10
   minutes, setting in T03 `AppSettings`) has passed since the last write. Writing more often
   creates sync traffic on every device.

**Files.** new `core/canary/Canary.kt`, `core/model/Finding.kt`, `core/engine/RevenantEngine.kt`,
`core/store/RevisionStore.kt`, `core/store/StoreCodec.kt`, tests, `docs/detection.md` (new
"Canary" section).

**Tests.** Format round trip and rejection of malformed input (missing keys, non numeric counter,
wrong header, extra junk). Other device counter goes up: nothing. Goes down: Medium finding once,
not again on the next scan with the same value, again if it drops further. Own counter goes down:
High. Interval respected. States survive a store round trip.

---

### T16. Canary on desktop and Android

**Status:** written in 8e5771f, 5954b64 and 95db1cf; not yet built or tested, and not tried with a real sync tool.

**Size:** M. **Depends on:** T15, T03, T04.

**Goal.** Turn the canary on in the real apps, with the user's consent.

**Design.**

1. `PlatformServices` gains `suspend fun deviceId(): String`. Desktop stores it in
   `~/.revenant/device-id`, Android in shared preferences. Generate with
   `java.security.SecureRandom`, 8 bytes, hex.
2. `VaultAccess` gains:

   ```kotlin
   /** Reads every file directly inside [directory] relative to the vault root. Empty if missing. */
   suspend fun readControlFiles(directory: String): List<ObservedFile>
   /** Writes [text] to [directory]/[name], creating the directory. */
   suspend fun writeControlFile(directory: String, name: String, text: String)
   ```

   These bypass `policy.watches`, which ignores `.revenant`. Validate that `directory` and `name`
   contain no `..` segments.
3. `VaultSession.scanOnce` after the normal scan, when `settings.canaryEnabled`:
   read control files, call `engine.observeCanaries`, then if `nextOwnCanary` returns text, write
   it. The canary directory is never watched as notes: add it to the policy's ignored directories
   when the setting changes (if it is not `.revenant/...`).
4. Consent: the first time a vault is attached, show a one time card: "Add a small Revenant file
   to this folder? It shows if your sync tool serves old data. You can turn it off in Settings."
   Buttons: "Turn on" and
   "Not now". Store the answer in `AppSettings`.
5. Hidden folders: some sync tools skip folders that start with a dot. In Settings, offer
   "Use a visible folder" which switches `canaryDirectory` to `Revenant canary`. Explain why in
   one line. Do not guess which tools skip dot folders in UI copy; say "some sync tools".
6. The `SYNC_ROLLBACK` finding detail shows: which device, the counter drop, when it was seen, the
   advice "Check notes changed around this time", and a list of suspects from
   `engine.suspects`, each linking to that note's open finding if there is one.

**Files.** `ui/platform/PlatformServices.kt`, `ui/presentation/VaultSession.kt`,
`ui/presentation/AppSettings.kt`, `ui/screens/*`, `apps/desktop/.../FileVault.kt`,
`apps/desktop/.../DesktopServices.kt`, `apps/android/.../SafVault.kt`,
`apps/android/.../AndroidServices.kt`, tests.

**Tests.** `FileVaultTest`: control file round trip, `..` rejected, missing directory returns
empty. `VaultSessionTest` with a fake vault: canary written once per interval, rollback finding
appears when the fake returns a lower counter, nothing is written when the setting is off.

**Acceptance.** With two desktop app instances pointed at two folders synced by any tool,
replacing one device's canary with an older copy produces a rollback finding on the next scan.
Write in the pull request which sync tool you tried, or that you only tried a manual copy.

---

### T17. Partial restore

**Status:** written in 4032ba7, cad386c and 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T01. Easier after T04.

**Goal.** Let the user bring back only some of the lost blocks instead of the whole old version.

**Why.** Restore throws away the incoming changes; Merge may produce conflict markers. Often the
user wants "these two paragraphs back, keep everything else".

**Design.**

1. Core `core/text/Hunks.kt`:

   ```kotlin
   /** A contiguous region where the overwritten text differs from the current text. */
   data class Hunk(val index: Int, val currentStart: Int, val currentLines: List<String>, val overwrittenLines: List<String>)

   object Hunks {
       fun between(current: List<String>, overwritten: List<String>): List<Hunk>
       /** Current text with the selected hunks replaced by their overwritten lines. */
       fun apply(current: List<String>, hunks: List<Hunk>, selected: Set<Int>): String
   }
   ```

   Build hunks from `LineDiff.compute(current, overwritten)`: group consecutive Delete and Insert
   edits between Keep edits. `apply` with no selection returns the current text unchanged; with
   all selected returns the overwritten text. Line endings: output joined with `\n` and a trailing
   newline when the current text had one.
2. `RestorePlan` gains `hunks: List<Hunk>` (empty for VANISHED, CONFLICT_COPY and SYNC_ROLLBACK).
3. `Fix.PARTIAL` carries the selection. Since `Fix` is an enum, change `VaultSession.apply` to
   take a sealed `FixChoice` (`Restore`, `Merge`, `Partial(selected)`, `KeepOriginal`, `KeepCopy`).
   Resolution `PARTIAL_RESTORE` with note "3 of 5 blocks brought back".
4. UI: in the finding detail, a "Choose blocks" tab that lists hunks with a checkbox, the lost
   lines and the lines that replaced them. A "Bring back selected" button. Disabled when nothing
   is selected.

**Files.** new `core/text/Hunks.kt`, `core/engine/RevenantEngine.kt`, `ui/presentation/*`,
`ui/screens/FindingViews.kt`, tests.

**Tests.** `Hunks`: identity cases, select one of three, adjacent hunks, empty current, empty
overwritten, trailing newline kept. Session: partial apply registers the expected write and does
not produce a finding on the next scan.

---

## Phase 2: Always on

### T20. Finding notifications (shared)

**Status:** written in 8e5771f; not yet built or tested.

**Size:** S. **Depends on:** T04, T03.

**Goal.** One shared rule for when to notify, used by desktop and Android.

**Design.**

1. `PlatformServices` gains
   `fun notify(notice: Notice) {}` with a default that does nothing, where
   `data class Notice(val title: String, val body: String, val findingId: String?)`.
2. `ui/presentation/Notifier.kt`: after each scan, take `report.newFindings`, keep those at or
   above `settings.notifyMinimumSeverity`, skip ids already notified, and send one notice per scan:
   - one finding: title "Lost text in <file name>", body the finding kind title.
   - several: title "<n> notes may have lost text", body the first three file names.
   - `findingId` set only when there is one finding.
3. Remember notified ids per vault in storage key `notified:<vaultId>` (newline separated, keep
   the last 500).
4. A finding resolved before the notice is sent is not notified.

**Tests.** Pure tests for the grouping and threshold rules. Notified ids survive a restart.

---

### T21. Desktop tray, notifications and start at login

**Status:** written in 5954b64; not yet built, tested or tried by hand on any OS.

**Size:** M. **Depends on:** T20.

**Goal.** Keep watching with the window closed, and tell the user when something is found.

**Design.**

1. In `apps/desktop/.../Main.kt`:
   - Use Compose Desktop `Tray` with the app icon, a tooltip showing the open finding count, and a
     menu: "Open Revenant", "Scan now", "Pause watching" (toggle), "Quit".
   - When `settings.keepWatchingWhenClosed` is true, closing the window hides it instead of
     exiting. The first time, show a notification "Revenant is still watching. Quit from the tray
     icon."
   - `DesktopServices.notify` calls `trayState.sendNotification`. Clicking it opens the window
     with that finding selected. `App` needs an `initialFindingId` parameter, or a shared
     `MutableStateFlow` for "select this finding".
   - If the system has no tray (`java.awt.SystemTray.isSupported()` false, common on some Linux
     desktops), closing exits as today and notifications are skipped.
2. Single instance: on start, take a `FileChannel.tryLock()` on `~/.revenant/instance.lock`. If
   it fails, write a "show" request to `~/.revenant/show-request` and exit; the running instance
   polls that file every second and brings its window forward. Two instances scanning one store
   would corrupt history.
3. Start at login, as a setting, platform code only:
   - Windows: `reg.exe add HKCU\Software\Microsoft\Windows\CurrentVersion\Run /v Revenant /d
     "\"<exe>\" --background" /f`, and `reg.exe delete ...` to turn off.
   - macOS: write `~/Library/LaunchAgents/io.github.leoemaxie.revenant.plist` with
     `RunAtLoad` true.
   - Linux: write `~/.config/autostart/revenant.desktop`.
   - Only offer this when running from a packaged install. Detect with the `jpackage.app-path`
     system property; hide the setting otherwise.
   - `--background` starts with the window hidden.
4. Keep this code in `apps/desktop`. Put the OS branching in one file, `StartAtLogin.kt`.

**Tests.** `StartAtLogin` builds the right command or file content per OS (pure functions, test
them on any OS). Lock behaviour with two `FileChannel`s in a test.

**Manual check.** Close window, edit a note to trigger a finding, see the notification, click it,
window opens on the finding. Write what you tried and on which OS in the pull request.

---

### T22. Android background scans

**Status:** written in 8e5771f and 95db1cf; not yet built or run on a device or emulator.

**Size:** L. **Depends on:** T20, T04.

**Goal.** Scan the vault on Android when the app is not open, and notify.

**Design.**

1. Add `androidx.work:work-runtime-ktx` to `libs.versions.toml` and `apps/android` only.
2. Add an `Application` subclass `RevenantApplication` (register in the manifest). It owns the
   `AndroidServices` instance that does not need an activity. Split `AndroidServices` so the
   folder picker is supplied by the activity only when present; `pickVault` returns null without
   it.
3. `ScanWorker : CoroutineWorker`:
   - Restores the vault with `restoreVault()`. If permission is gone, posts one notification
     "Revenant lost access to your notes folder. Open the app to choose it again." and returns
     success (do not retry forever).
   - Opens the shared session with `Sessions.open`, runs `scanOnce`, sends notices through the
     notifier, returns `Result.success()`. On I/O errors returns `Result.retry()`.
4. Schedule with `PeriodicWorkRequestBuilder<ScanWorker>(15, MINUTES)` and
   `enqueueUniquePeriodicWork("revenant-scan", KEEP, ...)`, with constraint
   `setRequiresBatteryNotLow(true)`. 15 minutes is the platform minimum. Schedule when a vault is
   attached and `keepWatchingWhenClosed` is on; cancel when it is turned off.
5. Notifications: channel "Findings" (importance default). On API 33 and later request
   `POST_NOTIFICATIONS` at the moment the user turns notifications on, not at first launch. If
   denied, show in Settings that notifications are off in system settings.
6. Tapping a notification opens `MainActivity` with extra `finding_id`; `MainActivity` passes it
   to `App`.
7. While the activity is open, its own poll loop keeps running. The session mutex prevents
   overlap with the worker.

**Tests.** Use `androidx.work:work-testing` in Android unit tests if the build supports them;
otherwise put the worker's logic in a plain function and test that on the JVM. State in the pull
request what was run on a device or emulator.

**Acceptance.** With the app closed, an overwrite in the vault produces a notification within
about 15 minutes on an emulator. Doze can delay this; say so in the README limitations.

---

### T23. Cheaper scans

**Status:** written in cad386c, 8e5771f, 5954b64 and 95db1cf; not yet built or tested.

**Size:** M. **Depends on:** T04.

**Goal.** Stop reading every byte of every note every 4 seconds.

**Why.** A vault of a few thousand notes is read in full on each poll today. That costs battery
on Android and disk activity on laptops.

**Design.**

1. Change the engine input. Keep `ObservedFile` as is and add a second list:

   ```kotlin
   fun scan(files: List<ObservedFile>, nowMillis: Long, unchanged: List<UnchangedFile> = emptyList()): ScanReport
   /** A file the platform did not read because its size and modified time did not change. */
   data class UnchangedFile(val path: VaultPath, val modifiedAtMillis: Long)
   ```

   The engine treats each `UnchangedFile` as seen and unchanged, provided the path is tracked and
   not missing. If it is not tracked, the engine adds it to `ScanReport.needsFullRead` and the
   session does a full read next scan.
2. `VaultAccess.readAll(policy)` becomes `read(policy, full: Boolean): ScanInput` with
   `data class ScanInput(val files: List<ObservedFile>, val unchanged: List<UnchangedFile>)`.
   Adapters keep a map of path to (size, modified time) from the last read. When `full` is false
   and both match, the file goes into `unchanged` without being opened.
3. The session asks for a full read on the first scan after attach, every
   `policy.fullReadEvery` scans (default 15), and when the last report had `needsFullRead`.
4. Note in `docs/detection.md`: a change that keeps both size and modified time is seen at the
   next full read, at most `fullReadEvery` scans later.

**Tests.** Engine: unchanged paths count as unchanged and do not vanish; an unknown unchanged
path triggers `needsFullRead`. `FileVaultTest`: second read with no changes opens no files (check
by making a file unreadable after the first read on platforms that allow it, or by counting reads
through an injectable reader).

---

### T24. Incremental persistence

**Status:** written in 0aacbab and 8e5771f; not yet built or tested. The optional reverse diff storage (step 7) was not done.

**Size:** L. **Depends on:** T01, T04.

**Goal.** Save only what changed instead of the whole store after every change.

**Why.** The store keeps up to 20 full copies of every note. Saving it all as one string after
each change is slow for large vaults and wears flash storage.

**Design.**

1. `RevisionStore` tracks dirty paths and a dirty flag for everything else (findings, missing,
   expectations, canary). Add `drainDirty(): DirtySet`.
2. `StoreCodec` gains `encodeIndex(store)` (everything except `REV` records, plus one `FILE`
   record per tracked path listing its key and latest revision hash) and
   `encodeFile(store, path)` (the `REV` records of one path), and a matching
   `decodeSplit(index, files)`.
3. `SnapshotStorage` gains `suspend fun delete(key: String)` and
   `suspend fun keys(prefix: String): List<String>`. Implement in `FileSnapshotStorage` (desktop)
   and `AppFilesSnapshotStorage` (Android) with one directory per vault.
4. Keys: `store:<vaultId>:index` and `store:<vaultId>:file:<first 16 hex of sha256(path)>`.
5. Write order: changed file blobs first, then the index. On load, a blob whose latest revision
   hash does not match the index entry is still used (revisions verify their own hash); log the
   mismatch in the report.
6. Migration: if the old single key `store:<vaultId>` exists, decode it, write the split form,
   rename the old key to `store:<vaultId>:v1-backup`.
7. Optional, separate pull request: store older revisions as reverse line diffs against the next
   newer revision to cut size. Only do it with a size benchmark showing the gain.

**Tests.** Codec split round trip equals full round trip. Only dirty files are written (fake
storage counts writes). Migration from a single snapshot. Load with a missing blob drops that
file's history and reports it, instead of failing everything.

---

## Phase 3: User experience

### T30. Settings screen

**Status:** written in 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T03.

**Goal.** Let users change what T03 stores.

**Design.** New `Section.SETTINGS` in `ui/App.kt`. Groups:

- **Folder:** current vault, "Choose another folder".
- **Watching:** scan interval (2, 4, 10, 30 seconds), keep watching when closed, start at login
  (desktop, packaged only).
- **Notifications:** off, high only, medium and high, all.
- **What counts as a note:** extensions (editable chips), ignored folders, ignored files (list
  with remove buttons).
- **Detection:** Markdown signals on or off, revisions kept per file (10, 20, 50), largest file
  size (1, 5, 10 MiB). Explain in one line that more history uses more disk.
- **Canary:** on or off, device name, visible folder option.
- **About:** version, link to the repository, "Local only. Nothing leaves this device."

Every change saves at once. No Save button.

**Tests.** Controller tests for each setting reaching the policy or settings store.

---

### T31. Dismiss with a reason, ignore a file

**Status:** written in cad386c and 8e5771f; not yet built or tested.

**Size:** S. **Depends on:** T01, T03.

**Design.**

1. Replace the single Dismiss button with a small menu: "This was intentional", "False alarm",
   "Already fixed", and "Stop watching this file". Each sets `Resolution` with the matching reason.
   "Stop watching this file" also adds the path to `policy.ignoredPaths`.
2. Show the reason and time on resolved findings.
3. Add an "Undo" on the resolved finding that reopens it, if it was dismissed (not if a file was
   written).
4. Count false alarms by kind in the store. T33 shows them. This tells you which rules need
   tuning without collecting anything off the device.

**Tests.** Each reason stored and shown. Ignored file produces no further findings. Undo reopens.

---

### T32. File timeline

**Status:** written in cad386c and 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T04.

**Goal.** Show every stored version of a note and let the user restore any of them.

**Design.**

1. Engine: `RevenantEngine.restoreRevision(path, revisionId)` returns text and registers an
   expected write when the platform applies it. Reuse the session apply path.
2. UI: from a finding or from a new "All notes" list (search by name), open a timeline: one row
   per revision with time seen, lines added and removed compared with the previous revision, and
   a marker where a finding was raised. Selecting a row shows the diff against the current text.
   Button: "Restore this version".
3. A restore from the timeline does not create a finding. The restored text appears as a new
   revision in the timeline, which is the record of what happened.

**Tests.** Engine restore of an arbitrary revision, expected write registered, no finding on the
next scan.

---

### T33. Vault health page

**Status:** written in cad386c and 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T15, T16, T31.

**Goal.** One page that answers "is my sync healthy?"

**Design.**

1. Core `core/stats/VaultStats.kt`, pure:
   `fun compute(findings: List<Finding>, nowMillis: Long, utcOffsetMinutes: Int): VaultStats`
   with counts by kind and severity for 7 and 30 days, counts by hour of day and day of week (in
   local time from the offset), the open count, and the false alarm rate per kind from T31.
   `PlatformServices` gains `fun utcOffsetMinutes(atMillis: Long): Int` (JVM:
   `ZoneId.systemDefault().rules.getOffset(...)`).
2. Devices: from canary states, each device's label, last heard, last counter, and any rollback.
3. UI: a "Health" section with the numbers as plain text and one small bar chart drawn with
   Compose `Canvas` (no chart library). Sentences such as "4 losses in the last 30 days. Most
   happened on Tuesday mornings." Only claim a pattern when one hour band or weekday holds at
   least half of at least 4 findings.
4. Findings retention, so the page stays fast: resolved findings older than 180 days are pruned
   on load, after their counts are added to a persisted `STATS` record (add to store format 2).

**Tests.** Stats on fixed findings with a fixed offset. Pattern sentence rules. Pruning keeps
totals.

---

### T34. First run walkthrough

**Status:** written in 8e5771f; not yet built or tested.

**Size:** S. **Depends on:** nothing.

**Goal.** Show what Revenant does before asking for a folder.

**Design.** When no vault has ever been chosen, show three short cards, then play the
"stale device" scenario from `core/simulation/Scenario.kt` in the existing Playground view inside
the walkthrough, ending with a real finding and Restore. Last card: "Choose your notes folder".
Skippable. Remember completion in settings.

---

### T35. Accessibility and keyboard

**Status:** written in 8e5771f and 39e0f89; not yet built or tested. Contrast checked by calculation; 200 percent text not yet checked on a device.

**Size:** M. **Depends on:** nothing.

**Design.**

1. `LineBlock`: add a leading `−` for lost lines and `+` for added lines, in a separate column,
   so meaning does not depend on colour. Give the block a content description such as
   "12 lost lines".
2. Semantics: buttons and nav items get roles and labels. Severity badges get text, not only
   colour.
3. Desktop keyboard: `J` and `K` move through findings, `Enter` opens, `R` restore, `M` merge,
   `D` dismiss menu, `Esc` back, `Ctrl+R` or `Cmd+R` scan now. Destructive actions (restore,
   merge) ask for a confirm on keyboard use. Show shortcuts in a help overlay with `?`.
4. Check contrast of `Palette` colours for text on surfaces at 4.5:1 in both themes; adjust any
   that fail.
5. Font scaling: screens must work at 200 percent text size on Android.

**Tests.** Compose UI tests from T45 for keyboard navigation and content descriptions.

---

## Phase 4: Tooling and trust

### T40. Shared JVM file adapter module

**Status:** written in 5954b64; not yet built or tested.

**Size:** S. **Depends on:** nothing. Do before T41.

**Goal.** Let the CLI reuse the desktop file code without pulling in Compose.

**Design.** New module `adapters/jvm-files` (Kotlin JVM, depends on `:core` only):

- `FileTreeReader`: the walk from `FileVault.readAll`, returning `List<ObservedFile>`.
- `AtomicFileWriter`: the temporary file and atomic move from `FileVault.write`.
- `FileStateStore`: the snapshot directory logic from `FileSnapshotStorage`, as plain functions.

`FileVault` and `FileSnapshotStorage` in `apps/desktop` become thin wrappers. Move their tests
with the code. Update `settings.gradle.kts`, the layout table in `AGENTS.md` and `README.md`, and
`docs/architecture.md`. Dependency direction becomes `apps` to `ui` to `core`, and `apps` to
`adapters` to `core`.

---

### T41. Command line tool

**Status:** written in 46eb74d and cd25782; not yet built or tested.

**Size:** M. **Depends on:** T40, T02.

**Goal.** Run Revenant without a window: in scripts, cron jobs, git hooks and the integration
tests in T42.

**Design.** Module `apps/cli`, Kotlin JVM with the `application` plugin, depending on `:core` and
`:adapters:jvm-files`. No Compose. Hand written argument parsing and JSON output (no new library;
if one is clearly needed, write why in the pull request).

Commands:

```
revenant scan <folder> [--state <dir>] [--json] [--watch <seconds>]
revenant findings <folder> [--state <dir>] [--all] [--json]
revenant show <folder> <finding-id> [--state <dir>]
revenant restore <folder> <finding-id> [--merge] [--state <dir>] [--yes]
revenant history <folder> <path> [--state <dir>]
```

- Default state directory: `~/.revenant/cli/`. Never share the desktop app's state; two writers
  would corrupt it. Take the same instance lock as T21 per state directory.
- Exit codes: 0 no open findings, 1 open findings exist, 2 usage error, 3 I/O error.
- `restore` without `--yes` prints the plan and asks on stdin; with no terminal it refuses.
- JSON: stable field names, documented in `apps/cli/README.md`. Include `schemaVersion: 1`.
- Add `:apps:cli:test` to CI and the commands list in `AGENTS.md`.

**Tests.** End to end tests on temporary folders: baseline, overwrite, scan exits 1 with the
finding in JSON, restore, scan exits 0.

---

### T42. Integration tests against a real sync tool

**Status:** written in cd25782; not yet run. docs/integration.md waits for the first results.

**Size:** L. **Depends on:** T41.

**Goal.** Prove detection on real sync behaviour, not only the simulator. The README says this
has not been done; it is the largest gap in credibility.

**Design.**

1. `integration/syncthing/` with a `docker-compose.yml` running two Syncthing containers with a
   pinned image version, each with a data folder mounted from the host, and API keys set through
   environment variables.
2. `integration/syncthing/run.sh`: configures the two devices and one shared folder through the
   Syncthing REST API, waits until in sync, then runs scenarios. Each scenario uses the CLI on
   device A's folder and asserts on its JSON output.
3. Scenarios:
   - **Concurrent edit.** Pause B, edit the same note on A and B, resume, wait. Expect a conflict
     copy and a `CONFLICT_COPY` finding on whichever side holds it.
   - **Old backup restored.** On B, write an older version of a note with its old modified time
     (`touch -d`). Expect `RESURRECTED` on A with `MatchesOlderRevision`.
   - **Note emptied on B.** Expect `EMPTIED` on A.
   - **Canary rollback.** Copy an older canary file over B's. Expect `SYNC_ROLLBACK` on A.
   - **Rename on B.** Expect no finding on A.
4. Record what Syncthing actually did in each scenario in `docs/integration.md`. If real
   behaviour differs from the plan (for example Syncthing resolves something without a conflict
   copy), change the assertion to match the correct detection and write down what happened.
5. Workflow `.github/workflows/integration.yml`: on a weekly schedule and on manual dispatch,
   `ubuntu-latest`, not on every pull request.
6. Later, same structure for Nextcloud desktop client if feasible. Not part of this task.

---

### T43. Property based tests without new dependencies

**Status:** written in 39e0f89; not yet run.

**Size:** S. **Depends on:** nothing.

**Goal.** Catch edge cases in diff, merge, hunks and the codec.

**Design.** In `core/src/commonTest`, write a tiny seeded generator (a linear congruential or
xorshift generator with a fixed seed, plus helpers for random line lists drawn from a small
alphabet so that lines repeat). Run each property 500 times. On failure, print the seed and the
inputs.

Properties:

- `LineDiff`: applying the edit script to `old` gives `new`. `removed` and `added` sizes match the
  script.
- `ThreeWayMerge`: `merge(b, x, b) == x`, `merge(b, b, y) == y`, `merge(b, x, x) == x`, and conflict
  count is 0 in those cases.
- `Hunks` (after T17): selecting all gives the overwritten text; selecting none gives current.
- `StoreCodec`: random stores (random text with spaces, newlines, colons, emoji) round trip.
- `OverwriteDetector`: appending lines to a file never produces a finding.

No dependency is added to `core`, so no ADR is needed.

---

### T44. Coverage reports

**Status:** written in 5954b64 and 39e0f89; not yet run. Set the floor for core after a month of reports.

**Size:** S. **Depends on:** nothing.

**Design.** Add the Kover Gradle plugin to `libs.versions.toml`, apply it to `core`, `ui` and
`apps/desktop`. CI runs `koverXmlReport` and uploads the HTML report as an artifact. No minimum
threshold yet. After a month of reports, set a floor for `core` at its measured level minus 2
points. Add the command to `AGENTS.md`.

---

### T45. Compose UI tests

**Status:** written in 39e0f89; not yet run. Screenshot comparison was not added.

**Size:** M. **Depends on:** nothing. Do before T35 lands, or with it.

**Design.** Add the Compose UI test library for desktop to `ui` `desktopTest` dependencies
(versions through the catalogue). Write tests with `runComposeUiTest` that:

- render `App` with fake `PlatformServices` and a fake vault holding one finding of each kind,
- open each finding and check the evidence sentences and buttons,
- apply Restore and check the fake vault received the write,
- check narrow and wide layouts by setting the window size,
- check content descriptions from T35.

Optional: add screenshot comparison with a library that supports Compose Desktop, behind its own
Gradle task, not in the default test run.

---

### T46. Verified writes on Android

**Status:** written in 95db1cf; not yet built or run on a device.

**Size:** S. **Depends on:** nothing.

**Goal.** Make sure an Android restore wrote what was intended.

**Why not rename.** Writing a temporary document and renaming it over the original would need a
delete first on most providers. For a moment the note would not exist, and a sync tool could
upload that deletion to every device. That is worse than a non atomic write.

**Design.** In `SafVault.write`:

1. Write with mode `"wt"` as today.
2. Read the file back and compare its SHA-256 with the intended text.
3. On mismatch, write once more and check again.
4. If it still does not match, throw an `IOException` with a clear message. The controller
   already reopens the finding on failure, and the old text is still in the store.
5. Update the KDoc on `SafVault` and the README limitation to say writes are verified but not
   atomic.

---

## Phase 5: Distribution and security

### T50. Desktop release workflow

**Status:** written in 5954b64 and 39a64ef; not yet run.

**Size:** M. **Depends on:** T45 recommended.

**Design.**

1. `.github/workflows/release.yml`, triggered by tags `v*`.
2. Matrix on `windows-latest`, `macos-latest`, `ubuntu-latest`: run the tests, then
   `./gradlew :apps:desktop:packageDistributionForCurrentOS`.
3. Set `packageVersion` from the tag. Read it in `apps/desktop/build.gradle.kts` from a Gradle
   property (`-PappVersion=1.2.3`), default `1.0.0`. MSI versions must be `MAJOR.MINOR.BUILD`
   with numbers only; strip any suffix.
4. Upload installers to a draft GitHub Release with generated notes. A maintainer publishes it.
5. Also attach the CLI `installDist` zip from T41.
6. Code signing for Windows and notarisation for macOS need paid certificates. Leave them out,
   and say in the release notes that the installers are unsigned and how to open them.
7. Add `CHANGELOG.md` (Keep a Changelog format) and update it in each release pull request.

---

### T51. Android release build

**Status:** written in 95db1cf and 39a64ef; not yet run. Repository secrets still need to be added.

**Size:** S. **Depends on:** nothing.

**Design.** Add a `release` signing config in `apps/android/build.gradle.kts` that reads keystore
path, passwords and alias from environment variables, and is skipped when they are absent (so
local builds still work). Enable R8 with a `proguard-rules.pro` that keeps Compose and the app
entry points. Extend `release.yml` to build `assembleRelease` with secrets from the repository
settings, and attach the APK. Never commit the keystore. Document the steps for the maintainer in
`docs/releasing.md`.

---

### T52. Encryption of stored history

**Status:** ADR and code written in 5954b64, 95db1cf and 8e5771f; not yet built or tested.

**Size:** M. **Depends on:** T24 recommended. **Needs an ADR first.**

**Goal.** Protect the copies of notes Revenant keeps in its own storage.

**Context.** Revenant stores full copies of notes in `~/.revenant` on desktop and in app private
storage on Android. On Android, app storage is already sandboxed and backup is off. On desktop,
any program running as the user can read the history, as it can read the notes themselves.

**Steps.**

1. Write `docs/adr/0004-encryption-at-rest.md`. Decide:
   - Algorithm: AES-256-GCM through `javax.crypto`, in platform code only. Never implement
     cryptography in `core`.
   - Quantum safety: AES with 256 bit keys is considered safe against known quantum attacks.
     Do not wrap keys with RSA or elliptic curve keys; those are not quantum safe. If keys are
     ever exchanged between devices in future, use ML-KEM, in a hybrid with X25519 where
     compatibility requires it.
   - Key storage on Android: a non exportable AES key in Android Keystore.
   - Key storage on desktop: options are a passphrase (PBKDF2 with HMAC SHA-256 from the JDK, at
     least 600,000 iterations, random 16 byte salt), or the OS key store (Windows DPAPI, macOS
     Keychain, Linux Secret Service), which needs native access or a dependency. Pick one and say
     why.
   - What happens when the key is lost: history is unreadable and is reset, with the existing
     backup and message.
2. Implement `EncryptedSnapshotStorage(inner: SnapshotStorage, cipher: SnapshotCipher)` as a
   decorator in each app module. Format: `revenant-sealed 1\n` + base64 of
   `nonce (12 bytes) || ciphertext || tag`. Use a fresh random nonce for every save. Bind the
   storage key as associated data so blobs cannot be swapped between keys.
3. Turn it on by default on Android. On desktop, follow the ADR.
4. Migration: a plain snapshot is read, then saved encrypted.

**Tests.** Round trip, tamper detection (flip one byte, decoding fails), nonce differs per save,
associated data mismatch fails, migration from plain text.

---

### T53. Repository housekeeping

**Status:** docs index and status lines done in the docs commit; .editorconfig was already present. Branch protection is a manual step, described in docs/releasing.md.

**Size:** S. **Depends on:** nothing.

- Turn on branch protection for `main` in GitHub settings: require the CI check, require a pull
  request, no force pushes. This is a manual step for the maintainer; an agent can only write the
  steps.
- Add `.editorconfig` matching ktlint settings if it is not there.
- Add a `docs/README.md` index linking architecture, detection, ADRs, roadmap and integration
  notes.
- Keep this roadmap current: when a task lands, mark it done in a "Status" line under its heading
  with the pull request number.

---

## Final detection rule table

After Phase 1, `docs/detection.md` should describe this order. The first match decides kind and
severity; modifiers apply afterwards.

Per file rules, from `OverwriteDetector`:

| Order | Condition | Kind | Severity |
| --- | --- | --- | --- |
| 1 | Emptied | EMPTIED | High |
| 2 | MatchesOlderRevision | RESURRECTED | High |
| 3 | FrontMatterDateWentBack | RESURRECTED | Medium |
| 4 | RecentEditErased and new lines were added | LOST_UPDATE | High |
| 5 | RecentEditErased only | RESURRECTED | Medium |
| 6 | ResemblesOlderRevision | RESURRECTED | Medium |
| 7 | ClockWentBackwards only | RESURRECTED | Medium |
| 8 | MassDeletion only | MASS_DELETION | Medium |
| 9 | TasksReopened at least 2 | RESURRECTED | Low |

Modifiers, applied in this order:

1. TasksReopened or HeadingsLost alongside a rule from 1 to 8: severity raised one step.
2. TextMovedTo (T11): every lost line moved, finding dropped (never for rules 1 and 2); at least
   half moved, severity lowered one step.

Vault rules, from `RevenantEngine`:

| Condition | Kind | Severity |
| --- | --- | --- |
| Tracked file missing, not a rename, no expected delete | VANISHED | Medium, Low if it had no text |
| New file matches a conflict copy pattern of a tracked original | CONFLICT_COPY | Medium, Low if nothing new or found at first scan |
| A canary counter went down | SYNC_ROLLBACK | High for this device, Medium for another |

---

## Out of scope

These came up and were left out on purpose. Revisit them only with a new decision record.

- **iOS app.** Needs a Swift entry point and file provider work. The common code is ready for it.
- **Syncing Revenant's own history between devices.** It would put note history into the sync
  tool Revenant is watching, and it needs a network or shared storage path the engine is not
  allowed to touch.
- **An Obsidian plugin.** Different language and runtime. The CLI's JSON output (T41) is the
  integration point for anyone who wants to build one.
- **Model based detection or summaries.** Detection stays deterministic (rule 5).
- **Re-enabling the web Playground.** Still disabled by decision; see `docs/architecture.md`.
