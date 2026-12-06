#!/usr/bin/env bash
# Runs Revenant's command line tool against two real Syncthing devices. See docs/integration.md.
#
# Needs: docker with compose, curl, jq, and the CLI built with `./gradlew :apps:cli:installDist`.
# Exits non zero when any scenario fails. Results are also written to work/results.txt.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
cd "$here"

export API_KEY_A="${API_KEY_A:-revenant-a-$RANDOM$RANDOM}"
export API_KEY_B="${API_KEY_B:-revenant-b-$RANDOM$RANDOM}"
export HOST_UID="$(id -u)"
export HOST_GID="$(id -g)"

cli="${REVENANT_CLI:-$repo/apps/cli/build/install/revenant/bin/revenant}"
work="$here/work"
notes_a="$work/a/notes"
notes_b="$work/b/notes"
state="$work/state"
results="$work/results.txt"
url_a="http://127.0.0.1:18384"
url_b="http://127.0.0.1:28384"
failures=0

for tool in docker curl jq; do
  command -v "$tool" >/dev/null || { echo "missing $tool" >&2; exit 2; }
done
[ -x "$cli" ] || { echo "build the CLI first: ./gradlew :apps:cli:installDist" >&2; exit 2; }

cleanup() {
  docker compose down -v >/dev/null 2>&1 || true
}
trap cleanup EXIT

rm -rf "$work"
mkdir -p "$notes_a" "$notes_b" "$state"
: > "$results"

api() { # api <a|b> <method> <path> [json]
  local base key
  if [ "$1" = a ]; then base="$url_a"; key="$API_KEY_A"; else base="$url_b"; key="$API_KEY_B"; fi
  if [ $# -ge 4 ]; then
    curl -fsS -X "$2" -H "X-API-Key: $key" -H "Content-Type: application/json" -d "$4" "$base$3"
  else
    curl -fsS -X "$2" -H "X-API-Key: $key" "$base$3"
  fi
}

wait_for_api() {
  for _ in $(seq 1 60); do
    if api "$1" GET /rest/system/ping >/dev/null 2>&1; then return 0; fi
    sleep 1
  done
  echo "Syncthing $1 did not start" >&2
  exit 3
}

record() { # record <PASS|FAIL> <scenario> <detail>
  echo "$1 $2: $3" | tee -a "$results"
  if [ "$1" = FAIL ]; then failures=$((failures + 1)); fi
}

tree_hash() {
  (cd "$1" && find . -type f ! -path './.stfolder/*' ! -path './.stversions/*' -print0 | sort -z | xargs -0 -r sha256sum) | sha256sum
}

rescan_both() {
  api a POST "/rest/db/scan?folder=notes" >/dev/null
  api b POST "/rest/db/scan?folder=notes" >/dev/null
}

wait_in_sync() {
  for _ in $(seq 1 120); do
    rescan_both
    sleep 1
    local state_a state_b
    state_a="$(api a GET "/rest/db/status?folder=notes" | jq -r '.state + ":" + (.needFiles|tostring)')"
    state_b="$(api b GET "/rest/db/status?folder=notes" | jq -r '.state + ":" + (.needFiles|tostring)')"
    if [ "$state_a" = "idle:0" ] && [ "$state_b" = "idle:0" ] && [ "$(tree_hash "$notes_a")" = "$(tree_hash "$notes_b")" ]; then
      return 0
    fi
  done
  echo "devices did not reach the same state" >&2
  return 1
}

scan_a() { # prints JSON; never fails the script on exit code 1 (open findings)
  "$cli" scan "$notes_a" --state "$state" --json --canary || [ $? -eq 1 ]
}

# --- Start two devices and share one folder -------------------------------------------------------

docker compose up -d
wait_for_api a
wait_for_api b

id_a="$(api a GET /rest/system/status | jq -r .myID)"
id_b="$(api b GET /rest/system/status | jq -r .myID)"
quiet='{"globalAnnounceEnabled":false,"localAnnounceEnabled":false,"relaysEnabled":false,"natEnabled":false,"urAccepted":-1}'
api a PATCH /rest/config/options "$quiet" >/dev/null
api b PATCH /rest/config/options "$quiet" >/dev/null
api a POST /rest/config/devices "{\"deviceID\":\"$id_b\",\"name\":\"b\",\"addresses\":[\"tcp://syncthing-b:22000\"]}" >/dev/null
api b POST /rest/config/devices "{\"deviceID\":\"$id_a\",\"name\":\"a\",\"addresses\":[\"tcp://syncthing-a:22000\"]}" >/dev/null
folder() {
  echo "{\"id\":\"notes\",\"label\":\"notes\",\"path\":\"/var/syncthing/notes\",\"type\":\"sendreceive\",\
\"rescanIntervalS\":3600,\"fsWatcherEnabled\":false,\"devices\":[{\"deviceID\":\"$id_a\"},{\"deviceID\":\"$id_b\"}]}"
}
api a PUT /rest/config/folders/notes "$(folder)" >/dev/null
api b PUT /rest/config/folders/notes "$(folder)" >/dev/null

# --- Baseline -------------------------------------------------------------------------------------

printf '# Plan\n\nintro paragraph\n' > "$notes_a/plan.md"
printf '# Groceries\n\n- rice\n- tomatoes\n' > "$notes_a/list.md"
printf '# November\n\nMonday: submitted the proposal.\nTuesday: first prototype runs.\n' > "$notes_a/journal.md"
printf '# Draft\n\nfirst paragraph of the draft\nsecond paragraph of the draft\n' > "$notes_a/draft.md"
wait_in_sync
baseline="$(scan_a)"
if [ "$(echo "$baseline" | jq '.newFindings | length')" = 0 ]; then
  record PASS baseline "first scan raised nothing"
else
  record FAIL baseline "first scan raised findings: $baseline"
fi

# --- Rename on B ----------------------------------------------------------------------------------

mkdir -p "$notes_b/archive"
mv "$notes_b/draft.md" "$notes_b/archive/draft.md"
wait_in_sync
renamed="$(scan_a)"
if [ "$(echo "$renamed" | jq '.newFindings | length')" = 0 ] && echo "$renamed" | jq -e '.renamed["draft.md"] == "archive/draft.md"' >/dev/null; then
  record PASS rename "no finding, rename recognised"
else
  record FAIL rename "$renamed"
fi

# --- Old backup restored on B ---------------------------------------------------------------------

cp "$notes_a/plan.md" "$work/plan-old.md"
printf '# Plan\n\nintro paragraph\ndemo section\nquestions section\n' > "$notes_a/plan.md"
wait_in_sync
scan_a >/dev/null
cp "$work/plan-old.md" "$notes_b/plan.md"
touch -d '2 days ago' "$notes_b/plan.md"
wait_in_sync
restored="$(scan_a)"
if echo "$restored" | jq -e '.newFindings[] | select(.path == "plan.md" and .kind == "RESURRECTED") | .signals[] | select(.type == "MatchesOlderRevision")' >/dev/null; then
  record PASS old-backup "RESURRECTED with MatchesOlderRevision"
else
  record FAIL old-backup "$restored"
fi

# --- Note emptied on B ----------------------------------------------------------------------------

: > "$notes_b/journal.md"
wait_in_sync
emptied="$(scan_a)"
if echo "$emptied" | jq -e '.newFindings[] | select(.path == "journal.md" and .kind == "EMPTIED")' >/dev/null; then
  record PASS emptied "EMPTIED"
else
  record FAIL emptied "$emptied"
fi

# --- Concurrent edit ------------------------------------------------------------------------------

api a POST "/rest/system/pause?device=$id_b" >/dev/null
api b POST "/rest/system/pause?device=$id_a" >/dev/null
printf '# Groceries\n\n- rice\n- tomatoes\n- palm oil\n' > "$notes_a/list.md"
printf '# Groceries\n\n- rice\n- tomatoes\n- bread\n' > "$notes_b/list.md"
touch -d '+1 minute' "$notes_b/list.md"
rescan_both
sleep 2
api a POST "/rest/system/resume?device=$id_b" >/dev/null
api b POST "/rest/system/resume?device=$id_a" >/dev/null
wait_in_sync
concurrent="$(scan_a)"
copies="$(cd "$notes_a" && ls | grep -c 'sync-conflict' || true)"
if echo "$concurrent" | jq -e '.newFindings[] | select(.kind == "CONFLICT_COPY")' >/dev/null; then
  record PASS concurrent-edit "CONFLICT_COPY, $copies conflict file(s) on A"
elif echo "$concurrent" | jq -e '.newFindings[] | select(.path == "list.md")' >/dev/null; then
  record FAIL concurrent-edit "no conflict copy; Syncthing resolved it as $(echo "$concurrent" | jq -c '[.newFindings[] | .kind]')"
else
  record FAIL concurrent-edit "$concurrent"
fi

# --- Canary rollback ------------------------------------------------------------------------------

device_b="3f9a1c22b7e04d18"
canary_b="$notes_b/.revenant/canary/$device_b.txt"
mkdir -p "$(dirname "$canary_b")"
printf 'revenant-canary 1\ndevice: %s\nlabel: Device B\ncounter: 3\nwritten: 1\n' "$device_b" > "$canary_b"
cp "$canary_b" "$work/canary-old.txt"
wait_in_sync
scan_a >/dev/null
printf 'revenant-canary 1\ndevice: %s\nlabel: Device B\ncounter: 5\nwritten: 2\n' "$device_b" > "$canary_b"
wait_in_sync
scan_a >/dev/null
cp "$work/canary-old.txt" "$canary_b"
wait_in_sync
rollback="$(scan_a)"
if echo "$rollback" | jq -e '.newFindings[] | select(.kind == "SYNC_ROLLBACK")' >/dev/null; then
  record PASS canary-rollback "SYNC_ROLLBACK"
else
  record FAIL canary-rollback "$rollback"
fi

echo
echo "Syncthing version: $(api a GET /rest/system/version | jq -r .version)" | tee -a "$results"
if [ "$failures" -gt 0 ]; then
  echo "$failures scenario(s) failed" >&2
  exit 1
fi
echo "All scenarios passed."
