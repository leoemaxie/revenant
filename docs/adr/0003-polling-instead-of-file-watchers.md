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
