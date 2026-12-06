# 0003. Poll the vault instead of using file watchers

Status: accepted

## Context

File watch APIs differ across desktop, Android and the browser, and miss events on network and
cloud backed folders, which is where sync tools write.

## Decision

The controller scans the whole vault every four seconds by default. Hash comparison makes unchanged
files cheap.

## Consequences

Behaviour is the same everywhere. A loss repaired within one poll interval is not seen. Very large
vaults cost more per scan, which the size cap and extension filter limit.

## Later change

Polling stays, but scans no longer read every byte. Platforms skip files whose size and modified
time did not change since the last read, and read everything at least once every 15 scans
(`fullReadEvery`). A change that keeps both size and modified time is seen at the next full read.
On Android, a background worker polls about every 15 minutes while the app is closed.
