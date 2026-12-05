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
| MassDeletion | At least half the non blank lines were removed and few were added |
| Emptied | The file had text and now has none |
| Vanished | A tracked file is missing from a complete scan |

## Classification

Rules are checked in this order. The first match decides.

| Condition | Kind | Severity |
| --- | --- | --- |
| Emptied | EMPTIED | High |
| MatchesOlderRevision | RESURRECTED | High |
| RecentEditErased and new lines were added | LOST_UPDATE | High |
| RecentEditErased only | RESURRECTED | Medium |
| ClockWentBackwards only | RESURRECTED | Medium |
| MassDeletion only | MASS_DELETION | Medium |

A change that loses fewer than `minLostLines` non blank lines is ignored unless the file is emptied.

## Thresholds

Defaults live in `DetectionPolicy`: 20 revisions per file, 1 MiB size cap, erased ratio 0.8, mass
deletion ratio 0.5, mass deletion added ratio 0.2. Revisions pinned by an open finding are never
trimmed.

## Known gaps

A stale copy that differs slightly from every stored revision and has a current modified time is
reported only when its lines erase the latest edit. Ordinary deliberate deletions of a few lines
are not reported.
