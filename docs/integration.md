# Integration tests against a real sync tool

The simulator in `core` models a naive last writer wins sync. This harness checks detection against
real sync behaviour instead: two Syncthing containers share one folder, and the command line tool
watches device A's copy.

## How to run

```bash
./gradlew :apps:cli:installDist
bash integration/syncthing/run.sh
```

It needs Docker with compose, `curl` and `jq`. The script starts both containers from
`integration/syncthing/docker-compose.yml`, configures the devices and the shared folder through
the Syncthing REST API with random API keys, turns off discovery and relays, and waits until both
copies match before every check. Results go to `integration/syncthing/work/results.txt`, and the
script exits non zero when any scenario fails. The weekly workflow
`.github/workflows/integration.yml` runs it on `ubuntu-latest` and uploads the results file.

## Scenarios

| Scenario | What the script does | Expected on A |
| --- | --- | --- |
| Baseline | Writes four notes on A | No finding |
| Rename | Moves `draft.md` into a folder on B | No finding, rename recognised |
| Old backup | Edits `plan.md` on A, then writes the old text on B with a modified time two days ago | RESURRECTED with MatchesOlderRevision |
| Emptied | Truncates `journal.md` on B | EMPTIED |
| Concurrent edit | Pauses both devices, edits `list.md` on each, resumes | A conflict copy and a CONFLICT_COPY finding |
| Canary rollback | Writes a canary for device B with counter 3, then 5, then copies the old file back | SYNC_ROLLBACK |

No Revenant runs on device B. The script writes B's canary file itself, which is what a rollback of
that file looks like to device A.

## What Syncthing actually did

Not run yet. This harness was written without Docker in the authoring environment. After the first
run, record here, per scenario, what Syncthing did and the Syncthing version the script prints. If
real behaviour differs from the table above, for example Syncthing resolving the concurrent edit
without a conflict copy, change the assertion in `run.sh` to match correct detection and write down
what happened and why.

| Scenario | Syncthing version | Observed | Date |
| --- | --- | --- | --- |
| | | | |

## Later

The same structure could cover the Nextcloud desktop client. That is not part of this harness.
