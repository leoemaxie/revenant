# Revenant command line tool

Runs Revenant without a window: in scripts, cron jobs, git hooks and the integration tests. It uses
the same engine as the apps and keeps its own history.

## Build and run

```bash
./gradlew :apps:cli:installDist
apps/cli/build/install/revenant/bin/revenant scan ~/Notes
```

On Windows run `apps\cli\build\install\revenant\bin\revenant.bat`.

## Commands

```
revenant scan <folder> [--state <dir>] [--json] [--watch <seconds>] [--canary]
revenant findings <folder> [--state <dir>] [--all] [--json]
revenant show <folder> <finding-id> [--state <dir>]
revenant restore <folder> <finding-id> [--merge] [--state <dir>] [--yes]
revenant history <folder> <path> [--state <dir>] [--json]
revenant tui <folder> [--state <dir>]
revenant --version
```

- `scan` reads the folder once, records history and reports new findings. With `--watch` it scans
  again every given number of seconds until stopped. With `--canary` it also reads every device's
  canary in `.revenant/canary`, reports rollbacks, and writes its own canary at most every ten minutes.
- `findings` lists open findings, or every finding with `--all`, without scanning.
- `show` prints the evidence, the lost lines and the fixes that apply.
- `restore` writes the overwritten version back, or a three way merge with `--merge`. A conflict
  copy can only be merged here; it then deletes the copy. Without `--yes` it describes the change
  and asks on the terminal; with no terminal it refuses.
- `history` lists every stored version of one note.
- `tui` opens a full screen interface on a real terminal. See below.

## Terminal interface

`revenant tui <folder>` shows the findings as a list you move through with the arrow keys. Open one
to see the evidence and the lines a restore would change, then restore, merge, bring back only some
blocks, keep the original or the conflict copy, or dismiss it. Every fix asks for `y` first, and
writes go through the same code as the desktop app. It rescans the folder every 30 seconds while the
list is showing, and `r` scans at once. Press `?` for the keys and `q` to quit.

It needs an interactive terminal and refuses to start in a pipe or a script, with exit code 2. It
shares its history with the other commands in the same state folder, so a `scan` in cron and the
interface see one store. Only one of them can run on a state folder at a time.

Text output is colored when a terminal is attached. Set `NO_COLOR` to turn color off. The full
screen interface then keeps bold and reverse video, which are not colors. `--json` is never colored.

Notes are shown with control characters replaced by spaces, so a note cannot move the cursor or
change colors. Wide characters, such as Chinese text, may misalign columns.
History lives in `~/.revenant/cli/` unless `--state` names another folder. Never point it at the
desktop app's folder, `~/.revenant`: two writers would corrupt the history. Each state folder is
locked while a command runs, so a second command on the same folder fails at once with exit code 3.

## Exit codes

| Code | Meaning |
| --- | --- |
| 0 | No open findings |
| 1 | Open findings exist |
| 2 | Usage error, or a change refused without a terminal |
| 3 | A file could not be read or written, or the state folder is in use |

## JSON

Every JSON document is one line with `schemaVersion: 1`. New fields may be added; existing fields
keep their names and meaning within a schema version.

`scan`:

| Field | Type | Meaning |
| --- | --- | --- |
| `command` | string | `"scan"` |
| `folder` | string | Absolute path of the folder |
| `scannedAt` | number | Scan time, Unix epoch milliseconds |
| `tracked` | number | Notes read and compared |
| `baselined` | string array | Notes seen for the first time |
| `changed` | string array | Notes whose content changed |
| `renamed` | object | Old path to new path for recognised renames |
| `newFindings` | finding array | Findings raised by this scan |
| `openFindings` | number | Open findings after the scan |

`findings`: `command`, `folder`, and `findings`, a finding array.

`history`: `command`, `folder`, `path`, and `versions`, each with `id`, `observedAt`, `modifiedAt`,
`hash` (SHA-256 hex), `addedLines`, `removedLines` and `findingIds`.

A finding:

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | string | Stable id, used by `show` and `restore` |
| `path` | string | The note |
| `kind` | string | `RESURRECTED`, `LOST_UPDATE`, `EMPTIED`, `MASS_DELETION`, `VANISHED`, `CONFLICT_COPY` or `SYNC_ROLLBACK` |
| `title` | string | The kind in plain words |
| `severity` | string | `LOW`, `MEDIUM` or `HIGH` |
| `status` | string | `OPEN`, `RESTORED`, `MERGED` or `DISMISSED` |
| `detectedAt` | number | Unix epoch milliseconds |
| `relatedPath` | string or null | The conflict copy, or the note that received moved text |
| `resolution` | object or null | `reason`, `note` and `at` once resolved |
| `signals` | array | Each with `type` and a plain `description` |
| `lostLines` | string array | Non blank lines that were lost |
