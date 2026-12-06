# Detection rules

The detector compares a file's newest content with its stored history. It collects signals, then
classifies them. All of it is deterministic. Line endings are normalised first, so a change from
CRLF to LF alone is never reported.

## Signals

| Signal | Fires when |
| --- | --- |
| MatchesOlderRevision | New content is identical to a revision older than the latest |
| ClockWentBackwards | The file's modified time is older than the version it replaced |
| RecentEditErased | At least 80 percent of the lines added by the latest edit are gone |
| ResemblesOlderRevision | New content is at least 90 percent the same as an older revision, and at least 5 points more similar to it than to the latest one |
| MassDeletion | At least half the non blank lines were removed and few were added |
| Emptied | The file had text and now has none |
| TasksReopened | Markdown tasks finished in the latest version (`- [x] text`) are open again (`- [ ] text`) with the same text |
| HeadingsLost | Markdown headings are missing, and at least one was not renamed in place |
| FrontMatterDateWentBack | A front matter `updated`, `modified`, `date modified` or `last_modified` date is earlier than before |
| TextMovedTo | Lost lines turned up in other notes during the same scan |
| Vanished | A tracked file is missing from a complete scan |
| ConflictCopy | A new file is named like a sync tool's conflict copy of a tracked note |
| CanaryWentBackwards | A device's canary counter went down |

Similarity is `2 * kept / (sizeA + sizeB)` over non blank lines, where `kept` is the number of
lines a line diff keeps. When the diff is over its budget the similarity is unknown and the
revision is skipped.

## Per file rules

Rules from `OverwriteDetector` are checked in this order. The first match decides kind and
severity; modifiers apply afterwards.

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
| 9 | TasksReopened, at least 2 | RESURRECTED | Low |

A change that loses fewer than `minLostLines` non blank lines is ignored unless the file is emptied.
One reopened task on its own is not reported.

Modifiers, in this order:

1. TasksReopened or HeadingsLost alongside a rule from 1 to 8 raises the severity one step.
2. TextMovedTo: when every lost line turned up in other notes, the finding is dropped and the move
   is listed in the scan report. When at least half did, the finding is kept, the signal is added,
   the severity is lowered one step, and the note that received the most lines becomes the related
   note. Lines with fewer than 4 non blank characters, such as `---`, never count as moved. EMPTIED
   findings and RESURRECTED findings with MatchesOlderRevision are never dropped, only lowered: a
   stale copy that shares lines with another note is still a stale copy.

The merge base is the matching older revision, else the resembled revision, else the revision
before the latest. When no base is stored, the lines both versions share in order are used, never an
empty base.

Markdown signals apply to `.md` and `.markdown` files when `markdownSignals` is on. Headings and
tasks inside fenced code blocks are ignored. Front matter must start on the first line. Dates are
read as `YYYY-MM-DD`, `YYYY-MM-DDTHH:MM` or `YYYY-MM-DDTHH:MM:SS` with an optional `Z` or
`+HH:MM` offset; a date that does not parse never fires the signal.

## Vault rules

Rules from `RevenantEngine`:

| Condition | Kind | Severity |
| --- | --- | --- |
| Tracked file missing, not a rename, no expected delete | VANISHED | Medium, Low if it had no text |
| New file matches a conflict copy pattern of a tracked original | CONFLICT_COPY | Medium, Low if nothing new or found at the first scan |
| A canary counter went down | SYNC_ROLLBACK | High for this device, Medium for another |

A vanished note that comes back unchanged resolves its own finding.

## Renames

A tracked note that is missing is a rename when a file baselined in the same scan has exactly the
same content, and no other missing note or new file shares that content. Its history, findings and
expectations move to the new path; finding ids stay the same. No finding is raised.

When a note vanished in an earlier scan and the same content appears later under a new path, the
history moves and the open VANISHED finding is resolved as found elsewhere, with the new path as
the note. Only an unambiguous one to one match counts.

Two identical new files for one missing note are not a rename; the note is reported as vanished.
A note that was renamed and edited in one scan is not a rename; when its lines all turned up in the
new file, the moved text rule drops the finding.

## Conflict copies

Patterns, matched against the file name without its extension:

| Tool | Example | Ambiguous |
| --- | --- | --- |
| Syncthing | `note.sync-conflict-20261205-101500-ABCDEF1.md` | No |
| Dropbox | `note (Leo's conflicted copy 2026-12-05).md` | No |
| Nextcloud | `note (conflicted copy 2026-12-05 101500).md` | No |
| ownCloud, older clients | `note_conflict-20261205-101500.md` | No |
| Obsidian Sync | `note (Conflicted copy Pixel 7 202612051015).md` | No |
| OneDrive | `note-DESKTOP-AB12CD.md` | Yes |
| iCloud Drive | `note 2.md` | Yes |
| Google Drive | `note (1).md` | Yes |

The original must be tracked, present, and in the same folder with the same extension. For an
ambiguous pattern the copy must also be at least 50 percent similar to the original. The finding's
lost lines are the non blank lines only in the copy.

Fixes: Merge writes a three way merge into the original and deletes the copy. Keep original
deletes the copy. Keep copy writes the copy over the original and deletes the copy. The merge base
is the earlier version of the original most similar to the copy, or the lines both files share.
A conflict copy deleted by hand while its finding is open does not raise a VANISHED finding; the
finding keeps the copy's text.

The naming of each tool follows its published documentation and has not yet been checked against a
real conflict in this repository. See `docs/integration.md`.

## Canary

When the user turns it on, each device writes a small file, `<canaryDirectory>/<deviceId>.txt`, with
a counter it only ever increases, at most once every 10 minutes:

```
revenant-canary 1
device: 3f9a1c22b7e04d18
label: Laptop
counter: 1842
written: 1796467200000
```

The device id is 16 random hex characters made once per install. The label is chosen by the user.
`written` is the writer's clock and is never compared across devices.

On every scan Revenant reads all canaries. Another device's counter going below the highest value
seen is a rollback: Medium. This device's own counter going below what it last wrote is High, because
the folder on this device received an older copy of a file only this device writes. The same drop is
reported once; a further drop is reported again. A canary that vanishes or does not parse raises
nothing. A rollback finding lists the notes that changed in the same scan or the two before it as
suspects. Suspects are kept in memory only.

## Expected changes

Before Revenant writes or deletes a file it registers the change. The expectation is saved with the
store, so a restore written just before the app closes is still recognised after a restart. A
change whose content hash matches an expected write raises no finding. A missing file with an
expected delete is forgotten. An expectation not seen after `expectationTtlScans` scans is dropped.

## Thresholds

Defaults live in `DetectionPolicy` and are saved per vault by `PolicyCodec` as `key=value` lines
under a `revenant-policy 1` header. Unknown keys are ignored; invalid values fall back to the
default with a warning.

| Field | Default |
| --- | --- |
| `revisionsPerFile` | 20 |
| `maxFileBytes` | 1 MiB |
| `minLostLines` | 1 |
| `recentEditErasedRatio` | 0.8 |
| `massDeletionRatio` | 0.5 |
| `massDeletionMaxAddedRatio` | 0.2 |
| `resemblanceLookback` | 10 |
| `resemblanceRatio` | 0.9 |
| `resemblanceMargin` | 0.05 |
| `movedTextRatio` | 0.5 |
| `expectationTtlScans` | 10 |
| `fullReadEvery` | 15 |
| `markdownSignals` | on |
| `ignoredPaths` | none |

Revisions pinned by an open finding are never trimmed. A tracked file that the current policy does
not watch, for example after an extension is removed, keeps its history and is not reported as
vanished.

## Cheap scans

Platforms skip files whose size and modified time did not change since the last read, and pass
them to the engine as unchanged. A change that keeps both size and modified time is seen at the next
full read, at most `fullReadEvery` scans later.

## Known gaps

- A stale copy that differs from every stored revision by more than 10 percent, has a current
  modified time and does not erase the latest edit is not reported.
- Ordinary deliberate deletions of a few lines are not reported.
- A conflict copy whose original is missing raises no finding.
- Text moved to a note that also changed in other ways in the same scan is only matched line by
  line; reordered or reworded text does not count as moved.
- Revenant sees a file only when it scans. A loss repaired between two scans is not seen.
